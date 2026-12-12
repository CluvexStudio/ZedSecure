package dev.cluvex.zedsecure.data.assets

import dev.cluvex.zedsecure.core.LogBus
import dev.cluvex.zedsecure.core.VpnManager
import dev.cluvex.zedsecure.domain.config.RoutingMigration
import dev.cluvex.zedsecure.domain.config.RuleValidation
import dev.cluvex.zedsecure.domain.model.AppSettings
import dev.cluvex.zedsecure.domain.model.ConnectionState
import dev.cluvex.zedsecure.domain.model.GeoFilesSource
import dev.cluvex.zedsecure.domain.model.RoutingMode
import dev.cluvex.zedsecure.platform.currentTimeMillis
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

fun AppSettings.usesGeoFiles(): Boolean {
    if (blockAds || routingMode == RoutingMode.BypassIran || routingMode == RoutingMode.BypassLanAndIran) return true
    return RoutingMigration.effectiveRulesets(this).any { rule ->
        rule.enabled && (rule.domain.any(RuleValidation::isGeoDomain) || rule.ip.any(RuleValidation::isGeoIp))
    }
}

object GeoAutoFetch {
    data class Progress(val downloading: Boolean = false, val ok: Boolean = true, val turn: Int = 0)

    private data class Wanted(val source: GeoFilesSource, val needed: Boolean)

    private val _ready = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val ready: SharedFlow<Unit> = _ready.asSharedFlow()

    private val _progress = MutableStateFlow(Progress())
    val progress: StateFlow<Progress> = _progress.asStateFlow()

    private val lock = Mutex()
    private val tried = HashMap<Pair<GeoFilesSource, Boolean>, Long>()
    private var owner: CoroutineScope? = null

    fun start(scope: CoroutineScope, geo: GeoAssets, settings: StateFlow<AppSettings>) {
        if (owner != null) return
        owner = scope
        scope.launch {
            combine(
                VpnManager.status.map { it.state }.distinctUntilChanged(),
                settings.map { Wanted(it.geoFilesSource, it.onboardingVersion > 0 && it.usesGeoFiles()) }.distinctUntilChanged(),
            ) { state, wanted -> state to wanted }.collect { (state, wanted) ->
                if (wanted.needed && (state == ConnectionState.Idle || state == ConnectionState.Connected)) {
                    runCatching { keepFresh(geo, wanted.source, state == ConnectionState.Connected) }
                }
            }
        }
    }

    fun request(geo: GeoAssets, source: GeoFilesSource) {
        owner?.launch { fetchNow(geo, source) }
    }

    suspend fun fetchNow(geo: GeoAssets, source: GeoFilesSource): Boolean =
        lock.withLock { download(geo, source, GeoAssets.FILES, reload = !geo.allPresent()) }

    suspend fun keepFresh(geo: GeoAssets, source: GeoFilesSource, connected: Boolean) = lock.withLock {
        val now = currentTimeMillis()
        val assets = geo.state()
        val missing = assets.filter { !it.present }.map { it.name }
        val theirs = assets.filter { it.present && !it.imported }
        val foreign = theirs.filter { it.source != source }.map { it.name }
        val old = theirs.filter { now - it.updatedAt > STALE_MS }.map { it.name }
        val wrong = missing + foreign
        if (wrong.isNotEmpty() && geo.installBundled(source, wrong)) {
            LogBus.append("I/GeoAssets: ${wrong.joinToString()} now from the copy of ${source.repo} inside the app")
            finished(ok = true)
            if (missing.isNotEmpty()) announce()
            return@withLock
        }
        val names = (wrong + old).distinct()
        if (names.isEmpty() || missing.isEmpty() && !geo.unmetered) return@withLock
        val attempt = source to connected
        if (now - (tried[attempt] ?: 0L) < RETRY_MS) return@withLock
        tried[attempt] = now
        download(geo, source, names, reload = missing.isNotEmpty())
    }

    private suspend fun download(geo: GeoAssets, source: GeoFilesSource, names: List<String>, reload: Boolean): Boolean {
        LogBus.append("I/GeoAssets: downloading ${names.joinToString()} from ${source.repo}")
        _progress.update { it.copy(downloading = true) }
        var ok = false
        try {
            ok = geo.download(source, names)
        } finally {
            finished(ok)
        }
        when {
            ok && reload -> {
                LogBus.append("I/GeoAssets: geo files are ready")
                announce()
            }
            ok -> LogBus.append("I/GeoAssets: new geo files are saved; the next connection uses them")
            geo.allPresent() -> LogBus.append("W/GeoAssets: could not download from ${source.repo}; the current geo files stay in use")
            else -> LogBus.append("W/GeoAssets: could not download the geo files; rules that use geosite or geoip stay off until they are in Settings › Assets")
        }
        return ok
    }

    private fun finished(ok: Boolean) {
        _progress.update { Progress(ok = ok, turn = it.turn + 1) }
    }

    private fun announce() {
        if (VpnManager.status.value.state == ConnectionState.Connected) _ready.tryEmit(Unit)
    }

    private const val RETRY_MS = 10 * 60 * 1000L

    private const val DAY_MS = 24 * 60 * 60 * 1000L

    private const val STALE_MS = 14 * DAY_MS
}
