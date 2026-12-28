package vad.dashing.tbox.adb

import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.math.BigInteger
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.interfaces.RSAPublicKey

/**
 * Pure JVM codec for the ADB v1 transport protocol (`CNXN`/`AUTH`/`OPEN`/`OKAY`/`WRTE`/`CLSE`),
 * `sync:` framing, and Android's legacy `RSAPublicKey` binary struct.
 */
internal object AdbPacketCodec {
    const val A_CNXN = 0x4e584e43
    const val A_AUTH = 0x48545541
    const val A_OPEN = 0x4e45504f
    const val A_OKAY = 0x59414b4f
    const val A_CLSE = 0x45534c43
    const val A_WRTE = 0x45545257

    const val A_VERSION = 0x01000001
    const val MAX_PAYLOAD = 256 * 1024
    const val HEADER_SIZE = 24
    const val SYNC_MAX_DATA = 64 * 1024

    const val ADB_AUTH_TOKEN = 1
    const val ADB_AUTH_SIGNATURE = 2
    const val ADB_AUTH_RSAPUBLICKEY = 3

    private const val RSA_KEY_BYTES = 256 // 2048 bits
    private const val RSA_KEY_WORDS = RSA_KEY_BYTES / 4 // 64 uint32 words
    private const val ADB_RSA_STRUCT_SIZE = 4 + 4 + RSA_KEY_BYTES + RSA_KEY_BYTES + 4 // 524 bytes

    // ASN.1 DER DigestInfo prefix for SHA-1 (RFC 3447 §9.2).
    private val SHA1_DIGEST_INFO_PREFIX = byteArrayOf(
        0x30, 0x21, 0x30, 0x09, 0x06, 0x05, 0x2b, 0x0e,
        0x03, 0x02, 0x1a, 0x05, 0x00, 0x04, 0x14,
    )

    internal data class AdbPacket(
        val command: Int,
        val arg0: Int,
        val arg1: Int,
        val data: ByteArray,
    )

    fun checksum(data: ByteArray, offset: Int = 0, length: Int = data.size - offset): Int {
        var sum = 0
        for (i in offset until offset + length) {
            sum += data[i].toInt() and 0xFF
        }
        return sum
    }

    fun writePacket(
        out: OutputStream,
        command: Int,
        arg0: Int,
        arg1: Int,
        data: ByteArray = ByteArray(0),
    ) {
        val header = ByteBuffer.allocate(HEADER_SIZE).order(ByteOrder.LITTLE_ENDIAN)
        header.putInt(command)
        header.putInt(arg0)
        header.putInt(arg1)
        header.putInt(data.size)
        header.putInt(checksum(data))
        header.putInt(command xor -1)
        out.write(header.array())
        if (data.isNotEmpty()) {
            out.write(data)
        }
        out.flush()
    }

    fun readPacket(input: InputStream, maxDataSize: Int = MAX_PAYLOAD * 2): AdbPacket {
        val headerBytes = ByteArray(HEADER_SIZE)
        readFully(input, headerBytes, 0, HEADER_SIZE)
        val header = ByteBuffer.wrap(headerBytes).order(ByteOrder.LITTLE_ENDIAN)
        val command = header.int
        val arg0 = header.int
        val arg1 = header.int
        val dataLen = header.int
        @Suppress("UNUSED_VARIABLE")
        val dataCheck = header.int
        val magic = header.int
        if (magic != (command xor -1)) {
            throw IOException("Invalid ADB packet magic for command=0x${command.toUInt().toString(16)}")
        }
        if (dataLen < 0 || dataLen > maxDataSize) {
            throw IOException("Invalid ADB payload length: $dataLen")
        }
        val payload = if (dataLen > 0) {
            ByteArray(dataLen).also { readFully(input, it, 0, dataLen) }
        } else {
            ByteArray(0)
        }
        return AdbPacket(command = command, arg0 = arg0, arg1 = arg1, data = payload)
    }

    fun readFully(input: InputStream, dest: ByteArray, offset: Int, length: Int) {
        var readTotal = 0
        while (readTotal < length) {
            val n = input.read(dest, offset + readTotal, length - readTotal)
            if (n < 0) {
                throw EOFException("Unexpected EOF while reading ADB stream ($readTotal/$length)")
            }
            readTotal += n
        }
    }

    /** Encodes a SHA-1 token into ASN.1 DigestInfo for RSA PKCS#1 v1.5 signing. */
    fun wrapSha1DigestInfo(token: ByteArray): ByteArray {
        val out = ByteArray(SHA1_DIGEST_INFO_PREFIX.size + token.size)
        System.arraycopy(SHA1_DIGEST_INFO_PREFIX, 0, out, 0, SHA1_DIGEST_INFO_PREFIX.size)
        System.arraycopy(token, 0, out, SHA1_DIGEST_INFO_PREFIX.size, token.size)
        return out
    }

    /**
     * Encodes an RSA-2048 public key into Android's `RSAPublicKey` binary struct (524 bytes).
     * See `system/core/adb/adb_auth_host.cpp` (`RSA_to_RSAPublicKey`).
     */
    fun encodeAdbPublicKeyStruct(publicKey: RSAPublicKey): ByteArray {
        val modulus = publicKey.modulus
        require(modulus.bitLength() in 2040..2048) {
            "Expected RSA-2048 key, got ${modulus.bitLength()} bits"
        }
        val r32 = BigInteger.ONE.shiftLeft(32)
        val n0inv = modulus.modInverse(r32).negate().mod(r32).toLong().toInt()
        val r = BigInteger.ONE.shiftLeft(RSA_KEY_BYTES * 8)
        val rr = r.multiply(r).mod(modulus)

        val buf = ByteBuffer.allocate(ADB_RSA_STRUCT_SIZE).order(ByteOrder.LITTLE_ENDIAN)
        buf.putInt(RSA_KEY_WORDS)
        buf.putInt(n0inv)
        buf.put(bigIntToFixedLittleEndian(modulus, RSA_KEY_BYTES))
        buf.put(bigIntToFixedLittleEndian(rr, RSA_KEY_BYTES))
        buf.putInt(publicKey.publicExponent.toInt())
        return buf.array()
    }

    internal fun bigIntToFixedLittleEndian(value: BigInteger, size: Int): ByteArray {
        val be = value.toByteArray()
        val out = ByteArray(size)
        var outIndex = 0
        for (i in be.size - 1 downTo 0) {
            if (outIndex >= size) break
            out[outIndex++] = be[i]
        }
        return out
    }

    fun encodeNullTerminatedUtf8(text: String): ByteArray {
        val raw = text.toByteArray(Charsets.UTF_8)
        val out = ByteArray(raw.size + 1)
        System.arraycopy(raw, 0, out, 0, raw.size)
        return out
    }

    fun encodeSyncSendRequest(remotePath: String, modeOctal: Int): ByteArray {
        // ADB sync SEND uses decimal representation of Unix mode bits (e.g. 0644 -> "420").
        val spec = "$remotePath,$modeOctal".toByteArray(Charsets.UTF_8)
        return encodeSyncFrame("SEND", spec.size, spec, 0, spec.size)
    }

    fun encodeSyncDataChunk(data: ByteArray, offset: Int, length: Int): ByteArray =
        encodeSyncFrame("DATA", length, data, offset, length)

    fun encodeSyncDone(mtimeSeconds: Int): ByteArray =
        encodeSyncFrame("DONE", mtimeSeconds, ByteArray(0), 0, 0)

    fun encodeSyncQuit(): ByteArray =
        encodeSyncFrame("QUIT", 0, ByteArray(0), 0, 0)

    private fun encodeSyncFrame(
        tag: String,
        value: Int,
        payload: ByteArray,
        offset: Int,
        length: Int,
    ): ByteArray {
        require(tag.length == 4)
        val buf = ByteBuffer.allocate(8 + length).order(ByteOrder.LITTLE_ENDIAN)
        buf.put(tag.toByteArray(Charsets.US_ASCII))
        buf.putInt(value)
        if (length > 0) {
            buf.put(payload, offset, length)
        }
        return buf.array()
    }

    fun decodeLittleEndianInt(bytes: ByteArray, offset: Int = 0): Int =
        ByteBuffer.wrap(bytes, offset, 4).order(ByteOrder.LITTLE_ENDIAN).int
}
