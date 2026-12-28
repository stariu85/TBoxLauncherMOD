package vad.dashing.tbox.adb

import android.content.Context
import android.util.Base64
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.net.ConnectException
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.interfaces.RSAPublicKey
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import java.util.concurrent.atomic.AtomicInteger
import javax.crypto.Cipher

internal enum class LocalAdbErrorKind {
    UNAVAILABLE,
    AUTH_REQUIRED,
    FAILED,
}

internal class LocalAdbException(
    val kind: LocalAdbErrorKind,
    message: String,
    cause: Throwable? = null,
) : IOException(message, cause)

/**
 * Minimal pure-Java/Kotlin ADB v1 TCP client targeting local `adbd` (`127.0.0.1:5555`).
 *
 * Supports:
 * - plain `CNXN` (when `ro.adb.secure=0`) and RSA-2048 `AUTH` (signature + public key);
 * - binary file upload via ADB `sync:` (`SEND`/`DATA`/`DONE`/`QUIT`);
 * - shell command execution via `OPEN shell:...`.
 *
 * Must be called off the main thread.
 */
internal class LocalAdbClient private constructor(
    private val socket: Socket,
    private val input: BufferedInputStream,
    private val output: BufferedOutputStream,
    private val maxPayload: Int,
) : Closeable {

    private val localIdSeq = AtomicInteger(1)

    fun pushFile(
        remotePath: String,
        bytes: ByteArray,
        modeOctal: Int = 0b110_100_100, // 0644 (420 dec)
        timeoutMs: Long = 10_000L,
    ) {
        socket.soTimeout = timeoutMs.coerceIn(500L, 60_000L).toInt()
        val localId = localIdSeq.getAndIncrement()
        val remoteId = openStream(localId, "sync:")
        val reader = StreamReader(localId, remoteId)
        try {
            writeChunked(localId, remoteId, AdbPacketCodec.encodeSyncSendRequest(remotePath, modeOctal))
            val chunkSize = minOf(AdbPacketCodec.SYNC_MAX_DATA, maxPayload).coerceAtLeast(1024)
            var offset = 0
            while (offset < bytes.size) {
                val len = minOf(chunkSize, bytes.size - offset)
                writeChunked(localId, remoteId, AdbPacketCodec.encodeSyncDataChunk(bytes, offset, len))
                offset += len
            }
            val mtimeSeconds = (System.currentTimeMillis() / 1000L).toInt()
            writeChunked(localId, remoteId, AdbPacketCodec.encodeSyncDone(mtimeSeconds))

            val statusBytes = reader.readExact(8)
            val statusTag = String(statusBytes, 0, 4, Charsets.US_ASCII)
            val statusLen = AdbPacketCodec.decodeLittleEndianInt(statusBytes, 4)
            if (statusTag != "OKAY") {
                val errText = if (statusTag == "FAIL" && statusLen in 1..4096) {
                    String(reader.readExact(statusLen), Charsets.UTF_8)
                } else {
                    "status=$statusTag len=$statusLen"
                }
                throw LocalAdbException(LocalAdbErrorKind.FAILED, "ADB sync push failed: $errText")
            }

            runCatching {
                writeChunked(localId, remoteId, AdbPacketCodec.encodeSyncQuit())
            }
        } finally {
            closeStreamBestEffort(localId, remoteId)
        }
    }

    fun shell(
        command: String,
        timeoutMs: Long = 20_000L,
        maxOutputBytes: Int = 4 * 1024 * 1024,
    ): String {
        val deadline = System.currentTimeMillis() + timeoutMs.coerceAtLeast(500L)
        socket.soTimeout = timeoutMs.coerceIn(500L, 60_000L).toInt()
        val localId = localIdSeq.getAndIncrement()
        val remoteId = openStream(localId, "shell:$command")
        val collected = ByteArrayOutputStream()
        var remoteClosed = false
        try {
            while (true) {
                val remaining = deadline - System.currentTimeMillis()
                if (remaining <= 0) {
                    throw LocalAdbException(LocalAdbErrorKind.FAILED, "ADB shell timeout")
                }
                socket.soTimeout = remaining.coerceIn(200L, 60_000L).toInt()
                val packet = AdbPacketCodec.readPacket(input)
                if (packet.arg1 != localId) {
                    continue
                }
                when (packet.command) {
                    AdbPacketCodec.A_WRTE -> {
                        if (packet.data.isNotEmpty()) {
                            val room = maxOutputBytes - collected.size()
                            if (room > 0) {
                                collected.write(packet.data, 0, minOf(room, packet.data.size))
                            }
                        }
                        AdbPacketCodec.writePacket(output, AdbPacketCodec.A_OKAY, localId, remoteId)
                    }
                    AdbPacketCodec.A_CLSE -> {
                        remoteClosed = true
                        AdbPacketCodec.writePacket(output, AdbPacketCodec.A_CLSE, localId, remoteId)
                        break
                    }
                    AdbPacketCodec.A_OKAY -> Unit
                }
            }
            return collected.toString(Charsets.UTF_8.name())
        } catch (e: SocketTimeoutException) {
            throw LocalAdbException(LocalAdbErrorKind.FAILED, "ADB shell timed out", e)
        } catch (e: LocalAdbException) {
            throw e
        } catch (e: IOException) {
            throw LocalAdbException(LocalAdbErrorKind.FAILED, "ADB shell failed: ${e.message}", e)
        } finally {
            if (!remoteClosed) {
                closeStreamBestEffort(localId, remoteId)
            }
        }
    }

    private fun openStream(localId: Int, destination: String): Int {
        AdbPacketCodec.writePacket(
            output,
            AdbPacketCodec.A_OPEN,
            localId,
            0,
            AdbPacketCodec.encodeNullTerminatedUtf8(destination),
        )
        while (true) {
            val packet = AdbPacketCodec.readPacket(input)
            if (packet.arg1 != localId) {
                continue
            }
            when (packet.command) {
                AdbPacketCodec.A_OKAY -> return packet.arg0
                AdbPacketCodec.A_CLSE -> {
                    throw LocalAdbException(
                        LocalAdbErrorKind.FAILED,
                        "ADB refused stream: $destination",
                    )
                }
            }
        }
    }

    private fun writeChunked(localId: Int, remoteId: Int, data: ByteArray) {
        var offset = 0
        while (offset < data.size) {
            val len = minOf(maxPayload, data.size - offset)
            val chunk = if (offset == 0 && len == data.size) {
                data
            } else {
                data.copyOfRange(offset, offset + len)
            }
            AdbPacketCodec.writePacket(output, AdbPacketCodec.A_WRTE, localId, remoteId, chunk)
            waitForOkay(localId, remoteId)
            offset += len
        }
    }

    private fun waitForOkay(localId: Int, remoteId: Int) {
        while (true) {
            val packet = AdbPacketCodec.readPacket(input)
            if (packet.arg1 != localId) {
                continue
            }
            when (packet.command) {
                AdbPacketCodec.A_OKAY -> return
                AdbPacketCodec.A_WRTE -> {
                    // Acknowledge unexpected inbound data while waiting for write ack.
                    AdbPacketCodec.writePacket(output, AdbPacketCodec.A_OKAY, localId, remoteId)
                }
                AdbPacketCodec.A_CLSE -> {
                    throw LocalAdbException(LocalAdbErrorKind.FAILED, "ADB stream closed unexpectedly")
                }
            }
        }
    }

    private fun closeStreamBestEffort(localId: Int, remoteId: Int) {
        runCatching {
            AdbPacketCodec.writePacket(output, AdbPacketCodec.A_CLSE, localId, remoteId)
        }
    }

    private inner class StreamReader(
        private val localId: Int,
        private val remoteId: Int,
    ) {
        private var buffer = ByteArray(0)
        private var pos = 0

        fun readExact(count: Int): ByteArray {
            val out = ByteArray(count)
            var filled = 0
            while (filled < count) {
                val available = buffer.size - pos
                if (available > 0) {
                    val toCopy = minOf(available, count - filled)
                    System.arraycopy(buffer, pos, out, filled, toCopy)
                    pos += toCopy
                    filled += toCopy
                } else {
                    readNextChunk()
                }
            }
            return out
        }

        private fun readNextChunk() {
            while (true) {
                val packet = AdbPacketCodec.readPacket(input)
                if (packet.arg1 != localId) {
                    continue
                }
                when (packet.command) {
                    AdbPacketCodec.A_WRTE -> {
                        AdbPacketCodec.writePacket(output, AdbPacketCodec.A_OKAY, localId, remoteId)
                        if (packet.data.isNotEmpty()) {
                            buffer = packet.data
                            pos = 0
                            return
                        }
                    }
                    AdbPacketCodec.A_CLSE -> {
                        throw EOFException("ADB stream closed before sync response")
                    }
                }
            }
        }
    }

    override fun close() {
        runCatching { input.close() }
        runCatching { output.close() }
        runCatching { socket.close() }
    }

    companion object {
        const val DEFAULT_HOST = "127.0.0.1"
        const val DEFAULT_PORT = 5555
        private const val KEY_DIR_NAME = "local_adb_key"
        private const val PRIVATE_KEY_FILE = "private.pk8"
        private const val PUBLIC_KEY_FILE = "public.x509"
        private const val KEY_COMMENT = " tbox-launcher@local"

        fun connect(
            context: Context,
            host: String = DEFAULT_HOST,
            port: Int = DEFAULT_PORT,
            connectTimeoutMs: Int = 3_000,
            authTimeoutMs: Int = 10_000,
        ): LocalAdbClient {
            val keyPair = loadOrCreateKeyPair(File(context.filesDir, KEY_DIR_NAME))
            return connect(
                host = host,
                port = port,
                keyPair = keyPair,
                base64Encoder = { bytes -> Base64.encodeToString(bytes, Base64.NO_WRAP) },
                connectTimeoutMs = connectTimeoutMs,
                authTimeoutMs = authTimeoutMs,
            )
        }

        internal fun connect(
            host: String,
            port: Int,
            keyPair: KeyPair,
            base64Encoder: (ByteArray) -> String,
            connectTimeoutMs: Int = 3_000,
            authTimeoutMs: Int = 10_000,
        ): LocalAdbClient {
            val socket = Socket()
            try {
                socket.tcpNoDelay = true
                socket.connect(InetSocketAddress(host, port), connectTimeoutMs)
                socket.soTimeout = authTimeoutMs
                val input = BufferedInputStream(socket.getInputStream())
                val output = BufferedOutputStream(socket.getOutputStream())

                AdbPacketCodec.writePacket(
                    output,
                    AdbPacketCodec.A_CNXN,
                    AdbPacketCodec.A_VERSION,
                    AdbPacketCodec.MAX_PAYLOAD,
                    AdbPacketCodec.encodeNullTerminatedUtf8("host::"),
                )

                var sentSignature = false
                var sentPublicKey = false
                while (true) {
                    val packet = AdbPacketCodec.readPacket(input)
                    when (packet.command) {
                        AdbPacketCodec.A_CNXN -> {
                            val negotiated = minOf(
                                AdbPacketCodec.MAX_PAYLOAD,
                                packet.arg1.takeIf { it >= 4096 } ?: 4096,
                            )
                            return LocalAdbClient(socket, input, output, negotiated)
                        }
                        AdbPacketCodec.A_AUTH -> {
                            if (packet.arg0 != AdbPacketCodec.ADB_AUTH_TOKEN) {
                                throw LocalAdbException(
                                    LocalAdbErrorKind.AUTH_REQUIRED,
                                    "Unexpected ADB auth type=${packet.arg0}",
                                )
                            }
                            if (!sentSignature) {
                                sentSignature = true
                                val signature = signToken(keyPair, packet.data)
                                AdbPacketCodec.writePacket(
                                    output,
                                    AdbPacketCodec.A_AUTH,
                                    AdbPacketCodec.ADB_AUTH_SIGNATURE,
                                    0,
                                    signature,
                                )
                            } else if (!sentPublicKey) {
                                sentPublicKey = true
                                val pubKey = keyPair.public as RSAPublicKey
                                val struct = AdbPacketCodec.encodeAdbPublicKeyStruct(pubKey)
                                val text = base64Encoder(struct) + KEY_COMMENT
                                AdbPacketCodec.writePacket(
                                    output,
                                    AdbPacketCodec.A_AUTH,
                                    AdbPacketCodec.ADB_AUTH_RSAPUBLICKEY,
                                    0,
                                    AdbPacketCodec.encodeNullTerminatedUtf8(text),
                                )
                            } else {
                                throw LocalAdbException(
                                    LocalAdbErrorKind.AUTH_REQUIRED,
                                    "Local ADB rejected RSA authentication",
                                )
                            }
                        }
                        else -> {
                            throw LocalAdbException(
                                LocalAdbErrorKind.FAILED,
                                "Unexpected ADB handshake packet=0x${packet.command.toUInt().toString(16)}",
                            )
                        }
                    }
                }
            } catch (e: ConnectException) {
                runCatching { socket.close() }
                throw LocalAdbException(
                    LocalAdbErrorKind.UNAVAILABLE,
                    "Local ADB unavailable at $host:$port",
                    e,
                )
            } catch (e: SocketTimeoutException) {
                runCatching { socket.close() }
                throw LocalAdbException(
                    LocalAdbErrorKind.AUTH_REQUIRED,
                    "Local ADB handshake timed out (authorization may be pending)",
                    e,
                )
            } catch (e: EOFException) {
                runCatching { socket.close() }
                throw LocalAdbException(
                    LocalAdbErrorKind.AUTH_REQUIRED,
                    "Local ADB closed connection during handshake",
                    e,
                )
            } catch (e: LocalAdbException) {
                runCatching { socket.close() }
                throw e
            } catch (e: Exception) {
                runCatching { socket.close() }
                throw LocalAdbException(
                    LocalAdbErrorKind.FAILED,
                    "Local ADB connection failed: ${e.message}",
                    e,
                )
            }
        }

        internal fun signToken(keyPair: KeyPair, token: ByteArray): ByteArray {
            val digestInfo = AdbPacketCodec.wrapSha1DigestInfo(token)
            val cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding")
            cipher.init(Cipher.ENCRYPT_MODE, keyPair.private)
            return cipher.doFinal(digestInfo)
        }

        private fun loadOrCreateKeyPair(dir: File): KeyPair {
            val privFile = File(dir, PRIVATE_KEY_FILE)
            val pubFile = File(dir, PUBLIC_KEY_FILE)
            if (privFile.exists() && pubFile.exists()) {
                val loaded = runCatching {
                    val factory = KeyFactory.getInstance("RSA")
                    val priv = factory.generatePrivate(PKCS8EncodedKeySpec(privFile.readBytes()))
                    val pub = factory.generatePublic(X509EncodedKeySpec(pubFile.readBytes()))
                    KeyPair(pub, priv)
                }.getOrNull()
                if (loaded != null && loaded.public is RSAPublicKey) {
                    return loaded
                }
            }
            val generator = KeyPairGenerator.getInstance("RSA")
            generator.initialize(2048)
            val pair = generator.generateKeyPair()
            runCatching {
                dir.mkdirs()
                privFile.writeBytes(pair.private.encoded)
                pubFile.writeBytes(pair.public.encoded)
            }
            return pair
        }
    }
}
