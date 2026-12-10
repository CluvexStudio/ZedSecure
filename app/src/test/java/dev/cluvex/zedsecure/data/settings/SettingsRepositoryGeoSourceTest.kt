package dev.cluvex.zedsecure.data.settings

import android.app.Application
import android.content.Context
import dev.cluvex.zedsecure.domain.model.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class SettingsRepositoryGeoSourceTest {
    @Test
    fun legacyChocolate4uPrefFallsBackToFDeghyWithoutDisturbingOtherSettings() {
        val context = RuntimeEnvironment.getApplication()
        val prefs = context.getSharedPreferences("zed_settings", Context.MODE_PRIVATE)
        prefs.edit()
            .clear()
            .putBoolean("routing_defaults_migrated", true)
            .putBoolean("bento_design_intro", true)
            .putString("geo_source", LEGACY_GEO_SOURCE)
            .putString("theme_mode", ThemeMode.Dark.name)
            .putInt("accent_color", 4)
            .putBoolean("amoled_black", true)
            .commit()

        val repo = SettingsRepository(context)
        val loaded = repo.settings.value

        assertEquals("FDeghy", loaded.geoFilesSource.name)
        assertEquals("FDeghy/Iran-v2ray-rules", loaded.geoFilesSource.repo)
        assertEquals(ThemeMode.Dark, loaded.themeMode)
        assertEquals(4, loaded.accentColor)
        assertTrue(loaded.amoledBlack)
    }

    @Test
    fun geoFilesSourcesArrayListsLoyalsoldierRunetfreedomFDeghyInOrder() {
        val arraysFile = File("src/main/res/values/arrays.xml")
        assertTrue("Expected ${arraysFile.absolutePath} to exist", arraysFile.isFile)
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(arraysFile)
        val arrays = doc.getElementsByTagName("string-array")
        var items: List<String>? = null
        for (i in 0 until arrays.length) {
            val node = arrays.item(i)
            val nameAttr = node.attributes?.getNamedItem("name")?.nodeValue
            if (nameAttr == "geo_files_sources") {
                val found = mutableListOf<String>()
                val children = node.childNodes
                for (j in 0 until children.length) {
                    val child = children.item(j)
                    if (child.nodeName == "item") found += child.textContent.trim()
                }
                items = found
                break
            }
        }

        assertEquals(
            listOf(
                "Loyalsoldier/v2ray-rules-dat",
                "runetfreedom/russia-v2ray-rules-dat",
                "FDeghy/Iran-v2ray-rules",
            ),
            items,
        )
    }

    private companion object {
        const val LEGACY_GEO_SOURCE = "Chocolate4U"
    }
}
