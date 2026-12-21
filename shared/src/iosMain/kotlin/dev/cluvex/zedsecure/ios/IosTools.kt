package dev.cluvex.zedsecure.ios

import dev.cluvex.zedsecure.core.AetherApi
import dev.cluvex.zedsecure.core.AetherIdentity
import dev.cluvex.zedsecure.core.AetherKeys
import dev.cluvex.zedsecure.core.AetherLogLine
import dev.cluvex.zedsecure.core.AetherScanLines
import dev.cluvex.zedsecure.core.AetherScanResult
import dev.cluvex.zedsecure.core.AetherTools
import dev.cluvex.zedsecure.core.LogBus
import dev.cluvex.zedsecure.core.LogSource
import dev.cluvex.zedsecure.domain.config.AetherCommand
import dev.cluvex.zedsecure.domain.config.AetherProfile
import dev.cluvex.zedsecure.platform.currentTimeMillis
import dev.cluvex.zedsecure.scan.ScanBackend
import kotlin.concurrent.Volatile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

internal object IosScanBackend : ScanBackend {
    override fun start(configJson: String): Long {
        val handle = IosApp.host.scanStart(configJson)
        if (handle == 0L) error(IosApp.host.scanError().ifBlank { "the scanner could not start" })
        return handle
    }

    override fun poll(handle: Long, waitMs: Int): String? = IosApp.host.scanPoll(handle, waitMs)

    override fun stop(handle: Long) = IosApp.host.scanStop(handle)

    override fun free(handle: Long) = IosApp.host.scanFree(handle)

    override fun countryGroups(geoipPath: String, codes: String): String? =
        runCatching { IosApp.host.scanCountryGroups(geoipPath, codes) }.getOrNull()
}

internal class IosAetherTools(private val directory: String) : AetherTools {
    override val supported: Boolean
        get() = runCatching { IosApp.host.aetherAvailable() }.getOrDefault(false)

    override fun identities(): List<AetherIdentity> = AetherKeys.ALL_FILES.mapNotNull { name ->
        IosFiles.readText("$directory/$name")?.let { AetherKeys.parseIdentity(name, it) }
    }

    override suspend fun register(profile: AetherProfile, api: AetherApi, onLine: (String) -> Unit): Result<Unit> =
        withContext(Dispatchers.Default) {
            runCatching {
                val renewal = "${directory.substringBeforeLast('/')}/aether-renewal"
                IosFiles.delete(renewal)
                IosFiles.mkdirs(renewal)
                try {
                    val arguments = listOf("--config", "$renewal/${AetherKeys.WIREGUARD}") + AetherKeys.arguments(profile, api)
                    var registered = false
                    run(arguments, REGISTER_MS) { line ->
                        onLine(line)
                        if (AetherKeys.isRegistered(line)) registered = true
                        false
                    }
                    val wanted = AetherKeys.filesOf(profile.protocol)
                    val readable = wanted.all { name ->
                        IosFiles.readText("$renewal/$name")?.let { AetherKeys.parseIdentity(name, it) } != null
                    }
                    if (!readable) error(if (registered) "the new keys could not be read" else "no keys were registered")
                    IosFiles.mkdirs(directory)
                    wanted.forEach { name -> IosFiles.move("$renewal/$name", "$directory/$name") }
                    Unit
                } finally {
                    IosFiles.delete(renewal)
                }
            }
        }

    override suspend fun scan(profile: AetherProfile, onLine: (String) -> Unit): Result<AetherScanResult> =
        withContext(Dispatchers.Default) {
            runCatching {
                IosFiles.mkdirs(directory)
                val state = AetherScanLines.State(profile.protocol, exitRuled = profile.exitLoc.isNotBlank())
                val arguments = AetherCommand.build(
                    profile.copy(command = ""),
                    bindPort = 0,
                    configPath = "$directory/${AetherKeys.WIREGUARD}",
                    scan = true,
                )
                run(arguments, SCAN_MS) { line ->
                    onLine(line)
                    state.feed(line)
                }
                state.result ?: error("no endpoint found")
            }
        }

    private class Lines(private val onLine: (String) -> Boolean) : IosTextCallback {
        @Volatile
        var finished = false
            private set

        override fun done(text: String?) {
            val raw = text?.trimEnd() ?: return
            if (raw.isBlank() || finished) return
            val (level, message) = AetherLogLine.parse(raw)
            LogBus.log(LogSource.Aether, level, message)
            if (onLine(message)) finished = true
        }
    }

    private suspend fun run(arguments: List<String>, timeoutMs: Long, onLine: (String) -> Boolean) {
        val lines = Lines(onLine)
        val list = JsonArray(arguments.map { JsonPrimitive(it) }).toString()
        val started = reply(IosApp.host.aetherStart(list, lines))
        if (started?.get("ok")?.jsonPrimitive?.booleanOrNull != true) {
            error(started?.get("error")?.jsonPrimitive?.content ?: "the Aether core is not available")
        }
        val job = started?.get("job")?.jsonPrimitive?.longOrNull ?: error("the Aether core gave no job")
        try {
            val deadline = currentTimeMillis() + timeoutMs
            while (!lines.finished && currentTimeMillis() < deadline) {
                val status = reply(IosApp.host.aetherPoll(job))
                if (status?.get("state")?.jsonPrimitive?.content == "done") {
                    delay(300)
                    ((status?.get("result") as? JsonObject)?.get("error") as? JsonPrimitive)?.content?.let { lines.done("Error: $it") }
                    break
                }
                delay(200)
            }
        } finally {
            IosApp.host.aetherStop(job)
        }
    }

    private fun reply(text: String): JsonObject? = runCatching { Json.parseToJsonElement(text) as? JsonObject }.getOrNull()

    private companion object {
        const val REGISTER_MS = 4 * 60_000L
        const val SCAN_MS = 8 * 60_000L
    }
}
