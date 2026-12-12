package dev.cluvex.zedsecure.data.assets

import dev.cluvex.zedsecure.domain.model.GeoFilesSource

data class GeoAsset(
    val name: String,
    val present: Boolean,
    val sizeBytes: Long,
    val updatedAt: Long,
    val source: GeoFilesSource? = null,
    val imported: Boolean = false,
)

interface GeoAssets {
    val unmetered: Boolean get() = true

    fun state(): List<GeoAsset>

    fun allPresent(): Boolean

    suspend fun installBundled(source: GeoFilesSource, names: List<String>): Boolean = false

    suspend fun download(source: GeoFilesSource, names: List<String> = FILES): Boolean

    suspend fun importBytes(bytes: ByteArray, name: String): Boolean

    companion object {
        const val GEOIP = "geoip.dat"
        const val GEOSITE = "geosite.dat"
        val FILES = listOf(GEOIP, GEOSITE)
    }
}
