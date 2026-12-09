package com.jeoninhighschool.vstyle.data

import android.content.SharedPreferences
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.Base64
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * 옷장 데이터(메타데이터 JSON + 옷 사진 파일)를 단일 `.zip` 아카이브로 내보내고 복원한다.
 * 기기 교체나 앱 재설치 시에도 절대 경로 의존 없이 사진과 임베딩을 온전히 복구할 수 있다.
 */
object ClosetBackup {
    private const val MANIFEST_ENTRY = "manifest.json"
    private const val PHOTOS_PREFIX = "photos/"
    private const val FORMAT_VERSION = 1
    private const val MAX_JSON_BYTES = 32 * 1024 * 1024
    private const val MAX_PHOTO_BYTES = 20 * 1024 * 1024
    private val prettyJson = Json { prettyPrint = true; ignoreUnknownKeys = true }
    val ALLOWED_PREF_NAMES = setOf("app_settings", "community_preferences")

    data class ExportSummary(
        val itemCount: Int,
        val photoCount: Int,
        val preferenceCount: Int = 0
    )

    data class ImportPlan(
        val itemsToInsert: List<ClothingItem>,
        val skippedCount: Int,
        val restoredPhotoCount: Int,
        val restoredPreferences: Map<String, Map<String, Any?>> = emptyMap()
    )

    data class ImportResult(
        val importedCount: Int,
        val skippedCount: Int,
        val restoredPhotoCount: Int,
        val restoredPreferenceGroupCount: Int = 0
    )

    fun exportToZip(
        items: List<ClothingItem>,
        outputStream: OutputStream,
        exportedAtMs: Long = System.currentTimeMillis(),
        preferences: Map<String, Map<String, Any?>> = emptyMap()
    ): ExportSummary {
        val jsonItems = ArrayList<JsonObject>(items.size)
        val usedEntryNames = HashSet<String>()
        val photosToWrite = ArrayList<Pair<String, File>>()

        for ((index, item) in items.withIndex()) {
            var photoEntryName: String? = null
            val path = item.imagePath
            if (!path.isNullOrBlank()) {
                val file = File(path)
                if (file.exists() && file.isFile) {
                    val baseName = file.name.ifBlank { "clothing_${index}.jpg" }
                    var candidate = "$PHOTOS_PREFIX$baseName"
                    if (!usedEntryNames.add(candidate)) {
                        candidate = "${PHOTOS_PREFIX}${index}_$baseName"
                        usedEntryNames.add(candidate)
                    }
                    photoEntryName = candidate
                    photosToWrite.add(candidate to file)
                }
            }

            jsonItems.add(
                buildJsonObject {
                    put("category", item.category)
                    put("label", item.label)
                    put("colorTag", item.colorTag)
                    put("season", item.season)
                    put("confidence", item.confidence.toDouble())
                    put("createdAt", item.createdAt)
                    put("tags", item.tags)
                    put("material", item.material)
                    if (photoEntryName != null) put("photoEntry", photoEntryName)
                    item.embedding?.let { bytes ->
                        put("embeddingBase64", Base64.getEncoder().encodeToString(bytes))
                    }
                }
            )
        }

        val filteredPrefs = preferences.filterKeys { it in ALLOWED_PREF_NAMES }.filterValues { it.isNotEmpty() }
        val manifest = buildJsonObject {
            put("version", FORMAT_VERSION)
            put("exportedAt", exportedAtMs)
            put("items", JsonArray(jsonItems))
            if (filteredPrefs.isNotEmpty()) {
                put("preferences", encodePreferences(filteredPrefs))
            }
        }

        ZipOutputStream(outputStream.buffered()).use { zip ->
            zip.putNextEntry(ZipEntry(MANIFEST_ENTRY))
            zip.write(prettyJson.encodeToString(JsonObject.serializer(), manifest).toByteArray(Charsets.UTF_8))
            zip.closeEntry()

            for ((entryName, file) in photosToWrite) {
                zip.putNextEntry(ZipEntry(entryName))
                file.inputStream().use { input -> input.copyTo(zip) }
                zip.closeEntry()
            }
        }
        return ExportSummary(
            itemCount = items.size,
            photoCount = photosToWrite.size,
            preferenceCount = filteredPrefs.size
        )
    }

    fun importFromZip(
        inputStream: InputStream,
        targetPhotoDir: File,
        existingItems: List<ClothingItem>
    ): ImportPlan {
        targetPhotoDir.mkdirs()
        var manifestJson: JsonObject? = null
        val restoredPhotos = HashMap<String, File>()

        ZipInputStream(inputStream.buffered()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                val name = entry.name
                if (entry.isDirectory || name.contains("..")) {
                    zip.closeEntry()
                    continue
                }
                when {
                    name == MANIFEST_ENTRY -> {
                        val bytes = readBounded(zip, MAX_JSON_BYTES)
                        manifestJson = prettyJson.parseToJsonElement(bytes.toString(Charsets.UTF_8)).jsonObject
                    }
                    name.startsWith(PHOTOS_PREFIX) -> {
                        val fileName = File(name).name
                        if (fileName.isNotBlank()) {
                            val bytes = readBounded(zip, MAX_PHOTO_BYTES)
                            val dst = ClosetStorage.uniqueTargetFile(targetPhotoDir, fileName)
                            FileOutputStream(dst).use { out -> out.write(bytes) }
                            restoredPhotos[name] = dst
                        }
                    }
                }
                zip.closeEntry()
            }
        }

        val manifest = manifestJson ?: throw IllegalArgumentException("백업 파일에서 manifest.json을 찾을 수 없습니다.")
        val array = (manifest["items"] as? JsonArray) ?: JsonArray(emptyList())
        val existingKeys = existingItems.mapTo(HashSet()) { dedupKey(it.createdAt, it.category, it.label) }
        val toInsert = ArrayList<ClothingItem>()
        val usedRestoredFiles = HashSet<File>()
        var skipped = 0

        for (elem in array) {
            val obj = elem as? JsonObject ?: continue
            val category = obj.optString("category", "").trim()
            val label = obj.optString("label", "").trim()
            if (category.isEmpty() || label.isEmpty()) continue
            val createdAt = obj.optLong("createdAt", System.currentTimeMillis())
            val key = dedupKey(createdAt, category, label)
            val photoEntry = obj.optString("photoEntry", "").takeIf { it.isNotBlank() }

            if (key in existingKeys) {
                skipped++
                continue
            }
            existingKeys.add(key)

            val restoredFile = photoEntry?.let { restoredPhotos[it] }?.also { usedRestoredFiles.add(it) }
            val embedding = obj.optString("embeddingBase64", "")
                .takeIf { it.isNotBlank() }
                ?.let { runCatching { Base64.getDecoder().decode(it) }.getOrNull() }

            toInsert.add(
                ClothingItem(
                    id = 0,
                    category = category,
                    label = label,
                    colorTag = obj.optString("colorTag", "기본"),
                    season = obj.optString("season", "사계절"),
                    confidence = obj.optDouble("confidence", 1.0).toFloat(),
                    imagePath = restoredFile?.absolutePath,
                    createdAt = createdAt,
                    tags = obj.optString("tags", ""),
                    material = obj.optString("material", ""),
                    embedding = embedding
                )
            )
        }

        // 중복 스킵으로 쓰이지 않은 사진 파일 정리
        for (file in restoredPhotos.values) {
            if (file !in usedRestoredFiles) runCatching { file.delete() }
        }

        val restoredPreferences = decodePreferences(manifest["preferences"] as? JsonObject)

        return ImportPlan(
            itemsToInsert = toInsert,
            skippedCount = skipped,
            restoredPhotoCount = usedRestoredFiles.size,
            restoredPreferences = restoredPreferences
        )
    }

    /** SharedPreferences의 모든 키/값을 백업용 맵으로 복사한다. */
    fun snapshotPreferences(prefs: SharedPreferences): Map<String, Any?> =
        prefs.all.mapValues { (_, v) -> if (v is Set<*>) v.filterIsInstance<String>().toSet() else v }

    /** 백업된 키/값을 SharedPreferences에 복원한다. */
    fun restorePreferences(prefs: SharedPreferences, values: Map<String, Any?>) {
        if (values.isEmpty()) return
        val editor = prefs.edit()
        for ((key, value) in values) {
            when (value) {
                is Boolean -> editor.putBoolean(key, value)
                is Int -> editor.putInt(key, value)
                is Long -> editor.putLong(key, value)
                is Float -> editor.putFloat(key, value)
                is String -> editor.putString(key, value)
                is Set<*> -> editor.putStringSet(key, value.filterIsInstance<String>().toSet())
            }
        }
        editor.commit()
    }

    private fun encodePreferences(groups: Map<String, Map<String, Any?>>): JsonObject =
        buildJsonObject {
            for ((groupName, entries) in groups) {
                val groupObj = buildJsonObject {
                    for ((key, value) in entries) {
                        val entryObj: JsonObject? = when (value) {
                            is Boolean -> buildJsonObject { put("type", "boolean"); put("value", value) }
                            is Int -> buildJsonObject { put("type", "int"); put("value", value) }
                            is Long -> buildJsonObject { put("type", "long"); put("value", value) }
                            is Float -> buildJsonObject { put("type", "float"); put("value", value.toDouble()) }
                            is String -> buildJsonObject { put("type", "string"); put("value", value) }
                            is Set<*> -> buildJsonObject {
                                put("type", "string_set")
                                put("value", buildJsonArray {
                                    for (s in value.filterIsInstance<String>()) add(JsonPrimitive(s))
                                })
                            }
                            else -> null
                        }
                        if (entryObj != null) put(key, entryObj)
                    }
                }
                if (groupObj.isNotEmpty()) put(groupName, groupObj)
            }
        }

    private fun decodePreferences(root: JsonObject?): Map<String, Map<String, Any?>> {
        if (root == null) return emptyMap()
        val result = LinkedHashMap<String, Map<String, Any?>>()
        for ((groupName, groupElem) in root) {
            if (groupName !in ALLOWED_PREF_NAMES) continue
            val groupObj = groupElem as? JsonObject ?: continue
            val entries = LinkedHashMap<String, Any?>()
            for ((key, entryElem) in groupObj) {
                val entryObj = entryElem as? JsonObject ?: continue
                val type = entryObj["type"]?.jsonPrimitive?.contentOrNull
                val valueElem: JsonElement? = entryObj["value"]
                val value: Any? = when (type) {
                    "boolean" -> valueElem?.jsonPrimitive?.booleanOrNull
                    "int" -> valueElem?.jsonPrimitive?.intOrNull
                    "long" -> valueElem?.jsonPrimitive?.longOrNull
                    "float" -> valueElem?.jsonPrimitive?.doubleOrNull?.toFloat()
                    "string" -> valueElem?.takeIf { it !is JsonNull }?.jsonPrimitive?.contentOrNull
                    "string_set" -> (valueElem as? JsonArray)?.let { arr ->
                        LinkedHashSet<String>().apply {
                            for (elem in arr) {
                                elem.takeIf { it !is JsonNull }?.jsonPrimitive?.contentOrNull?.let(::add)
                            }
                        }
                    }
                    else -> null
                }
                if (value != null) entries[key] = value
            }
            if (entries.isNotEmpty()) result[groupName] = entries
        }
        return result
    }

    private fun JsonObject.optString(key: String, default: String): String =
        (this[key] as? JsonPrimitive)?.contentOrNull ?: default

    private fun JsonObject.optLong(key: String, default: Long): Long =
        (this[key] as? JsonPrimitive)?.longOrNull ?: default

    private fun JsonObject.optDouble(key: String, default: Double): Double =
        (this[key] as? JsonPrimitive)?.doubleOrNull ?: default

    private fun dedupKey(createdAt: Long, category: String, label: String): String =
        "$createdAt|$category|$label"

    private fun readBounded(input: InputStream, maxBytes: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        var total = 0
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            total += n
            if (total > maxBytes) throw IllegalStateException("백업 항목 크기가 허용 한도를 초과했습니다.")
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }
}
