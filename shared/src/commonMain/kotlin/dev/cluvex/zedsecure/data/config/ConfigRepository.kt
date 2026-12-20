@file:OptIn(kotlin.io.encoding.ExperimentalEncodingApi::class)

package dev.cluvex.zedsecure.data.config

import dev.cluvex.zedsecure.core.LogBus
import dev.cluvex.zedsecure.platform.AppInfo
import dev.cluvex.zedsecure.platform.KeyValueStore
import dev.cluvex.zedsecure.platform.currentTimeMillis
import dev.cluvex.zedsecure.platform.HttpTextResponse
import dev.cluvex.zedsecure.platform.httpGetResponse
import dev.cluvex.zedsecure.platform.newId
import dev.cluvex.zedsecure.crypto.ZsxCrypto
import dev.cluvex.zedsecure.crypto.ZsxExpiredException
import dev.cluvex.zedsecure.crypto.ZsxMetadata
import dev.cluvex.zedsecure.crypto.ZsxSealRequest
import dev.cluvex.zedsecure.domain.config.Aether
import dev.cluvex.zedsecure.domain.config.AmneziaLink
import dev.cluvex.zedsecure.domain.config.AutoMember
import dev.cluvex.zedsecure.domain.config.AutoSelectNoMembersException
import dev.cluvex.zedsecure.domain.config.AutoSelectBuild
import dev.cluvex.zedsecure.domain.config.AutoSelectIds
import dev.cluvex.zedsecure.domain.config.AutoSelectTuning
import dev.cluvex.zedsecure.domain.config.RuleGroup
import dev.cluvex.zedsecure.domain.config.SniSpoofLink
import dev.cluvex.zedsecure.domain.config.ZedLink
import dev.cluvex.zedsecure.domain.config.ConfigParser
import dev.cluvex.zedsecure.domain.config.AwgConfig
import dev.cluvex.zedsecure.domain.config.ShareLink
import dev.cluvex.zedsecure.domain.config.CustomConfig
import dev.cluvex.zedsecure.domain.config.ConfigParseException
import dev.cluvex.zedsecure.domain.config.ProfileSource
import dev.cluvex.zedsecure.domain.config.OvpnConfig
import dev.cluvex.zedsecure.domain.config.Protocol
import dev.cluvex.zedsecure.domain.config.ServerConfig
import dev.cluvex.zedsecure.domain.config.SsdLink
import dev.cluvex.zedsecure.domain.config.SshLink
import dev.cluvex.zedsecure.domain.config.SingBoxJson
import dev.cluvex.zedsecure.domain.config.SingBoxLinks
import dev.cluvex.zedsecure.domain.config.ServerIdentity
import dev.cluvex.zedsecure.domain.config.ClashYaml
import dev.cluvex.zedsecure.domain.config.SingBoxOnlyServers
import dev.cluvex.zedsecure.domain.config.SubscriptionPreset
import dev.cluvex.zedsecure.domain.config.Subscription
import dev.cluvex.zedsecure.domain.config.SubscriptionHeaders
import dev.cluvex.zedsecure.domain.config.SubscriptionMeta
import dev.cluvex.zedsecure.domain.config.SubscriptionParser
import dev.cluvex.zedsecure.domain.config.SubscriptionSchedule
import dev.cluvex.zedsecure.domain.config.VpnProfile
import dev.cluvex.zedsecure.domain.config.XrayJsonBuilder
import kotlin.io.encoding.Base64
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

class ProxyChainMemberMissingException(val missing: List<String>) :
    Exception("Proxy chain is missing ${missing.size} member(s): ${missing.joinToString(", ")}")

class CrossChainUnsupportedException(val reason: String, val engine: String) :
    Exception("Cross chain unsupported ($reason): $engine") {
    companion object {
        const val CARRIER = "carrier"
        const val DIALER = "dialer"
    }
}

class CrossChainUdpUnsupportedException(val protocol: String, val carrier: String) :
    Exception("$protocol needs UDP, which $carrier cannot relay")

class ConfigRepository(private val store: KeyValueStore) {
    private val json = Json { ignoreUnknownKeys = true }
    private val lenientJson = Json { ignoreUnknownKeys = true; isLenient = true }
    private val prettyJson = Json { prettyPrint = true }

    private val writer = CoroutineScope(SupervisorJob() + Dispatchers.Default.limitedParallelism(1))
    private val profileWrites = Channel<List<VpnProfile>>(Channel.CONFLATED)
    private val subscriptionWrites = Channel<List<Subscription>>(Channel.CONFLATED)

    init {
        writer.launch {
            for (snapshot in profileWrites) runCatching { store.putString(KEY_PROFILES, json.encodeToString(snapshot)) }
        }
        writer.launch {
            for (snapshot in subscriptionWrites) runCatching { store.putString(KEY_SUBS, json.encodeToString(snapshot)) }
        }
    }

    private val _profiles = MutableStateFlow(loadProfiles())
    val profiles: StateFlow<List<VpnProfile>> = _profiles.asStateFlow()

    private val _subscriptions = MutableStateFlow(loadSubscriptions())
    val subscriptions: StateFlow<List<Subscription>> = _subscriptions.asStateFlow()

    private val _activeId = MutableStateFlow(store.getString(KEY_ACTIVE))
    val activeId: StateFlow<String?> = _activeId.asStateFlow()

    fun activeProfile(): VpnProfile? = _activeId.value?.let { profile(it) }

    fun profile(id: String): VpnProfile? =
        _profiles.value.firstOrNull { it.id == id } ?: autoSelectProfile(id)

    private fun activeExists(): Boolean = _activeId.value?.let { profile(it) } != null

    fun importText(text: String, subscriptionId: String = ""): Result<Int> = runCatching {
        val trimmed = text.trim()
        require(trimmed.isNotEmpty()) { "empty" }

        val sshLines = trimmed.lines().map { it.trim() }.filter { SshLink.isSshLink(it) }
        if (sshLines.isNotEmpty()) {
            var added = 0
            sshLines.forEach { line ->
                SshLink.parse(line)?.let { (nm, prof) -> addSsh(prof, nm); added++ }
            }
            if (added > 0) return@runCatching added
            throw IllegalArgumentException("no usable ssh:// config found")
        }

        if (ZedLink.isZedLink(trimmed)) return@runCatching importZedLink(trimmed)

        if (SniSpoofLink.isSniSpoofLink(trimmed)) {
            val (nm, prof) = SniSpoofLink.parse(trimmed)
                ?: throw IllegalArgumentException("invalid snispoof:// link")
            addSniSpoof(prof, nm)
            return@runCatching 1
        }

        if (SsdLink.isSsdLink(trimmed)) {
            val links = SsdLink.parse(trimmed)
            require(links.isNotEmpty()) { "no servers in this ssd:// subscription" }
            return@runCatching importText(links.joinToString("\n"), subscriptionId).getOrThrow()
        }

        if (AmneziaLink.isAmneziaLink(trimmed) || AmneziaLink.isAmneziaJson(trimmed) ||
            AmneziaLink.isAmneziaBlob(trimmed)
        ) {
            when (val payload = AmneziaLink.parse(trimmed)) {
                is AmneziaLink.Payload.Configs -> {
                    var added = 0
                    var lastError: Throwable? = null
                    payload.items.forEach { item ->

                        importText(item.text, subscriptionId)
                            .onSuccess { added += it }
                            .onFailure { lastError = it }
                    }
                    if (added == 0) {
                        throw IllegalArgumentException(
                            lastError?.message?.takeIf { it.isNotBlank() } ?: "unsupported vpn:// config",
                        )
                    }
                    return@runCatching added
                }

                AmneziaLink.Payload.Backup -> throw AmneziaLink.UnsupportedException(
                    AmneziaLink.Reason.Backup,
                    "this is an Amnezia backup - restore it, don't import it",
                )
                AmneziaLink.Payload.Subscription -> throw AmneziaLink.UnsupportedException(
                    AmneziaLink.Reason.Subscription,
                    "Amnezia Free/Premium subscriptions need Amnezia's own servers",
                )
                is AmneziaLink.Payload.Unusable -> throw AmneziaLink.UnsupportedException(
                    AmneziaLink.Reason.NoRunnableContainer,
                    "no runnable protocol in this Amnezia config (${payload.reason})",
                )
                AmneziaLink.Payload.Unsupported ->
                    throw IllegalArgumentException("unsupported vpn:// config")
            }
        }

        if (OvpnConfig.looksLikeOvpn(trimmed)) {
            addOvpn(trimmed, subscriptionId = subscriptionId).getOrThrow()
            return@runCatching 1
        }

        if (ConfigParser.looksLikeWireguardConf(trimmed)) {
            val link = ShareLink.build(ConfigParser.parseWireguardConf(trimmed))
            return@runCatching importText(link, subscriptionId).getOrThrow()
        }

        if (ClashYaml.looksLike(trimmed)) {
            val items = ClashYaml.parse(trimmed)
            if (items.isEmpty()) throw IllegalArgumentException("no supported proxies in this Clash config")
            return@runCatching importClash(items, subscriptionId)
        }

        val bodies = buildList {
            runCatching { ConfigParser.decodeBase64Utf8(trimmed) }
                .getOrNull()
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?.let { add(it) }
            add(trimmed)
        }.distinct()

        bodies.forEach { body ->

            importSingBoxJson(body, subscriptionId)?.let { return@runCatching it }
        }

        bodies.forEach { body ->
            val custom = importCustomJson(body, subscriptionId)
            if (custom > 0) return@runCatching custom
        }

        val links = bodies.map { SubscriptionParser.extractLinks(it) }
            .firstOrNull { it.isNotEmpty() }
            ?: throw IllegalArgumentException("no supported links found")

        val current = _profiles.value
        val fresh = mutableListOf<VpnProfile>()
        var duplicates = 0
        val preset = presetFor(subscriptionId)
        links.map { preset?.apply(it) ?: it }.forEach { link ->
            runCatching {
                VpnProfile.fromAnyLink(
                    link = link,
                    id = newId(),
                    addedAt = currentTimeMillis(),
                    subscriptionId = subscriptionId,
                )
            }.onSuccess { profile ->
                val duplicate = (current + fresh).any {
                    it.rawPayload() == link && it.subscriptionId == subscriptionId
                }
                if (duplicate) duplicates++ else fresh += profile
            }
        }

        lastImportDuplicates = duplicates

        _profiles.value =
            if (subscriptionId.isBlank()) fresh + current else current + fresh
        persistProfiles()
        if (_activeId.value == null) setActive(_profiles.value.firstOrNull()?.id)
        fresh.size
    }

    private var lastImportDuplicates: Int = 0

    private fun presetFor(subscriptionId: String): SubscriptionPreset? = subscriptionId.takeIf { it.isNotBlank() }
        ?.let { id -> _subscriptions.value.firstOrNull { it.id == id.removePrefix(STAGING).removePrefix(EXTRA) }?.preset }
        ?.takeUnless { it.isEmpty }

    private fun importClash(items: List<ClashYaml.Item>, subscriptionId: String): Int {
        val current = _profiles.value
        val fresh = mutableListOf<VpnProfile>()
        var duplicates = 0
        val preset = presetFor(subscriptionId)
        items.forEach { item ->
            runCatching {
                when (item) {
                    is ClashYaml.Link -> VpnProfile.fromAnyLink(
                        link = preset?.apply(item.link) ?: item.link,
                        id = newId(),
                        addedAt = currentTimeMillis(),
                        subscriptionId = subscriptionId,
                    )
                    is ClashYaml.SingBox -> VpnProfile.fromSingBox(
                        server = SingBoxJson.servers(item.fragment).first(),
                        id = newId(),
                        addedAt = currentTimeMillis(),
                        subscriptionId = subscriptionId,
                        name = item.name,
                    )
                }
            }.onSuccess { profile ->
                val payload = profile.rawPayload()
                val duplicate = (current + fresh).any { it.subscriptionId == subscriptionId && it.rawPayload() == payload }
                if (duplicate) duplicates++ else fresh += profile
            }
        }
        lastImportDuplicates = duplicates
        if (fresh.isEmpty()) {
            if (duplicates > 0) return 0
            throw IllegalArgumentException("no supported proxies in this Clash config")
        }
        _profiles.value = if (subscriptionId.isBlank()) fresh + current else current + fresh
        persistProfiles()
        if (_activeId.value == null) setActive(_profiles.value.firstOrNull()?.id)
        return fresh.size
    }

    private fun importSingBoxJson(body: String, subscriptionId: String): Int? {
        val shape = SingBoxJson.shapeOf(body)
        if (shape == SingBoxJson.Shape.None) return null
        if (shape == SingBoxJson.Shape.FullConfig && subscriptionId.isBlank()) {
            addSingBoxConfig(body).getOrThrow()
            return 1
        }
        val servers = SingBoxJson.servers(body)
        if (servers.isEmpty()) throw IllegalArgumentException("no sing-box servers found")
        val current = _profiles.value
        val fresh = mutableListOf<VpnProfile>()
        var duplicates = 0
        servers.forEach { server ->
            val profile = VpnProfile.fromSingBox(
                server = server,
                id = newId(),
                addedAt = currentTimeMillis(),
                subscriptionId = subscriptionId,
            )
            val duplicate = (current + fresh).any {
                it.subscriptionId == subscriptionId && (it.source as? ProfileSource.SingBox)?.json == server.fragment
            }
            if (duplicate) duplicates++ else fresh += profile
        }
        lastImportDuplicates = duplicates
        _profiles.value = if (subscriptionId.isBlank()) fresh + current else current + fresh
        persistProfiles()
        if (_activeId.value == null) setActive(_profiles.value.firstOrNull()?.id)
        return fresh.size
    }

    fun addOvpn(
        text: String,
        name: String? = null,
        username: String? = null,
        password: String? = null,
        subscriptionId: String = "",
    ): Result<VpnProfile> = runCatching {
        val fragment = OvpnConfig.toSingBoxFragment(text, name = name, username = username, password = password)
        val server = SingBoxJson.servers(fragment).firstOrNull()
            ?: throw IllegalArgumentException("no OpenVPN server in the profile")
        val profile = VpnProfile.fromSingBox(
            server = server,
            id = newId(),
            addedAt = currentTimeMillis(),
            subscriptionId = subscriptionId,
            name = name,
        )
        profile.toXrayConfigJson()
        _profiles.value =
            if (subscriptionId.isBlank()) listOf(profile) + _profiles.value else _profiles.value + profile
        persistProfiles()
        if (_activeId.value == null) setActive(profile.id)
        profile
    }

    fun addSingBoxConfig(json: String, name: String? = null, subscriptionId: String = ""): Result<VpnProfile> = runCatching {
        require(SingBoxJson.shapeOf(json) != SingBoxJson.Shape.None) { "not a sing-box config" }
        val profile = VpnProfile.fromSingBoxConfig(
            json = json,
            id = newId(),
            addedAt = currentTimeMillis(),
            name = name,
            subscriptionId = subscriptionId,
        )
        _profiles.value = if (subscriptionId.isBlank()) listOf(profile) + _profiles.value else _profiles.value + profile
        persistProfiles()
        if (_activeId.value == null) setActive(profile.id)
        profile
    }

    fun updateSingBox(id: String, json: String): Result<VpnProfile> = runCatching {
        val existing = profile(id) ?: throw IllegalArgumentException("unknown profile")
        val rebuilt = when (existing.source) {
            is ProfileSource.SingBox -> {
                val server = SingBoxJson.servers(json).firstOrNull()
                    ?: throw IllegalArgumentException("no sing-box server in the JSON")
                VpnProfile.fromSingBox(server, existing.id, existing.addedAt, existing.subscriptionId, existing.name)
            }
            is ProfileSource.SingBoxConfig -> {
                require(SingBoxJson.shapeOf(json) != SingBoxJson.Shape.None) { "not a sing-box config" }
                VpnProfile.fromSingBoxConfig(json, existing.id, existing.addedAt, existing.name, existing.subscriptionId)
            }
            else -> throw IllegalArgumentException("not a sing-box profile")
        }.copy(lastPingMs = existing.lastPingMs, countryCode = existing.countryCode)
        _profiles.value = _profiles.value.map { if (it.id == id) rebuilt else it }
        persistProfiles()
        rebuilt
    }

    private fun importCustomJson(body: String, subscriptionId: String): Int {
        if (!CustomConfig.looksLikeCustomJson(body)) return 0

        val clean = dev.cluvex.zedsecure.domain.config.Jsonc.strip(body)
        val element = runCatching { lenientJson.parseToJsonElement(clean) }.getOrNull() ?: return 0

        val objects: List<JsonObject> = when (element) {
            is JsonArray -> element.mapNotNull { it as? JsonObject }
            is JsonObject -> listOf(element)
            else -> emptyList()
        }
        if (objects.isEmpty()) return 0

        var added = 0
        objects.forEach { obj ->
            val raw = prettyJson.encodeToString(JsonObject.serializer(), obj)
            runCatching { addRawJson(raw, subscriptionId = subscriptionId).getOrThrow() }
                .onSuccess { added++ }
        }
        return added
    }

    fun addRawJson(
        rawJson: String,
        name: String? = null,
        subscriptionId: String = "",
    ): Result<VpnProfile> = runCatching {
        val profile = VpnProfile.fromRawJson(
            rawJson = rawJson,
            id = newId(),
            addedAt = currentTimeMillis(),
            fallbackName = name,
            subscriptionId = subscriptionId,
        )

        profile.toXrayConfigJson()

        _profiles.value =
            if (subscriptionId.isBlank()) listOf(profile) + _profiles.value
            else _profiles.value + profile
        persistProfiles()
        if (_activeId.value == null) setActive(profile.id)
        profile
    }

    fun updateRawJson(id: String, rawJson: String): Result<VpnProfile> = runCatching {
        val existing = profile(id) ?: throw IllegalArgumentException("unknown profile")
        val rebuilt = VpnProfile.fromRawJson(
            rawJson = rawJson,
            id = existing.id,
            addedAt = existing.addedAt,
            fallbackName = existing.name,
            subscriptionId = existing.subscriptionId,
        ).copy(lastPingMs = existing.lastPingMs, countryCode = existing.countryCode)
        rebuilt.toXrayConfigJson()
        _profiles.value = _profiles.value.map { if (it.id == id) rebuilt else it }
        persistProfiles()
        rebuilt
    }

    private fun carryOver(existing: VpnProfile?, built: VpnProfile): VpnProfile =
        if (existing == null) built else built.copy(
            subscriptionId = existing.subscriptionId,
            lastPingMs = existing.lastPingMs,
            countryCode = existing.countryCode,
            bytesDown = existing.bytesDown,
            bytesUp = existing.bytesUp,
        )

    fun addPsiphon(
        settings: dev.cluvex.zedsecure.domain.config.PsiphonProfile,
        name: String,
        id: String? = null,
    ): VpnProfile {
        val existing = id?.let { profile(it) }
        val profile = VpnProfile.fromPsiphon(
            settings = settings,
            id = existing?.id ?: newId(),
            addedAt = existing?.addedAt ?: currentTimeMillis(),
            name = name,
        ).let { carryOver(existing, it) }
        _profiles.value = if (existing != null) {
            _profiles.value.map { if (it.id == profile.id) profile else it }
        } else {
            listOf(profile) + _profiles.value
        }
        persistProfiles()
        if (_activeId.value == null) setActive(profile.id)
        return profile
    }

    fun addDnsTunnel(
        settings: dev.cluvex.zedsecure.domain.config.DnsTunnelProfile,
        name: String,
        id: String? = null,
    ): VpnProfile {
        val existing = id?.let { profile(it) }
        val profile = VpnProfile.fromDnsTunnel(
            settings = settings,
            id = existing?.id ?: newId(),
            addedAt = existing?.addedAt ?: currentTimeMillis(),
            name = name,
        ).let { carryOver(existing, it) }
        _profiles.value = if (existing != null) {
            _profiles.value.map { if (it.id == profile.id) profile else it }
        } else {
            listOf(profile) + _profiles.value
        }
        persistProfiles()
        if (_activeId.value == null) setActive(profile.id)
        return profile
    }

    fun addMasterDns(
        settings: dev.cluvex.zedsecure.domain.config.MasterDnsProfile,
        name: String,
        id: String? = null,
    ): VpnProfile {
        val existing = id?.let { profile(it) }
        val profile = VpnProfile.fromMasterDns(
            settings = settings,
            id = existing?.id ?: newId(),
            addedAt = existing?.addedAt ?: currentTimeMillis(),
            name = name,
        ).let { carryOver(existing, it) }
        _profiles.value = if (existing != null) {
            _profiles.value.map { if (it.id == profile.id) profile else it }
        } else {
            listOf(profile) + _profiles.value
        }
        persistProfiles()
        if (_activeId.value == null) setActive(profile.id)
        return profile
    }

    fun addAether(
        settings: dev.cluvex.zedsecure.domain.config.AetherProfile,
        name: String,
        id: String? = null,
    ): VpnProfile {
        val existing = id?.let { profile(it) }
        val profile = VpnProfile.fromAether(
            settings = settings.normalized(),
            id = existing?.id ?: newId(),
            addedAt = existing?.addedAt ?: currentTimeMillis(),
            name = name,
            subscriptionId = existing?.subscriptionId.orEmpty(),
        ).let { carryOver(existing, it) }
        _profiles.value = if (existing != null) {
            _profiles.value.map { if (it.id == profile.id) profile else it }
        } else {
            listOf(profile) + _profiles.value
        }
        persistProfiles()
        if (_activeId.value == null) setActive(profile.id)
        return profile
    }

    fun addOpenConnect(
        settings: dev.cluvex.zedsecure.domain.config.OpenConnectProfile,
        name: String,
        id: String? = null,
    ): VpnProfile {
        val existing = id?.let { profile(it) }
        val profile = VpnProfile.fromOpenConnect(
            settings = settings,
            id = existing?.id ?: newId(),
            addedAt = existing?.addedAt ?: currentTimeMillis(),
            name = name,
        ).let { carryOver(existing, it) }
        _profiles.value = if (existing != null) {
            _profiles.value.map { if (it.id == profile.id) profile else it }
        } else {
            listOf(profile) + _profiles.value
        }
        persistProfiles()
        if (_activeId.value == null) setActive(profile.id)
        return profile
    }

    fun rememberOpenConnectCert(id: String, pin: String): Boolean {
        val target = profile(id) ?: return false
        val settings = target.openConnectSettings() ?: return false
        if (pin.isBlank() || settings.serverCertSha256 == pin) return false
        addOpenConnect(settings.copy(serverCertSha256 = pin), target.name, target.id)
        return true
    }

    fun addIkev2(
        settings: dev.cluvex.zedsecure.domain.config.Ikev2Profile,
        name: String,
        id: String? = null,
    ): VpnProfile {
        val existing = id?.let { profile(it) }
        val profile = VpnProfile.fromIkev2(
            settings = settings,
            id = existing?.id ?: newId(),
            addedAt = existing?.addedAt ?: currentTimeMillis(),
            name = name,
        ).let { carryOver(existing, it) }
        _profiles.value = if (existing != null) {
            _profiles.value.map { if (it.id == profile.id) profile else it }
        } else {
            listOf(profile) + _profiles.value
        }
        persistProfiles()
        if (_activeId.value == null) setActive(profile.id)
        return profile
    }

    fun addProxyChain(memberIds: List<String>, name: String, id: String? = null): VpnProfile {
        val existing = id?.let { profile(it) }
        val profile = VpnProfile.fromProxyChain(
            memberIds = memberIds,
            id = existing?.id ?: newId(),
            addedAt = existing?.addedAt ?: currentTimeMillis(),
            name = name,
        ).let { built ->

            if (existing == null) built else built.copy(
                lastPingMs = existing.lastPingMs,
                countryCode = existing.countryCode,
                bytesDown = existing.bytesDown,
                bytesUp = existing.bytesUp,
                subscriptionId = existing.subscriptionId,
            )
        }
        _profiles.value = if (existing != null) {
            _profiles.value.map { if (it.id == profile.id) profile else it }
        } else {
            listOf(profile) + _profiles.value
        }
        persistProfiles()
        if (_activeId.value == null) setActive(profile.id)
        return profile
    }

    fun addCrossChain(
        innerId: String,
        outerId: String,
        name: String,
        id: String? = null,
    ): VpnProfile {
        val existing = id?.let { profile(it) }
        val profile = VpnProfile.fromCrossChain(
            innerId = innerId,
            outerId = outerId,
            id = existing?.id ?: newId(),
            addedAt = existing?.addedAt ?: currentTimeMillis(),
            name = name,
            innerName = profile(innerId)?.name.orEmpty(),
            outerName = profile(outerId)?.name.orEmpty(),
        ).let { built ->
            if (existing == null) built else built.copy(
                lastPingMs = existing.lastPingMs,
                countryCode = existing.countryCode,
                bytesDown = existing.bytesDown,
                bytesUp = existing.bytesUp,
                subscriptionId = existing.subscriptionId,
            )
        }
        _profiles.value = if (existing != null) {
            _profiles.value.map { if (it.id == profile.id) profile else it }
        } else {
            listOf(profile) + _profiles.value
        }
        persistProfiles()
        if (_activeId.value == null) setActive(profile.id)
        return profile
    }

    sealed interface AetherShape {
        data object Alone : AetherShape
        data class Replaced(val profile: VpnProfile) : AetherShape
        data class Chained(val inner: VpnProfile, val outer: VpnProfile) : AetherShape
    }

    fun aetherShape(profile: VpnProfile): AetherShape {
        val s = profile.aetherSettings() ?: return AetherShape.Alone
        fun psiphon(settings: dev.cluvex.zedsecure.domain.config.PsiphonProfile) =
            VpnProfile.fromPsiphon(settings, "${profile.id}-psiphon", profile.addedAt, profile.name)
        fun tor() = VpnProfile.fromTor("${profile.id}-tor", profile.addedAt, profile.name)
        val shape = when {
            s.hasCommand -> null
            s.psiphon == Aether.ONLY -> AetherShape.Replaced(psiphon(s.psiphonProfile()))
            s.tor == Aether.ONLY -> AetherShape.Replaced(tor())
            s.psiphon == Aether.CHAIN -> AetherShape.Chained(psiphon(s.psiphonProfile()), profile)
            s.psiphon == Aether.REVERSE -> AetherShape.Chained(profile, psiphon(s.psiphonProfile()))
            s.tor == Aether.CHAIN -> AetherShape.Chained(tor(), profile)
            s.tor == Aether.REVERSE -> AetherShape.Chained(profile, tor())
            s.usesHandshakeVia -> AetherShape.Chained(profile, psiphon(s.handshakePsiphonProfile()))
            else -> null
        }
        if (shape != null) return shape
        val exitId = s.exitProfileId.takeIf { it.isNotBlank() } ?: return AetherShape.Alone
        val exit = profile(exitId) ?: throw ProxyChainMemberMissingException(listOf(exitId.take(8)))
        if (!exit.canCarryChain || exit.isAether) {
            throw CrossChainUnsupportedException(CrossChainUnsupportedException.CARRIER, exit.name)
        }
        return AetherShape.Chained(profile, exit.runnable())
    }

    fun crossChainMembers(profile: VpnProfile): Pair<VpnProfile, VpnProfile> {
        val (innerId, outerId) = profile.crossChainSettings()
            ?: throw IllegalStateException("not a cross-chain profile")
        val missing = mutableListOf<String>()
        val inner = profile(innerId) ?: run { missing += innerId.take(8); null }
        val outer = profile(outerId) ?: run { missing += outerId.take(8); null }
        if (missing.isNotEmpty()) throw ProxyChainMemberMissingException(missing)
        inner!!; outer!!
        if (!outer.canCarryChain) {
            throw CrossChainUnsupportedException(CrossChainUnsupportedException.CARRIER, outer.name)
        }
        if (!inner.canDialThroughProxy) {
            throw CrossChainUnsupportedException(CrossChainUnsupportedException.DIALER, inner.name)
        }
        udpMismatch(inner, outer)?.let { throw it }
        return inner.runnable() to outer.runnable()
    }

    fun udpMismatch(inner: VpnProfile, outer: VpnProfile): CrossChainUdpUnsupportedException? {
        if (outer.carrierRelaysUdp) return null
        val offending = udpProtocolsOf(inner) ?: return null
        return CrossChainUdpUnsupportedException(offending, outer.name)
    }

    private val SEALED_UNKNOWN = "locked config"

    private fun udpProtocolsOf(profile: VpnProfile): String? {
        fun offending(c: ServerConfig): String? {
            val udpProtocol = c.protocol.isUdpBased
            val udpTransport = c.transport.network.lowercase() in setOf("kcp", "mkcp")
            return when {
                udpProtocol -> c.protocol.label
                udpTransport -> c.transport.network.uppercase()
                else -> null
            }
        }
        profile.proxyChainSettings()?.let { ids ->
            return ids.asSequence()
                .mapNotNull { profile(it)?.rawPayload() }
                .mapNotNull { runCatching { ConfigParser.parse(it) }.getOrNull() }
                .mapNotNull { offending(it) }
                .firstOrNull()
        }

        if (profile.source is ProfileSource.Sealed) return SEALED_UNKNOWN

        profile.aetherSettings()?.let { return if (it.overMasque) null else "WireGuard" }

        (profile.runnable().source as? ProfileSource.SingBox)?.let { src ->
            val server = SingBoxJson.servers(src.json).firstOrNull() ?: return null
            return server.label.takeIf { server.udp }
        }
        val payload = profile.rawPayload() ?: return null
        runCatching { ConfigParser.parse(payload) }.getOrNull()?.let { return offending(it) }

        val lower = payload.lowercase()
        return when {
            "\"protocol\": \"wireguard\"" in lower || "\"protocol\":\"wireguard\"" in lower -> "WireGuard"
            "\"protocol\": \"hysteria\"" in lower || "\"protocol\":\"hysteria\"" in lower -> "Hysteria2"
            "\"network\": \"kcp\"" in lower || "\"network\":\"kcp\"" in lower -> "mKCP"
            else -> null
        }
    }

    fun buildChainConfig(
        profile: VpnProfile,
        options: XrayJsonBuilder.BuildOptions,
        forSpeedtest: Boolean = false,
    ): String {
        val ids = profile.proxyChainSettings()
            ?: throw IllegalStateException("not a proxy-chain profile")
        val missing = mutableListOf<String>()
        val servers = ids.mapNotNull { memberId ->
            val member = profile(memberId)
            if (member == null) {
                missing += memberId.take(8)
                return@mapNotNull null
            }

            (member.runnable().source as? ProfileSource.SingBox)?.let { src ->
                val server = SingBoxJson.servers(src.json).firstOrNull()
                    ?: run { missing += member.name; return@mapNotNull null }
                return@mapNotNull XrayJsonBuilder.ChainHop.SingBox(src.json, src.carrier, server)
            }
            (member.source as? ProfileSource.RawJson)?.takeIf { member.isServerless }?.let { src ->
                return@mapNotNull XrayJsonBuilder.ChainHop.Serverless(src.json)
            }
            val payload = member.rawPayload()
            if (payload == null) {
                missing += member.name
                return@mapNotNull null
            }
            if (SingBoxLinks.handles(payload)) {
                val parsed = runCatching { SingBoxLinks.parse(payload) }.getOrNull()
                val server = parsed?.let { SingBoxJson.servers(it.fragment).firstOrNull() }
                    ?: run { missing += member.name; return@mapNotNull null }
                return@mapNotNull XrayJsonBuilder.ChainHop.SingBox(parsed.fragment, parsed.name, server)
            }
            runCatching { ConfigParser.parse(payload) }.getOrNull()?.let { XrayJsonBuilder.ChainHop.Xray(it) }
                ?: run { missing += member.name; null }
        }
        if (missing.isNotEmpty()) throw ProxyChainMemberMissingException(missing)
        require(servers.isNotEmpty()) { "proxy chain has no usable members" }
        return XrayJsonBuilder.buildChainHops(servers, options = options, forSpeedtest = forSpeedtest)
    }

    fun chainProbeConfig(profile: VpnProfile): String? {
        if (!profile.isProxyChain) return null
        return runCatching {
            buildChainConfig(profile, XrayJsonBuilder.BuildOptions(), forSpeedtest = true)
        }.getOrNull()
    }

    fun resolveRuleOutbounds(
        rulesets: List<dev.cluvex.zedsecure.domain.model.RulesetItem>,
    ): Map<String, ServerConfig> = rulesets
        .asSequence()
        .filter { it.enabled }
        .mapNotNull { rule ->
            val id = dev.cluvex.zedsecure.domain.model.RulesetItem.profileIdOf(rule.outboundTag)
                ?: return@mapNotNull null
            profile(id)?.linkServer?.let { rule.outboundTag to it }
        }
        .toMap()

    fun plainWireguardAmong(ids: Collection<String>): List<String> =
        _profiles.value.filter { p ->
            p.id in ids && p.protocol == Protocol.WIREGUARD.name &&
                runCatching { ConfigParser.parse(p.rawPayload().orEmpty()).awg.isEmpty }
                    .getOrDefault(false)
        }.map { it.id }

    fun enableWireguardObfuscation(ids: Collection<String>): Int {
        var changed = 0
        _profiles.value = _profiles.value.map { p ->
            if (p.id !in ids) return@map p
            val link = p.rawPayload() ?: return@map p
            val parsed = runCatching { ConfigParser.parse(link) }.getOrNull() ?: return@map p
            if (parsed.protocol != Protocol.WIREGUARD || !parsed.awg.isEmpty) return@map p
            val obfuscated = parsed.copy(
                protocol = Protocol.AMNEZIAWG,
                awg = AwgConfig.amneziaDefaults(),
                runOnSingBox = false,
            )
            changed++
            p.copy(
                protocol = Protocol.AMNEZIAWG.name,
                transportLabel = obfuscated.transportLabel,
                source = ProfileSource.Link(ShareLink.build(obfuscated)),
            )
        }
        if (changed > 0) persistProfiles()
        return changed
    }

    fun shareLinkOf(profile: VpnProfile): String? {
        val src = profile.source
        val memberIds = when (src) {
            is ProfileSource.ProxyChain -> src.memberIds
            is ProfileSource.CrossChain -> listOf(src.innerId, src.outerId)
            else -> return profile.rawPayload()
        }
        val byId = _profiles.value.associateBy { it.id }
        val members = memberIds.map { id ->
            val member = byId[id] ?: return null

            shareLinkOf(member) ?: return null
        }
        return ZedLink.build(profile.name, src, members)
    }

    private fun importZedLink(text: String): Int {
        val payload = ZedLink.parse(text)
            ?: throw IllegalArgumentException("invalid zedsecure:// link")
        val name = payload.name
        return when (val src = payload.source) {
            is ProfileSource.Psiphon -> { addPsiphon(src.settings, name); 1 }
            is ProfileSource.DnsTunnel -> { addDnsTunnel(src.settings, name); 1 }
            is ProfileSource.Tor -> { addTor(name); 1 }
            is ProfileSource.Ssh -> { addSsh(src.settings, name); 1 }
            is ProfileSource.MasterDns -> { addMasterDns(src.settings, name); 1 }
            is ProfileSource.OpenConnect -> { addOpenConnect(src.settings, name); 1 }
            is ProfileSource.Ikev2 -> { addIkev2(src.settings, name); 1 }
            is ProfileSource.ProxyChain, is ProfileSource.CrossChain -> {
                val wanted = if (src is ProfileSource.CrossChain) 2 else payload.members.size
                require(payload.members.size == wanted && wanted >= 2) { "this chain link is missing its servers" }
                val created = mutableListOf<String>()
                val ids = try {
                    payload.members.map { link -> importChainMember(link, created) }
                } catch (e: Throwable) {
                    created.forEach { remove(it) }
                    throw e
                }
                if (src is ProfileSource.ProxyChain) addProxyChain(ids, name)
                else addCrossChain(ids[0], ids[1], name)
                lastImportDuplicates = 0
                1
            }
            else -> throw IllegalArgumentException("unsupported zedsecure:// payload")
        }
    }

    private fun importChainMember(link: String, created: MutableList<String>): String {
        val before = _profiles.value.map { it.id }.toSet()
        importText(link).getOrThrow()
        _profiles.value.firstOrNull { it.id !in before }?.let { fresh ->
            created += fresh.id
            return fresh.id
        }
        return existingMemberId(link) ?: throw IllegalArgumentException("chain member did not import")
    }

    private fun existingMemberId(link: String): String? {
        val trimmed = link.trim()
        val payloads = buildSet {
            add(trimmed)
            runCatching { VpnProfile.fromAnyLink(link = trimmed, id = "", addedAt = 0L) }
                .getOrNull()?.rawPayload()?.let { add(it) }
        }
        val matches = _profiles.value.filter { it.rawPayload() in payloads }
        return (matches.firstOrNull { it.subscriptionId.isBlank() } ?: matches.firstOrNull())?.id
    }

    fun autoSelectProfile(id: String): VpnProfile? {
        if (!AutoSelectIds.isAuto(id)) return null
        val subscriptionId = AutoSelectIds.subscriptionOf(id)
        val groupName = when (subscriptionId) {
            null, "" -> ""
            else -> _subscriptions.value.firstOrNull { it.id == subscriptionId }?.name ?: return null
        }
        return VpnProfile.fromAutoSelect(subscriptionId, groupName, autoSelectMembers(subscriptionId).size)
    }

    fun autoSelectMembers(subscriptionId: String?, excluded: Set<String> = emptySet()): List<VpnProfile> = _profiles.value.filter { p ->
        !p.isLocked &&
            (subscriptionId == null || p.subscriptionId == subscriptionId) &&
            (p.source is ProfileSource.Link || p.source is ProfileSource.RawJson || p.source is ProfileSource.SingBox || p.ikev2OnSingBox) &&
            (excluded.isEmpty() || dev.cluvex.zedsecure.domain.config.ProfileCountry.of(p) !in excluded)
    }

    private fun autoMembersOf(members: List<VpnProfile>): List<AutoMember> = members.mapNotNull { p ->
        when (val src = p.runnable().source) {
            is ProfileSource.Link -> if (SingBoxLinks.handles(src.link)) {
                runCatching { SingBoxLinks.parse(src.link) }.getOrNull()
                    ?.let { AutoMember.SingBox(p.id, it.fragment, it.name) }
            } else {
                runCatching { ConfigParser.parse(src.link) }.getOrNull()
                    ?.let { AutoMember.Server(p.id, it) }
            }
            is ProfileSource.RawJson -> AutoMember.Custom(p.id, src.json)
            is ProfileSource.SingBox -> AutoMember.SingBox(p.id, src.json, src.carrier)
            else -> null
        }
    }

    private fun fastestOf(members: List<VpnProfile>): String? =
        members.filter { (it.lastPingMs ?: -1) > 0 }.minByOrNull { it.lastPingMs!! }?.id

    fun resolveRuleGroups(
        rulesets: List<dev.cluvex.zedsecure.domain.model.RulesetItem>,
        excluded: Set<String> = emptySet(),
    ): Map<String, RuleGroup> = rulesets
        .asSequence()
        .filter { it.enabled && AutoSelectIds.isAuto(it.outboundTag) }
        .map { it.outboundTag }
        .distinct()
        .mapNotNull { tag ->
            val subscriptionId = AutoSelectIds.subscriptionOf(tag)
            if (!subscriptionId.isNullOrEmpty() && _subscriptions.value.none { it.id == subscriptionId }) return@mapNotNull null
            val members = autoSelectMembers(subscriptionId, excluded)
            val built = autoMembersOf(members)
            if (built.isEmpty()) return@mapNotNull null
            tag to RuleGroup(built, fastestOf(members))
        }
        .toMap()

    fun buildAutoSelectConfig(
        profile: VpnProfile,
        options: XrayJsonBuilder.BuildOptions,
        tuning: AutoSelectTuning,
    ): AutoSelectBuild {
        val group = profile.autoSelectSettings() ?: throw IllegalStateException("not an auto-select profile")
        val members = autoSelectMembers(group.subscriptionId, tuning.excludedCountries)
        if (members.isEmpty() && tuning.excludedCountries.isNotEmpty()) {
            val all = autoSelectMembers(group.subscriptionId).size
            if (all > 0) throw AutoSelectNoMembersException(skipped = 0, excluded = all)
        }
        val built = autoMembersOf(members)
        val remembered = lastAutoSelectPick(profile.id)?.takeIf { id -> members.any { it.id == id } }
        val fastest = fastestOf(members)
        return XrayJsonBuilder.buildAutoSelect(
            members = built,
            tuning = tuning.copy(initialProfileId = tuning.initialProfileId ?: remembered ?: fastest),
            options = options,
        )
    }

    fun rememberAutoSelectPick(autoId: String, memberProfileId: String) {
        if (lastAutoSelectPick(autoId) != memberProfileId) store.putString(KEY_AUTO_PICK + autoId, memberProfileId)
    }

    fun lastAutoSelectPick(autoId: String): String? = store.getString(KEY_AUTO_PICK + autoId)

    fun addSniSpoof(
        settings: dev.cluvex.zedsecure.domain.config.SniSpoofProfile,
        name: String,
        id: String? = null,
    ): VpnProfile {
        val existing = id?.let { profile(it) }
        val profile = VpnProfile.fromSniSpoof(
            settings = settings,
            id = existing?.id ?: newId(),
            addedAt = existing?.addedAt ?: currentTimeMillis(),
            name = name,
        ).let { carryOver(existing, it) }

        _profiles.value = if (existing != null) {
            _profiles.value.map { if (it.id == profile.id) profile else it }
        } else {
            listOf(profile) + _profiles.value
        }
        persistProfiles()
        if (_activeId.value == null) setActive(profile.id)
        return profile
    }

    fun addSsh(settings: dev.cluvex.zedsecure.domain.config.SshProfile, name: String): VpnProfile {
        val profile = VpnProfile.fromSsh(
            settings = settings,
            id = newId(),
            addedAt = currentTimeMillis(),
            name = name,
        )
        _profiles.value = listOf(profile) + _profiles.value
        persistProfiles()
        if (_activeId.value == null) setActive(profile.id)
        return profile
    }

    fun addTor(name: String): VpnProfile {
        val profile = VpnProfile.fromTor(
            id = newId(),
            addedAt = currentTimeMillis(),
            name = name,
        )
        _profiles.value = listOf(profile) + _profiles.value
        persistProfiles()
        if (_activeId.value == null) setActive(profile.id)
        return profile
    }

    fun update(profile: VpnProfile) {
        _profiles.update { list -> list.map { if (it.id == profile.id) profile else it } }
        persistProfiles()
    }

    fun reorder(shownIdsInNewOrder: List<String>) {
        val current = _profiles.value
        val shownSet = shownIdsInNewOrder.toSet()
        val byId = current.associateBy { it.id }
        val newShown = shownIdsInNewOrder.mapNotNull { byId[it] }.iterator()
        _profiles.value = current.map { if (it.id in shownSet && newShown.hasNext()) newShown.next() else it }
        persistProfiles()
    }

    fun rename(id: String, newName: String) {
        profile(id)?.let { update(it.copy(name = newName)) }
    }

    fun remove(id: String) {
        _profiles.value = _profiles.value.filterNot { it.id == id }

        scrubChainMember(id)
        if (_activeId.value == id) setActive(_profiles.value.firstOrNull()?.id)
        persistProfiles()
    }

    private fun scrubChainMember(memberId: String) {
        val affected = _profiles.value.filter {
            it.proxyChainSettings()?.contains(memberId) == true
        }
        if (affected.isEmpty()) return
        val doomed = mutableSetOf<String>()
        _profiles.update { list ->
            list.mapNotNull { p ->
                val ids = p.proxyChainSettings() ?: return@mapNotNull p
                if (memberId !in ids) return@mapNotNull p
                val kept = ids.filterNot { it == memberId }
                if (kept.size < 2) {
                    doomed += p.id
                    null
                } else {
                    VpnProfile.fromProxyChain(
                        memberIds = kept,
                        id = p.id,
                        addedAt = p.addedAt,
                        name = p.name,
                    ).copy(
                        lastPingMs = p.lastPingMs,
                        countryCode = p.countryCode,
                        bytesDown = p.bytesDown,
                        bytesUp = p.bytesUp,
                        subscriptionId = p.subscriptionId,
                    )
                }
            }
        }
        if (_activeId.value in doomed) setActive(_profiles.value.firstOrNull()?.id)
    }

    fun removeAll(predicate: (VpnProfile) -> Boolean) {
        _profiles.value = _profiles.value.filterNot(predicate)
        if (!activeExists()) {
            setActive(_profiles.value.firstOrNull()?.id)
        }
        persistProfiles()
    }

    fun removeDuplicates(): Int {
        val list = _profiles.value
        val keys = list.map { ServerIdentity.of(it) ?: "id:${it.id}" }
        val active = _activeId.value
        val keeper = HashMap<String, Int>()
        list.forEachIndexed { index, profile ->
            if (profile.isLocked) return@forEachIndexed
            val held = keeper[keys[index]]
            if (held == null || (profile.id == active && list[held].id != active)) keeper[keys[index]] = index
        }
        val kept = list.filterIndexed { index, profile -> profile.isLocked || keeper[keys[index]] == index }
        val removed = list.size - kept.size
        if (removed > 0) {
            _profiles.value = kept
            if (!activeExists()) setActive(kept.firstOrNull()?.id)
            persistProfiles()
        }
        return removed
    }

    fun removeInvalid(): Int {
        val before = _profiles.value.size
        _profiles.value = _profiles.value.filter { keepAsValid(it) }
        val removed = before - _profiles.value.size
        if (removed > 0) {
            if (!activeExists()) {
                setActive(_profiles.value.firstOrNull()?.id)
            }
            persistProfiles()
        }
        return removed
    }

    fun invalidCount(): Int = _profiles.value.count { !keepAsValid(it) }

    private fun keepAsValid(profile: VpnProfile): Boolean {
        if (profile.isLocked || profile.isManagedTunnel || profile.isProxyChain) return true

        if (!profile.isCustom && !profile.isSingBoxConfig &&
            (profile.address.isBlank() || profile.address == "-" || profile.port <= 0)
        ) {
            return false
        }

        profile.lastPingMs?.let { if (it < 0) return false }
        return runCatching { profile.toXrayConfigJson() }.isSuccess
    }

    fun sortByTestResults() {
        _profiles.value = _profiles.value.sortedWith(
            compareBy(
                { it.isLocked },

                { it.lastPingMs?.takeIf { ms -> ms > 0 } ?: Int.MAX_VALUE },
            ),
        )
        persistProfiles()
    }

    fun exportAllPayloads(): String =
        _profiles.value.mapNotNull { it.rawPayload() }.joinToString("\n")

    data class RestoreResult(val subscriptions: Int, val servers: Int)

    fun restoreBackup(subscriptions: List<Subscription>, profiles: List<VpnProfile>, activeId: String?): RestoreResult {
        val subIds = _subscriptions.value.mapTo(HashSet()) { it.id }
        val subUrls = _subscriptions.value.mapNotNullTo(HashSet()) { it.url.trim().takeIf(String::isNotEmpty) }
        val presentFeeds = HashSet<String>()
        val addedSubs = ArrayList<Subscription>()
        subscriptions.forEach { sub ->
            val url = sub.url.trim()
            when {
                sub.id in subIds -> if (url.isNotEmpty()) presentFeeds += sub.id
                url.isNotEmpty() && url in subUrls -> presentFeeds += sub.id
                else -> {
                    addedSubs += sub
                    subIds += sub.id
                    if (url.isNotEmpty()) subUrls += url
                }
            }
        }
        val ids = _profiles.value.mapTo(HashSet()) { it.id }
        val payloads = _profiles.value.mapNotNullTo(HashSet()) { it.rawPayload() }
        val addedProfiles = ArrayList<VpnProfile>()
        profiles.forEach { p ->
            if (p.subscriptionId in presentFeeds || p.id in ids) return@forEach
            val payload = p.rawPayload()
            if (payload != null && !p.isLocked && payload in payloads) return@forEach
            addedProfiles += if (p.subscriptionId.isEmpty() || p.subscriptionId in subIds) p else p.copy(subscriptionId = "")
            ids += p.id
            if (payload != null) payloads += payload
        }
        if (addedSubs.isNotEmpty()) {
            _subscriptions.update { it + addedSubs }
            persistSubscriptions()
        }
        if (addedProfiles.isNotEmpty()) {
            _profiles.update { it + addedProfiles }
            persistProfiles()
        }
        if (activeId != null && !activeExists() && profile(activeId) != null) setActive(activeId)
        return RestoreResult(addedSubs.size, addedProfiles.size)
    }

    fun getExtra(key: String): String? = store.getString("extra:$key")

    fun putExtra(key: String, value: String?) = store.putString("extra:$key", value)

    fun dnsProfiles(): List<VpnProfile> = _profiles.value.filter {
        it.source is ProfileSource.DnsTunnel || it.source is ProfileSource.MasterDns
    }

    fun setResolvers(id: String, resolvers: List<String>): VpnProfile? {
        val profile = _profiles.value.firstOrNull { it.id == id } ?: return null
        val joined = resolvers.joinToString(",")
        val updated = when (val src = profile.source) {
            is ProfileSource.DnsTunnel -> profile.copy(source = ProfileSource.DnsTunnel(src.settings.copy(resolvers = joined)))
            is ProfileSource.MasterDns -> profile.copy(source = ProfileSource.MasterDns(src.settings.copy(resolvers = resolvers.joinToString("\n"))))
            else -> return null
        }
        update(updated)
        return updated
    }

    fun tunnelDomainOf(profile: VpnProfile): String = when (val src = profile.source) {
        is ProfileSource.DnsTunnel -> src.settings.domain
        is ProfileSource.MasterDns -> src.settings.domains.split(',', '\n').map { it.trim() }.firstOrNull { it.isNotEmpty() }.orEmpty()
        else -> ""
    }

    fun tunnelRecordTypeOf(profile: VpnProfile): String = when (val src = profile.source) {
        is ProfileSource.DnsTunnel -> src.settings.recordType.uppercase()
        else -> "TXT"
    }

    data class ArchiveImport(val added: Int, val duplicates: Int, val skipped: Int)

    fun importArchive(entries: List<ConfigArchive.Entry>): ArchiveImport {
        var added = 0
        var duplicates = 0
        var skipped = 0
        val wireguard = ArrayList<String>()
        val others = ArrayList<ConfigArchive.Entry>()
        entries.forEach { entry ->
            if (!entry.isOvpn && ConfigParser.looksLikeWireguardConf(entry.text)) {
                val name = ConfigParser.wireguardConfName(entry.text).ifBlank { entry.baseName }
                runCatching { ShareLink.build(ConfigParser.parseWireguardConf(entry.text, remark = name)) }
                    .onSuccess { wireguard += it }
                    .onFailure { skipped++ }
            } else {
                others += entry
            }
        }
        others.asReversed().forEach { entry ->
            val text = entry.text
            lastImportDuplicates = 0
            val outcome = runCatching {
                if (entry.isOvpn || OvpnConfig.looksLikeOvpn(text)) {
                    val info = OvpnConfig.inspect(text)
                    require(!info.needsCredentials || info.hasInlineCredentials) { "needs a username and password" }
                    addOvpn(text, name = entry.baseName.ifBlank { info.name }).getOrThrow()
                    1
                } else {
                    importText(text).getOrThrow()
                }
            }
            val dupes = lastImportDuplicates
            duplicates += dupes
            outcome.onSuccess { added += it }.onFailure { if (dupes == 0) skipped++ }
        }
        if (wireguard.isNotEmpty()) {
            lastImportDuplicates = 0
            importText(wireguard.joinToString("\n"))
                .onSuccess { added += it }
                .onFailure { skipped += wireguard.size }
            duplicates += lastImportDuplicates
        }
        return ArchiveImport(added, duplicates, skipped)
    }

    fun setActive(id: String?) {
        _activeId.value = id
        store.putString(KEY_ACTIVE, id)
    }

    fun addUsage(id: String, downDelta: Long, upDelta: Long, persist: Boolean) {
        if (downDelta <= 0 && upDelta <= 0 && !persist) return
        _profiles.update { list ->
            list.map {
                if (it.id == id) it.copy(bytesDown = it.bytesDown + downDelta, bytesUp = it.bytesUp + upDelta)
                else it
            }
        }
        if (persist) persistProfiles()
    }

    fun resetUsage(id: String) {
        profile(id)?.let { update(it.copy(bytesDown = 0, bytesUp = 0)) }
    }

    fun setPing(id: String, pingMs: Int?, countryCode: String? = null, persist: Boolean = true) {
        _profiles.update { list ->
            list.map {
                if (it.id == id) it.copy(lastPingMs = pingMs, countryCode = countryCode ?: it.countryCode)
                else it
            }
        }
        if (persist) persistProfiles()
    }

    fun flushProfiles() = persistProfiles()

    fun clearPings(ids: Collection<String>, persist: Boolean = true) {
        if (ids.isEmpty()) return
        val target = ids.toSet()
        _profiles.update { list ->
            list.map { if (it.id in target && it.lastPingMs != null) it.copy(lastPingMs = null) else it }
        }
        if (persist) persistProfiles()
    }

    suspend fun importPasted(text: String): Result<PastedImport> {
        subscriptionUrlIn(text)?.let { return importSubscriptionUrl(it, name = null) }
        val parsed = runCatching {
            lastImportDuplicates = 0
            val added = importText(text).getOrThrow()
            PastedImport(count = added, subscription = false, duplicates = lastImportDuplicates)
        }
        if (parsed.getOrNull()?.let { it.count > 0 || it.duplicates > 0 } == true) return parsed
        val url = soleUrlIn(text) ?: return parsed
        return importSubscriptionUrl(url, name = null, keepIfUnreachable = false)
    }

    suspend fun importSubscriptionUrl(
        url: String,
        name: String?,
        keepIfUnreachable: Boolean = true,
    ): Result<PastedImport> = runCatching {
        val existing = _subscriptions.value.firstOrNull { it.url.equals(url, ignoreCase = true) }
        val sub = existing ?: addSubscription(name = name?.trim().orEmpty(), url = url)
        val added = updateSubscription(sub.id).getOrElse { e ->
            val savedForLater = existing == null && keepIfUnreachable && e is SubscriptionUnreachableException
            if (existing == null && !savedForLater) removeSubscription(sub.id)
            throw SubscriptionNotFetchedException(
                name = _subscriptions.value.firstOrNull { it.id == sub.id }?.name ?: sub.name,
                savedForLater = savedForLater,
                cause = e,
            )
        }

        val finalName = _subscriptions.value.firstOrNull { it.id == sub.id }?.name ?: sub.name
        PastedImport(count = added, subscription = true, subscriptionName = finalName)
    }

    class SubscriptionUnreachableException(cause: Throwable) : Exception(cause.message, cause)

    class SubscriptionNotFetchedException(
        val name: String,
        val savedForLater: Boolean,
        cause: Throwable,
    ) : Exception(cause.message, cause)

    data class PastedImport(
        val count: Int,
        val subscription: Boolean,
        val subscriptionName: String = "",

        val duplicates: Int = 0,
    )

    fun addSubscription(name: String, url: String, userAgent: String? = null): Subscription {
        val sub = Subscription(
            id = newId(),
            name = name.ifBlank { url.take(40) },
            url = url.trim(),
            userAgent = userAgent?.trim()?.takeIf { it.isNotBlank() },
        )
        _subscriptions.value = _subscriptions.value + sub
        persistSubscriptions()
        return sub
    }

    fun addGroup(name: String): Subscription {
        val group = Subscription(id = newId(), name = name.trim().ifBlank { "Group" }, url = "")
        _subscriptions.value = _subscriptions.value + group
        persistSubscriptions()
        return group
    }

    fun moveToGroup(profileId: String, groupId: String) = moveToGroup(listOf(profileId), groupId)

    fun moveToGroup(profileIds: Collection<String>, groupId: String) {
        val ids = profileIds.toSet()
        if (ids.isEmpty()) return
        _profiles.value = _profiles.value.map {
            if (it.id in ids) it.copy(subscriptionId = groupId) else it
        }
        persistProfiles()
    }

    fun removeAll(ids: Collection<String>) {
        val doomed = ids.toSet()
        if (doomed.isEmpty()) return
        _profiles.value = _profiles.value.filterNot { it.id in doomed }
        doomed.forEach { scrubChainMember(it) }
        if (_activeId.value in doomed) setActive(_profiles.value.firstOrNull()?.id)
        persistProfiles()
    }

    fun renameSubscription(id: String, newName: String) {
        val trimmed = newName.trim()
        if (trimmed.isEmpty()) return
        _subscriptions.value = _subscriptions.value.map {
            if (it.id == id) it.copy(name = trimmed) else it
        }
        persistSubscriptions()
    }

    fun editSubscription(
        id: String,
        newName: String,
        userAgent: String?,
        newUrl: String? = null,
        preset: dev.cluvex.zedsecure.domain.config.SubscriptionPreset? = null,
    ) {
        val trimmedName = newName.trim()
        val trimmedUa = userAgent?.trim()?.takeIf { it.isNotBlank() }
        val trimmedUrl = newUrl?.trim()?.takeIf { it.isNotBlank() }
        _subscriptions.value = _subscriptions.value.map {
            if (it.id != id) it
            else it.copy(
                name = trimmedName.ifEmpty { it.name },
                url = trimmedUrl ?: it.url,
                userAgent = trimmedUa,
                preset = preset ?: it.preset,
            )
        }
        persistSubscriptions()
    }

    fun looksLikeSubscriptionUrl(text: String): Boolean = subscriptionUrlIn(text) != null

    private fun subscriptionUrlIn(text: String): String? {
        val t = text.withoutFormatChars().trim()
        if (t.isEmpty() || t.any { it.isWhitespace() }) return null
        return t.takeIf { it.startsWith("http://", true) || it.startsWith("https://", true) }
    }

    private fun soleUrlIn(text: String): String? =
        URL_IN_TEXT.findAll(text.withoutFormatChars())
            .map { it.value.trimEnd(*URL_TRAILING_PUNCTUATION) }
            .filter { it.length > "https://".length }
            .distinct()
            .singleOrNull()

    private fun String.withoutFormatChars(): String = filterNot { it.category == CharCategory.FORMAT }

    private fun reusedIdentities(
        fresh: List<VpnProfile>,
        previous: List<VpnProfile>,
        taken: MutableSet<String>,
    ): List<VpnProfile> {
        if (previous.isEmpty()) return fresh
        fun keys(p: VpnProfile) = listOf(
            p.rawPayload()?.let { "link:$it" },
            "ep:${p.name}|${p.address}|${p.port}",
            "name:${p.name}",
        )

        val byKey = HashMap<String, VpnProfile>()
        for (tier in 0..2) {
            previous.forEach { old ->
                val k = keys(old).getOrNull(tier) ?: return@forEach
                if (k !in byKey) byKey[k] = old
            }
        }
        return fresh.map { p ->
            val old = keys(p).asSequence()
                .filterNotNull()
                .mapNotNull { byKey[it] }
                .firstOrNull { it.id !in taken }
                ?: return@map p
            taken += old.id
            p.copy(
                id = old.id,
                addedAt = old.addedAt,
                lastPingMs = p.lastPingMs ?: old.lastPingMs,
                countryCode = p.countryCode ?: old.countryCode,
                bytesDown = old.bytesDown,
                bytesUp = old.bytesUp,
            )
        }
    }

    private fun commitStaged(subscriptionId: String, staging: String, previous: List<VpnProfile>) {
        _profiles.update { list ->
            val fresh = list.filter { it.subscriptionId == staging }.map { it.copy(subscriptionId = subscriptionId) }
            val placed = reusedIdentities(fresh, previous, mutableSetOf())
            val anchor = list.indexOfFirst { it.subscriptionId == subscriptionId }
            val rest = list.filterNot { it.subscriptionId == subscriptionId || it.subscriptionId == staging }
            val at = if (anchor < 0) {
                rest.size
            } else {
                list.subList(0, anchor).count { it.subscriptionId != staging }
            }
            rest.subList(0, at) + placed + rest.subList(at, rest.size)
        }
        persistProfiles()
    }

    private fun reuseIdentities(subscriptionId: String, previous: List<VpnProfile>) {
        if (previous.isEmpty()) return
        val previousIds = previous.mapTo(HashSet()) { it.id }
        _profiles.update { list ->
            val fresh = list.filter { it.subscriptionId == subscriptionId && it.id !in previousIds }
            if (fresh.isEmpty()) return@update list
            val taken = list.mapNotNullTo(HashSet()) { p -> p.id.takeIf { it in previousIds } }
            val swapped = fresh.zip(reusedIdentities(fresh, previous, taken)).associate { (a, b) -> a.id to b }
            list.map { swapped[it.id] ?: it }
        }
        persistProfiles()
    }

    fun removeSubscription(id: String, alsoRemoveServers: Boolean = true) {
        _subscriptions.value = _subscriptions.value.filterNot { it.id == id }
        persistSubscriptions()
        if (alsoRemoveServers) removeAll { it.subscriptionId == id }
    }

    fun moveSubscription(fromId: String, toId: String) {
        val list = _subscriptions.value.toMutableList()
        val from = list.indexOfFirst { it.id == fromId }
        val to = list.indexOfFirst { it.id == toId }
        if (from < 0 || to < 0 || from == to) return
        list.add(to, list.removeAt(from))
        _subscriptions.value = list
        persistSubscriptions()
    }

    fun setSubscriptionEnabled(id: String, enabled: Boolean) {
        _subscriptions.value = _subscriptions.value.map {
            if (it.id == id) it.copy(enabled = enabled) else it
        }
        persistSubscriptions()
    }

    suspend fun updateSubscription(id: String): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val sub = _subscriptions.value.firstOrNull { it.id == id }
                ?: throw IllegalArgumentException("unknown subscription")

            if (sub.url.isBlank()) return@runCatching 0
            val primaryUa = resolveUa(sub.userAgent)
            val response = runCatching { fetch(sub.url, primaryUa) }
                .getOrElse { throw SubscriptionUnreachableException(it) }
            val body = response.body
            var meta = SubscriptionHeaders.parse(response.headers)

            val previous = _profiles.value.filter { it.subscriptionId == id }

            val previousActive = _activeId.value

            val staging = STAGING + id
            val first = importText(body, subscriptionId = staging)
            var added = first.getOrElse { 0 }
            var answeredUa = primaryUa
            if (added == 0) {
                val fallbackUas = (
                    listOf(if (primaryUa.startsWith(V2RAYNG_UA_PREFIX)) ALT_UA else DEFAULT_UA) + SING_BOX_UAS
                ).filter { it != primaryUa }
                val seenBodies = mutableSetOf(body)
                for (fallbackUa in fallbackUas) {
                    val retry = runCatching { fetch(sub.url, fallbackUa) }.getOrNull() ?: continue
                    if (!seenBodies.add(retry.body)) continue
                    added = importText(retry.body, subscriptionId = staging).getOrElse { 0 }
                    if (added > 0) {
                        answeredUa = fallbackUa
                        if (!SubscriptionHeaders.parse(retry.headers).isEmpty) {
                            meta = SubscriptionHeaders.parse(retry.headers)
                        }
                        break
                    }
                }
            }

            if (added == 0) {
                _profiles.update { list -> list.filterNot { it.subscriptionId == staging } }
                persistProfiles()
                throw first.exceptionOrNull() ?: IllegalArgumentException("no supported configs found")
            }

            if (answeredUa.startsWith(V2RAYNG_UA_PREFIX)) {
                added += runCatching { addMissingProtocols(id, staging, sub.url) }.getOrDefault(0)
            }

            commitStaged(id, staging, previous)

            previous.firstOrNull { it.id == previousActive && SingBoxOnlyServers.isPlaceholder(it) }?.let { old ->
                _profiles.value
                    .firstOrNull { it.subscriptionId == id && it.name == old.name && SingBoxOnlyServers.isPlaceholder(it) }
                    ?.let { setActive(it.id) }
            }

            added += replaceSingBoxPlaceholders(id, sub.url)
            reuseIdentities(id, previous)
            val activeNow = _activeId.value
            when {
                previousActive == null -> Unit
                profile(previousActive) != null -> if (activeNow != previousActive) setActive(previousActive)
                activeNow != null && activeNow != previousActive && profile(activeNow) != null -> Unit
                else -> {
                    val name = previous.firstOrNull { it.id == previousActive }?.name
                    val fresh = _profiles.value.filter { it.subscriptionId == id }
                    setActive((fresh.firstOrNull { it.name == name } ?: fresh.firstOrNull() ?: _profiles.value.firstOrNull())?.id)
                }
            }
            _subscriptions.value = _subscriptions.value.map {
                if (it.id == id) {
                    it.withMeta(meta).copy(lastUpdated = currentTimeMillis(), serverCount = added)
                } else {
                    it
                }
            }
            persistSubscriptions()
            added
        }
    }

    private fun addMissingProtocols(subscriptionId: String, staging: String, url: String): Int {
        val staged = _profiles.value.filter { it.subscriptionId == staging }
        if (staged.isEmpty() || staged.any { SingBoxOnlyServers.isPlaceholder(it) }) return 0
        val families = staged.mapNotNullTo(HashSet()) { SingBoxOnlyServers.familyOf(it) }
        if (families.isEmpty()) return 0
        val body = fetchSingBox(url, quick = true) ?: return 0
        val extra = STAGING + EXTRA + subscriptionId
        val savedDuplicates = lastImportDuplicates
        return try {
            if (importText(body, subscriptionId = extra).getOrElse { 0 } <= 0) return 0
            val endpoints = staged.mapTo(HashSet()) { "${it.address.lowercase()}:${it.port}" }
            val keep = _profiles.value.filter { candidate ->
                candidate.subscriptionId == extra &&
                    !SingBoxOnlyServers.isPlaceholder(candidate) &&
                    SingBoxOnlyServers.familyOf(candidate)?.let { it !in families } == true &&
                    "${candidate.address.lowercase()}:${candidate.port}" !in endpoints
            }.mapTo(HashSet()) { it.id }
            if (keep.isEmpty()) return 0
            _profiles.update { list ->
                list.mapNotNull { profile ->
                    when {
                        profile.subscriptionId != extra -> profile
                        profile.id in keep -> profile.copy(subscriptionId = staging)
                        else -> null
                    }
                }
            }
            keep.size
        } finally {
            lastImportDuplicates = savedDuplicates
            _profiles.update { list -> list.filterNot { it.subscriptionId == extra } }
            persistProfiles()
        }
    }

    private fun replaceSingBoxPlaceholders(subscriptionId: String, url: String): Int {
        val imported = _profiles.value.filter { it.subscriptionId == subscriptionId }
        val placeholders = imported.filter { SingBoxOnlyServers.isPlaceholder(it) }
        if (placeholders.isEmpty()) return 0
        val body = fetchSingBox(url) ?: return 0
        if (SingBoxJson.shapeOf(body) == SingBoxJson.Shape.None) return 0
        val missing = SingBoxOnlyServers.missing(imported, SingBoxJson.servers(body))
        if (missing.isEmpty()) return 0
        val now = currentTimeMillis()
        val fresh = missing.map {
            VpnProfile.fromSingBox(server = it, id = newId(), addedAt = now, subscriptionId = subscriptionId)
        }
        val activeIndex = placeholders.indexOfFirst { it.id == _activeId.value }
        _profiles.value = SingBoxOnlyServers.splice(_profiles.value, placeholders, fresh)
        persistProfiles()
        if (activeIndex >= 0) {
            setActive(fresh.getOrNull(activeIndex)?.takeIf { fresh.size == placeholders.size }?.id ?: fresh.first().id)
        }
        return fresh.size - placeholders.size
    }

    private fun Subscription.withMeta(meta: SubscriptionMeta): Subscription {
        val unnamed = name.isBlank() || name == url.take(40)
        return copy(
            name = if (unnamed && meta.title != null) meta.title else name,
            upload = meta.upload,
            download = meta.download,
            total = meta.total,
            expireAt = meta.expireAt,
            title = meta.title,
            updateIntervalHours = meta.updateIntervalHours,
            supportUrl = meta.supportUrl,
            webPageUrl = meta.webPageUrl,
        )
    }

    fun dueSubscriptions(globalIntervalHours: Int, nowMs: Long = currentTimeMillis()): List<Subscription> =
        _subscriptions.value.filter { SubscriptionSchedule.isDue(it, globalIntervalHours, nowMs) }

    suspend fun updateDueSubscriptions(globalIntervalHours: Int): Int {
        var ok = 0
        dueSubscriptions(globalIntervalHours).forEach { sub ->
            if (updateSubscription(sub.id).isSuccess) ok++
        }
        return ok
    }

    suspend fun updateAllSubscriptions(): Int {
        var total = 0
        _subscriptions.value.filter { it.enabled }.forEach { sub ->
            updateSubscription(sub.id).onSuccess { total += it }
        }
        return total
    }

    private fun fetch(url: String, userAgent: String? = null, quick: Boolean = false): HttpTextResponse {
        val ua = resolveUa(userAgent)
        val connectMs = if (quick) 8_000 else 15_000
        val readMs = if (quick) 12_000 else 20_000
        val tunnelPort = dev.cluvex.zedsecure.core.VpnManager.activeSocksPort?.takeIf {
            it > 0 && dev.cluvex.zedsecure.core.VpnManager.status.value.state ==
                dev.cluvex.zedsecure.domain.model.ConnectionState.Connected
        }
        if (tunnelPort != null) {
            runCatching {
                return httpGetResponse(url, userAgent = ua, socksPort = tunnelPort, connectTimeoutMs = connectMs, readTimeoutMs = readMs)
            }
        }
        return httpGetResponse(url, userAgent = ua, connectTimeoutMs = connectMs, readTimeoutMs = readMs)
    }

    private fun fetchSingBox(url: String, quick: Boolean = false): String? {
        var firstAnswer: String? = null
        for (ua in SING_BOX_UAS) {
            val body = runCatching { fetch(url, ua, quick).body }.getOrNull() ?: break
            if (SingBoxJson.shapeOf(body) != SingBoxJson.Shape.None) return body
            if (firstAnswer == null) firstAnswer = body
        }
        return firstAnswer
    }

    private fun resolveUa(userAgent: String?): String =
        userAgent?.trim()?.takeIf { it.isNotBlank() }
            ?.let { if (it == LEGACY_SING_BOX_UA) SING_BOX_UA else it }
            ?: DEFAULT_UA

    fun createLockedZsx(request: ZsxSealRequest): ByteArray = ZsxCrypto.seal(request)

    fun lockedRequests(chosen: List<VpnProfile>, form: ZsxSealRequest, combine: Boolean): List<Pair<ZsxSealRequest, String>> {
        val members = if (combine) autoMembersOf(chosen) else emptyList()
        val group = if (members.size > 1) {
            runCatching { XrayJsonBuilder.buildAutoSelect(members, AutoSelectTuning()).json }.getOrNull()
        } else {
            null
        }
        if (group != null) {
            val name = form.nameEn.ifBlank { chosen.first().name }
            return listOf(form.copy(configPayload = group, nameEn = name, nameFa = name) to name)
        }
        return chosen.mapIndexedNotNull { index, profile ->
            val payload = profile.rawPayload() ?: return@mapIndexedNotNull null
            val base = form.nameEn.ifBlank { profile.name }
            val name = if (chosen.size > 1) "$base ${index + 1}" else base
            val fileName = if (chosen.size > 1) "${index + 1}_$base" else base
            form.copy(configPayload = payload, nameEn = name, nameFa = name) to fileName
        }
    }

    fun peekLocked(bytes: ByteArray): ZsxMetadata = ZsxCrypto.peek(bytes)

    fun importLocked(bytes: ByteArray, password: String?): Result<VpnProfile> = runCatching {
        val meta = ZsxCrypto.peek(bytes)
        if (meta.isExpired) throw ZsxExpiredException()
        val payload = ZsxCrypto.open(bytes, password)
        val resealed = ZsxCrypto.seal(
            ZsxSealRequest(
                configPayload = payload,
                nameEn = meta.nameEn,
                nameFa = meta.nameFa,
                note = meta.note,
                expiresAt = meta.expiresAt,
                password = null,
            ),
        )
        val name = meta.nameEn.ifBlank { meta.nameFa }.ifBlank { "Locked config" }
        val profile = VpnProfile(
            id = newId(),
            name = name,
            protocol = "LOCKED",
            address = "•••",
            port = 0,
            transportLabel = "Locked · .zsx",
            source = ProfileSource.Sealed(Base64.encode(resealed)),
            addedAt = currentTimeMillis(),
            isLocked = true,
            note = meta.note.takeIf { it.isNotBlank() },
        )
        when (VpnProfile.sourceOfPayload(payload) ?: throw ConfigParseException("This locked config holds a format ZedSecure cannot run")) {
            is ProfileSource.Link, is ProfileSource.RawJson, is ProfileSource.SingBox -> profile.toXrayConfigJson()
            else -> Unit
        }
        _profiles.value = _profiles.value + profile
        persistProfiles()
        if (_activeId.value == null) setActive(profile.id)
        profile
    }

    private fun persistProfiles() {
        profileWrites.trySend(_profiles.value)
    }

    private fun persistSubscriptions() {
        subscriptionWrites.trySend(_subscriptions.value)
    }

    private fun loadProfiles(): List<VpnProfile> {
        val raw = store.getString(KEY_PROFILES) ?: return emptyList()
        val loaded = runCatching { json.decodeFromString<List<VpnProfile>>(raw) }.getOrElse { salvage(raw, it) }
            .filterNot { it.subscriptionId.startsWith(STAGING) }
        return relabelCrossChains(moveWarpToAether(repairOpenVpnType(loaded)))
    }

    private fun moveWarpToAether(profiles: List<VpnProfile>): List<VpnProfile> {
        var changed = false
        val moved = profiles.map { profile ->
            val link = (profile.source as? ProfileSource.Link)?.link ?: return@map profile
            val server = runCatching { ConfigParser.parse(link) }.getOrNull()?.takeIf { it.isWarp } ?: return@map profile
            changed = true
            VpnProfile.fromAether(
                dev.cluvex.zedsecure.domain.config.AetherWarp.fromServer(server),
                profile.id,
                profile.addedAt,
                profile.name,
                profile.subscriptionId,
            ).copy(isLocked = profile.isLocked, note = profile.note, bytesDown = profile.bytesDown, bytesUp = profile.bytesUp)
        }
        if (changed) {
            store.putString(KEY_PROFILES, json.encodeToString(moved))
            LogBus.append("I/Servers old WARP servers now run on the Aether core")
        }
        return moved
    }

    private fun relabelCrossChains(profiles: List<VpnProfile>): List<VpnProfile> {
        val names = profiles.associate { it.id to it.name }
        return profiles.map { profile ->
            val (innerId, outerId) = profile.crossChainSettings() ?: return@map profile
            profile.copy(transportLabel = VpnProfile.crossChainLabel(names[innerId].orEmpty(), names[outerId].orEmpty()))
        }
    }

    private fun salvage(raw: String, problem: Throwable): List<VpnProfile> {
        store.putString(KEY_PROFILES_UNREAD, raw)
        val entries = runCatching { json.parseToJsonElement(raw) as? JsonArray }.getOrNull().orEmpty()
        val kept = entries.mapNotNull { runCatching { json.decodeFromJsonElement(VpnProfile.serializer(), it) }.getOrNull() }
        LogBus.append("E/Servers ${entries.size - kept.size} of ${entries.size} saved servers could not be read: ${problem.message?.lineSequence()?.firstOrNull()}")
        return kept
    }

    private fun repairOpenVpnType(profiles: List<VpnProfile>): List<VpnProfile> {
        var changed = false
        val repaired = profiles.map { profile ->
            val json = when (val source = profile.source) {
                is ProfileSource.SingBox -> source.json
                is ProfileSource.SingBoxConfig -> source.json
                else -> return@map profile
            }
            if (!json.contains("\"openvpn\"")) return@map profile
            val fixed = SingBoxJson.retypeOpenVpn(json) ?: return@map profile
            changed = true
            when (profile.source) {
                is ProfileSource.SingBox -> profile.copy(source = ProfileSource.SingBox(fixed))
                else -> profile.copy(source = ProfileSource.SingBoxConfig(fixed))
            }
        }
        if (changed) {
            store.putString(KEY_PROFILES, json.encodeToString(repaired))
        }
        return repaired
    }

    private fun loadSubscriptions(): List<Subscription> {
        val raw = store.getString(KEY_SUBS) ?: return emptyList()
        return runCatching { json.decodeFromString<List<Subscription>>(raw) }.getOrDefault(emptyList())
    }

    companion object {
        private const val PREFS = "zed_configs"
        private const val KEY_PROFILES = "profiles"
        private const val KEY_PROFILES_UNREAD = "profiles_unread"
        private const val KEY_SUBS = "subscriptions"
        private const val KEY_ACTIVE = "active_id"
        private const val KEY_AUTO_PICK = "auto_pick:"
        private const val STAGING = "staging:"

        private const val EXTRA = "extra:"

        val DEFAULT_UA = "v2rayNG/${AppInfo.versionName}"

        val ALT_UA = "ZedSecure/${AppInfo.versionName}"

        const val SING_BOX_UA = "SFA (sing-box 1.14.4; language en_US)"

        const val SING_BOX_UA_VERSIONED = "SFA/1.14.4 (612; sing-box 1.14.4; language en_US)"

        const val LEGACY_SING_BOX_UA = "SFA/1.14.4 (sing-box 1.14.4)"

        val SING_BOX_UAS = listOf(SING_BOX_UA, SING_BOX_UA_VERSIONED)

        const val V2RAYNG_UA_PREFIX = "v2rayNG/"

        private val URL_IN_TEXT = Regex("""https?://[^\s<>"'«»]+""", RegexOption.IGNORE_CASE)

        private val URL_TRAILING_PUNCTUATION = charArrayOf('.', ',', ';', ':', '!', '?', ')', ']', '}', '،', '؛')
    }
}
