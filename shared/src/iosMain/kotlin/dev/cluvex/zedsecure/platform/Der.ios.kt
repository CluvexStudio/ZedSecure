package dev.cluvex.zedsecure.platform

internal object Der {
    private val RSA_ALGORITHM = byteArrayOf(0x30, 0x0d, 0x06, 0x09, 0x2a, 0x86.toByte(), 0x48, 0x86.toByte(), 0xf7.toByte(), 0x0d, 0x01, 0x01, 0x01, 0x05, 0x00)
    private val EC_PUBLIC_KEY = byteArrayOf(0x06, 0x07, 0x2a, 0x86.toByte(), 0x48, 0xce.toByte(), 0x3d, 0x02, 0x01)
    private val P256 = byteArrayOf(0x06, 0x08, 0x2a, 0x86.toByte(), 0x48, 0xce.toByte(), 0x3d, 0x03, 0x01, 0x07)
    private val P384 = byteArrayOf(0x06, 0x05, 0x2b, 0x81.toByte(), 0x04, 0x00, 0x22)
    private val P521 = byteArrayOf(0x06, 0x05, 0x2b, 0x81.toByte(), 0x04, 0x00, 0x23)

    fun tlv(tag: Int, content: ByteArray): ByteArray {
        val length = content.size
        val head = when {
            length < 0x80 -> byteArrayOf(tag.toByte(), length.toByte())
            length < 0x100 -> byteArrayOf(tag.toByte(), 0x81.toByte(), length.toByte())
            length < 0x10000 -> byteArrayOf(tag.toByte(), 0x82.toByte(), (length ushr 8).toByte(), length.toByte())
            else -> byteArrayOf(tag.toByte(), 0x83.toByte(), (length ushr 16).toByte(), (length ushr 8).toByte(), length.toByte())
        }
        return head + content
    }

    fun sequence(vararg parts: ByteArray): ByteArray = tlv(0x30, parts.fold(ByteArray(0)) { acc, part -> acc + part })

    private fun integer(value: Int): ByteArray = tlv(0x02, byteArrayOf(value.toByte()))

    private fun octets(content: ByteArray): ByteArray = tlv(0x04, content)

    private fun bits(content: ByteArray): ByteArray = tlv(0x03, byteArrayOf(0) + content)

    private fun curveFor(coordinateBytes: Int): ByteArray? = when (coordinateBytes) {
        32 -> P256
        48 -> P384
        66 -> P521
        else -> null
    }

    fun rsaPkcs8(pkcs1: ByteArray): ByteArray = sequence(integer(0), RSA_ALGORITHM, octets(pkcs1))

    fun ecPkcs8(x963: ByteArray): ByteArray? {
        if (x963.isEmpty() || x963[0] != 0x04.toByte() || (x963.size - 1) % 3 != 0) return null
        val size = (x963.size - 1) / 3
        val curve = curveFor(size) ?: return null
        val publicPoint = x963.copyOfRange(0, 1 + 2 * size)
        val secret = x963.copyOfRange(1 + 2 * size, x963.size)
        val ecPrivate = sequence(integer(1), octets(secret), tlv(0xa1, bits(publicPoint)))
        return sequence(integer(0), sequence(EC_PUBLIC_KEY, curve), octets(ecPrivate))
    }

    fun ecSpki(publicPoint: ByteArray): ByteArray? {
        if (publicPoint.isEmpty() || publicPoint[0] != 0x04.toByte() || (publicPoint.size - 1) % 2 != 0) return null
        val curve = curveFor((publicPoint.size - 1) / 2) ?: return null
        return sequence(sequence(EC_PUBLIC_KEY, curve), bits(publicPoint))
    }
}
