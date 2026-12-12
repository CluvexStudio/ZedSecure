package dev.cluvex.zedsecure.desktop.core

import java.io.File
import java.io.IOException
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes
import java.nio.file.attribute.PosixFileAttributes
import java.nio.file.attribute.PosixFilePermissions
import java.util.concurrent.TimeUnit

object PrivateDirs {
    private const val NAME = "zedsecure"
    private const val ROOM_FOR_ENGINES = 400L shl 20
    private const val PROBE_WAIT_SEC = 5L
    private val OWNER_ONLY = PosixFilePermissions.fromString("rwx------")

    val work: File by lazy { open() }

    private val myUid: Any? by lazy {
        uidOf(File("/proc/self").toPath()) ?: uidOf(File(System.getProperty("user.home").orEmpty()).toPath())
    }

    private fun open(): File {
        val temp = File(System.getProperty("java.io.tmpdir"), NAME)
        return when (Os.current) {
            Os.WINDOWS -> temp.apply { mkdirs() }
            Os.LINUX -> pick(linuxPlaces()) ?: throwaway()
            else -> temp.takeIf(::claim) ?: throwaway()
        }
    }

    internal fun linuxPlaces(
        env: Map<String, String> = System.getenv(),
        home: String = System.getProperty("user.home").orEmpty(),
    ): List<File> {
        val cache = env["XDG_CACHE_HOME"]?.takeIf { it.startsWith("/") } ?: "$home/.cache"
        val runtime = env["XDG_RUNTIME_DIR"]?.takeIf { it.startsWith("/") }
        return listOfNotNull(File(cache, "$NAME/run"), runtime?.let { File(it, NAME) })
    }

    internal fun pick(places: List<File>, room: Long = ROOM_FOR_ENGINES): File? {
        var crowded: File? = null
        for (place in places) {
            if (!claim(place) || !runsPrograms(place)) continue
            if (place.usableSpace >= room) return place
            if (crowded == null) crowded = place
        }
        return crowded
    }

    internal fun claim(dir: File): Boolean = runCatching {
        val path = dir.toPath()
        if (!Files.exists(path, LinkOption.NOFOLLOW_LINKS)) {
            dir.parentFile?.mkdirs()
            Files.createDirectory(path, PosixFilePermissions.asFileAttribute(OWNER_ONLY))
        }
        if (!isMine(path)) return false
        if (Files.getPosixFilePermissions(path, LinkOption.NOFOLLOW_LINKS) != OWNER_ONLY) {
            Files.setPosixFilePermissions(path, OWNER_ONLY)
        }
        true
    }.getOrDefault(false)

    fun hideFromOthers(dir: File) {
        if (Os.current == Os.WINDOWS) return
        runCatching { Files.setPosixFilePermissions(dir.toPath(), OWNER_ONLY) }
    }

    fun dropSharedLeftover(old: File = File(System.getProperty("java.io.tmpdir"), NAME)) {
        if (Os.current != Os.LINUX || old.absoluteFile == work.absoluteFile) return
        runCatching { if (isMine(old.toPath())) wipe(old.toPath()) }
    }

    private fun isMine(path: Path): Boolean {
        val uid = myUid ?: return false
        val attributes = runCatching {
            Files.readAttributes(path, PosixFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
        }.getOrNull() ?: return false
        return attributes.isDirectory && uidOf(path, LinkOption.NOFOLLOW_LINKS) == uid
    }

    private fun uidOf(path: Path, vararg options: LinkOption): Any? =
        runCatching { Files.getAttribute(path, "unix:uid", *options) }.getOrNull()

    private fun runsPrograms(dir: File): Boolean {
        val probe = runCatching { File.createTempFile("probe-", ".sh", dir) }.getOrNull() ?: return false
        return try {
            probe.writeText("#!/bin/sh\nexit 0\n")
            probe.setExecutable(true)
            val process = ProcessBuilder(probe.absolutePath).start()
            process.waitFor(PROBE_WAIT_SEC, TimeUnit.SECONDS) && process.exitValue() == 0
        } catch (_: IOException) {
            false
        } finally {
            probe.delete()
        }
    }

    private fun throwaway(): File {
        val dir = Files.createTempDirectory("$NAME-").toFile()
        hideFromOthers(dir)
        Runtime.getRuntime().addShutdownHook(Thread { runCatching { wipe(dir.toPath()) } })
        return dir
    }

    internal fun wipe(root: Path) {
        Files.walkFileTree(
            root,
            object : SimpleFileVisitor<Path>() {
                override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                    runCatching { Files.delete(file) }
                    return FileVisitResult.CONTINUE
                }

                override fun visitFileFailed(file: Path, exc: IOException): FileVisitResult = FileVisitResult.CONTINUE

                override fun postVisitDirectory(dir: Path, exc: IOException?): FileVisitResult {
                    runCatching { Files.delete(dir) }
                    return FileVisitResult.CONTINUE
                }
            },
        )
    }
}
