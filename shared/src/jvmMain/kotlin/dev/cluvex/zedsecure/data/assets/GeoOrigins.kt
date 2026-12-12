package dev.cluvex.zedsecure.data.assets

import dev.cluvex.zedsecure.domain.model.GeoFilesSource
import java.io.File

class GeoOrigins(private val dir: File) {
    fun sourceOf(name: String): GeoFilesSource? = read(name)?.let { value -> GeoFilesSource.entries.firstOrNull { it.name == value } }

    fun isImported(name: String): Boolean = read(name) == IMPORTED

    fun isKnown(name: String): Boolean = read(name) != null

    fun downloaded(name: String, source: GeoFilesSource?) {
        if (source == null) file(name).delete() else file(name).writeText(source.name)
    }

    fun imported(name: String) {
        file(name).writeText(IMPORTED)
    }

    private fun read(name: String): String? = runCatching { file(name).readText().trim() }.getOrNull()?.takeIf { it.isNotEmpty() }

    private fun file(name: String) = File(dir, "$name.source")

    private companion object {
        const val IMPORTED = "imported"
    }
}
