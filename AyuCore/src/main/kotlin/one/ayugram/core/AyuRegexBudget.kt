package one.ayugram.core

internal class RegexStepLimitExceededException : RuntimeException()

internal class BoundedCharSequence(
    private val delegate: CharSequence,
    private val maxOps: Int,
    private val opsCounter: IntArray = IntArray(1)
) : CharSequence {
    override val length: Int
        get() = delegate.length

    override fun get(index: Int): Char {
        if (++opsCounter[0] > maxOps) {
            throw RegexStepLimitExceededException()
        }
        return delegate[index]
    }

    override fun subSequence(startIndex: Int, endIndex: Int): CharSequence =
        BoundedCharSequence(delegate.subSequence(startIndex, endIndex), maxOps, opsCounter)

    override fun toString(): String = delegate.toString()
}

private val HEX_DIGITS = charArrayOf(
    '0', '1', '2', '3', '4', '5', '6', '7',
    '8', '9', 'a', 'b', 'c', 'd', 'e', 'f'
)

internal fun bytesToHex(bytes: ByteArray): String {
    val chars = CharArray(bytes.size * 2)
    for (i in bytes.indices) {
        val v = bytes[i].toInt() and 0xFF
        chars[i * 2] = HEX_DIGITS[v ushr 4]
        chars[i * 2 + 1] = HEX_DIGITS[v and 0x0F]
    }
    return String(chars)
}

internal fun exceedsUtf8ByteLimit(text: CharSequence, maxBytes: Int): Boolean {
    if (maxBytes < 0) return true
    val len = text.length
    if (len > maxBytes) return true
    if (len <= maxBytes / 3) return false

    var bytes = 0
    var i = 0
    while (i < len) {
        val ch = text[i]
        val code = ch.code
        bytes += when {
            code < 0x80 -> 1
            code < 0x800 -> 2
            Character.isHighSurrogate(ch) && i + 1 < len && Character.isLowSurrogate(text[i + 1]) -> {
                i++
                4
            }
            else -> 3
        }
        if (bytes > maxBytes) {
            return true
        }
        i++
    }
    return false
}
