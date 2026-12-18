package dev.cluvex.zedsecure.ios

import dev.cluvex.zedsecure.core.tor.SnowflakeConfigurator
import dev.cluvex.zedsecure.core.tor.TorBridges
import dev.cluvex.zedsecure.domain.model.AppSettings

internal object IosTor {
    const val GEOIP = "%TOR_GEOIP%"
    const val GEOIP6 = "%TOR_GEOIP6%"
    const val TRANSPORTS = "%TOR_TRANSPORTS%"

    private val NO_TRANSPORT_ON_IOS = setOf("dnstt")

    private val THROUGH_UPSTREAM = setOf("obfs4", "obfs3", "scramblesuit", "meek_lite", "webtunnel", "vanilla")

    fun supportsUpstreamProxy(settings: AppSettings): Boolean =
        settings.torBridgesMode == "none" || settings.torBridgeTransport in THROUGH_UPSTREAM

    suspend fun build(settings: AppSettings, torDir: String, socksPort: Int, upstreamSocksPort: Int = 0): String = buildString {
        val isolation = buildString {
            if (settings.torIsolateDestAddr) append(" IsolateDestAddr")
            if (settings.torIsolateDestPort) append(" IsolateDestPort")
        }
        appendLine("SocksPort 127.0.0.1:$socksPort$isolation")
        appendLine("DNSPort 0")
        appendLine("RunAsDaemon 0")
        appendLine("ClientOnly 1")
        appendLine("Schedulers Vanilla")
        appendLine("DataDirectory $torDir/data")
        appendLine("GeoIPFile $GEOIP")
        appendLine("GeoIPv6File $GEOIP6")
        appendLine("Log notice file $torDir/tor.log")
        appendLine("DormantCanceledByStartup 1")
        appendLine("AutomapHostsOnResolve 1")
        appendLine("CircuitsAvailableTimeout 86400")
        appendLine("MaxMemInQueues 8 MB")
        if (upstreamSocksPort > 0 && supportsUpstreamProxy(settings)) appendLine("Socks5Proxy 127.0.0.1:$upstreamSocksPort")
        appendLine("VirtualAddrNetwork ${settings.torVirtualAddrNetwork}")
        appendLine("HardwareAccel ${settings.torHardwareAccel.b}")
        appendLine("AvoidDiskWrites ${settings.torAvoidDiskWrites.b}")
        appendLine("ConnectionPadding ${settings.torConnectionPadding.b}")
        appendLine("ReducedConnectionPadding ${settings.torReducedConnectionPadding.b}")
        if (settings.torFascistFirewall) appendLine("FascistFirewall 1")
        appendLine("NewCircuitPeriod ${settings.torNewCircuitPeriod}")
        appendLine("MaxCircuitDirtiness ${settings.torMaxCircuitDirtiness}")
        appendLine("DormantClientTimeout ${settings.torDormantClientTimeout.coerceAtLeast(10)} minutes")
        appendLine("EnforceDistinctSubnets ${settings.torEnforceDistinctSubnets.b}")
        if (settings.torTrackHostExits) appendLine("TrackHostExits .")
        appendLine("ClientUseIPv4 ${settings.torClientUseIPv4.b}")
        appendLine("ClientUseIPv6 ${settings.torClientUseIPv6.b}")
        node("EntryNodes", settings.torEntryNodes)
        node("ExitNodes", settings.torExitNodes)
        node("ExcludeNodes", settings.torExcludeNodes)
        node("ExcludeExitNodes", settings.torExcludeExitNodes)
        appendLine("StrictNodes ${if (settings.torStrictNodes) 1 else 0}")
        bridges(settings)
    }

    private suspend fun StringBuilder.bridges(settings: AppSettings) {
        if (settings.torBridgesMode == "none" || settings.torBridgeTransport in NO_TRANSPORT_ON_IOS) {
            appendLine("UseBridges 0")
            return
        }
        appendLine("UseBridges 1")
        appendLine(TRANSPORTS)
        val transport = settings.torBridgeTransport
        val lines = when {
            settings.torBridgesMode == "own" -> settings.torOwnBridges.split('\n').map { it.trim() }.filter { it.isNotEmpty() }
            transport == "snowflake" -> SnowflakeConfigurator.bridgeLines(settings.torSnowflakeRendezvous, settings.torSnowflakeStun)
            else -> {
                val defaults = TorBridges.load(transport).map { it.line }
                val enabled = settings.torEnabledBridges.split('\n').map { it.trim() }.filter { it.isNotEmpty() }.toSet()
                defaults.filter { it in enabled }.ifEmpty { defaults }
            }
        }
        lines.forEach { appendLine("Bridge $it") }
    }

    private val Boolean.b: Int get() = if (this) 1 else 0

    private fun StringBuilder.node(directive: String, codes: String) {
        val value = codes.trim()
        if (value.isNotEmpty()) appendLine("$directive $value")
    }
}
