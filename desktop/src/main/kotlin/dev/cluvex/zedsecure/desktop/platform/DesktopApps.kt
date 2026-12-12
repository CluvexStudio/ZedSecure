package dev.cluvex.zedsecure.desktop.platform

import dev.cluvex.zedsecure.desktop.core.Os
import dev.cluvex.zedsecure.ui.platform.InstalledApp
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import javax.imageio.ImageIO
import javax.swing.filechooser.FileSystemView

object DesktopApps {
    private class Entry(val path: String, val label: String, val icon: String?, val system: Boolean)

    @Volatile private var iconNames: Map<String, String> = emptyMap()
    private val icons = ConcurrentHashMap<String, ByteArray>()
    private val missing = ConcurrentHashMap.newKeySet<String>()

    fun list(): List<InstalledApp> {
        val entries = runCatching {
            when (Os.current) {
                Os.LINUX -> linuxEntries()
                Os.WINDOWS -> windowsEntries()
                else -> emptyList()
            }
        }.getOrDefault(emptyList())
        iconNames = entries.mapNotNull { entry -> entry.icon?.let { entry.path to it } }.toMap()
        return entries.map { InstalledApp(packageName = it.path, label = it.label, isSystem = it.system) }
    }

    fun icon(path: String): ByteArray? {
        icons[path]?.let { return it }
        if (path in missing) return null
        val bytes = runCatching {
            when (Os.current) {
                Os.WINDOWS -> windowsIcon(path)
                Os.LINUX -> linuxIcon(iconNames[path])
                else -> null
            }
        }.getOrNull()
        if (bytes == null) missing += path else icons[path] = bytes
        return bytes
    }

    fun programFor(file: File): String = when (Os.current) {
        Os.LINUX -> realProgram(file.absolutePath)
        else -> runCatching { file.canonicalPath }.getOrDefault(file.absolutePath)
    }

    private fun linuxEntries(): List<Entry> {
        val home = System.getProperty("user.home").orEmpty()
        val dataHome = System.getenv("XDG_DATA_HOME")?.takeIf { it.isNotBlank() } ?: "$home/.local/share"
        val dataDirs = (System.getenv("XDG_DATA_DIRS")?.takeIf { it.isNotBlank() } ?: "/usr/local/share:/usr/share")
            .split(':').filter { it.isNotBlank() }
        val roots = (
            listOf(dataHome) + dataDirs +
                listOf("/var/lib/flatpak/exports/share", "$home/.local/share/flatpak/exports/share", "/var/lib/snapd/desktop")
            ).distinct()
        val apps = LinkedHashMap<String, Entry>()
        roots.forEach { root ->
            File(root, "applications").takeIf { it.isDirectory }
                ?.walkTopDown()?.maxDepth(3)
                ?.filter { it.isFile && it.name.endsWith(".desktop") }
                ?.forEach { file -> desktopEntry(file)?.let { apps.putIfAbsent(it.path, it) } }
        }
        runningPrograms().filter { it !in apps }.forEach { path ->
            apps[path] = Entry(path, File(path).name, null, system = true)
        }
        return apps.values.toList()
    }

    private fun desktopEntry(file: File): Entry? {
        val keys = HashMap<String, String>()
        var inEntry = false
        runCatching { file.readLines() }.getOrNull()?.forEach { raw ->
            val line = raw.trim()
            if (line.startsWith("[")) {
                inEntry = line == "[Desktop Entry]"
            } else if (inEntry && !line.startsWith("#")) {
                val eq = line.indexOf('=')
                if (eq > 0) keys.putIfAbsent(line.substring(0, eq).trim(), line.substring(eq + 1).trim())
            }
        } ?: return null
        if (keys["Type"] != "Application" || keys["NoDisplay"] == "true" || keys["Hidden"] == "true") return null
        val language = Locale.getDefault().language
        val label = keys["Name[$language]"]?.takeIf { it.isNotBlank() } ?: keys["Name"]?.takeIf { it.isNotBlank() } ?: return null
        val program = keys["Exec"]?.let(::programOf) ?: return null
        return Entry(program, label, keys["Icon"]?.takeIf { it.isNotBlank() }, system = false)
    }

    private fun programOf(exec: String): String? {
        val words = splitExec(exec).filterNot { it.startsWith("%") }
        var index = 0
        if (words.getOrNull(index)?.substringAfterLast('/') == "env") index++
        while (index < words.size && '=' in words[index] && !words[index].startsWith("/")) index++
        val command = words.getOrNull(index) ?: return null
        if (command.substringAfterLast('/') == "flatpak") {
            val inner = words.drop(index + 1).firstOrNull { it.startsWith("--command=") }?.substringAfter('=')?.trim()
            return inner?.takeIf { it.isNotBlank() && '/' !in it }?.let { "/app/bin/$it" }
        }
        val resolved = if ('/' in command) File(command) else which(command) ?: return null
        if (!resolved.exists()) return null
        return realProgram(resolved.absolutePath)
    }

    private fun splitExec(exec: String): List<String> {
        val out = mutableListOf<String>()
        val word = StringBuilder()
        var quoted = false
        var escaped = false
        for (c in exec) {
            if (escaped) {
                word.append(c)
                escaped = false
            } else if (c == '\\') {
                escaped = true
            } else if (c == '"') {
                quoted = !quoted
            } else if (c.isWhitespace() && !quoted) {
                if (word.isNotEmpty()) {
                    out += word.toString()
                    word.clear()
                }
            } else {
                word.append(c)
            }
        }
        if (word.isNotEmpty()) out += word.toString()
        return out
    }

    private fun which(command: String): File? =
        System.getenv("PATH").orEmpty().split(':').filter { it.isNotBlank() }
            .map { File(it, command) }.firstOrNull { it.isFile && it.canExecute() }

    private fun realProgram(path: String): String {
        val file = File(path)
        if (path.startsWith("/snap/bin/") || path.startsWith("/app/")) return path
        val real = runCatching { file.canonicalFile }.getOrDefault(file)
        if (!startsWith(real, "#!")) return real.path
        val dir = real.parentFile ?: return real.path
        if (dir.path in GENERIC_BIN) return real.path
        val stem = real.name.lowercase()
        val binary = dir.listFiles().orEmpty()
            .filter { it.isFile && it.canExecute() && startsWith(it, ELF) }
            .sortedBy { it.name.length }
            .firstOrNull { candidate ->
                val name = candidate.name.lowercase()
                stem == name || stem.endsWith(name) || stem.startsWith(name) || name.startsWith(stem)
            }
        return (binary ?: real).path
    }

    private fun startsWith(file: File, magic: String): Boolean = runCatching {
        file.inputStream().use { input ->
            val head = ByteArray(magic.length)
            input.read(head) == magic.length && String(head, Charsets.ISO_8859_1) == magic
        }
    }.getOrDefault(false)

    private fun windowsEntries(): List<Entry> {
        val view = FileSystemView.getFileSystemView()
        val roots = listOfNotNull(System.getenv("ProgramData"), System.getenv("APPDATA"))
            .map { File(it, "Microsoft\\Windows\\Start Menu\\Programs") }
        val apps = LinkedHashMap<String, Entry>()
        roots.filter { it.isDirectory }.forEach { root ->
            root.walkTopDown().maxDepth(4)
                .filter { it.isFile && it.name.endsWith(".lnk", ignoreCase = true) }
                .forEach { link ->
                    val target = runCatching { view.getLinkLocation(link) }.getOrNull() ?: return@forEach
                    if (!target.isFile || !target.name.endsWith(".exe", ignoreCase = true)) return@forEach
                    val label = link.name.dropLast(4)
                    if (UNINSTALL.containsMatchIn(label) || UNINSTALL.containsMatchIn(target.name)) return@forEach
                    apps.putIfAbsent(target.absolutePath.lowercase(), Entry(target.absolutePath, label, null, system = false))
                }
        }
        val windows = (System.getenv("SystemRoot") ?: "C:\\Windows").lowercase()
        runningPrograms().filter { it.endsWith(".exe", ignoreCase = true) }.forEach { path ->
            apps.putIfAbsent(path.lowercase(), Entry(path, File(path).nameWithoutExtension, null, system = path.lowercase().startsWith(windows)))
        }
        return apps.values.toList()
    }

    private fun runningPrograms(): List<String> {
        val me = System.getProperty("user.name").orEmpty()
        return runCatching {
            ProcessHandle.allProcesses().toList().mapNotNull { process ->
                val info = process.info()
                val owner = info.user().orElse("").substringAfterLast('\\')
                if (owner != me) null else info.command().orElse(null)?.takeIf { it.isNotBlank() && File(it).isAbsolute }
            }.distinct()
        }.getOrDefault(emptyList())
    }

    private fun windowsIcon(path: String): ByteArray? {
        val icon = FileSystemView.getFileSystemView().getSystemIcon(File(path), 32, 32) ?: return null
        if (icon.iconWidth <= 0 || icon.iconHeight <= 0) return null
        val image = BufferedImage(icon.iconWidth, icon.iconHeight, BufferedImage.TYPE_INT_ARGB)
        val graphics = image.createGraphics()
        try {
            icon.paintIcon(null, graphics, 0, 0)
        } finally {
            graphics.dispose()
        }
        return ByteArrayOutputStream().use { out ->
            ImageIO.write(image, "png", out)
            out.toByteArray()
        }
    }

    private fun linuxIcon(name: String?): ByteArray? {
        if (name.isNullOrBlank()) return null
        if (name.startsWith("/")) return File(name).takeIf { it.isFile && it.name.endsWith(".png", ignoreCase = true) }?.readBytes()
        val home = System.getProperty("user.home").orEmpty()
        val bases = listOf(
            "$home/.local/share/icons", "$home/.icons", "/usr/local/share/icons", "/usr/share/icons",
            "/var/lib/flatpak/exports/share/icons", "$home/.local/share/flatpak/exports/share/icons",
        )
        bases.forEach { base ->
            ICON_SIZES.forEach { size ->
                File(base, "hicolor/$size/apps/$name.png").takeIf { it.isFile }?.let { return it.readBytes() }
            }
        }
        return File("/usr/share/pixmaps/$name.png").takeIf { it.isFile }?.readBytes()
    }

    private const val ELF = "\u007FELF"
    private val GENERIC_BIN = setOf("/usr/bin", "/bin", "/usr/local/bin", "/usr/sbin", "/sbin", "/usr/games")
    private val ICON_SIZES = listOf("64x64", "48x48", "96x96", "128x128", "256x256", "32x32")
    private val UNINSTALL = Regex("""(?i)\bunins|uninstall""")
}
