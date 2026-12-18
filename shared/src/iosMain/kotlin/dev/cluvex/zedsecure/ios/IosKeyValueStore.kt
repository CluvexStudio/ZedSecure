package dev.cluvex.zedsecure.ios

import dev.cluvex.zedsecure.core.LogBus
import dev.cluvex.zedsecure.platform.Guard
import dev.cluvex.zedsecure.platform.KeyValueStore
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

class IosKeyValueStore(name: String, dir: String = IosFiles.supportDir) : KeyValueStore {
    private val path = "$dir/$name.json"
    private val guard = Guard()
    private val serializer = MapSerializer(String.serializer(), String.serializer())
    private val values: MutableMap<String, String> = load()
    private var failed = false

    private fun load(): MutableMap<String, String> {
        val text = IosFiles.readText(path) ?: IosFiles.readText("$path.bak") ?: return LinkedHashMap()
        return runCatching { LinkedHashMap(json.decodeFromString(serializer, text)) }.getOrElse {
            LogBus.append("E/iOS ${path.substringAfterLast('/')} could not be read; starting empty")
            LinkedHashMap()
        }
    }

    private fun change(edit: MutableMap<String, String>.() -> Unit) = guard.locked {
        values.edit()
        val text = json.encodeToString(serializer, values)
        if (IosFiles.exists(path)) IosFiles.move(path, "$path.bak")
        val ok = IosFiles.writeText(path, text)
        if (!ok && !failed) LogBus.append("E/iOS could not save ${path.substringAfterLast('/')}")
        failed = !ok
    }

    override fun getString(key: String): String? = guard.locked { values[key] }

    override fun putString(key: String, value: String?) = change { if (value == null) remove(key) else put(key, value) }

    override fun getInt(key: String, default: Int): Int = getString(key)?.toIntOrNull() ?: default

    override fun putInt(key: String, value: Int) = change { put(key, value.toString()) }

    override fun getBoolean(key: String, default: Boolean): Boolean = getString(key)?.toBooleanStrictOrNull() ?: default

    override fun putBoolean(key: String, value: Boolean) = change { put(key, value.toString()) }

    override fun remove(key: String) = change { remove(key) }

    private companion object {
        val json = Json { ignoreUnknownKeys = true }
    }
}
