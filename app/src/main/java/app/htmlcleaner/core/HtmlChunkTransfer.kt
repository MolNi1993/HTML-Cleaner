package app.htmlcleaner.core

import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.charset.CharsetEncoder
import java.nio.charset.CodingErrorAction
import java.security.MessageDigest

/**
 * Re-assembles an HTML string that arrives in ordered chunks (from the Google
 * WebView) directly into a UTF-8 temp file – no giant in-memory string needed.
 *
 * Integrity checks:
 *  - chunks must arrive strictly in order 0..n-1
 *  - total UTF-16 length must equal the length reported by JavaScript
 *  - SHA-256 over the UTF-8 bytes must equal the hash computed in JavaScript
 *    (crypto.subtle over TextEncoder output). Lone surrogates are encoded as
 *    U+FFFD on both sides, and a surrogate pair split across two chunks is
 *    carried over so the byte stream is identical to encoding the whole string.
 */
class HtmlChunkTransfer(
    private val target: File,
    val expectedLength: Int,
    val expectedChunks: Int,
) : AutoCloseable {

    data class Result(
        val file: File,
        val charCount: Long,
        val byteCount: Long,
        val sha256: String,
        val lengthOk: Boolean,
        val hashOk: Boolean?,   // null when JS could not provide a hash
        val chunks: Int,
    ) {
        val verified: Boolean get() = lengthOk && hashOk != false
    }

    class TransferException(msg: String) : Exception(msg)

    private val digest = MessageDigest.getInstance("SHA-256")
    private val out: OutputStream = BufferedOutputStream(FileOutputStream(target), 256 * 1024)
    private val encoder: CharsetEncoder = Charsets.UTF_8.newEncoder()
        .onMalformedInput(CodingErrorAction.REPLACE)
        .onUnmappableCharacter(CodingErrorAction.REPLACE)
        .replaceWith(byteArrayOf(0xEF.toByte(), 0xBF.toByte(), 0xBD.toByte()))
    private var pendingHigh: Char? = null
    private var nextIndex = 0
    private var chars = 0L
    private var bytes = 0L
    private var closed = false

    val receivedChunks: Int get() = nextIndex

    fun append(index: Int, chunk: String) {
        if (closed) throw TransferException("Transfer bereits abgeschlossen")
        if (index != nextIndex) throw TransferException("Chunk $index empfangen, erwartet $nextIndex")
        if (index >= expectedChunks) throw TransferException("Unerwarteter Zusatz-Chunk $index")
        chars += chunk.length
        var text = chunk
        pendingHigh?.let { text = it + text; pendingHigh = null }
        val isLast = index == expectedChunks - 1
        if (!isLast && text.isNotEmpty() && Character.isHighSurrogate(text.last())) {
            pendingHigh = text.last()
            text = text.substring(0, text.length - 1)
        }
        writeEncoded(text)
        nextIndex++
    }

    private fun writeEncoded(text: String) {
        if (text.isEmpty()) return
        val bb: ByteBuffer = encoder.reset().encode(CharBuffer.wrap(text))
        val arr = ByteArray(bb.remaining()); bb.get(arr)
        digest.update(arr)
        out.write(arr)
        bytes += arr.size
    }

    fun finish(expectedSha256: String?): Result {
        if (nextIndex != expectedChunks) {
            close()
            throw TransferException("Nur $nextIndex von $expectedChunks Chunks empfangen")
        }
        pendingHigh?.let { writeEncoded(it.toString()); pendingHigh = null }
        close()
        val sha = digest.digest().toHex()
        return Result(
            file = target,
            charCount = chars,
            byteCount = bytes,
            sha256 = sha,
            lengthOk = chars == expectedLength.toLong(),
            hashOk = expectedSha256?.takeIf { it.isNotBlank() }?.let { it.equals(sha, ignoreCase = true) },
            chunks = nextIndex,
        )
    }

    override fun close() {
        if (!closed) { closed = true; runCatching { out.flush(); out.close() } }
    }

    companion object {
        /** Splits a string exactly like the JavaScript side does (used by tests and the clipboard path). */
        fun splitLikeJs(s: String, chunkSize: Int): List<String> {
            val list = ArrayList<String>()
            var i = 0
            while (i < s.length) {
                var end = minOf(s.length, i + chunkSize)
                if (end < s.length && Character.isHighSurrogate(s[end - 1]) && end - 1 > i) end--
                list.add(s.substring(i, end)); i = end
            }
            if (list.isEmpty()) list.add("")
            return list
        }

        fun sha256Hex(file: File): String {
            val md = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { ins ->
                val buf = ByteArray(1 shl 16)
                while (true) { val n = ins.read(buf); if (n <= 0) break; md.update(buf, 0, n) }
            }
            return md.digest().toHex()
        }

        fun sha256Hex(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes).toHex()

        fun ByteArray.toHex(): String {
            val hex = "0123456789abcdef"
            val sb = StringBuilder(size * 2)
            for (b in this) { val v = b.toInt() and 0xff; sb.append(hex[v ushr 4]).append(hex[v and 0x0f]) }
            return sb.toString()
        }
    }
}
