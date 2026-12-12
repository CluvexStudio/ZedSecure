package dev.cluvex.zedsecure.data.assets

import dev.cluvex.zedsecure.platform.disconnectQuietly
import dev.cluvex.zedsecure.platform.platformHttpFailure
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import dev.cluvex.zedsecure.core.AppLog as Log
import dev.cluvex.zedsecure.core.VpnManager
import dev.cluvex.zedsecure.domain.model.ConnectionState
import dev.cluvex.zedsecure.domain.model.GeoFilesSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.URL

class GeoAssetsRepository(private val context: Context) : GeoAssets {
    val assetDir: File
        get() = File(context.filesDir, "assets").apply { if (!exists()) mkdirs() }

    private val origins get() = GeoOrigins(assetDir)

    private val prefs get() = context.getSharedPreferences(SEED_PREFS, Context.MODE_PRIVATE)

    private val bundledSource: GeoFilesSource? by lazy {
        val repo = runCatching { context.assets.open(BUNDLED_FROM).bufferedReader().use { it.readText().trim() } }.getOrNull()
        GeoFilesSource.entries.firstOrNull { it.repo == repo }
    }

    override val unmetered: Boolean
        get() {
            val connectivity = context.getSystemService(ConnectivityManager::class.java) ?: return false
            @Suppress("DEPRECATION")
            return connectivity.allNetworks.mapNotNull(connectivity::getNetworkCapabilities).any { network ->
                network.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN) &&
                    network.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                    network.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
            }
        }

    override fun allPresent(): Boolean = state().all { it.present }

    override fun state(): List<GeoAsset> = FILES.map { name ->
        val file = File(assetDir, name)
        val size = if (file.exists()) file.length() else 0L
        val seeded = prefs.getLong(seedSizeKey(name), -1L)
        GeoAsset(
            name = name,
            present = size > 0,
            sizeBytes = size,
            updatedAt = if (file.exists()) file.lastModified() else 0L,
            source = origins.sourceOf(name),
            imported = origins.isImported(name) || !origins.isKnown(name) && seeded > 0L && seeded != size,
        )
    }

    suspend fun seedBundled(installedAt: Long): Unit = withContext(Dispatchers.IO) {
        val updated = prefs.getLong(KEY_SEED_INSTALL, -1L) != installedAt
        for (name in FILES) {
            val size = File(assetDir, name).length()
            val ours = prefs.getLong(seedSizeKey(name), -1L) == size
            if (size <= 0L || updated && ours) copyBundled(name)
        }
        if (updated) prefs.edit().putLong(KEY_SEED_INSTALL, installedAt).apply()
    }

    override suspend fun installBundled(source: GeoFilesSource, names: List<String>): Boolean = withContext(Dispatchers.IO) {
        source == bundledSource && names.all(::copyBundled)
    }

    private fun copyBundled(name: String): Boolean = runCatching {
        val target = File(assetDir, name)
        val temp = File(assetDir, "$name.seed")
        context.assets.open(name).use { input ->
            temp.outputStream().use { output -> input.copyTo(output) }
        }
        if (temp.length() <= 0L) {
            temp.delete()
            error("bundled asset $name is empty")
        }
        if (target.exists()) target.delete()
        if (!temp.renameTo(target)) error("could not move seeded $name into place")
        prefs.edit().putLong(seedSizeKey(name), target.length()).apply()
        origins.downloaded(name, bundledSource)
        Log.i(TAG, "$name is the copy from inside the app")
    }.onFailure { Log.w(TAG, "seeding $name failed", it) }.isSuccess

    override suspend fun download(source: GeoFilesSource, names: List<String>): Boolean = withContext(Dispatchers.IO) {
        names.all { name ->
            runCatching {
                download("https://github.com/${source.repo}/releases/latest/download/$name", File(assetDir, name))
                origins.downloaded(name, source)
            }.onFailure { Log.w(TAG, "could not download $name from ${source.repo}", it) }.isSuccess
        }
    }

    override suspend fun importBytes(bytes: ByteArray, name: String): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val target = File(assetDir, name)
            target.outputStream().use { it.write(bytes) }
            origins.imported(name)
            target.length() > 0
        }.getOrDefault(false)
    }

    private fun download(url: String, target: File) {
        val socks = VpnManager.status.value.state
            .takeIf { it == ConnectionState.Connected }
            ?.let { VpnManager.activeSocksPort }
        if (socks != null) {
            val viaProxy = runCatching {
                download(url, target, Proxy(Proxy.Type.SOCKS, InetSocketAddress.createUnresolved(LOCALHOST, socks)))
            }
            if (viaProxy.isSuccess) return
            Log.w(TAG, "proxied geo download failed, retrying direct", viaProxy.exceptionOrNull())
        }
        download(url, target, Proxy.NO_PROXY)
    }

    private fun download(url: String, target: File, proxy: Proxy) {
        val connection = (URL(url).openConnection(proxy) as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 60_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "ZedSecure")
        }
        try {
            if (connection.responseCode !in 200..299) {
                throw IllegalStateException("HTTP ${connection.responseCode}")
            }

            val temp = File(target.parentFile, "${target.name}.part")
            connection.inputStream.use { input -> temp.outputStream().use { input.copyTo(it) } }
            val got = temp.length()
            val expected = connection.contentLengthLong
            if (got <= 0 || (expected > 0 && got != expected)) {
                temp.delete()
                throw IllegalStateException(if (got <= 0) "empty download" else "incomplete download: $got of $expected bytes")
            }
            if (target.exists()) target.delete()
            temp.renameTo(target)

            context.getSharedPreferences(SEED_PREFS, Context.MODE_PRIVATE)
                .edit().remove(seedSizeKey(target.name)).apply()
        } catch (e: NullPointerException) {
            throw platformHttpFailure(e)
        } finally {
            connection.disconnectQuietly()
        }
    }

    companion object {
        private const val TAG = "GeoAssets"
        private const val LOCALHOST = "127.0.0.1"
        private const val SEED_PREFS = "zed_geo_seed"
        private const val KEY_SEED_INSTALL = "seeded_install"
        private const val BUNDLED_FROM = "geo.source"
        private fun seedSizeKey(name: String) = "seed_size_$name"

        const val GEOIP = "geoip.dat"
        const val GEOSITE = "geosite.dat"

        val FILES = listOf(GEOIP, GEOSITE)
    }
}
