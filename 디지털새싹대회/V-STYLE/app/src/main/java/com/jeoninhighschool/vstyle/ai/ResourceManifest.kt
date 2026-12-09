package com.jeoninhighschool.vstyle.ai

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * 서버(Config/resources.json)에 올려 두는 리소스 목록. 앱은 이것을 읽어 무엇을 새로 받을지 정한다.
 * 묶음(clip, gemma, rules, detector)마다 파일의 크기와 SHA-256이 들어 있어서, 서버의 파일을 바꾸고 이 목록만 고치면
 * 앱을 다시 배포하지 않고 업데이트할 수 있다. 목록은 tools/publish/make_manifest.py로 만든다.
 */
@Serializable
class ResourceManifest(val schemaVersion: Int, val resources: Map<String, ResourceGroup>) {

    /** 함께 받고 함께 바꾸는 파일 묶음. [format]은 앱이 이해하는 형식일 때만 받는다. */
    @Serializable
    class ResourceGroup(val version: String, val format: String, val files: List<ResourceFile>)

    /** [url]이 없으면 묶음의 기본 폴더 + [name]에서 받는다. */
    @Serializable
    class ResourceFile(val name: String, val size: Long, val sha256: String, val url: String? = null)

    /** [manifest]가 null이면 쓸 수 없는 파일이고 [problems]에 이유가 들어 있다. */
    class Checked(val manifest: ResourceManifest?, val problems: List<String>)

    /** 이 앱이 쓸 수 있는 묶음. 없거나, 앱이 모르는 형식이거나, 내용이 올바르지 않으면 null이라 지금 설치된 것을 계속 쓴다. */
    fun usableGroup(name: String, allowHttp: Boolean = false): ResourceGroup? =
        resources[name]?.takeIf { groupProblems(name, it, allowHttp).isEmpty() }

    companion object {
        const val SUPPORTED_SCHEMA = 1

        const val CLIP = "clip"
        const val GEMMA = "gemma"
        const val RULES = "rules"
        const val DETECTOR = "detector"
        const val WAKEWORD = "wakeword"   // 호출어("헤이 스타일") 모델
        const val TTS = "tts"             // 자연스러운 온디바이스 AI 음성(Supertonic-3) 모델
        const val STT = "stt"             // 온디바이스 음성인식(Silero VAD + SenseVoice) 모델
        const val PROFANITY = "profanity" // 커뮤니티 비속어 사전
        const val TOXIC = "toxic"         // 커뮤니티 유해 표현 판단 AI 모델(모델, 설정, 단어장)
        const val IMAGE_CHECK = "imagecheck" // 커뮤니티 사진 검사(코디 사진인지) 분류 문구와 임계값

        const val CLIP_MODEL = "mobileclip_s2_image.onnx"
        const val CLIP_TAG_EMBEDDINGS = "clip_tag_embeddings.json"
        const val CLIP_ITEM_EMBEDDINGS = "clip_item_embeddings.json"
        const val RULES_FILE = "fashion_rules.json"
        const val DETECTOR_MODEL = "dfine_n_fashion_v3.onnx"
        const val PROFANITY_FILE = "profanity.json"
        const val IMAGE_CHECK_FILE = "image_check.json"
        const val WAKEWORD_FILE = "ko_wakeword.onnx"
        const val TTS_DURATION_PREDICTOR = "duration_predictor.onnx"
        const val TTS_TEXT_ENCODER = "text_encoder.onnx"
        const val TTS_VECTOR_ESTIMATOR = "vector_estimator.onnx"
        const val TTS_VOCODER = "vocoder.onnx"
        const val TTS_CONFIG = "tts.json"
        const val TTS_UNICODE_INDEXER = "unicode_indexer.json"
        const val TTS_VOICE_STYLE = "F1.json"
        const val STT_VAD_MODEL = "silero_vad.onnx"
        const val STT_MODEL = "model.int8.onnx"
        const val STT_TOKENS = "tokens.txt"
        const val TOXIC_MODEL_FILE = "kcelectra_small_toxic_int8.onnx"
        const val TOXIC_CONFIG_FILE = "kcelectra_small_toxic_config.json"
        const val TOXIC_VOCAB_FILE = "kcelectra_small_toxic_vocab.txt"

        /**
         * 앱이 이해하는 형식. 입력 크기나 출력 구조가 다른 모델을 올려도, 그 형식을 모르는 앱은 받지 않고 지금 것을 쓴다.
         * 앱 코드를 새 형식에 맞게 고칠 때 여기 값을 함께 올린다.
         */
        val SUPPORTED_FORMATS = mapOf(
            CLIP to "mobileclip-s2-fp16w-v1",
            GEMMA to "litertlm-gemma4-vision-v1",
            RULES to "fashion-rules-v1",
            DETECTOR to "dfine-n-fashion-416-v2",
            WAKEWORD to "oww-ko-v1",
            TTS to "supertonic-3-onnx-v1",
            STT to "sensevoice-silero-onnx-v1",
            PROFANITY to "profanity-v1",
            TOXIC to "toxic-v1",
            IMAGE_CHECK to "image-check-v1"
        )

        // 묶음별로 꼭 있어야 하는 파일 이름. gemma는 이름이 자유롭고 .litertlm 파일 하나여야 한다.
        private val REQUIRED_FILES = mapOf(
            CLIP to setOf(CLIP_MODEL, CLIP_TAG_EMBEDDINGS, CLIP_ITEM_EMBEDDINGS),
            RULES to setOf(RULES_FILE),
            DETECTOR to setOf(DETECTOR_MODEL),
            WAKEWORD to setOf(WAKEWORD_FILE),
            TTS to setOf(
                TTS_DURATION_PREDICTOR,
                TTS_TEXT_ENCODER,
                TTS_VECTOR_ESTIMATOR,
                TTS_VOCODER,
                TTS_CONFIG,
                TTS_UNICODE_INDEXER,
                TTS_VOICE_STYLE
            ),
            STT to setOf(STT_VAD_MODEL, STT_MODEL, STT_TOKENS),
            PROFANITY to setOf(PROFANITY_FILE),
            TOXIC to setOf(TOXIC_MODEL_FILE, TOXIC_CONFIG_FILE, TOXIC_VOCAB_FILE),
            IMAGE_CHECK to setOf(IMAGE_CHECK_FILE)
        )

        /**
         * 서버 resources.json에 tts 항목이 아직 없어도 설정에서 자체 서버(MODELS_BASE_URL) 기준으로
         * 내려받을 수 있도록 고정한 Supertonic-3 기본 묶음.
         */
        fun defaultTtsGroup(): ResourceGroup = ResourceGroup(
            version = "2026-11-12.3",
            format = SUPPORTED_FORMATS.getValue(TTS),
            files = listOf(
                ResourceFile(TTS_CONFIG, 8253L, "42078d3aef1cd43ab43021f3c54f47d2d75ceb4e75f627f118890128b06a0d09"),
                ResourceFile(TTS_UNICODE_INDEXER, 277676L, "9bf7346e43883a81f8645c81224f786d43c5b57f3641f6e7671a7d6c493cb24f"),
                ResourceFile(TTS_VOICE_STYLE, 292046L, "bbdec6ee00231c2c742ad05483df5334cab3b52fda3ba38e6a07059c4563dbc2"),
                ResourceFile(TTS_DURATION_PREDICTOR, 3700147L, "c3eb91414d5ff8a7a239b7fe9e34e7e2bf8a8140d8375ffb14718b1c639325db"),
                ResourceFile(TTS_TEXT_ENCODER, 36416150L, "c7befd5ea8c3119769e8a6c1486c4edc6a3bc8365c67621c881bbb774b9902ff"),
                ResourceFile(TTS_VECTOR_ESTIMATOR, 256534781L, "883ac868ea0275ef0e991524dc64f16b3c0376efd7c320af6b53f5b780d7c61c"),
                ResourceFile(TTS_VOCODER, 101424195L, "085de76dd8e8d5836d6ca66826601f615939218f90e519f70ee8a36ed2a4c4ba")
            )
        )

        private val SHA256_PATTERN = Regex("[0-9a-fA-F]{64}")
        private val json = Json { ignoreUnknownKeys = true }

        fun parse(text: String): ResourceManifest = json.decodeFromString(serializer(), text)

        /** 읽고 형식 버전까지 확인한다. 묶음별 내용은 [usableGroup]이 따로 검사하므로, 한 묶음이 이상해도 나머지는 쓴다. */
        fun check(text: String): Checked {
            val manifest = try {
                parse(text)
            } catch (e: Exception) {
                return Checked(null, listOf("JSON을 읽지 못했어요: ${e.message}"))
            }
            if (manifest.schemaVersion != SUPPORTED_SCHEMA) {
                return Checked(null, listOf("목록 형식 버전 ${manifest.schemaVersion}은(는) 이 앱이 지원하지 않아요 (지원: $SUPPORTED_SCHEMA)"))
            }
            return Checked(manifest, emptyList())
        }

        fun groupProblems(name: String, group: ResourceGroup, allowHttp: Boolean = false): List<String> = buildList {
            val supported = SUPPORTED_FORMATS[name]
            if (supported == null) add("$name: 앱이 모르는 묶음이에요")
            else if (group.format != supported) add("$name: 형식 ${group.format}은(는) 지원하지 않아요 (지원: $supported)")
            if (group.version.isBlank()) add("$name: version이 비어 있어요")
            if (group.files.isEmpty()) add("$name: 파일이 없어요")

            val names = group.files.map { it.name }
            if (names.size != names.toSet().size) add("$name: 파일 이름이 겹쳐요")
            val required = REQUIRED_FILES[name]
            if (required != null && names.toSet() != required) add("$name: 파일이 $required 여야 해요 (현재 $names)")
            if (name == GEMMA && (group.files.size != 1 || !group.files.single().name.endsWith(".litertlm"))) {
                add("$name: .litertlm 파일 하나여야 해요")
            }

            for (file in group.files) {
                // 파일 이름으로 다른 폴더에 쓰지 못하게 막는다
                if (file.name.isBlank() || "/" in file.name || "\\" in file.name || file.name.startsWith(".")) add("$name: 파일 이름 ${file.name}이(가) 올바르지 않아요")
                if (file.size <= 0) add("$name/${file.name}: size가 올바르지 않아요")
                if (!SHA256_PATTERN.matches(file.sha256)) add("$name/${file.name}: sha256이 올바르지 않아요")
                val url = file.url
                if (url != null && !(url.startsWith("https://") || (allowHttp && url.startsWith("http://")))) {
                    add("$name/${file.name}: url은 https여야 해요")
                }
            }
        }
    }
}
