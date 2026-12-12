package app.gamenative.utils

import android.net.Uri
import app.gamenative.ui.component.dialog.importCoverImages
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.rules.TemporaryFolder
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CustomGameCoverTest {
    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun `custom name round trips and clears without changing game identity`() {
        val folder = tmp.newFolder("original-game-folder")
        val metadata = File(folder, ".gamenative")
        metadata.writeText("""{"appId":123,"releaseDate":42,"other":"keep"}""")

        org.junit.Assert.assertTrue(GameMetadataManager.setCustomName(folder, "  Café Game  "))
        assertEquals("Café Game", GameMetadataManager.read(folder)?.customName)
        assertEquals(123, GameMetadataManager.getAppId(folder))
        assertEquals(42L, GameMetadataManager.getReleaseDate(folder))
        assertEquals("keep", org.json.JSONObject(metadata.readText()).getString("other"))
        assertEquals("original-game-folder", folder.name)

        GameMetadataManager.update(folder, releaseDate = 43)
        assertEquals("Café Game", GameMetadataManager.read(folder)?.customName)
        org.junit.Assert.assertTrue(GameMetadataManager.setCustomName(folder, " "))
        assertNull(GameMetadataManager.read(folder)?.customName)
        assertEquals(123, GameMetadataManager.getAppId(folder))
    }

    @Test
    fun `legacy ID stays the same when a custom name is saved`() {
        val folder = tmp.newFolder()
        File(folder, ".gamenative").writeText("42")
        assertEquals(42, GameMetadataManager.getAppId(folder))
        org.junit.Assert.assertTrue(GameMetadataManager.setCustomName(folder, "New name"))
        assertEquals(42, GameMetadataManager.getAppId(folder))
        assertEquals("New name", GameMetadataManager.read(folder)?.customName)
    }

    @Test
    fun `generic cover is used by both slots with existing PNG priority`() {
        val folder = tmp.newFolder()
        tmp.newFile("${folder.name}/cover.png").setLastModified(1_000L)
        tmp.newFile("${folder.name}/cover.jpg").setLastModified(3_000L)

        assertEquals(Uri.fromFile(File(folder, "cover.png")).toString(), CustomGameScanner.findHeroCoverInFolder(folder))
        assertEquals(Uri.fromFile(File(folder, "cover.png")).toString(), CustomGameScanner.findCapsuleCoverInFolder(folder))
    }

    @Test
    fun `horizontal and vertical covers take precedence only for their own slot`() {
        val folder = tmp.newFolder()
        tmp.newFile("${folder.name}/cover.png").setLastModified(4_000L)
        tmp.newFile("${folder.name}/coverh.jpg").setLastModified(2_000L)
        tmp.newFile("${folder.name}/coverv.webp").setLastModified(2_000L)

        assertEquals(Uri.fromFile(File(folder, "coverh.jpg")).toString(), CustomGameScanner.findHeroCoverInFolder(folder))
        assertEquals(Uri.fromFile(File(folder, "coverv.webp")).toString(), CustomGameScanner.findCapsuleCoverInFolder(folder))
    }

    @Test
    fun `the fallback ignores unsupported formats and nested files`() {
        val folder = tmp.newFolder()
        tmp.newFile("${folder.name}/cover.gif")
        tmp.newFolder(folder.name, "artwork")
        tmp.newFile("${folder.name}/artwork/cover.png")

        assertNull(CustomGameScanner.findHeroCoverInFolder(folder))
    }

    @Test
    fun `batch retains named covers and tries unnamed images until one works`() {
        val attempts = mutableListOf<Pair<Int, String>>()
        assertTrue(importCoverImages(listOf("invalid" to 1, "coverh" to 2, null to 3, "extra" to 4, "coverv" to 5)) { image, slot ->
            attempts += image to slot
            image != 1
        })
        assertEquals(listOf(2 to "coverh", 5 to "coverv", 1 to "cover", 3 to "cover"), attempts)
    }

    @Test
    fun `explicit batch cover wins over unknown filenames`() {
        val attempts = mutableListOf<Pair<Int, String>>()
        assertTrue(importCoverImages(listOf("unknown" to 1, "cover" to 2, "coverv" to 3)) { image, slot ->
            attempts += image to slot
            true
        })
        assertEquals(listOf(2 to "cover", 3 to "coverv"), attempts)
    }

}
