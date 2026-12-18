package dev.cluvex.zedsecure.ios

import dev.cluvex.zedsecure.core.LogBus
import dev.cluvex.zedsecure.data.assets.GeoAsset
import dev.cluvex.zedsecure.data.assets.GeoAssets
import dev.cluvex.zedsecure.domain.config.GeoCodes
import dev.cluvex.zedsecure.domain.model.GeoFilesSource
import dev.cluvex.zedsecure.domain.model.RulesetItem
import dev.cluvex.zedsecure.platform.Guard
import dev.cluvex.zedsecure.platform.IosHttp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext

object IosGeoAssets : GeoAssets {
    val dir: String
        get() = "${IosApp.containerPath}/assets".also { IosFiles.mkdirs(it) }

    override fun state(): List<GeoAsset> = GeoAssets.FILES.map { name ->
        val path = "$dir/$name"
        val size = if (IosFiles.exists(path)) IosFiles.size(path) else 0L
        GeoAsset(name, size > 0, size, if (size > 0) IosFiles.modified(path) else 0L, sourceOf(name), isImported(name))
    }

    override fun allPresent(): Boolean = state().all { it.present }

    override suspend fun download(source: GeoFilesSource, names: List<String>): Boolean = withContext(Dispatchers.IO) {
        names.all { name ->
            runCatching {
                val url = "https://github.com/${source.repo}/releases/latest/download/$name"
                val reply = IosHttp.sendBlocking(IosHttp.request("GET", url, mapOf("User-Agent" to "ZedSecure"), null, 120_000))
                if (reply.code !in 200..299) error("HTTP ${reply.code}")
                if (reply.body.isEmpty()) error("empty download")
                val part = "$dir/$name.part"
                if (!IosFiles.write(part, reply.body)) error("could not save $name")
                if (!IosFiles.move(part, "$dir/$name")) error("could not move $name into place")
                setOrigin(name, source.name)
            }.onFailure { LogBus.append("W/geo $name: ${it.message}") }.isSuccess
        }
    }

    override suspend fun importBytes(bytes: ByteArray, name: String): Boolean = withContext(Dispatchers.IO) {
        if (name !in GeoAssets.FILES || bytes.isEmpty()) return@withContext false
        val part = "$dir/$name.part"
        if (!IosFiles.write(part, bytes)) return@withContext false
        setOrigin(name, IMPORTED)
        IosFiles.move(part, "$dir/$name")
    }

    fun codesFor(rulesets: List<RulesetItem>): GeoCodes? {
        if (!allPresent()) return null
        val site = GeoCodeFile.codes("$dir/${GeoAssets.GEOSITE}") ?: return null
        val ip = GeoCodeFile.codes("$dir/${GeoAssets.GEOIP}") ?: return null
        return GeoCodes(site, ip).also { codes ->
            val missing = codes.missingIn(rulesets)
            if (missing.isNotEmpty() && GeoCodeFile.noteMissing(missing)) {
                LogBus.append("W/Routing: ${missing.joinToString()} is not in the geo files, so the rule skips it; another source in Settings › Assets may have it")
            }
        }
    }

    private fun originPath(name: String) = "$dir/$name.source"

    private fun origin(name: String): String? = IosFiles.readText(originPath(name))?.trim()?.takeIf { it.isNotEmpty() }

    private fun setOrigin(name: String, value: String) {
        IosFiles.writeText(originPath(name), value)
    }

    private fun sourceOf(name: String): GeoFilesSource? = origin(name)?.let { value -> GeoFilesSource.entries.firstOrNull { it.name == value } }

    private fun isImported(name: String): Boolean = origin(name) == IMPORTED

    private const val IMPORTED = "imported"
}

internal object GeoCodeFile {
    private class Cached(val size: Long, val modified: Long, val codes: Set<String>)

    private val guard = Guard()
    private val cache = HashMap<String, Cached>()
    private var lastMissing: List<String> = emptyList()

    fun noteMissing(missing: List<String>): Boolean = guard.locked {
        val fresh = missing != lastMissing
        lastMissing = missing
        fresh
    }

    fun codes(path: String): Set<String>? = guard.locked {
        val size = IosFiles.size(path)
        if (size <= 0L) return@locked null
        val modified = IosFiles.modified(path)
        cache[path]?.takeIf { it.size == size && it.modified == modified }?.let { return@locked it.codes }
        val bytes = IosFiles.read(path) ?: return@locked null
        val parsed = runCatching { parse(bytes) }.getOrNull()?.takeIf { it.isNotEmpty() } ?: return@locked null
        cache[path] = Cached(size, modified, parsed)
        parsed
    }

    private fun parse(bytes: ByteArray): Set<String> {
        val codes = HashSet<String>()
        var at = 0
        fun varint(): Long {
            var result = 0L
            var shift = 0
            while (true) {
                if (at >= bytes.size) error("truncated")
                val b = bytes[at++].toInt() and 0xff
                result = result or ((b and 0x7f).toLong() shl shift)
                if (b and 0x80 == 0) return result
                shift += 7
                if (shift > 63) error("bad varint")
            }
        }
        while (at < bytes.size) {
            val key = varint()
            if ((key and 7L) != 2L) error("not a geo list")
            val length = varint()
            val end = at + length
            if (end > bytes.size) error("truncated")
            while (at < end) {
                val field = varint()
                when ((field and 7L).toInt()) {
                    0 -> varint()
                    1 -> at += 8
                    2 -> {
                        val size = varint()
                        if (at + size > end) error("bad length")
                        if ((field ushr 3) == 1L) {
                            codes += bytes.decodeToString(at, (at + size).toInt()).uppercase()
                            at = end.toInt()
                        } else {
                            at += size.toInt()
                        }
                    }
                    5 -> at += 4
                    else -> error("bad wire type")
                }
            }
            if (at.toLong() != end) error("bad entry")
        }
        return codes
    }
}
