package dev.cluvex.zedsecure.domain.config

import kotlin.io.encoding.Base64

object TrustTunnelLink {
    private val READ = Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT_OPTIONAL)
    private val WRITE = Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT)
    private const val PEM_BEGIN = "-----BEGIN CERTIFICATE-----"
    private const val PEM_END = "-----END CERTIFICATE-----"

    class Endpoint(
        val hostname: String?,
        val addresses: List<String>,
        val customSni: String?,
        val username: String?,
        val password: String?,
        val skipVerification: Boolean,
        val certificate: ByteArray?,
        val http3: Boolean,
        val name: String?,
    )

    fun decode(link: String): Endpoint {
        val payload = link.trim().substringAfter("://").removePrefix("?").substringBefore('#').trim()
            .replace('+', '-').replace('/', '_').trimEnd('=')
        val bytes = runCatching { READ.decode(payload) }.getOrNull() ?: throw ConfigParseException("Invalid tt link")
        var i = 0
        fun varint(): Long {
            if (i >= bytes.size) throw ConfigParseException("Invalid tt link")
            val first = bytes[i].toInt() and 0xff
            val size = 1 shl (first ushr 6)
            if (i + size > bytes.size) throw ConfigParseException("Invalid tt link")
            var value = (first and 0x3f).toLong()
            for (k in 1 until size) value = (value shl 8) or (bytes[i + k].toLong() and 0xff)
            i += size
            return value
        }
        var hostname: String? = null
        val addresses = mutableListOf<String>()
        var customSni: String? = null
        var username: String? = null
        var password: String? = null
        var skip = false
        var certificate: ByteArray? = null
        var http3 = false
        var name: String? = null
        while (i < bytes.size) {
            val tag = varint()
            val length = varint()
            if (length < 0 || i + length > bytes.size) throw ConfigParseException("Invalid tt link")
            val value = bytes.copyOfRange(i, i + length.toInt())
            i += length.toInt()
            when (tag) {
                0x01L -> hostname = value.decodeToString().trim()
                0x02L -> value.decodeToString().trim().takeIf { it.isNotEmpty() }?.let { addresses += it }
                0x03L -> customSni = value.decodeToString().trim()
                0x05L -> username = value.decodeToString()
                0x06L -> password = value.decodeToString()
                0x07L -> skip = value.firstOrNull() == 1.toByte()
                0x08L -> certificate = value.takeIf { it.isNotEmpty() }
                0x09L -> http3 = value.firstOrNull() == 2.toByte()
                0x0CL -> name = value.decodeToString().trim()
                else -> Unit
            }
        }
        return Endpoint(
            hostname = hostname?.takeIf { it.isNotEmpty() },
            addresses = addresses,
            customSni = customSni?.takeIf { it.isNotEmpty() },
            username = username?.takeIf { it.isNotEmpty() },
            password = password?.takeIf { it.isNotEmpty() },
            skipVerification = skip,
            certificate = certificate,
            http3 = http3,
            name = name?.takeIf { it.isNotEmpty() },
        )
    }

    fun encode(endpoint: Endpoint): String {
        val out = ArrayList<Byte>()
        fun varint(value: Long) {
            when {
                value < 0x40 -> out += value.toByte()
                value < 0x4000 -> {
                    out += (0x40 or (value ushr 8).toInt()).toByte()
                    out += value.toByte()
                }
                value < 0x40000000 -> {
                    out += (0x80 or (value ushr 24).toInt()).toByte()
                    out += (value ushr 16).toByte()
                    out += (value ushr 8).toByte()
                    out += value.toByte()
                }
                else -> {
                    out += (0xC0 or (value ushr 56).toInt()).toByte()
                    for (shift in intArrayOf(48, 40, 32, 24, 16, 8, 0)) out += (value ushr shift).toByte()
                }
            }
        }
        fun field(tag: Int, value: ByteArray) {
            varint(tag.toLong())
            varint(value.size.toLong())
            value.forEach { out += it }
        }
        field(0x00, byteArrayOf(1))
        endpoint.hostname?.let { field(0x01, it.encodeToByteArray()) }
        endpoint.addresses.forEach { field(0x02, it.encodeToByteArray()) }
        endpoint.customSni?.let { field(0x03, it.encodeToByteArray()) }
        endpoint.username?.let { field(0x05, it.encodeToByteArray()) }
        endpoint.password?.let { field(0x06, it.encodeToByteArray()) }
        if (endpoint.skipVerification) field(0x07, byteArrayOf(1))
        endpoint.certificate?.let { field(0x08, it) }
        field(0x09, byteArrayOf(if (endpoint.http3) 2 else 1))
        endpoint.name?.let { field(0x0C, it.encodeToByteArray()) }
        return "tt://?" + WRITE.encode(out.toByteArray())
    }

    fun pemLines(der: ByteArray): List<String> {
        val lines = mutableListOf<String>()
        var i = 0
        while (i + 2 <= der.size && der[i] == 0x30.toByte()) {
            val first = der[i + 1].toInt() and 0xff
            val header: Int
            val length: Int
            if (first < 0x80) {
                header = 2
                length = first
            } else {
                val n = first and 0x7f
                if (n == 0 || n > 4 || i + 2 + n > der.size) break
                var value = 0
                for (k in 0 until n) value = (value shl 8) or (der[i + 2 + k].toInt() and 0xff)
                header = 2 + n
                length = value
            }
            val end = i + header + length
            if (length < 0 || end > der.size) break
            lines += PEM_BEGIN
            Base64.Default.encode(der.copyOfRange(i, end)).chunked(64).forEach { lines += it }
            lines += PEM_END
            i = end
        }
        return lines
    }

    fun derOf(pem: List<String>): ByteArray? {
        val out = ArrayList<Byte>()
        var body: StringBuilder? = null
        pem.flatMap { it.lines() }.map { it.trim() }.forEach { line ->
            when {
                line == PEM_BEGIN -> body = StringBuilder()
                line == PEM_END -> {
                    val text = body?.toString() ?: return@forEach
                    runCatching { Base64.Default.decode(text) }.getOrNull()?.forEach { out += it }
                    body = null
                }
                else -> body?.append(line)
            }
        }
        return out.takeIf { it.isNotEmpty() }?.toByteArray()
    }
}
