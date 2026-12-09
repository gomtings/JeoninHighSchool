package com.jeoninhighschool.vstyle.data

import java.io.File

/**
 * 옷장 사진 전용 폴더(`filesDir/closet/`)를 관리하고,
 * 기존 `filesDir` 루트에 저장된 옷 사진을 전용 폴더로 이전한다.
 */
object ClosetStorage {
    const val CLOSET_DIR_NAME = "closet"

    fun closetDir(filesDir: File): File =
        File(filesDir, CLOSET_DIR_NAME).apply { mkdirs() }

    fun newPhotoFile(
        filesDir: File,
        ext: String,
        timestampMs: Long = System.currentTimeMillis()
    ): File = File(closetDir(filesDir), "clothing_${timestampMs}.$ext")

    /**
     * `filesDir` 루트에 남아 있는 기존 `clothing_*` 사진을 `filesDir/closet/`으로 옮기고
     * DB의 `imagePath`를 새 경로로 갱신한다. 이미 `closet/` 안에 있으면 건너뛴다.
     */
    suspend fun migrateLegacyPhotos(
        filesDir: File,
        items: List<ClothingItem>,
        updateImagePath: suspend (Long, String) -> Unit
    ): Int {
        val targetDir = closetDir(filesDir)
        var movedCount = 0
        for (item in items) {
            val path = item.imagePath ?: continue
            val src = File(path)
            if (!src.exists() || !src.isFile) continue
            if (src.parentFile?.canonicalPath == targetDir.canonicalPath) continue
            if (src.parentFile?.canonicalPath != filesDir.canonicalPath) continue

            val dst = uniqueTargetFile(targetDir, src.name)
            val moved = src.renameTo(dst) || runCatching {
                src.copyTo(dst, overwrite = false)
                src.delete()
                true
            }.getOrDefault(false)
            if (moved) {
                updateImagePath(item.id, dst.absolutePath)
                movedCount++
            }
        }
        return movedCount
    }

    internal fun uniqueTargetFile(dir: File, fileName: String): File {
        val safeName = File(fileName).name.ifBlank { "clothing_${System.currentTimeMillis()}.jpg" }
        var candidate = File(dir, safeName)
        if (!candidate.exists()) return candidate
        val dot = safeName.lastIndexOf('.')
        val base = if (dot > 0) safeName.substring(0, dot) else safeName
        val ext = if (dot > 0) safeName.substring(dot) else ""
        var seq = 1
        while (candidate.exists()) {
            candidate = File(dir, "${base}_${seq++}$ext")
        }
        return candidate
    }
}
