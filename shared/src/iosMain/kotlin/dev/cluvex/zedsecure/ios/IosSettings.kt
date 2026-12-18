package dev.cluvex.zedsecure.ios

import dev.cluvex.zedsecure.domain.model.AppSettings
import dev.cluvex.zedsecure.domain.model.RunMode
import dev.cluvex.zedsecure.platform.KeyValueStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json

class IosSettings(private val store: KeyValueStore) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; coerceInputValues = true }

    private val _settings = MutableStateFlow(load())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    fun update(transform: (AppSettings) -> AppSettings) {
        val next = fit(transform(_settings.value))
        _settings.value = next
        runCatching { store.putString(KEY, json.encodeToString(AppSettings.serializer(), next)) }
    }

    private fun load(): AppSettings {
        val stored = store.getString(KEY)?.let { raw ->
            runCatching { json.decodeFromString(AppSettings.serializer(), raw) }.getOrNull()
        }
        return fit(stored ?: AppSettings())
    }

    private fun fit(settings: AppSettings): AppSettings =
        if (settings.runMode == RunMode.Vpn) settings else settings.copy(runMode = RunMode.Vpn)

    private companion object {
        const val KEY = "settings"
    }
}
