package dev.cluvex.zedsecure.ui.platform

import androidx.compose.runtime.staticCompositionLocalOf
import dev.cluvex.zedsecure.data.assets.GeoAssets
import dev.cluvex.zedsecure.data.update.Distribution
import dev.cluvex.zedsecure.data.update.GitHubReleases

data class LiveStats(

    val cpuPercent: Float? = null,

    val coreCount: Int = 1,

    val memoryBytes: Long? = null,

    val threads: Int? = null,

    val tempC: Float? = null,

    val thermalHeadroom: Float? = null,

    val batteryPercent: Int? = null,
    val charging: Boolean = false,

    val currentMilliAmps: Int? = null,

    val thermalStatus: Int? = null,

    val processUptimeMs: Long? = null,
)

interface Platform {
    fun copyToClipboard(text: String)
    fun readClipboard(): String?
    fun shareText(text: String)
    fun openUri(url: String)

    fun toast(message: String)

    fun shareFiles(files: List<Pair<String, ByteArray>>) {}

    fun saveFile(name: String, mime: String, bytes: ByteArray) {}

    fun liveStats(): LiveStats = LiveStats()

    val isComputer: Boolean get() = false

    fun cryptoAcceleration(): String = ""

    fun installedApps(): List<InstalledApp> = emptyList()

    fun appIcon(packageName: String): ByteArray? = null

    fun scanQrCode(onResult: (String?) -> Unit) { onResult(null) }

    fun scanQrFromImage(onResult: (String?) -> Unit) { onResult(null) }

    val supportsQrScan: Boolean get() = false

    val supportsSystemProxy: Boolean get() = false

    val supportsSniSpoof: Boolean get() = true

    val supportsTun: Boolean get() = true

    val choosesTunEngine: Boolean get() = true

    val isMac: Boolean get() = false

    val supportsNetworkTypeRules: Boolean get() = false

    val automaticRendering: AutomaticRendering? get() = null

    fun lanIpv4Addresses(): List<String> = emptyList()

    val supportsPerAppProxy: Boolean get() = false

    val adminAccess: AdminAccess? get() = null

    val supportsDynamicColor: Boolean get() = false

    val hasStatusNotification: Boolean get() = false

    val simCountry: String? get() = null

    val mobileNetworkCountry: String? get() = null

    val geoAssets: GeoAssets? get() = null

    suspend fun pickFileBytes(): FilePick? = null

    val droppedFiles: kotlinx.coroutines.flow.StateFlow<List<FilePick>> get() = noDrops

    fun takeDroppedFiles(): List<FilePick> = emptyList()

    suspend fun pickProgram(): String? = null

    val dnsScanner: dev.cluvex.zedsecure.scan.ScanBackend? get() = null

    val rootScanner: dev.cluvex.zedsecure.scan.ScanBackend? get() = null

    fun hasRoot(): Boolean = false

    val tunnelTester: dev.cluvex.zedsecure.scan.TunnelTester? get() = null

    val aetherTools: dev.cluvex.zedsecure.core.AetherTools? get() = null

    fun systemDnsServers(): List<String> = emptyList()

    fun otherVpnActive(): Boolean = false

    val networkLabel: String? get() = null

    val geoipFile: String? get() = null

    val isIgnoringBatteryOptimizations: Boolean get() = true

    val supportsBatteryOptimization: Boolean get() = false

    fun openBatteryOptimizationSettings() {}

    val distribution: Distribution get() = Distribution.GitHub

    val deviceAbis: List<String> get() = emptyList()

    fun canInstallUpdate(info: dev.cluvex.zedsecure.data.update.UpdateInfo): Boolean = false

    suspend fun installUpdate(info: dev.cluvex.zedsecure.data.update.UpdateInfo, progress: (Float) -> Unit): Result<Unit> =
        Result.failure(UnsupportedOperationException("updates install from the store on this platform"))

    fun openStorePage() {
        openUri(
            if (distribution == Distribution.PlayStore) dev.cluvex.zedsecure.data.update.PlayStore.WEB_URL
            else GitHubReleases.PROJECT_URL,
        )
    }
}

enum class AutomaticRendering { Gpu, SoftwareWindows, SoftwareNvidiaWayland }

interface AdminAccess {
    val remembered: Boolean

    fun setRemembered(on: Boolean): Result<Unit>
}

data class FilePick(val name: String, val bytes: ByteArray)

private val noDrops = kotlinx.coroutines.flow.MutableStateFlow<List<FilePick>>(emptyList())

data class InstalledApp(
    val packageName: String,
    val label: String,
    val isSystem: Boolean,
    val iconPng: ByteArray? = null,
)

val LocalPlatform = staticCompositionLocalOf<Platform> {
    error("LocalPlatform not provided — wrap the UI in a Platform provider")
}
