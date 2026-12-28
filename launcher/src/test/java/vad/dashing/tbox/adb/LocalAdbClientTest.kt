package vad.dashing.tbox.adb

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.net.ServerSocket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.KeyPairGenerator
import java.security.interfaces.RSAPublicKey
import java.util.Base64
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

class LocalAdbClientTest {

    @Test
    fun encodeAdbPublicKeyStructHasExactLegacySizeAndHeader() {
        val kpg = KeyPairGenerator.getInstance("RSA")
        kpg.initialize(2048)
        val pair = kpg.generateKeyPair()
        val struct = AdbPacketCodec.encodeAdbPublicKeyStruct(pair.public as RSAPublicKey)
        assertEquals(524, struct.size)
        assertEquals(64, AdbPacketCodec.decodeLittleEndianInt(struct, 0))
        assertEquals(65537, AdbPacketCodec.decodeLittleEndianInt(struct, 520))
    }

    @Test
    fun wrapSha1DigestInfoPrependsStandardAsn1Header() {
        val token = ByteArray(20) { it.toByte() }
        val wrapped = AdbPacketCodec.wrapSha1DigestInfo(token)
        assertEquals(35, wrapped.size)
        assertEquals(0x30.toByte(), wrapped[0])
        assertEquals(0x14.toByte(), wrapped[14])
        assertArrayEquals(token, wrapped.copyOfRange(15, 35))
    }

    @Test
    fun clientPerformsAuthPushFileAndMultiChunkShellAgainstFakeAdbd() {
        val kpg = KeyPairGenerator.getInstance("RSA")
        kpg.initialize(2048)
        val keyPair = kpg.generateKeyPair()

        val receivedRemoteSpec = AtomicReference<String>()
        val receivedBytes = AtomicReference<ByteArray>()
        val receivedShellCmd = AtomicReference<String>()
        val receivedAuthTypes = mutableListOf<Int>()

        val server = ServerSocket(0)
        val executor = Executors.newSingleThreadExecutor()
        try {
            val serverFuture = executor.submit {
                server.accept().use { client ->
                    val input = BufferedInputStream(client.getInputStream())
                    val output = BufferedOutputStream(client.getOutputStream())

                    val cnxn = AdbPacketCodec.readPacket(input)
                    assertEquals(AdbPacketCodec.A_CNXN, cnxn.command)

                    // Challenge with token -> expect SIGNATURE, then request pubkey -> expect RSAPUBLICKEY.
                    val token = ByteArray(20) { (it + 1).toByte() }
                    AdbPacketCodec.writePacket(output, AdbPacketCodec.A_AUTH, AdbPacketCodec.ADB_AUTH_TOKEN, 0, token)
                    val sig = AdbPacketCodec.readPacket(input)
                    assertEquals(AdbPacketCodec.A_AUTH, sig.command)
                    synchronized(receivedAuthTypes) { receivedAuthTypes.add(sig.arg0) }

                    AdbPacketCodec.writePacket(output, AdbPacketCodec.A_AUTH, AdbPacketCodec.ADB_AUTH_TOKEN, 0, token)
                    val pub = AdbPacketCodec.readPacket(input)
                    assertEquals(AdbPacketCodec.A_AUTH, pub.command)
                    synchronized(receivedAuthTypes) { receivedAuthTypes.add(pub.arg0) }

                    AdbPacketCodec.writePacket(
                        output,
                        AdbPacketCodec.A_CNXN,
                        AdbPacketCodec.A_VERSION,
                        16 * 1024,
                        AdbPacketCodec.encodeNullTerminatedUtf8("device::"),
                    )

                    // 1) sync: push
                    val openSync = AdbPacketCodec.readPacket(input)
                    assertEquals(AdbPacketCodec.A_OPEN, openSync.command)
                    assertEquals("sync:", String(openSync.data, 0, openSync.data.size - 1, Charsets.UTF_8))
                    val syncLocal = openSync.arg0
                    val syncRemote = 100
                    AdbPacketCodec.writePacket(output, AdbPacketCodec.A_OKAY, syncRemote, syncLocal)

                    val syncStream = ByteArrayOutputStream()
                    var syncDoneHandled = false
                    while (true) {
                        val pkt = AdbPacketCodec.readPacket(input)
                        if (pkt.command == AdbPacketCodec.A_WRTE) {
                            syncStream.write(pkt.data)
                            AdbPacketCodec.writePacket(output, AdbPacketCodec.A_OKAY, syncRemote, syncLocal)
                            if (!syncDoneHandled) {
                                val parsed = tryParseSyncPush(syncStream.toByteArray())
                                if (parsed != null) {
                                    syncDoneHandled = true
                                    val (spec, fileData) = parsed
                                    receivedRemoteSpec.set(spec)
                                    receivedBytes.set(fileData)
                                    val okay = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN)
                                        .put("OKAY".toByteArray(Charsets.US_ASCII))
                                        .putInt(0)
                                        .array()
                                    // Split across two WRTE packets to verify StreamReader reassembly.
                                    AdbPacketCodec.writePacket(output, AdbPacketCodec.A_WRTE, syncRemote, syncLocal, okay.copyOfRange(0, 3))
                                    assertEquals(AdbPacketCodec.A_OKAY, AdbPacketCodec.readPacket(input).command)
                                    AdbPacketCodec.writePacket(output, AdbPacketCodec.A_WRTE, syncRemote, syncLocal, okay.copyOfRange(3, 8))
                                    assertEquals(AdbPacketCodec.A_OKAY, AdbPacketCodec.readPacket(input).command)
                                }
                            }
                        } else if (pkt.command == AdbPacketCodec.A_CLSE) {
                            break
                        }
                    }

                    // 2) shell: execution
                    val openShell = AdbPacketCodec.readPacket(input)
                    assertEquals(AdbPacketCodec.A_OPEN, openShell.command)
                    val shellDest = String(openShell.data, 0, openShell.data.size - 1, Charsets.UTF_8)
                    receivedShellCmd.set(shellDest)
                    val shellLocal = openShell.arg0
                    val shellRemote = 200
                    AdbPacketCodec.writePacket(output, AdbPacketCodec.A_OKAY, shellRemote, shellLocal)
                    AdbPacketCodec.writePacket(output, AdbPacketCodec.A_WRTE, shellRemote, shellLocal, "hello ".toByteArray(Charsets.UTF_8))
                    assertEquals(AdbPacketCodec.A_OKAY, AdbPacketCodec.readPacket(input).command)
                    AdbPacketCodec.writePacket(output, AdbPacketCodec.A_WRTE, shellRemote, shellLocal, "world".toByteArray(Charsets.UTF_8))
                    assertEquals(AdbPacketCodec.A_OKAY, AdbPacketCodec.readPacket(input).command)
                    AdbPacketCodec.writePacket(output, AdbPacketCodec.A_CLSE, shellRemote, shellLocal)
                    assertEquals(AdbPacketCodec.A_CLSE, AdbPacketCodec.readPacket(input).command)
                }
            }

            val payload = ByteArray(5000) { (it * 31).toByte() }
            val shellOut = LocalAdbClient.connect(
                host = "127.0.0.1",
                port = server.localPort,
                keyPair = keyPair,
                base64Encoder = { bytes -> Base64.getEncoder().encodeToString(bytes) },
            ).use { adb ->
                adb.pushFile("/data/local/tmp/btcontacts.dex", payload)
                adb.shell("echo ok")
            }

            serverFuture.get(5, TimeUnit.SECONDS)
            assertEquals(listOf(AdbPacketCodec.ADB_AUTH_SIGNATURE, AdbPacketCodec.ADB_AUTH_RSAPUBLICKEY), receivedAuthTypes)
            assertEquals("/data/local/tmp/btcontacts.dex,420", receivedRemoteSpec.get())
            assertArrayEquals(payload, receivedBytes.get())
            assertEquals("shell:echo ok", receivedShellCmd.get())
            assertEquals("hello world", shellOut)
        } finally {
            server.close()
            executor.shutdownNow()
        }
    }

    private fun tryParseSyncPush(bytes: ByteArray): Pair<String, ByteArray>? {
        var offset = 0
        var spec = ""
        val data = ByteArrayOutputStream()
        while (offset + 8 <= bytes.size) {
            val tag = String(bytes, offset, 4, Charsets.US_ASCII)
            val len = AdbPacketCodec.decodeLittleEndianInt(bytes, offset + 4)
            offset += 8
            when (tag) {
                "SEND" -> {
                    if (offset + len > bytes.size) return null
                    spec = String(bytes, offset, len, Charsets.UTF_8)
                    offset += len
                }
                "DATA" -> {
                    if (offset + len > bytes.size) return null
                    data.write(bytes, offset, len)
                    offset += len
                }
                "DONE" -> {
                    return spec to data.toByteArray()
                }
                else -> error("Unexpected sync tag: $tag")
            }
        }
        return null
    }
}
