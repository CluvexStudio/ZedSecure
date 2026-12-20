package dev.cluvex.zedsecure.ios

import dev.cluvex.zedsecure.data.assets.GeoAssets
import dev.cluvex.zedsecure.data.update.Distribution
import dev.cluvex.zedsecure.data.update.GitHubReleases
import dev.cluvex.zedsecure.ui.platform.FilePick
import dev.cluvex.zedsecure.ui.platform.Platform
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import platform.Foundation.NSURL
import platform.UIKit.UIApplication
import platform.UIKit.UIPasteboard
import kotlin.coroutines.resume

object IosPlatform : Platform {
    override fun copyToClipboard(text: String) {
        UIPasteboard.generalPasteboard.string = text
    }

    override fun readClipboard(): String? = UIPasteboard.generalPasteboard.string

    override fun shareText(text: String) = IosApp.host.share(text)

    override fun openUri(url: String) {
        val target = NSURL.URLWithString(url) ?: return
        UIApplication.sharedApplication.openURL(target, options = emptyMap<Any?, Any>(), completionHandler = null)
    }

    override fun toast(message: String) = IosApp.host.toast(message)

    override fun shareFiles(files: List<Pair<String, ByteArray>>) {
        if (files.isEmpty()) return
        val dir = "${IosFiles.tempDir}/share"
        val paths = files.map { (name, bytes) ->
            val safe = name.replace('/', '_').ifBlank { "file" }
            "$dir/$safe".also { IosFiles.write(it, bytes) }
        }
        IosApp.host.shareFiles(paths)
    }

    override fun saveFile(name: String, mime: String, bytes: ByteArray) = shareFiles(listOf(name to bytes))

    override fun cryptoAcceleration(): String = runCatching { IosApp.host.cryptoAcceleration() }.getOrDefault("")

    override fun scanQrCode(onResult: (String?) -> Unit) = IosApp.host.scanQr(
        object : IosTextCallback {
            override fun done(text: String?) = onResult(text)
        },
    )

    override fun scanQrFromImage(onResult: (String?) -> Unit) = IosApp.host.pickQrImage(
        object : IosTextCallback {
            override fun done(text: String?) = onResult(text)
        },
    )

    override val supportsQrScan: Boolean get() = true

    override val supportsSniSpoof: Boolean get() = false

    override val choosesTunEngine: Boolean get() = false

    override val geoAssets: GeoAssets get() = IosGeoAssets

    override val geoipFile: String? get() = "${IosGeoAssets.dir}/${GeoAssets.GEOIP}".takeIf { IosFiles.exists(it) }

    override val dnsScanner: dev.cluvex.zedsecure.scan.ScanBackend?
        get() = IosScanBackend.takeIf { runCatching { IosApp.host.scannerAvailable() }.getOrDefault(false) }

    private val aether by lazy { IosAetherTools("${IosApp.containerPath}/aether") }

    override val aetherTools: dev.cluvex.zedsecure.core.AetherTools get() = aether

    override suspend fun pickFileBytes(): FilePick? {
        val picked = withContext(Dispatchers.Main) {
            suspendCancellableCoroutine<Pair<String, String>?> { continuation ->
                IosApp.host.pickFile(
                    object : IosFileCallback {
                        override fun done(name: String?, path: String?) {
                            if (continuation.isActive) continuation.resume(if (name != null && path != null) name to path else null)
                        }
                    },
                )
            }
        } ?: return null
        return withContext(Dispatchers.Default) {
            IosFiles.read(picked.second)?.let { FilePick(picked.first, it) }.also { IosFiles.delete(picked.second) }
        }
    }

    override fun otherVpnActive(): Boolean = runCatching { IosApp.host.otherVpnActive() }.getOrDefault(false)

    override val distribution: Distribution get() = Distribution.AppStore

    override fun openStorePage() = openUri(GitHubReleases.PROJECT_URL)
}
