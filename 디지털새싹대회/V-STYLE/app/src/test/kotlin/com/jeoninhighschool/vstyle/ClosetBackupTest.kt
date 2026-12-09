package com.jeoninhighschool.vstyle

import com.jeoninhighschool.vstyle.data.ClosetBackup
import com.jeoninhighschool.vstyle.data.ClosetStorage
import com.jeoninhighschool.vstyle.data.ClothingItem
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File

class ClosetBackupTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `옷장과 사진을 ZIP으로 내보내고 다른 폴더로 복원한다`() {
        val sourceDir = tempFolder.newFolder("source")
        val photo1 = File(sourceDir, "clothing_1001.jpg").apply { writeBytes(byteArrayOf(1, 2, 3, 4)) }
        val photo2 = File(sourceDir, "clothing_1002.png").apply { writeBytes(byteArrayOf(5, 6, 7)) }
        val embedding = byteArrayOf(10, 20, 30, 40)

        val items = listOf(
            ClothingItem(
                id = 1,
                category = "상의",
                label = "화이트 셔츠",
                colorTag = "화이트",
                season = "사계절",
                confidence = 0.95f,
                imagePath = photo1.absolutePath,
                createdAt = 1000L,
                tags = "셔츠,단정",
                material = "면 100%",
                embedding = embedding
            ),
            ClothingItem(
                id = 2,
                category = "하의",
                label = "네이비 슬랙스",
                colorTag = "네이비",
                season = "봄/가을",
                confidence = 0.9f,
                imagePath = photo2.absolutePath,
                createdAt = 2000L,
                tags = "슬랙스",
                material = "울 50%",
                embedding = null
            )
        )

        val zipOut = ByteArrayOutputStream()
        val exportSummary = ClosetBackup.exportToZip(items, zipOut, exportedAtMs = 9999L)
        assertEquals(2, exportSummary.itemCount)
        assertEquals(2, exportSummary.photoCount)

        val restoreDir = tempFolder.newFolder("restored_closet")
        val plan = ClosetBackup.importFromZip(
            inputStream = ByteArrayInputStream(zipOut.toByteArray()),
            targetPhotoDir = restoreDir,
            existingItems = emptyList()
        )

        assertEquals(2, plan.itemsToInsert.size)
        assertEquals(0, plan.skippedCount)
        assertEquals(2, plan.restoredPhotoCount)

        val first = plan.itemsToInsert[0]
        assertEquals("화이트 셔츠", first.label)
        assertEquals("면 100%", first.material)
        assertArrayEquals(embedding, first.embedding)
        assertNotNull(first.imagePath)
        val restoredPhoto1 = File(first.imagePath!!)
        assertTrue(restoredPhoto1.exists())
        assertEquals(restoreDir.canonicalPath, restoredPhoto1.parentFile?.canonicalPath)
        assertArrayEquals(byteArrayOf(1, 2, 3, 4), restoredPhoto1.readBytes())
    }

    @Test
    fun `중복된 옷 항목은 복원 시 건너뛰고 임시 사진 파일도 정리한다`() {
        val sourceDir = tempFolder.newFolder("dup_src")
        val photo = File(sourceDir, "clothing_500.jpg").apply { writeBytes(byteArrayOf(9, 8, 7)) }
        val existing = ClothingItem(
            id = 7,
            category = "아우터",
            label = "베이지 코트",
            imagePath = photo.absolutePath,
            createdAt = 5000L
        )
        val zipOut = ByteArrayOutputStream()
        ClosetBackup.exportToZip(listOf(existing), zipOut)

        val restoreDir = tempFolder.newFolder("dup_restore")
        val plan = ClosetBackup.importFromZip(
            inputStream = ByteArrayInputStream(zipOut.toByteArray()),
            targetPhotoDir = restoreDir,
            existingItems = listOf(existing)
        )

        assertEquals(0, plan.itemsToInsert.size)
        assertEquals(1, plan.skippedCount)
        assertEquals(0, plan.restoredPhotoCount)
        assertEquals(0, restoreDir.listFiles()?.size ?: 0)
    }

    @Test
    fun `기존 filesDir 루트 사진을 closet 전용 폴더로 이전한다`() = runBlocking {
        val filesDir = tempFolder.newFolder("files")
        val legacyPhoto = File(filesDir, "clothing_1234.jpg").apply { writeBytes(byteArrayOf(11, 22)) }
        val items = listOf(
            ClothingItem(id = 3, category = "상의", label = "니트", imagePath = legacyPhoto.absolutePath)
        )

        val updated = mutableMapOf<Long, String>()
        val moved = ClosetStorage.migrateLegacyPhotos(filesDir, items) { id, newPath ->
            updated[id] = newPath
        }

        assertEquals(1, moved)
        assertFalse(legacyPhoto.exists())
        val newPath = updated[3L]
        assertNotNull(newPath)
        val movedFile = File(newPath!!)
        assertTrue(movedFile.exists())
        assertEquals("closet", movedFile.parentFile?.name)
        assertArrayEquals(byteArrayOf(11, 22), movedFile.readBytes())
    }

    @Test
    fun `앱 설정과 커뮤니티 취향 데이터도 ZIP으로 내보내고 복원하며 허용되지 않은 이름은 제외한다`() {
        val prefs = mapOf(
            "app_settings" to mapOf(
                "voice_guide" to true,
                "tts_speed" to 1.25f,
                "font_scale" to 2,
                "last_seen" to 1234567890123L,
                "voice_id" to "F1",
                "seen_comments" to setOf("c1", "c2")
            ),
            "community_preferences" to mapOf(
                "liked_posts" to setOf("10", "20")
            ),
            "resources" to mapOf(
                "should_not_backup" to "ignored"
            )
        )

        val zipOut = ByteArrayOutputStream()
        val summary = ClosetBackup.exportToZip(emptyList(), zipOut, preferences = prefs)
        assertEquals(2, summary.preferenceCount)

        val restoreDir = tempFolder.newFolder("prefs_restore")
        val plan = ClosetBackup.importFromZip(
            inputStream = ByteArrayInputStream(zipOut.toByteArray()),
            targetPhotoDir = restoreDir,
            existingItems = emptyList()
        )

        assertEquals(setOf("app_settings", "community_preferences"), plan.restoredPreferences.keys)
        val restoredApp = plan.restoredPreferences.getValue("app_settings")
        assertEquals(true, restoredApp["voice_guide"])
        assertEquals(1.25f, restoredApp["tts_speed"])
        assertEquals(2, restoredApp["font_scale"])
        assertEquals(1234567890123L, restoredApp["last_seen"])
        assertEquals("F1", restoredApp["voice_id"])
        assertEquals(setOf("c1", "c2"), restoredApp["seen_comments"])
        assertEquals(setOf("10", "20"), plan.restoredPreferences.getValue("community_preferences")["liked_posts"])
    }
}
