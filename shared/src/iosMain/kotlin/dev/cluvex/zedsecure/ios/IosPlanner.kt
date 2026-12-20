package dev.cluvex.zedsecure.ios

import dev.cluvex.zedsecure.core.AutoSelect
import dev.cluvex.zedsecure.core.VpnManager
import dev.cluvex.zedsecure.data.config.ConfigRepository
import dev.cluvex.zedsecure.data.config.CrossChainUnsupportedException
import dev.cluvex.zedsecure.domain.config.AetherCommand
import dev.cluvex.zedsecure.domain.config.AetherProfile
import dev.cluvex.zedsecure.domain.config.DnsTunnelEngineConfig
import dev.cluvex.zedsecure.domain.config.DnsTunnelProfile
import dev.cluvex.zedsecure.domain.config.Ikev2SingBox
import dev.cluvex.zedsecure.domain.config.LocalPorts
import dev.cluvex.zedsecure.domain.config.LocalProxy
import dev.cluvex.zedsecure.domain.config.LocalProxyAuth
import dev.cluvex.zedsecure.domain.config.OpenConnectProfile
import dev.cluvex.zedsecure.domain.config.ProfileSource
import dev.cluvex.zedsecure.domain.config.PsiphonConfigBuilder
import dev.cluvex.zedsecure.domain.config.RoutingMigration
import dev.cluvex.zedsecure.domain.config.SingBoxConfigs
import dev.cluvex.zedsecure.domain.config.SingBoxJson
import dev.cluvex.zedsecure.domain.config.SshProfile
import dev.cluvex.zedsecure.domain.config.VpnProfile
import dev.cluvex.zedsecure.domain.config.XrayJsonBuilder
import dev.cluvex.zedsecure.domain.config.autoSelectTuning
import dev.cluvex.zedsecure.domain.config.effectiveLocalProxyPort
import dev.cluvex.zedsecure.domain.config.engineRemoteDns
import dev.cluvex.zedsecure.domain.config.lanShare
import dev.cluvex.zedsecure.domain.config.singBoxDeviceOptions
import dev.cluvex.zedsecure.domain.config.toBuildOptions
import dev.cluvex.zedsecure.domain.model.AppSettings
import dev.cluvex.zedsecure.domain.model.RoutingMode
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

@Serializable
data class TunnelStage(
    val engine: String,
    val config: String,
    val port: Int,
    val upstream: Int = 0,
)

@Serializable
data class TunnelRequest(
    val remark: String,
    val kind: String,
    val engine: String,
    val xray: String,
    val socksPort: Int,
    val socksUser: String,
    val socksPass: String,
    val engineConfig: String = "",
    val enginePort: Int = 0,
    val engineUpstream: Int = 0,
    val carrier: TunnelStage? = null,
    val mtu: Int = 1500,
    val ipv6: Boolean = false,
    val ipv4Address: String = "10.1.0.2",
    val ipv4Hev: String = "10.1.0.1",
    val ipv6Address: String = "fc00::10:1:0:2",
    val ipv6Hev: String = "fc00::10:1:0:1",
    val dns: List<String> = emptyList(),
    val bypassLan: Boolean = false,
    val udpOverTcp: Boolean = false,
    val hevLogLevel: String = "warn",
    val assetsDir: String = "",
    val stateDir: String = "",
) {
    companion object {
        const val ENGINE_XRAY = "xray"
        const val ENGINE_TOR = "tor"
        const val ENGINE_PSIPHON = "psiphon"
        const val ENGINE_DNSTT = "dnstt"
        const val ENGINE_MASTERDNS = "masterdns"
        const val ENGINE_SINGBOX = "singbox"
        const val ENGINE_AETHER = "aether"
    }
}

class UnsupportedOnIosException(message: String) : Exception(message)

internal object IosPlanner {
    suspend fun plan(chosen: VpnProfile, config: ConfigRepository, settings: AppSettings): TunnelRequest {
        AutoSelect.clearPrepared()
        val profile = chosen.unsealed()
        dev.cluvex.zedsecure.domain.config.ImportedListeners.report(profile)
        if (profile.sniSpoofSettings() != null) {
            throw UnsupportedOnIosException("SNI spoofing requires root and is not supported on iOS")
        }
        val planner = Planner(config, settings, LocalProxyAuth.begin())
        return if (profile.isCrossChain) planner.crossChain(profile) else planner.single(profile)
    }

    fun options(config: ConfigRepository, settings: AppSettings, carrier: Boolean = false): XrayJsonBuilder.BuildOptions {
        val rulesets = RoutingMigration.effectiveRulesets(settings)
        val geoReady = IosGeoAssets.allPresent()
        val built = settings.toBuildOptions(
            geoAssetsAvailable = geoReady,
            geoCodes = if (geoReady) IosGeoAssets.codesFor(rulesets) else null,
            carrier = carrier,
            ruleOutbounds = config.resolveRuleOutbounds(rulesets),
            ruleGroups = if (carrier) emptyMap() else config.resolveRuleGroups(rulesets, settings.autoSelectExcludedCountries.toSet()),
        )
        return if (carrier) built.copy(lan = null, appendHttpProxy = false) else built
    }

    private class Planner(
        private val config: ConfigRepository,
        private val settings: AppSettings,
        private val auth: LocalProxyAuth.Credentials,
    ) {
        private val socksPort = settings.effectiveLocalProxyPort
        private val container = IosApp.containerPath
        private val torDir = "$container/tor"

        private val base = TunnelRequest(
            remark = "",
            kind = VpnManager.KIND_XRAY,
            engine = TunnelRequest.ENGINE_XRAY,
            xray = "",
            socksPort = socksPort,
            socksUser = auth.user,
            socksPass = auth.pass,
            mtu = settings.vpnMtu.coerceIn(1280, 9000),
            ipv6 = settings.enableIpv6,
            ipv4Address = settings.vpnInterfaceAddress.ipv4Router,
            ipv4Hev = settings.vpnInterfaceAddress.ipv4Client,
            ipv6Address = settings.vpnInterfaceAddress.ipv6Router,
            ipv6Hev = settings.vpnInterfaceAddress.ipv6Client,
            bypassLan = settings.routingMode == RoutingMode.BypassLan || settings.routingMode == RoutingMode.BypassLanAndIran,
            hevLogLevel = settings.hevTunLogLevel.value,
            assetsDir = IosGeoAssets.dir,
            stateDir = "$container/tunnel",
        )

        private val engineDns = listOf(
            settings.remoteDnsPrimary.takeIf { settings.remoteDnsMode == "custom" && it.isNotBlank() } ?: "8.8.8.8",
            settings.remoteDnsFallback.takeIf { settings.remoteDnsMode == "custom" && it.isNotBlank() } ?: "1.1.1.1",
        )

        private val vpnDns: List<String> = settings.vpnDns.split(',', ' ', '\n', ';')
            .map { it.trim() }
            .filter { it.isNotEmpty() && XrayJsonBuilder.isIpLiteral(it) }
            .filter { settings.enableIpv6 || !it.contains(':') }
            .distinct()
            .let { if (settings.localDnsEnabled || it.isEmpty()) listOf("1.1.1.1", "8.8.8.8") else it }

        suspend fun single(profile: VpnProfile): TunnelRequest {
            val named = base.copy(remark = profile.name)
            profile.aetherSettings()?.let { aether ->
                when (val shape = config.aetherShape(profile)) {
                    is ConfigRepository.AetherShape.Replaced -> return single(shape.profile)
                    is ConfigRepository.AetherShape.Chained -> return chain(profile.name, shape.inner, shape.outer)
                    ConfigRepository.AetherShape.Alone -> Unit
                }
                return named.copy(
                    kind = VpnManager.KIND_AETHER,
                    engine = TunnelRequest.ENGINE_AETHER,
                    xray = front(LocalPorts.AETHER, udp = true),
                    engineConfig = aetherConfig(aether, carrier = null, tcpOnly = false),
                    enginePort = LocalPorts.AETHER,
                    dns = engineDns,
                )
            }
            if (profile.isTor) {
                return named.copy(
                    kind = VpnManager.KIND_TOR,
                    engine = TunnelRequest.ENGINE_TOR,
                    xray = front(LocalPorts.TOR_SOCKS, onion = true),
                    engineConfig = IosTor.build(settings, torDirectory(), LocalPorts.TOR_SOCKS),
                    enginePort = LocalPorts.TOR_SOCKS,
                    dns = engineDns,
                )
            }
            if (profile.psiphonSettings() != null) {
                return named.copy(
                    kind = VpnManager.KIND_PSIPHON,
                    engine = TunnelRequest.ENGINE_PSIPHON,
                    xray = front(LocalPorts.PSIPHON_SOCKS),
                    engineConfig = psiphonConfig(profile),
                    enginePort = LocalPorts.PSIPHON_SOCKS,
                    dns = engineDns,
                )
            }
            profile.dnsTunnelSettings()?.let { dnsTunnel ->
                val effective = dnsTunnelFor(dnsTunnel)
                val port = LocalPorts.DNS_TUNNEL
                return named.copy(
                    kind = VpnManager.KIND_DNS_TUNNEL,
                    engine = TunnelRequest.ENGINE_DNSTT,
                    xray = front(port),
                    engineConfig = DnsTunnelEngineConfig.build(effective, "127.0.0.1:$port", effective.dnsAddress()),
                    enginePort = port,
                    mtu = 1280,
                    dns = engineDns,
                )
            }
            profile.masterDnsSettings()?.let { master ->
                val dir = "$container/masterdns".also { IosFiles.mkdirs(it) }
                val port = LocalPorts.MASTER_DNS
                IosFiles.writeText("$dir/client_config.toml", master.copy(listenPort = port).toToml("127.0.0.1"))
                IosFiles.writeText("$dir/client_resolvers.txt", master.resolversText())
                return named.copy(
                    kind = VpnManager.KIND_MASTERDNS,
                    engine = TunnelRequest.ENGINE_MASTERDNS,
                    xray = front(port),
                    engineConfig = buildJsonObject {
                        put("config", "$dir/client_config.toml")
                        put("resolvers", "$dir/client_resolvers.txt")
                        put("log", "$dir/client.log")
                    }.toString(),
                    enginePort = port,
                    mtu = 1280,
                    dns = engineDns,
                )
            }
            (profile.source as? ProfileSource.SingBoxConfig)?.let { source ->
                return named.copy(
                    kind = VpnManager.KIND_SINGBOX,
                    engine = TunnelRequest.ENGINE_SINGBOX,
                    engineConfig = IosSingBox.device(source.json, settings),
                )
            }
            return named.copy(
                kind = VpnManager.KIND_XRAY,
                xray = secured(xrayJson(runnable(profile), options(config, settings))),
                dns = vpnDns,
            )
        }

        suspend fun crossChain(profile: VpnProfile): TunnelRequest {
            val (innerMember, outerMember) = config.crossChainMembers(profile)
            return chain(profile.name, innerMember, outerMember)
        }

        suspend fun chain(name: String, innerMember: VpnProfile, outerMember: VpnProfile): TunnelRequest {
            val inner = innerMember.unsealed()
            val outer = outerMember.unsealed()
            val innerKind = kindOf(inner)
            val outerKind = kindOf(outer)
            if (innerKind == outerKind && innerKind != VpnManager.KIND_XRAY) {
                throw UnsupportedOnIosException("${inner.name} and ${outer.name} use the same engine; iOS runs one instance per tunnel")
            }
            if (inner.isTor && !IosTor.supportsUpstreamProxy(settings)) {
                throw CrossChainUnsupportedException(CrossChainUnsupportedException.DIALER, inner.name)
            }
            val carrier = when (outerKind) {
                VpnManager.KIND_TOR -> TunnelStage(
                    engine = TunnelRequest.ENGINE_TOR,
                    config = IosTor.build(settings, torDirectory(), LocalPorts.TOR_SOCKS),
                    port = LocalPorts.TOR_SOCKS,
                )
                VpnManager.KIND_PSIPHON -> TunnelStage(
                    engine = TunnelRequest.ENGINE_PSIPHON,
                    config = psiphonConfig(outer),
                    port = LocalPorts.PSIPHON_SOCKS,
                )
                VpnManager.KIND_AETHER -> TunnelStage(
                    engine = TunnelRequest.ENGINE_AETHER,
                    config = aetherConfig(outer.aetherSettings()!!, carrier = null, tcpOnly = false),
                    port = LocalPorts.AETHER,
                )
                else -> TunnelStage(
                    engine = TunnelRequest.ENGINE_XRAY,
                    config = XrayJsonBuilder.withSocksPort(
                        xrayJson(runnable(outer), options(config, settings, carrier = true)),
                        LocalPorts.XRAY_SOCKS,
                        LocalPorts.CHAIN_CARRIER,
                    ),
                    port = LocalPorts.CHAIN_CARRIER,
                )
            }
            val chained = base.copy(remark = name, kind = VpnManager.KIND_CROSS_CHAIN, carrier = carrier)
            return when (innerKind) {
                VpnManager.KIND_AETHER -> {
                    val settings = inner.aetherSettings()!!
                    val tcpOnly = outerKind == VpnManager.KIND_TOR || outerKind == VpnManager.KIND_PSIPHON
                    if (tcpOnly && !settings.overMasque) {
                        throw dev.cluvex.zedsecure.data.config.CrossChainUdpUnsupportedException("WireGuard", outer.name)
                    }
                    chained.copy(
                        engine = TunnelRequest.ENGINE_AETHER,
                        engineConfig = aetherConfig(settings, carrier = carrier.port, tcpOnly = tcpOnly),
                        enginePort = LocalPorts.AETHER,
                        engineUpstream = carrier.port,
                        xray = front(LocalPorts.AETHER, udp = true),
                        dns = engineDns,
                    )
                }
                VpnManager.KIND_TOR -> chained.copy(
                    engine = TunnelRequest.ENGINE_TOR,
                    engineConfig = IosTor.build(settings, torDirectory(), LocalPorts.TOR_SOCKS, carrier.port),
                    enginePort = LocalPorts.TOR_SOCKS,
                    engineUpstream = carrier.port,
                    xray = front(LocalPorts.TOR_SOCKS, onion = true),
                    dns = engineDns,
                )
                VpnManager.KIND_PSIPHON -> chained.copy(
                    engine = TunnelRequest.ENGINE_PSIPHON,
                    engineConfig = PsiphonConfigBuilder.withUpstreamProxy(psiphonConfig(inner), carrier.port),
                    enginePort = LocalPorts.PSIPHON_SOCKS,
                    engineUpstream = carrier.port,
                    xray = front(LocalPorts.PSIPHON_SOCKS),
                    dns = engineDns,
                )
                else -> chained.copy(
                    engine = TunnelRequest.ENGINE_XRAY,
                    xray = secured(XrayJsonBuilder.withCarrierProxy(xrayJson(runnable(inner), options(config, settings)), carrier.port)),
                    dns = vpnDns,
                )
            }
        }

        private fun torDirectory(): String = torDir.also { IosFiles.mkdirs("$it/data") }

        private fun kindOf(profile: VpnProfile): String = when {
            profile.isAether -> VpnManager.KIND_AETHER
            profile.isTor -> VpnManager.KIND_TOR
            profile.psiphonSettings() != null -> VpnManager.KIND_PSIPHON
            else -> VpnManager.KIND_XRAY
        }

        private fun runnable(profile: VpnProfile): VpnProfile = when {
            profile.ikev2Settings() != null -> profile.copy(source = Ikev2SingBox.source(profile.ikev2Settings()!!))
            profile.sshSettings() != null -> profile.copy(source = IosSingBox.ssh(profile.sshSettings()!!))
            profile.openConnectSettings() != null -> profile.copy(source = IosSingBox.openConnect(profile.openConnectSettings()!!))
            profile.isSingBoxConfig ->
                throw CrossChainUnsupportedException(CrossChainUnsupportedException.CARRIER, profile.name)
            else -> profile
        }

        private fun xrayJson(profile: VpnProfile, options: XrayJsonBuilder.BuildOptions): String = when {
            profile.isAutoSelect -> {
                val build = config.buildAutoSelectConfig(profile, options, settings.autoSelectTuning())
                AutoSelect.prepare(profile.id, build.memberProfiles)
                build.json
            }
            profile.proxyChainSettings() != null -> config.buildChainConfig(profile, options)
            else -> profile.toXrayConfigJson(options)
        }

        private fun psiphonConfig(profile: VpnProfile): String = PsiphonConfigBuilder.build(
            profile = profile.psiphonSettings()!!,
            dataDirPath = "$container/psiphon".also { IosFiles.mkdirs(it) },
            socksPort = LocalPorts.PSIPHON_SOCKS,
            httpPort = LocalPorts.PSIPHON_HTTP,
        )

        private fun secured(json: String): String = LocalProxyAuth.secureXray(
            XrayJsonBuilder.withLocalPorts(json, LocalPorts.XRAY_SOCKS, socksPort),
            auth,
            socksPort,
        )

        private fun aetherConfig(settings: AetherProfile, carrier: Int?, tcpOnly: Boolean): String {
            val dir = "$container/aether".also { IosFiles.mkdirs(it) }
            val url = carrier?.let { "socks5://127.0.0.1:$it" }
            val handshake = url != null && settings.carrierIsHandshake
            val arguments = AetherCommand.build(
                settings,
                LocalPorts.AETHER,
                "$dir/aether.toml",
                upstream = url.takeUnless { handshake },
                handshakeVia = url.takeIf { handshake },
                tcpOnlyUpstream = tcpOnly && !handshake,
            )
            return buildJsonObject {
                putJsonArray("args") { arguments.forEach { add(JsonPrimitive(it)) } }
                put("budget", settings.readyBudgetMs / 1000)
                put("home", dir)
                put("log", "$container/tunnel/aether.log")
            }.toString()
        }

        private fun front(enginePort: Int, onion: Boolean = false, udp: Boolean = false): String = secured(
            XrayJsonBuilder.buildEngineFront(
                XrayJsonBuilder.EngineFront(enginePort, onion, udp),
                LocalProxy.SOCKS_PORT,
                options(config, settings),
                settings.engineRemoteDns(),
            ),
        )

        private fun dnsTunnelFor(profile: DnsTunnelProfile): DnsTunnelProfile {
            var effective = profile
            if (settings.dnsGlobalResolverEnabled && settings.dnsGlobalResolvers.isNotBlank()) {
                effective = effective.copy(resolvers = settings.dnsGlobalResolvers)
            }
            val workers = when (settings.dnsWorkerMode) {
                "two" -> 2
                "three" -> 3
                "five" -> 5
                else -> 0
            }
            if (workers > 0) {
                effective = effective.copy(resolverMode = DnsTunnelProfile.MODE_ROUND_ROBIN, rrSpreadCount = workers)
            }
            return effective
        }
    }
}

internal object IosSingBox {
    private const val SSH_TAG = "ssh"
    private const val OPENCONNECT_TAG = "openconnect"

    fun device(json: String, settings: AppSettings): String {
        val prepared = SingBoxConfigs.prepareForDevice(
            json,
            ipv6 = settings.enableIpv6,
            device = settings.singBoxDeviceOptions(),
            lan = settings.lanShare(),
        ).json
        return withoutAppRules(SingBoxConfigs.guardForDevice(prepared))
    }

    private fun withoutAppRules(json: String): String {
        val root = SingBoxJson.parse(json) as? JsonObject ?: return json
        val route = root["route"] as? JsonObject ?: return json
        val rules = route["rules"] as? JsonArray ?: return json
        val kept = rules.filterNot { rule -> (rule as? JsonObject)?.containsKey("package_name") == true }
        if (kept.size == rules.size) return json
        return SingBoxJson.encode(JsonObject(root + ("route" to JsonObject(route + ("rules" to JsonArray(kept))))))
    }

    fun ssh(profile: SshProfile): ProfileSource.SingBox = ProfileSource.SingBox(
        json = SingBoxJson.encode(
            buildJsonObject {
                putJsonArray("outbounds") {
                    addJsonObject {
                        put("type", "ssh")
                        put("tag", SSH_TAG)
                        put("server", profile.host.trim().removePrefix("[").removeSuffix("]"))
                        put("server_port", profile.port)
                        put("user", profile.username.trim())
                        if (profile.authType == SshProfile.AUTH_KEY) {
                            put("private_key", profile.privateKey.trim())
                            if (profile.keyPassphrase.isNotEmpty()) put("private_key_passphrase", profile.keyPassphrase)
                        } else {
                            put("password", profile.password)
                        }
                        val hostKey = profile.hostKey.trim()
                        if (hostKey.isNotEmpty()) putJsonArray("host_key") { add(JsonPrimitive(hostKey)) }
                    }
                }
            },
        ),
        carrier = SSH_TAG,
    )

    fun openConnect(profile: OpenConnectProfile): ProfileSource.SingBox {
        val flavor = when (profile.protocol) {
            OpenConnectProfile.PROTO_ANYCONNECT -> "anyconnect"
            OpenConnectProfile.PROTO_GP -> "gp"
            OpenConnectProfile.PROTO_PULSE -> "pulse"
            OpenConnectProfile.PROTO_NC -> "nc"
            OpenConnectProfile.PROTO_F5 -> "f5"
            OpenConnectProfile.PROTO_FORTINET -> "fortinet"
            else -> throw UnsupportedOnIosException("OpenConnect protocol ${profile.protocol} is not supported on iOS")
        }
        val json = SingBoxJson.encode(
            buildJsonObject {
                putJsonArray("endpoints") {
                    addJsonObject {
                        put("type", "openconnect")
                        put("tag", OPENCONNECT_TAG)
                        put("server", profile.server.trim())
                        put("flavor", flavor)
                        profile.username.trim().takeIf { it.isNotEmpty() }?.let { put("username", it) }
                        profile.password.takeIf { it.isNotEmpty() }?.let { put("password", it) }
                        profile.authgroup.trim().takeIf { it.isNotEmpty() }?.let { put("auth_group", it) }
                        profile.userAgent.trim().takeIf { it.isNotEmpty() }?.let { put("user_agent", it) }
                        profile.reportedOs.trim().takeIf { it.isNotEmpty() }?.let { put("reported_os", it) }
                        if (profile.tokenMode != OpenConnectProfile.TOKEN_NONE && profile.tokenSecret.isNotBlank()) {
                            putJsonObject("token") {
                                put("mode", profile.tokenMode)
                                put("secret", profile.tokenSecret.trim())
                            }
                        }
                        if (profile.disableDtls) put("no_udp", true)
                        if (profile.disableIpv6) put("ipv6_disabled", true)
                        if (profile.mtu > 0) put("mtu", profile.mtu)
                        if (profile.reconnectTimeoutSec > 0) put("reconnect_timeout", "${profile.reconnectTimeoutSec}s")
                        putJsonObject("tls") {
                            profile.sni.trim().takeIf { it.isNotEmpty() }?.let { put("server_name", it) }
                            profile.serverCertSha256.trim().takeIf { it.isNotEmpty() }
                                ?.let { pin -> putJsonArray("peer_fingerprint") { add(JsonPrimitive(pin)) } }
                            profile.caCertPem.trim().takeIf { it.isNotEmpty() }
                                ?.let { pem -> putJsonArray("certificate_authority") { add(JsonPrimitive(pem)) } }
                            profile.clientCertPem.trim().takeIf { it.isNotEmpty() }
                                ?.let { pem -> putJsonArray("client_certificate") { add(JsonPrimitive(pem)) } }
                            profile.clientKeyPem.trim().takeIf { it.isNotEmpty() }
                                ?.let { pem -> putJsonArray("client_key") { add(JsonPrimitive(pem)) } }
                            profile.clientKeyPassword.takeIf { it.isNotEmpty() }?.let { put("client_key_password", it) }
                        }
                    }
                }
            },
        )
        return ProfileSource.SingBox(json = json, carrier = OPENCONNECT_TAG)
    }
}
