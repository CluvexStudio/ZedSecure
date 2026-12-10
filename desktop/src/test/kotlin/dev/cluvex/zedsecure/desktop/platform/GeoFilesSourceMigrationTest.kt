package dev.cluvex.zedsecure.desktop.platform

import dev.cluvex.zedsecure.data.assets.GeoAsset
import dev.cluvex.zedsecure.data.assets.GeoAssets
import dev.cluvex.zedsecure.domain.model.AppSettings
import dev.cluvex.zedsecure.domain.model.DomainStrategy
import dev.cluvex.zedsecure.domain.model.GeoFilesSource
import dev.cluvex.zedsecure.domain.model.RunMode
import dev.cluvex.zedsecure.domain.model.ThemeMode
import dev.cluvex.zedsecure.platform.KeyValueStore
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class GeoFilesSourceMigrationTest {
    @Test
    fun legacyChocolate4uJsonMigratesToFDeghyAndPreservesOtherSettings() {
        val store = InMemoryKeyValueStore(
            strings = mutableMapOf(
                "routing_defaults_version" to "3",
                "design_version" to "bento",
                "run_mode_version" to "2",
                "settings" to """{"geoFilesSource":"$LEGACY_GEO_SOURCE","themeMode":"Dark","accentColor":4,"amoledBlack":true,"runMode":"SystemProxy"}""",
            ),
        )

        val loaded = DesktopSettings(store).settings.value

        assertEquals("FDeghy", loaded.geoFilesSource.name)
        assertEquals("FDeghy/Iran-v2ray-rules", loaded.geoFilesSource.repo)
        assertEquals(ThemeMode.Dark, loaded.themeMode)
        assertEquals(4, loaded.accentColor)
        assertTrue(loaded.amoledBlack)
        assertEquals(RunMode.SystemProxy, loaded.runMode)
        assertEquals("4", store.getString("routing_defaults_version"))
        val persisted = store.getString("settings").orEmpty()
        assertTrue(persisted.contains("\"geoFilesSource\":\"FDeghy\""), "persisted JSON must update geoFilesSource to FDeghy")
        assertFalse(persisted.contains(LEGACY_GEO_SOURCE), "persisted JSON must not retain legacy source name")
    }

    @Test
    fun v3UserExplicitChoicesSurviveUpgradeToV4() {
        val store = InMemoryKeyValueStore(
            strings = mutableMapOf(
                "routing_defaults_version" to "3",
                "design_version" to "bento",
                "run_mode_version" to "2",
                "settings" to """{"geoFilesSource":"Loyalsoldier","directDns":"223.5.5.5","domainStrategy":"IpIfNonMatch","torSnowflakeRendezvous":"amp","themeMode":"Dark","accentColor":4,"amoledBlack":true,"runMode":"SystemProxy"}""",
            ),
        )

        val loaded = DesktopSettings(store).settings.value

        assertEquals(GeoFilesSource.Loyalsoldier, loaded.geoFilesSource)
        assertEquals("223.5.5.5", loaded.directDns)
        assertEquals(DomainStrategy.IpIfNonMatch, loaded.domainStrategy)
        assertEquals("amp", loaded.torSnowflakeRendezvous)
        assertEquals(ThemeMode.Dark, loaded.themeMode)
        assertEquals(4, loaded.accentColor)
        assertTrue(loaded.amoledBlack)
        assertEquals(RunMode.SystemProxy, loaded.runMode)
        assertEquals("4", store.getString("routing_defaults_version"))

        val reloaded = DesktopSettings(store).settings.value
        assertEquals(GeoFilesSource.Loyalsoldier, reloaded.geoFilesSource)
        assertEquals("223.5.5.5", reloaded.directDns)
        assertEquals(DomainStrategy.IpIfNonMatch, reloaded.domainStrategy)
        assertEquals("amp", reloaded.torSnowflakeRendezvous)
    }

    @Test
    fun preV3UserLegacyDefaultsStillMigrateGuard() {
        val defaults = AppSettings()
        for (storedVersion in listOf("2", null)) {
            val strings = mutableMapOf(
                "design_version" to "bento",
                "run_mode_version" to "2",
                "settings" to """{"geoFilesSource":"Loyalsoldier","directDns":"223.5.5.5","domainStrategy":"IpIfNonMatch","torSnowflakeRendezvous":"amp","themeMode":"Dark","accentColor":4,"runMode":"SystemProxy"}""",
            )
            if (storedVersion != null) strings["routing_defaults_version"] = storedVersion
            val store = InMemoryKeyValueStore(strings = strings)

            val loaded = DesktopSettings(store).settings.value

            assertEquals(defaults.geoFilesSource, loaded.geoFilesSource, "version=$storedVersion")
            assertEquals(defaults.directDns, loaded.directDns, "version=$storedVersion")
            assertEquals(defaults.domainStrategy, loaded.domainStrategy, "version=$storedVersion")
            assertEquals(defaults.torSnowflakeRendezvous, loaded.torSnowflakeRendezvous, "version=$storedVersion")
            assertEquals(ThemeMode.Dark, loaded.themeMode, "version=$storedVersion")
            assertEquals(4, loaded.accentColor, "version=$storedVersion")
            assertEquals(RunMode.SystemProxy, loaded.runMode, "version=$storedVersion")
            assertEquals("4", store.getString("routing_defaults_version"), "version=$storedVersion")
        }
    }

    @Test
    fun v4StoreWithLegacyGeoSourceRewritesRawJsonBeforeDecode() {
        val store = InMemoryKeyValueStore(
            strings = mutableMapOf(
                "routing_defaults_version" to "4",
                "design_version" to "bento",
                "run_mode_version" to "2",
                "settings" to """{"geoFilesSource":"$LEGACY_GEO_SOURCE","themeMode":"Dark","accentColor":4,"runMode":"SystemProxy"}""",
            ),
        )

        val loaded = DesktopSettings(store).settings.value

        assertEquals("FDeghy", loaded.geoFilesSource.name)
        assertEquals(ThemeMode.Dark, loaded.themeMode)
        assertEquals(4, loaded.accentColor)
        val persisted = store.getString("settings").orEmpty()
        assertTrue(persisted.contains("\"geoFilesSource\":\"FDeghy\""), "persisted JSON must rewrite legacy geoFilesSource even at v4")
        assertFalse(persisted.contains(LEGACY_GEO_SOURCE), "persisted JSON must not retain legacy source name")
    }

    @Test
    fun decoderCoercionProbeWithoutMigration() {
        val appJson = Json { ignoreUnknownKeys = true; encodeDefaults = true; coerceInputValues = true }
        val raw = """{"geoFilesSource":"$LEGACY_GEO_SOURCE","themeMode":"Dark","accentColor":4,"runMode":"SystemProxy"}"""
        val decoded = appJson.decodeFromString(AppSettings.serializer(), raw)

        println("[probe] raw=$raw -> coerced geoFilesSource=${decoded.geoFilesSource} (repo=${decoded.geoFilesSource.repo}), themeMode=${decoded.themeMode}, accentColor=${decoded.accentColor}")
        assertEquals(AppSettings().geoFilesSource, decoded.geoFilesSource)
        assertEquals(ThemeMode.Dark, decoded.themeMode)
        assertEquals(4, decoded.accentColor)
    }

    @Test
    fun assetsScreenSourceListIsLoyalsoldierRunetfreedomFDeghyInOrder() {
        assertEquals(
            listOf("Loyalsoldier", "Runetfreedom", "FDeghy"),
            GeoFilesSource.entries.map { it.name },
        )
        assertEquals(
            listOf(
                "Loyalsoldier/v2ray-rules-dat",
                "runetfreedom/russia-v2ray-rules-dat",
                "FDeghy/Iran-v2ray-rules",
            ),
            GeoFilesSource.entries.map { it.repo },
        )
        assertEquals("FDeghy", AppSettings().geoFilesSource.name)
    }

    @Test
    fun geoAssetsDefaultDownloadSourceIsFDeghy() {
        var captured: GeoFilesSource? = null
        val geo: GeoAssets = object : GeoAssets {
            override fun state(): List<GeoAsset> = emptyList()
            override fun allPresent(): Boolean = false
            override suspend fun downloadAll(source: GeoFilesSource): Boolean {
                captured = source
                return true
            }
            override suspend fun importBytes(bytes: ByteArray, name: String): Boolean = false
        }

        val ok = runBlocking { geo.downloadAll() }

        assertTrue(ok)
        assertEquals("FDeghy", captured?.name)
        assertEquals("FDeghy/Iran-v2ray-rules", captured?.repo)
    }

    private class InMemoryKeyValueStore(
        private val strings: MutableMap<String, String> = mutableMapOf(),
        private val ints: MutableMap<String, Int> = mutableMapOf(),
        private val booleans: MutableMap<String, Boolean> = mutableMapOf(),
    ) : KeyValueStore {
        override fun getString(key: String): String? = strings[key]
        override fun putString(key: String, value: String?) {
            if (value == null) strings.remove(key) else strings[key] = value
        }
        override fun getInt(key: String, default: Int): Int = ints[key] ?: default
        override fun putInt(key: String, value: Int) { ints[key] = value }
        override fun getBoolean(key: String, default: Boolean): Boolean = booleans[key] ?: default
        override fun putBoolean(key: String, value: Boolean) { booleans[key] = value }
        override fun remove(key: String) {
            strings.remove(key)
            ints.remove(key)
            booleans.remove(key)
        }
    }

    private companion object {
        const val LEGACY_GEO_SOURCE = "Chocolate4U"
    }
}
