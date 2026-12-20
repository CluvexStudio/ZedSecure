package dev.cluvex.zedsecure.desktop.platform

import dev.cluvex.zedsecure.core.LogBus
import dev.cluvex.zedsecure.desktop.DesktopRendering
import dev.cluvex.zedsecure.desktop.core.LinuxBroker
import dev.cluvex.zedsecure.desktop.core.Os
import dev.cluvex.zedsecure.ui.platform.AdminAccess
import dev.cluvex.zedsecure.ui.platform.AutomaticRendering
import dev.cluvex.zedsecure.ui.platform.FilePick
import dev.cluvex.zedsecure.ui.platform.Platform
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import java.awt.Desktop
import java.awt.Toolkit
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.StringSelection
import java.io.File
import java.net.URI
import javax.swing.JFileChooser

object DesktopPlatform : Platform {
    override val supportsSystemProxy: Boolean get() = true
    override val supportsSniSpoof: Boolean get() = false
    override val automaticRendering: AutomaticRendering get() = DesktopRendering.automatic
    override val supportsTun: Boolean get() = dev.cluvex.zedsecure.desktop.core.TunMode.supported()
    override val choosesTunEngine: Boolean get() = Os.current == Os.WINDOWS || Os.current == Os.MACOS

    override val isMac: Boolean get() = Os.current == Os.MACOS
    override val geoAssets: dev.cluvex.zedsecure.data.assets.GeoAssets get() = dev.cluvex.zedsecure.desktop.core.DesktopGeoAssets

    private val scanner by lazy {
        dev.cluvex.zedsecure.scan.NativeScanBackend.create(
            load = {
                val lib = dev.cluvex.zedsecure.desktop.core.BundledBinary.extract(
                    java.io.File(DesktopVpn.work, "scan").apply { mkdirs() },
                    if (Os.current == Os.MACOS) "libzedscan.dylib" else "libzedscan.so",
                    "zedscan.dll",
                ) ?: error("zedscan is not bundled")
                System.load(lib.absolutePath)
            },
            protector = null,
        )
    }

    override val dnsScanner: dev.cluvex.zedsecure.scan.ScanBackend? get() = scanner

    private val aether by lazy {
        val work = dev.cluvex.zedsecure.desktop.core.PrivateDirs.work
        dev.cluvex.zedsecure.core.JvmAetherTools(
            binary = { dev.cluvex.zedsecure.desktop.core.BundledBinary.extract(work, "aether", "aether.exe") },
            directory = java.io.File(work, "aether"),
        )
    }

    override val aetherTools: dev.cluvex.zedsecure.core.AetherTools get() = aether

    override fun systemDnsServers(): List<String> = runCatching {
        if (Os.current != Os.LINUX) return@runCatching emptyList()
        listOf("/run/systemd/resolve/resolv.conf", "/etc/resolv.conf")
            .map { java.io.File(it) }
            .filter { it.isFile }
            .flatMap { f -> runCatching { f.readLines() }.getOrDefault(emptyList()) }
            .map { it.trim() }
            .filter { it.startsWith("nameserver") }
            .mapNotNull { it.split(Regex("\\s+")).getOrNull(1)?.substringBefore('%') }
            .filter { !it.startsWith("127.") && it != "::1" }
            .distinct()
    }.getOrDefault(emptyList())

    override val geoipFile: String?
        get() = java.io.File(dev.cluvex.zedsecure.desktop.core.DesktopGeoAssets.dir, "geoip.dat").takeIf { it.isFile && it.length() > 0 }?.absolutePath
    override val adminAccess: AdminAccess?
        get() = if (Os.current == Os.LINUX) LinuxAdminAccess else null

    private object LinuxAdminAccess : AdminAccess {
        override val remembered: Boolean get() = LinuxBroker.isRemembered

        override fun setRemembered(on: Boolean): Result<Unit> = if (on) {
            if (LinuxBroker.ensure(DesktopVpn.work, AdminPassword::ask)) {
                if (LinuxBroker.isRemembered && LinuxBroker.method == LinuxBroker.Method.Remembered) Result.success(Unit)
                else LinuxBroker.remember()
            } else {
                Result.failure(IllegalStateException("administrator rights were not granted"))
            }
        } else {
            LinuxBroker.forget(DesktopVpn.work, AdminPassword::ask)
        }
    }

    override fun copyToClipboard(text: String) {
        runCatching {
            Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(text), null)
        }
    }

    override fun readClipboard(): String? = runCatching {
        Toolkit.getDefaultToolkit().systemClipboard.getData(DataFlavor.stringFlavor) as? String
    }.getOrNull()

    override fun shareText(text: String) {
        copyToClipboard(text)
        LogBus.append("I/Share copied to clipboard")
    }

    override fun openUri(url: String) {
        runCatching {
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                Desktop.getDesktop().browse(URI(url))
            }
        }
    }

    override fun lanIpv4Addresses(): List<String> = dev.cluvex.zedsecure.platform.LanAddresses.ipv4()

    override fun liveStats(): dev.cluvex.zedsecure.ui.platform.LiveStats = DesktopMonitor.sample()

    override fun cryptoAcceleration(): String = DesktopMonitor.cryptoAcceleration()

    override val isComputer: Boolean get() = true

    override fun canInstallUpdate(info: dev.cluvex.zedsecure.data.update.UpdateInfo): Boolean = WindowsUpdater.supports(info)

    override suspend fun installUpdate(
        info: dev.cluvex.zedsecure.data.update.UpdateInfo,
        progress: (Float) -> Unit,
    ): Result<Unit> = WindowsUpdater.install(info, progress)

    override fun toast(message: String) {
        LogBus.append("I/$message")
    }

    override fun shareFiles(files: List<Pair<String, ByteArray>>) {
        if (files.isEmpty()) return
        val named = uniqueNames(files.map { (name, bytes) -> dev.cluvex.zedsecure.crypto.zsxFileName(name) to bytes })
        val home = File(System.getProperty("user.home"))
        if (named.size == 1) {
            val (name, bytes) = named.first()
            val chooser = JFileChooser().apply { dialogTitle = "Save"; selectedFile = File(home, name) }
            if (chooser.showSaveDialog(null) != JFileChooser.APPROVE_OPTION) return
            runCatching { chooser.selectedFile.writeBytes(bytes) }.onFailure { toast(it.message ?: "Could not save") }
            return
        }
        val chooser = JFileChooser().apply {
            dialogTitle = "Save ${named.size} files"
            fileSelectionMode = JFileChooser.DIRECTORIES_ONLY
            currentDirectory = home
        }
        if (chooser.showSaveDialog(null) != JFileChooser.APPROVE_OPTION) return
        val dir = chooser.selectedFile
        val failed = named.count { (name, bytes) -> runCatching { File(dir, name).writeBytes(bytes) }.isFailure }
        if (failed > 0) toast("Could not save $failed of ${named.size} files")
    }

    override fun saveFile(name: String, mime: String, bytes: ByteArray) {
        val chooser = JFileChooser().apply {
            dialogTitle = "Save"
            selectedFile = File(System.getProperty("user.home"), name)
        }
        if (chooser.showSaveDialog(null) != JFileChooser.APPROVE_OPTION) return
        runCatching { chooser.selectedFile.writeBytes(bytes) }.onFailure { toast(it.message ?: "Could not save") }
    }

    internal fun uniqueNames(files: List<Pair<String, ByteArray>>): List<Pair<String, ByteArray>> {
        val used = mutableSetOf<String>()
        return files.map { (name, bytes) ->
            val stem = name.removeSuffix(".zsx")
            var candidate = name
            var n = 2
            while (!used.add(candidate)) candidate = "$stem-${n++}.zsx"
            candidate to bytes
        }
    }

    override val supportsPerAppProxy: Boolean get() = dev.cluvex.zedsecure.desktop.core.PerAppTun.supported()

    override fun installedApps(): List<dev.cluvex.zedsecure.ui.platform.InstalledApp> = DesktopApps.list()

    override fun appIcon(packageName: String): ByteArray? = DesktopApps.icon(packageName)

    override suspend fun pickProgram(): String? = withContext(Dispatchers.IO) {
        val chooser = JFileChooser()
        if (Os.current == Os.WINDOWS) {
            chooser.fileFilter = javax.swing.filechooser.FileNameExtensionFilter("Programs (*.exe)", "exe")
        }
        if (chooser.showOpenDialog(null) != JFileChooser.APPROVE_OPTION) return@withContext null
        chooser.selectedFile?.takeIf { it.isFile }?.let(DesktopApps::programFor)
    }

    private val drops = MutableStateFlow<List<FilePick>>(emptyList())

    override val droppedFiles: StateFlow<List<FilePick>> get() = drops

    override fun takeDroppedFiles(): List<FilePick> = drops.getAndUpdate { emptyList() }

    fun acceptDropped(paths: List<String>) {
        val picks = paths.mapNotNull { path ->
            val file = runCatching { if (path.startsWith("file:")) File(URI(path)) else File(path) }.getOrNull()
                ?.takeIf { it.isFile && it.length() in 1..MAX_DROPPED_BYTES }
                ?: return@mapNotNull null
            runCatching { FilePick(file.name, file.readBytes()) }.getOrNull()
        }
        if (picks.isNotEmpty()) drops.update { it + picks }
    }

    private const val MAX_DROPPED_BYTES = 64L * 1024 * 1024

    override suspend fun pickFileBytes(): FilePick? = withContext(Dispatchers.IO) {
        val chooser = JFileChooser()
        if (chooser.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) {
            val f = chooser.selectedFile
            runCatching { FilePick(f.name, f.readBytes()) }.getOrNull()
        } else {
            null
        }
    }
}
