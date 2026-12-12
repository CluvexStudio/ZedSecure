package dev.cluvex.zedsecure.core

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class ConnRecord(
    @SerialName("s") val seq: Long = 0,
    @SerialName("t") val time: Long = 0,
    @SerialName("n") val network: String = "",
    @SerialName("h") val host: String = "",
    @SerialName("p") val port: Int = 0,
    @SerialName("i") val inbound: String = "",
    @SerialName("o") val outbound: String = "",
    @SerialName("r") val rule: String = "",
    @SerialName("x") val protocol: String = "",
    @SerialName("a") val app: String = "",
)

enum class ConnRoute { Proxy, Direct, Block, Dns }

data class ConnSite(
    val host: String,
    val route: ConnRoute,
    val outbound: String,
    val hits: Int,
    val first: Long,
    val last: Long,
    val ports: List<Int>,
    val networks: Set<String>,
    val protocol: String,
    val app: String,
)

object ConnectionFeed {
    private const val MAX_SITES = 400

    private const val MAX_PORTS = 6

    private const val POLL_MS = 1_000L

    private val DIRECT_TAGS = setOf("direct", "bypass", "freedom")

    private val BLOCK_TAGS = setOf("block", "reject", "blackhole")

    private val DNS_INBOUNDS = setOf("dns-module", "domestic-dns")

    private val HIDDEN_OUTBOUNDS = setOf("dns-out", "dns")

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private data class State(val session: Int = -1, val sites: List<ConnSite> = emptyList(), val total: Int = 0)

    private val state = MutableStateFlow(State())

    private val _sites = MutableStateFlow<List<ConnSite>>(emptyList())
    val sites: StateFlow<List<ConnSite>> = _sites.asStateFlow()

    private val _total = MutableStateFlow(0)
    val total: StateFlow<Int> = _total.asStateFlow()

    var reader: ((after: Long) -> String?)? = null

    var source: ((active: Boolean) -> Unit)? = null

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private var watchers = 0

    private var job: Job? = null

    private var cursor = 0L

    fun attach() {
        watchers++
        if (watchers != 1) return
        val session = VpnManager.status.value.sessionId
        if (state.value.session != session) {
            state.update { if (it.session != session) State(session = session) else it }
            publish()
        }
        source?.invoke(true)
        job = scope.launch {
            while (isActive) {
                poll()
                delay(POLL_MS)
            }
        }
    }

    fun detach() {
        if (watchers > 0) watchers--
        if (watchers != 0) return
        job?.cancel()
        job = null
        source?.invoke(false)
    }

    fun clear() {
        state.update { State(session = it.session) }
        publish()
    }

    fun pushLine(text: String) {
        val record = runCatching { json.decodeFromString(ConnRecord.serializer(), text) }.getOrNull() ?: return
        ingest(listOf(record))
    }

    private fun poll() {
        val read = reader ?: return
        val text = runCatching { read(cursor) }.getOrNull()?.takeIf { it.isNotBlank() } ?: return
        val records = runCatching {
            json.decodeFromString(kotlinx.serialization.builtins.ListSerializer(ConnRecord.serializer()), text)
        }.getOrNull() ?: return
        if (records.isEmpty()) return
        cursor = maxOf(cursor, records.maxOf { it.seq })
        ingest(records)
    }

    fun ingest(records: List<ConnRecord>) {
        if (records.isEmpty()) return
        val session = VpnManager.status.value.sessionId
        state.update { current ->
            val base = if (current.session != session) State(session = session) else current
            val byHost = LinkedHashMap<String, ConnSite>(base.sites.size + records.size)
            for (site in base.sites.asReversed()) byHost[site.host] = site
            var added = 0
            for (r in records.sortedBy { it.seq }) {
                if (!shown(r)) continue
                val host = r.host.trim().removeSurrounding("[", "]").lowercase()
                val route = routeOf(r)
                val old = byHost.remove(host)
                byHost[host] = if (old == null) {
                    ConnSite(
                        host = host,
                        route = route,
                        outbound = r.outbound,
                        hits = 1,
                        first = r.time,
                        last = r.time,
                        ports = listOf(r.port).filter { it > 0 },
                        networks = setOfNotNull(r.network.takeIf { it.isNotBlank() }),
                        protocol = r.protocol,
                        app = r.app,
                    )
                } else {
                    old.copy(
                        route = route,
                        outbound = r.outbound,
                        hits = old.hits + 1,
                        last = maxOf(old.last, r.time),
                        ports = if (r.port > 0 && r.port !in old.ports) (old.ports + r.port).take(MAX_PORTS) else old.ports,
                        networks = if (r.network.isBlank()) old.networks else old.networks + r.network,
                        protocol = r.protocol.ifBlank { old.protocol },
                        app = r.app.ifBlank { old.app },
                    )
                }
                added++
            }
            if (added == 0 && base === current) return@update current
            val sites = byHost.values.toList().asReversed().take(MAX_SITES)
            base.copy(sites = sites, total = base.total + added)
        }
        publish()
    }

    private fun publish() {
        val now = state.value
        _sites.value = now.sites
        _total.value = now.total
    }

    private fun shown(r: ConnRecord): Boolean {
        if (r.host.isBlank()) return false
        if (r.rule.contains("hijack-dns", ignoreCase = true)) return false
        if (r.outbound in HIDDEN_OUTBOUNDS && r.inbound !in DNS_INBOUNDS) return false
        if (r.inbound.isEmpty() && r.app.isEmpty()) return false
        return true
    }

    private fun routeOf(r: ConnRecord): ConnRoute {
        val out = r.outbound.lowercase()
        return when {
            out in BLOCK_TAGS || r.rule.contains("reject", ignoreCase = true) -> ConnRoute.Block
            r.inbound in DNS_INBOUNDS -> ConnRoute.Dns
            out in DIRECT_TAGS || out.startsWith("direct") -> ConnRoute.Direct
            else -> ConnRoute.Proxy
        }
    }

    fun isStandardOutbound(tag: String): Boolean {
        val out = tag.lowercase()
        return out.isEmpty() || out == "proxy" || out in DIRECT_TAGS || out in BLOCK_TAGS || out in HIDDEN_OUTBOUNDS || out.startsWith("direct")
    }
}
