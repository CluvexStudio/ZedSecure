package dev.cluvex.zedsecure.domain.config

import dev.cluvex.zedsecure.platform.secureRandomToken
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

object SingBoxConfigs {
    const val TUN_TAG = "zed-tun"

    const val LOCAL_TAG = "zed-local"

    const val BLOCKED_APP = "zedsecure.blocked"

    data class Prepared(
        val json: String,

        val socksPort: Int,

        val addedTun: Boolean,
    )

    fun prepareForDevice(
        json: String,
        socksPort: Int = LocalProxy.SOCKS_PORT,
        ipv6: Boolean = true,

        device: DeviceOptions = DeviceOptions(),

        lan: XrayJsonBuilder.LanShare? = null,
    ): Prepared {
        val given = SingBoxJson.parse(json) as? JsonObject
            ?: throw IllegalArgumentException("the sing-box config is not a JSON object")
        val localPort = openLocalPort(given)
        val root = ImportedListeners.singBox(given)
        val inbounds = inboundsOf(root)

        val hasTun = inbounds.any { it.string("type") == "tun" }

        val newInbounds = buildJsonArray {
            if (!hasTun) add(tunInbound(ipv6, device))

            inbounds.forEach { add(if (it.string("type") == "tun") withDeviceOptions(it, device) else it) }
            if (localPort == null) add(localInbound(socksPort))
            lanInbounds(lan, inbounds).forEach { add(it) }
        }

        val route = root["route"] as? JsonObject
        val newRoute = if (hasTun) route else routeForAddedTun(route)

        val prepared = JsonObject(buildMap {
            putAll(root)
            put("inbounds", newInbounds)
            if (newRoute != null) put("route", newRoute)
            experimentalWithCache(root, device)?.let { put("experimental", it) }
            ntp(root, device)?.let { put("ntp", it) }
        })
        return Prepared(SingBoxJson.encode(prepared), localPort ?: socksPort, addedTun = !hasTun)
    }

    data class PreparedDesktop(
        val json: String,

        val socksPort: Int,

        val clashApi: String,

        val clashSecret: String?,
    )

    fun prepareForDesktop(
        json: String,
        socksPort: Int,
        clashApiPort: Int,
        lan: XrayJsonBuilder.LanShare? = null,
    ): PreparedDesktop {
        val given = SingBoxJson.parse(json) as? JsonObject
            ?: throw IllegalArgumentException("the sing-box config is not a JSON object")
        val localPort = openLocalPort(given)
        val root = ImportedListeners.singBox(given)
        val inbounds = inboundsOf(root).filter { it.string("type") != "tun" }
        val newInbounds = buildJsonArray {
            inbounds.forEach { add(it) }
            if (localPort == null) add(localInbound(socksPort))
            lanInbounds(lan, inbounds).forEach { add(it) }
        }

        val experimental = root["experimental"] as? JsonObject
        val clash = experimental?.get("clash_api") as? JsonObject
        val controller = clash?.string("external_controller")?.takeIf { it.isNotBlank() } ?: "127.0.0.1:$clashApiPort"
        val secret = clash?.string("secret")?.takeIf { it.isNotBlank() } ?: secureRandomToken(32)
        val newExperimental = JsonObject(buildMap<String, JsonElement> {
            experimental?.let { putAll(it) }
            put("clash_api", JsonObject(buildMap {
                clash?.let { putAll(it) }
                put("external_controller", JsonPrimitive(controller))
                put("secret", JsonPrimitive(secret))
            }))
        })

        val route = root["route"] as? JsonObject
        val rules = (route?.get("rules") as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty()
        val newRules = buildJsonArray {
            if (rules.none { it.string("action") == "sniff" && it["inbound"] == null }) {
                add(buildJsonObject { put("action", "sniff") })
            }
            if (rules.none { it.string("action") == "hijack-dns" }) add(buildJsonObject {
                put("protocol", "dns")
                put("action", "hijack-dns")
            })
            rules.forEach { add(it) }
        }
        val newRoute = JsonObject(buildMap<String, JsonElement> {
            route?.let { putAll(it) }
            put("rules", newRules)
        })

        val prepared = JsonObject(buildMap {
            putAll(root)
            put("inbounds", newInbounds)
            put("route", newRoute)
            put("experimental", newExperimental)
            lockedServices(root)?.let { put("services", it) }
        })
        return PreparedDesktop(
            json = SingBoxJson.encode(prepared),
            socksPort = localPort ?: socksPort,
            clashApi = controller,
            clashSecret = secret,
        )
    }

    fun localPortOf(json: String): Int? {
        val inbounds = (SingBoxJson.parse(json) as? JsonObject)?.let(::inboundsOf).orEmpty()
        return inbounds.firstOrNull { it.string("tag") == LOCAL_TAG }?.int("listen_port") ?: openLocalPort(inbounds)
    }

    private fun inboundsOf(root: JsonObject): List<JsonObject> =
        (root["inbounds"] as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty()

    private fun openLocalPort(root: JsonObject): Int? = openLocalPort(inboundsOf(root))

    private fun openLocalPort(inbounds: List<JsonObject>): Int? = inbounds.firstNotNullOfOrNull { inbound ->
        val type = inbound.string("type")
        val listen = inbound.string("listen")
        val open = (inbound["users"] as? JsonArray).isNullOrEmpty()
        if ((type == "mixed" || type == "socks") && open && listen != null && ImportedListeners.isLoopback(listen)) {
            inbound.int("listen_port")
        } else null
    }

    private fun lanInbounds(lan: XrayJsonBuilder.LanShare?, taken: List<JsonObject>): List<JsonObject> {
        if (lan == null || !lan.isUsable) return emptyList()
        val ports = taken.mapNotNull { it.int("listen_port") }
        val wanted = listOfNotNull("socks" to lan.port, ("http" to lan.port + 1).takeIf { lan.http })
        return wanted.filter { (_, port) -> port !in ports }.map { (type, port) ->
            buildJsonObject {
                put("type", type)
                put("tag", "zed-lan-$type")
                put("listen", "0.0.0.0")
                put("listen_port", port)
                if (lan.auth) putJsonArray("users") {
                    add(buildJsonObject {
                        put("username", lan.username)
                        put("password", lan.password)
                    })
                }
            }
        }
    }

    data class DeviceOptions(

        val stack: String = "",
        val strictRoute: Boolean = false,
        val endpointIndependentNat: Boolean = false,

        val mtu: Int = 0,

        val storeCache: Boolean = false,

        val ntpServer: String = "",
    )

    private fun tunInbound(ipv6: Boolean, device: DeviceOptions) = buildJsonObject {
        put("type", "tun")
        put("tag", TUN_TAG)
        putJsonArray("address") {
            add(JsonPrimitive("172.19.0.1/30"))
            if (ipv6) add(JsonPrimitive("fdfe:dcba:9876::1/126"))
        }
        put("auto_route", true)

        if (device.stack.isNotBlank()) put("stack", device.stack)
        if (device.mtu > 0) put("mtu", device.mtu)
        if (device.strictRoute) put("strict_route", true)
        if (device.endpointIndependentNat) put("endpoint_independent_nat", true)
    }

    private fun withDeviceOptions(tun: JsonObject, device: DeviceOptions): JsonObject {
        val changes = buildMap<String, JsonElement> {
            if (device.stack.isNotBlank()) put("stack", JsonPrimitive(device.stack))
            if (device.strictRoute) put("strict_route", JsonPrimitive(true))
            if (device.endpointIndependentNat) put("endpoint_independent_nat", JsonPrimitive(true))
        }
        return if (changes.isEmpty()) tun else JsonObject(tun + changes)
    }

    private fun experimentalWithCache(root: JsonObject, device: DeviceOptions): JsonElement? {
        if (!device.storeCache) return null
        val experimental = root["experimental"] as? JsonObject
        if ((experimental?.get("cache_file") as? JsonObject) != null) return null
        return JsonObject(
            buildMap<String, JsonElement> {
                experimental?.let { putAll(it) }
                put("cache_file", buildJsonObject { put("enabled", true) })
            },
        )
    }

    private fun ntp(root: JsonObject, device: DeviceOptions): JsonElement? {
        if (device.ntpServer.isBlank() || root["ntp"] != null) return null
        return buildJsonObject {
            put("enabled", true)
            put("server", device.ntpServer)
            put("interval", "30m")
        }
    }

    fun guardForDevice(json: String): String {
        val root = SingBoxJson.parse(json) as? JsonObject ?: return json
        val route = root["route"] as? JsonObject
        val rules = (route?.get("rules") as? JsonArray).orEmpty()
        val guard = buildJsonObject {
            putJsonArray("package_name") { add(BLOCKED_APP) }
            put("action", "reject")
        }
        val guarded = rules.firstOrNull() == guard
        val experimental = root["experimental"] as? JsonObject
        val lockedClash = (experimental?.get("clash_api") as? JsonObject)
            ?.takeIf { !it.string("external_controller").isNullOrBlank() && it.string("secret").isNullOrBlank() }
            ?.let { JsonObject(it + ("secret" to JsonPrimitive(secureRandomToken(32)))) }
        val lockedServices = lockedServices(root)
        if (guarded && lockedClash == null && lockedServices == null) return json
        val changes = buildMap<String, JsonElement> {
            if (!guarded) put("route", JsonObject(buildMap<String, JsonElement> {
                route?.let { putAll(it) }
                put("rules", JsonArray(listOf<JsonElement>(guard) + rules))
            }))
            if (lockedClash != null) put("experimental", JsonObject(experimental + ("clash_api" to lockedClash)))
            if (lockedServices != null) put("services", lockedServices)
        }
        return SingBoxJson.encode(JsonObject(root + changes))
    }

    private fun lockedServices(root: JsonObject): JsonArray? {
        val services = root["services"] as? JsonArray ?: return null
        val locked = services.map { element ->
            val service = element as? JsonObject
            if (service == null || service.string("type") != "api" || !service.string("secret").isNullOrBlank()) element
            else JsonObject(service + ("secret" to JsonPrimitive(secureRandomToken(32))))
        }
        return if (locked == services.toList()) null else JsonArray(locked)
    }

    private fun localInbound(port: Int) = buildJsonObject {
        put("type", "mixed")
        put("tag", LOCAL_TAG)
        put("listen", "127.0.0.1")
        put("listen_port", port)
    }

    private fun routeForAddedTun(route: JsonObject?): JsonObject {
        val rules = (route?.get("rules") as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty()
        val sniffs = rules.any { it.string("action") == "sniff" }
        val hijacks = rules.any { it.string("action") == "hijack-dns" }
        val newRules = buildJsonArray {
            if (!sniffs) add(buildJsonObject {
                put("inbound", TUN_TAG)
                put("action", "sniff")
            })
            if (!hijacks) add(buildJsonObject {
                put("protocol", "dns")
                put("action", "hijack-dns")
            })
            rules.forEach { add(it) }
        }
        return JsonObject(buildMap<String, JsonElement> {
            route?.let { putAll(it) }
            put("rules", newRules)
        })
    }

    private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull

    private fun JsonObject.int(key: String): Int? =
        (this[key] as? JsonPrimitive)?.let { it.intOrNull ?: it.contentOrNull?.toIntOrNull() }
}
