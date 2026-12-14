package dev.cluvex.zedsecure.desktop.platform

import dev.cluvex.zedsecure.core.LogBus
import dev.cluvex.zedsecure.desktop.core.PrivateDirs
import dev.cluvex.zedsecure.platform.KeyValueStore
import java.io.File
import java.io.FileOutputStream
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.util.Properties

class DesktopKeyValueStore(
    name: String,
    private val durable: Boolean = false,
    dir: File = configDir(),
) : KeyValueStore {
    private val file: File = dir.resolve("$name.properties").also { PrivateDirs.hideFromOthers(it.parentFile) }
    private val spare = File(file.parentFile, file.name + ".bak")
    private val lock = Any()
    private var spared = false
    private var failed = false
    private val props = open()

    private fun open(): Properties {
        read(file)?.let { return it }
        if (file.exists()) {
            val aside = File(file.parentFile, "${file.name}.broken-${System.currentTimeMillis()}")
            runCatching { Files.copy(file.toPath(), aside.toPath()) }
            LogBus.append("E/Desktop ${file.name} could not be read; it was kept as ${aside.name}")
        }
        val previous = read(spare) ?: return Properties()
        spared = true
        LogBus.append("W/Desktop ${file.name}: using the copy from the run before")
        return previous
    }

    private fun read(source: File): Properties? = runCatching {
        if (!source.isFile || source.length() == 0L) return null
        val bytes = source.readBytes()
        if (bytes.any { it == 0.toByte() }) return null
        Properties().apply { load(bytes.inputStream()) }
    }.getOrNull()

    private fun change(edit: Properties.() -> Unit) = synchronized(lock) {
        props.edit()
        runCatching { write() }.fold(
            onSuccess = { failed = false },
            onFailure = {
                if (!failed) LogBus.append("E/Desktop could not save ${file.name}: ${it.message ?: it}")
                failed = true
            },
        )
    }

    private fun write() {
        if (file.parentFile.mkdirs()) PrivateDirs.hideFromOthers(file.parentFile)
        if (!spared && file.length() > 0L) Files.copy(file.toPath(), spare.toPath(), REPLACE_EXISTING)
        spared = true
        val tmp = File(file.parentFile, file.name + ".tmp")
        FileOutputStream(tmp).use { out ->
            props.store(out, "ZedSecure")
            if (durable) out.fd.sync()
        }
        try {
            Files.move(tmp.toPath(), file.toPath(), REPLACE_EXISTING, ATOMIC_MOVE)
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(tmp.toPath(), file.toPath(), REPLACE_EXISTING)
        }
    }

    override fun getString(key: String): String? = props.getProperty(key)
    override fun putString(key: String, value: String?) = change { if (value == null) remove(key) else setProperty(key, value) }
    override fun getInt(key: String, default: Int): Int = props.getProperty(key)?.toIntOrNull() ?: default
    override fun putInt(key: String, value: Int) = change { setProperty(key, value.toString()) }
    override fun getBoolean(key: String, default: Boolean): Boolean =
        props.getProperty(key)?.toBooleanStrictOrNull() ?: default
    override fun putBoolean(key: String, value: Boolean) = change { setProperty(key, value.toString()) }
    override fun remove(key: String) = change { remove(key) }

    companion object {
        fun configDir(): File {
            val os = System.getProperty("os.name").lowercase()
            val home = System.getProperty("user.home")
            return when {
                os.contains("win") -> File(System.getenv("APPDATA") ?: "$home\\AppData\\Roaming", "ZedSecure")
                os.contains("mac") -> File("$home/Library/Application Support/ZedSecure")
                else -> File(System.getenv("XDG_CONFIG_HOME") ?: "$home/.config", "zedsecure")
            }
        }
    }
}
