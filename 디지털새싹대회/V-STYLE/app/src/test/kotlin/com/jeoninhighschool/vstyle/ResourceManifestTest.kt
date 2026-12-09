package com.jeoninhighschool.vstyle

import com.jeoninhighschool.vstyle.ai.ResourceManifest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.security.MessageDigest

class ResourceManifestTest {

    private val sha = "a".repeat(64)

    private fun file(name: String, size: Long = 100, sha256: String = sha, url: String? = null) =
        """{"name": "$name", "size": $size, "sha256": "$sha256"${if (url != null) ", \"url\": \"$url\"" else ""}}"""

    private fun group(format: String, vararg files: String, version: String = "v1") =
        """{"version": "$version", "format": "$format", "files": [${files.joinToString(",")}]}"""

    private fun manifest(vararg groups: Pair<String, String>, schema: Int = 1) =
        """{"schemaVersion": $schema, "resources": {${groups.joinToString(",") { "\"${it.first}\": ${it.second}" }}}}"""

    private val clip = group(
        "mobileclip-s2-fp16w-v1",
        file("mobileclip_s2_image.onnx"), file("clip_tag_embeddings.json"), file("clip_item_embeddings.json")
    )

    private fun usable(text: String, name: String) = ResourceManifest.check(text).manifest!!.usableGroup(name)

    @Test
    fun check_acceptsValidManifest() {
        val checked = ResourceManifest.check(manifest("clip" to clip))

        assertNotNull(checked.manifest)
        assertTrue(checked.problems.isEmpty())
        assertEquals(3, checked.manifest!!.usableGroup("clip")!!.files.size)
    }

    @Test
    fun check_rejectsBrokenJsonAndUnsupportedSchema() {
        assertNull(ResourceManifest.check("{ not json").manifest)
        assertTrue(ResourceManifest.check("{ not json").problems.single().contains("JSON을 읽지 못했어요"))

        val newer = ResourceManifest.check(manifest("clip" to clip, schema = 2))
        assertNull(newer.manifest)
        assertTrue(newer.problems.single().contains("목록 형식 버전"))
    }

    @Test
    fun usableGroup_ignoresGroupsTheAppDoesNotUnderstand() {
        val text = manifest(
            "clip" to clip.replace("mobileclip-s2-fp16w-v1", "mobileclip-s3-v2"), // 앱이 모르는 형식
            "unknown" to group("anything", file("x.bin")),                         // 앱이 모르는 묶음
            "rules" to group("fashion-rules-v1", file("fashion_rules.json"))
        )

        assertNull(usable(text, "clip"))
        assertNull(usable(text, "unknown"))
        assertNotNull(usable(text, "rules"))
    }

    @Test
    fun usableGroup_requiresTheExpectedFileNames() {
        val missingEmbeddings = manifest("clip" to group("mobileclip-s2-fp16w-v1", file("mobileclip_s2_image.onnx")))
        val wrongRulesName = manifest("rules" to group("fashion-rules-v1", file("rules.json")))

        assertNull(usable(missingEmbeddings, "clip"))
        assertNull(usable(wrongRulesName, "rules"))
    }

    @Test
    fun usableGroup_gemmaIsOneLitertlmFile() {
        val ok = manifest("gemma" to group("litertlm-gemma4-vision-v1", file("gemma-4-E2B-it-vision-gpu.litertlm")))
        val notLitertlm = manifest("gemma" to group("litertlm-gemma4-vision-v1", file("model.bin")))
        val two = manifest("gemma" to group("litertlm-gemma4-vision-v1", file("a.litertlm"), file("b.litertlm")))

        assertNotNull(usable(ok, "gemma"))
        assertNull(usable(notLitertlm, "gemma"))
        assertNull(usable(two, "gemma"))
    }

    @Test
    fun usableGroup_wakewordIsOneKoWakewordOnnxFile() {
        val ok = manifest("wakeword" to group("oww-ko-v1", file("ko_wakeword.onnx")))
        val wrongName = manifest("wakeword" to group("oww-ko-v1", file("model.onnx")))
        val wrongFormat = manifest("wakeword" to group("vosk-ko-zip-v1", file("ko_wakeword.onnx")))

        assertNotNull(usable(ok, "wakeword"))
        assertNull(usable(wrongName, "wakeword"))
        assertNull(usable(wrongFormat, "wakeword"))
    }

    @Test
    fun usableGroup_profanityIsOneProfanityJsonFile() {
        val ok = manifest("profanity" to group("profanity-v1", file("profanity.json")))
        val wrongName = manifest("profanity" to group("profanity-v1", file("words.json")))
        val wrongFormat = manifest("profanity" to group("profanity-v9", file("profanity.json")))

        assertNotNull(usable(ok, "profanity"))
        assertNull(usable(wrongName, "profanity"))
        assertNull(usable(wrongFormat, "profanity"))
    }

    @Test
    fun usableGroup_imageCheckIsOneImageCheckJsonFile() {
        val ok = manifest("imagecheck" to group("image-check-v1", file("image_check.json")))
        val wrongName = manifest("imagecheck" to group("image-check-v1", file("check.json")))
        val wrongFormat = manifest("imagecheck" to group("image-check-v9", file("image_check.json")))

        assertNotNull(usable(ok, "imagecheck"))
        assertNull(usable(wrongName, "imagecheck"))
        assertNull(usable(wrongFormat, "imagecheck"))
    }

    @Test
    fun usableGroup_rejectsUnsafeOrMalformedFiles() {
        fun rules(vararg files: String) = manifest("rules" to group("fashion-rules-v1", *files))

        // 파일 이름으로 다른 폴더에 쓰는 경로, 잘못된 해시와 크기, https가 아닌 주소
        assertNull(usable(rules(file("../fashion_rules.json")), "rules"))
        assertNull(usable(rules(file("fashion_rules.json", sha256 = "zz")), "rules"))
        assertNull(usable(rules(file("fashion_rules.json", size = 0)), "rules"))
        assertNull(usable(rules(file("fashion_rules.json", url = "http://example.com/fashion_rules.json")), "rules"))
        assertNotNull(usable(rules(file("fashion_rules.json", url = "https://example.com/fashion_rules.json")), "rules"))
    }

    @Test
    fun usableGroup_allowsHttpOnlyWhenAsked() {
        val text = manifest("rules" to group("fashion-rules-v1", file("fashion_rules.json", url = "http://127.0.0.1/fashion_rules.json")))
        val parsed = ResourceManifest.check(text).manifest!!

        assertNull(parsed.usableGroup("rules"))
        assertNotNull(parsed.usableGroup("rules", allowHttp = true))
    }

    @Test
    fun publishedManifest_isUsableByTheApp() {
        // tools/publish/resources.json은 서버(Config)에 올리는 현재 목록이다.
        // 도구가 쓰는 형식 이름과 앱이 이해하는 형식이 어긋나면 여기서 잡힌다.
        val manifest = ResourceManifest.check(File("../tools/publish/resources.json").readText()).manifest!!

        listOf("clip", "gemma", "rules", "detector", "wakeword", "toxic", "tts", "stt").forEach { name ->
            assertNotNull("$name 묶음을 앱이 쓸 수 없어요", manifest.usableGroup(name))
        }
        assertEquals(7, manifest.usableGroup("tts")!!.files.size)
        assertEquals(3, manifest.usableGroup("stt")!!.files.size)
        assertTrue(ResourceManifest.groupProblems("tts", ResourceManifest.defaultTtsGroup()).isEmpty())
    }

    @Test
    fun publishedManifest_matchesTheFilesBundledInTheApp() {
        // 앱에 내장된 규칙 표와 옷 인식 모델을 고쳤다면 make_manifest.py로 목록을 다시 만들어 서버에 함께 올려야 한다.
        val manifest = ResourceManifest.check(File("../tools/publish/resources.json").readText()).manifest!!
        val bundled = mapOf(
            "rules" to File("src/main/assets/fashion_rules.json")
        )
        for ((name, file) in bundled) {
            val published = manifest.usableGroup(name)!!.files.single()
            val actual = MessageDigest.getInstance("SHA-256").digest(file.readBytes()).joinToString("") { "%02x".format(it) }
            assertEquals("$name: 내장 파일이 올린 목록과 달라요. make_manifest.py를 다시 실행하세요", published.sha256, actual)
        }
    }

    @Test
    fun appManifest_isTheSameAsThePublishedOne() {
        // 앱에 내장된 resources.json은 서버에 올리는 목록과 같아야 한다 (make_manifest.py 결과를 두 곳에 복사한다).
        fun text(path: String) = File(path).readText(Charsets.UTF_8).replace("\r\n", "\n").trim()
        assertEquals(text("../tools/publish/resources.json"), text("src/main/assets/resources.json"))
    }

    @Test
    fun usableGroup_toxicIsModelConfigAndVocabFiles() {
        fun toxic(format: String, vararg names: String) = manifest("toxic" to group(format, *names.map { file(it) }.toTypedArray()))
        val ok = toxic("toxic-v1", "kcelectra_small_toxic_int8.onnx", "kcelectra_small_toxic_config.json", "kcelectra_small_toxic_vocab.txt")
        val missingVocab = toxic("toxic-v1", "kcelectra_small_toxic_int8.onnx", "kcelectra_small_toxic_config.json")
        val wrongFormat = toxic("toxic-v9", "kcelectra_small_toxic_int8.onnx", "kcelectra_small_toxic_config.json", "kcelectra_small_toxic_vocab.txt")

        assertNotNull(usable(ok, "toxic"))
        assertNull(usable(missingVocab, "toxic"))
        assertNull(usable(wrongFormat, "toxic"))
    }

    @Test
    fun usableGroup_sttRequiresVadModelAndTokens() {
        fun stt(format: String, vararg names: String) = manifest("stt" to group(format, *names.map { file(it) }.toTypedArray()))
        val ok = stt("sensevoice-silero-onnx-v1", "silero_vad.onnx", "model.int8.onnx", "tokens.txt")
        val missingTokens = stt("sensevoice-silero-onnx-v1", "silero_vad.onnx", "model.int8.onnx")
        val wrongFormat = stt("whisper-onnx-v1", "silero_vad.onnx", "model.int8.onnx", "tokens.txt")

        assertNotNull(usable(ok, "stt"))
        assertNull(usable(missingTokens, "stt"))
        assertNull(usable(wrongFormat, "stt"))
    }

    @Test
    fun usableGroup_rejectsDuplicateFileNames() {
        val text = manifest("rules" to group("fashion-rules-v1", file("fashion_rules.json"), file("fashion_rules.json")))

        assertNull(usable(text, "rules"))
    }
}
