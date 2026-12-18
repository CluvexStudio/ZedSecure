package dev.cluvex.zedsecure.ios

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.window.ComposeUIViewController
import dev.cluvex.zedsecure.core.CoreProbe
import dev.cluvex.zedsecure.core.DeepLinkBus
import dev.cluvex.zedsecure.core.SshHostKeys
import dev.cluvex.zedsecure.core.VaultImportBus
import dev.cluvex.zedsecure.core.VpnManager
import dev.cluvex.zedsecure.crypto.ZsxLegacyException
import dev.cluvex.zedsecure.data.assets.GeoAutoFetch
import dev.cluvex.zedsecure.data.config.ConfigRepository
import dev.cluvex.zedsecure.data.config.SubscriptionAutoUpdate
import dev.cluvex.zedsecure.data.net.PingService
import dev.cluvex.zedsecure.domain.config.DeepLinkParser
import dev.cluvex.zedsecure.domain.config.RoutingMigration
import dev.cluvex.zedsecure.domain.config.XrayJsonBuilder
import dev.cluvex.zedsecure.domain.model.AppLanguage
import dev.cluvex.zedsecure.domain.model.ThemeMode
import dev.cluvex.zedsecure.platform.AppInfo
import dev.cluvex.zedsecure.platform.IosHttp
import dev.cluvex.zedsecure.platform.IosLocale
import dev.cluvex.zedsecure.platform.systemRegion
import dev.cluvex.zedsecure.shared.resources.Res
import dev.cluvex.zedsecure.shared.resources.config_invalid
import dev.cluvex.zedsecure.shared.resources.zsx_expired
import dev.cluvex.zedsecure.shared.resources.zsx_invalid
import dev.cluvex.zedsecure.shared.resources.zsx_legacy
import dev.cluvex.zedsecure.ui.MainScaffold
import dev.cluvex.zedsecure.ui.platform.LocalPlatform
import dev.cluvex.zedsecure.ui.servers.Ikev2CertBridge
import dev.cluvex.zedsecure.ui.theme.LocalMotionBudget
import dev.cluvex.zedsecure.ui.theme.MotionBudget
import dev.cluvex.zedsecure.ui.theme.ZedSecureTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.getString
import platform.Foundation.NSLocale
import platform.Foundation.NSUserDefaults
import platform.Foundation.preferredLanguages
import platform.UIKit.UIViewController
import kotlin.time.TimeSource

object IosApp {
    lateinit var host: IosHost
        private set
    lateinit var configRepository: ConfigRepository
        private set
    lateinit var settings: IosSettings
        private set

    val containerPath: String by lazy { host.containerPath().trimEnd('/') }

    private val background = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var started = false

    fun start(host: IosHost) {
        if (started) return
        started = true
        this.host = host
        AppInfo.versionName = host.appVersion()
        configRepository = ConfigRepository(IosKeyValueStore("configs"))
        settings = IosSettings(IosKeyValueStore("settings"))
        SshHostKeys.attach(IosKeyValueStore("ssh-keys"))
        IosLocale.languageTag = settings.settings.value.language.tag
        CoreProbe.measureDelay = { url -> liveDelay(url) }
        CoreProbe.measureOutboundDelay = { config, url -> runCatching { host.measureOutboundDelay(config, url) }.getOrDefault(-1L) }
        PingService.probeOptions = { XrayJsonBuilder.BuildOptions(useSystemCa = settings.settings.value.useSystemCa) }
        VpnManager.deviceVpnProbe = { runCatching { host.otherVpnActive() }.getOrDefault(false) }
        Ikev2CertBridge.systemEngineAvailable = { false }
        RoutingMigration.matchGeoSource(settings.settings.value, systemRegion())?.let { matched -> settings.update { matched } }
        GeoAutoFetch.start(background, IosGeoAssets, settings.settings)
        background.launch { GeoAutoFetch.ready.collect { IosVpn.reconnectIfRunning() } }
        background.launch {
            while (true) {
                runCatching { SubscriptionAutoUpdate.runDue(configRepository, settings.settings.value) }
                delay(15 * 60 * 1000L)
            }
        }
    }

    fun onTunnelStatus(status: Int, message: String?) = IosVpn.onStatus(status, message)

    fun onTunnelStats(totalUp: Long, totalDown: Long) = IosVpn.onStats(totalUp, totalDown)

    fun openLink(link: String): Boolean {
        val scheme = link.substringBefore(':').lowercase()
        if (scheme !in DeepLinkParser.SCHEMES) return false
        val request = DeepLinkParser.parse(link)
        if (request == null) {
            background.launch { host.toast(getString(Res.string.config_invalid)) }
        } else {
            DeepLinkBus.request(request)
        }
        return true
    }

    fun openLockedFile(path: String) {
        background.launch {
            val bytes = IosFiles.read(path) ?: return@launch
            val peeked = runCatching { configRepository.peekLocked(bytes) }
            val meta = peeked.getOrNull()
            when {
                meta == null -> host.toast(
                    getString(if (peeked.exceptionOrNull() is ZsxLegacyException) Res.string.zsx_legacy else Res.string.zsx_invalid),
                )
                meta.isExpired -> host.toast(getString(Res.string.zsx_expired))
                else -> VaultImportBus.request(bytes, meta)
            }
        }
    }

    private fun importLockedConfig() {
        background.launch {
            val pick = IosPlatform.pickFileBytes() ?: return@launch
            val peeked = runCatching { configRepository.peekLocked(pick.bytes) }
            val meta = peeked.getOrNull()
            when {
                meta == null -> host.toast(
                    getString(if (peeked.exceptionOrNull() is ZsxLegacyException) Res.string.zsx_legacy else Res.string.zsx_invalid),
                )
                meta.isExpired -> host.toast(getString(Res.string.zsx_expired))
                else -> VaultImportBus.request(pick.bytes, meta)
            }
        }
    }

    private fun liveDelay(url: String): Long {
        var best = -1L
        repeat(2) {
            val mark = TimeSource.Monotonic.markNow()
            val ok = runCatching {
                IosHttp.sendBlocking(IosHttp.request("GET", url, mapOf("User-Agent" to "ZedSecure"), null, 10_000)).code in 200..399
            }.getOrDefault(false)
            if (!ok) return best
            val elapsed = mark.elapsedNow().inWholeMilliseconds
            if (best < 0 || elapsed < best) best = elapsed
        }
        return best
    }

    @Composable
    internal fun Root() {
        val current by settings.settings.collectAsState()
        val dark = when (current.themeMode) {
            ThemeMode.System -> isSystemInDarkTheme()
            ThemeMode.Light -> false
            ThemeMode.Dark -> true
        }
        val tag = languageTagFor(current.language)
        IosLocale.languageTag = current.language.tag
        key(tag) {
            ZedSecureTheme(
                darkTheme = dark,
                dynamicColor = false,
                accentColor = current.accentColor,
                amoledBlack = current.amoledBlack,
                colorStyle = current.colorStyle,
                colorContrast = current.colorContrast,
                design = current.appDesign,
                bento = current.bento,
                glass = current.glass,
                noir = current.noir,
                reduceMotion = current.reduceMotion,
                animateColors = !current.reduceMotion,
                languageTag = tag,
                fontScale = current.uiFontScale.scale,
                font = current.uiFont,
                uiScale = current.uiScale,
            ) {
                val direction = if (tag in RTL) LayoutDirection.Rtl else LayoutDirection.Ltr
                CompositionLocalProvider(
                    LocalPlatform provides IosPlatform,
                    LocalMotionBudget provides MotionBudget.Full,
                    LocalLayoutDirection provides direction,
                ) {
                    MainScaffold(
                        settings = current,
                        configRepository = configRepository,
                        onToggleConnection = { IosVpn.toggle() },
                        onActiveServerChanged = { IosVpn.reconnectIfRunning() },
                        onImportZsx = { importLockedConfig() },
                        onUpdateSettings = { transform -> settings.update(transform) },
                        onLanguage = { language -> applyLanguage(language) },
                        appVersion = AppInfo.versionName,
                    )
                }
            }
        }
    }

    private fun applyLanguage(language: AppLanguage) {
        val defaults = NSUserDefaults.standardUserDefaults
        val tag = language.tag
        if (tag == null) defaults.removeObjectForKey(APPLE_LANGUAGES) else defaults.setObject(listOf(tag), forKey = APPLE_LANGUAGES)
        IosLocale.languageTag = tag
        settings.update { it.copy(language = language) }
    }

    private fun languageTagFor(language: AppLanguage): String =
        language.tag ?: (NSLocale.preferredLanguages.firstOrNull() as? String)?.substringBefore('-')
            ?.takeIf { system -> AppLanguage.entries.any { it.tag == system } } ?: "en"

    private val RTL = setOf("fa", "ar", "he", "ur")

    private const val APPLE_LANGUAGES = "AppleLanguages"
}

fun MainViewController(host: IosHost): UIViewController {
    IosApp.start(host)
    return ComposeUIViewController { IosApp.Root() }
}
