package com.jeoninhighschool.vstyle.speech

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.text.Normalizer
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.sqrt
import kotlin.random.Random

@Serializable
data class SupertonicConfig(
    val ae: AeConfig,
    val ttl: TtlConfig
) {
    @Serializable
    data class AeConfig(
        val sample_rate: Int,
        val base_chunk_size: Int
    )

    @Serializable
    data class TtlConfig(
        val chunk_compress_factor: Int,
        val latent_dim: Int
    )
}

@Serializable
data class SupertonicVoiceStyleFile(
    val style_ttl: StyleTensor,
    val style_dp: StyleTensor
) {
    @Serializable
    data class StyleTensor(
        val dims: List<Int>,
        val data: List<List<List<Float>>>
    )
}

class LoadedVoiceStyle(
    val ttlDims: LongArray,
    val ttlFlat: FloatArray,
    val dpDims: LongArray,
    val dpFlat: FloatArray
)

/**
 * Supertonic-3 온디바이스 TTS 전처리·청킹·토크나이저·텐서 수학 유틸리티.
 * Android 프레임워크 의존성이 없어 JVM 단위 테스트로 직접 검증한다.
 */
object SupertonicTextProcessor {

    private val json = Json { ignoreUnknownKeys = true }

    private val availableLangs = setOf(
        "en", "ko", "ja", "ar", "bg", "cs", "da", "de", "el", "es", "et",
        "fi", "fr", "hi", "hr", "hu", "id", "it", "lt", "lv", "nl", "pl",
        "pt", "ro", "ru", "sk", "sl", "sv", "tr", "uk", "vi", "na"
    )

    private val symbolReplacements = listOf(
        "–" to "-",
        "‑" to "-",
        "—" to "-",
        "_" to " ",
        "\u201C" to "\"",
        "\u201D" to "\"",
        "\u2018" to "'",
        "\u2019" to "'",
        "´" to "'",
        "`" to "'",
        "[" to " ",
        "]" to " ",
        "|" to " ",
        "/" to " ",
        "#" to " ",
        "→" to " ",
        "←" to " "
    )

    private val exprReplacements = listOf(
        "@" to " at ",
        "e.g.," to "for example, ",
        "i.e.," to "that is, "
    )

    private val stripSymbolsRegex = Regex("""[♥☆♡©\\]""")
    private val multiSpaceRegex = Regex("""\s+""")
    private val paragraphSplitRegex = Regex("""\n\s*\n+""")
    private val sentenceSplitRegex = Regex(
        """(?<!Mr\.)(?<!Mrs\.)(?<!Ms\.)(?<!Dr\.)(?<!Prof\.)(?<!Sr\.)(?<!Jr\.)(?<!Ph\.D\.)(?<!etc\.)(?<!e\.g\.)(?<!i\.e\.)(?<!vs\.)(?<!Inc\.)(?<!Ltd\.)(?<!Co\.)(?<!Corp\.)(?<!St\.)(?<!Ave\.)(?<!Blvd\.)(?<![A-Z]\.)(?<=[.!?])\s+"""
    )
    private val endsWithPunctuationRegex = Regex(""".*[.!?;:,'"“”‘’)\]}…。」』】〉》›»]$""")

    fun parseConfig(rawJson: String): SupertonicConfig {
        val cfg = json.decodeFromString(SupertonicConfig.serializer(), rawJson)
        require(cfg.ae.sample_rate > 0 && cfg.ae.base_chunk_size > 0) { "잘못된 ae 설정입니다" }
        require(cfg.ttl.chunk_compress_factor > 0 && cfg.ttl.latent_dim > 0) { "잘못된 ttl 설정입니다" }
        return cfg
    }

    fun parseIndexer(rawJson: String): IntArray {
        val list = json.decodeFromString<List<Int>>(rawJson)
        require(list.isNotEmpty()) { "unicode_indexer.json이 비어 있습니다" }
        return list.toIntArray()
    }

    fun parseVoiceStyle(rawJson: String): LoadedVoiceStyle {
        val parsed = json.decodeFromString(SupertonicVoiceStyleFile.serializer(), rawJson)
        val (ttlDims, ttlFlat) = flattenStyleTensor("style_ttl", parsed.style_ttl)
        val (dpDims, dpFlat) = flattenStyleTensor("style_dp", parsed.style_dp)
        return LoadedVoiceStyle(ttlDims, ttlFlat, dpDims, dpFlat)
    }

    private fun flattenStyleTensor(
        name: String,
        tensor: SupertonicVoiceStyleFile.StyleTensor
    ): Pair<LongArray, FloatArray> {
        require(tensor.dims.size == 3 && tensor.dims.all { it > 0 }) { "$name 차원이 올바르지 않습니다" }
        val expected = tensor.dims[0] * tensor.dims[1] * tensor.dims[2]
        val flat = ArrayList<Float>(expected)
        for (b in tensor.data) {
            for (r in b) {
                flat.addAll(r)
            }
        }
        require(flat.size == expected) { "$name 데이터 크기(${flat.size})가 dims($expected)와 다릅니다" }
        return longArrayOf(tensor.dims[0].toLong(), tensor.dims[1].toLong(), tensor.dims[2].toLong()) to flat.toFloatArray()
    }

    private fun removeEmojis(text: String): String {
        val sb = StringBuilder(text.length)
        var i = 0
        while (i < text.length) {
            val cp = Character.codePointAt(text, i)
            val charCount = Character.charCount(cp)
            val isEmoji = (cp in 0x1F600..0x1F64F) ||
                (cp in 0x1F300..0x1F5FF) ||
                (cp in 0x1F680..0x1F6FF) ||
                (cp in 0x1F700..0x1F77F) ||
                (cp in 0x1F780..0x1F7FF) ||
                (cp in 0x1F800..0x1F8FF) ||
                (cp in 0x1F900..0x1F9FF) ||
                (cp in 0x1FA00..0x1FA6F) ||
                (cp in 0x1FA70..0x1FAFF) ||
                (cp in 0x2600..0x26FF) ||
                (cp in 0x2700..0x27BF) ||
                (cp in 0x1F1E6..0x1F1FF)
            if (!isEmoji) {
                sb.appendCodePoint(cp)
            }
            i += charCount
        }
        return sb.toString()
    }

    /** Supertonic-2 공식 전처리 규칙을 적용해 `<ko>...</ko>` 형태를 만든다. 말할 내용이 없으면 빈 문자열을 돌려준다. */
    fun preprocessText(raw: String, lang: String = "ko"): String {
        require(lang in availableLangs) { "지원하지 않는 언어입니다: $lang" }
        var text = Normalizer.normalize(raw, Normalizer.Form.NFKD)
        text = removeEmojis(text)
        for ((from, to) in symbolReplacements) {
            text = text.replace(from, to)
        }
        text = stripSymbolsRegex.replace(text, "")
        for ((from, to) in exprReplacements) {
            text = text.replace(from, to)
        }
        text = text.replace(" ,", ",")
            .replace(" .", ".")
            .replace(" !", "!")
            .replace(" ?", "?")
            .replace(" ;", ";")
            .replace(" :", ":")
            .replace(" '", "'")
        while ("\"\"" in text) text = text.replace("\"\"", "\"")
        while ("''" in text) text = text.replace("''", "'")
        while ("``" in text) text = text.replace("``", "`")

        text = multiSpaceRegex.replace(text, " ").trim()
        if (text.isEmpty()) return ""
        if (!endsWithPunctuationRegex.matches(text)) {
            text += "."
        }
        return "<$lang>$text</$lang>"
    }

    /** 한국어 문장을 지연·메모리 부담이 적은 길이(기본 120자) 청크로 나눈다. */
    fun chunkText(text: String, maxLen: Int = 120): List<String> {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return emptyList()
        val paragraphs = paragraphSplitRegex.split(trimmed).map { it.trim() }.filter { it.isNotEmpty() }
        val chunks = mutableListOf<String>()
        for (paragraph in paragraphs) {
            val sentences = sentenceSplitRegex.split(paragraph).map { it.trim() }.filter { it.isNotEmpty() }
            var current = ""
            for (sentence in sentences) {
                if (sentence.length > maxLen) {
                    if (current.isNotEmpty()) {
                        chunks.add(current)
                        current = ""
                    }
                    chunks.addAll(splitLongSentence(sentence, maxLen))
                } else if (current.isEmpty()) {
                    current = sentence
                } else if (current.length + 1 + sentence.length <= maxLen) {
                    current = "$current $sentence"
                } else {
                    chunks.add(current)
                    current = sentence
                }
            }
            if (current.isNotEmpty()) chunks.add(current)
        }
        return chunks
    }

    private fun splitLongSentence(sentence: String, maxLen: Int): List<String> {
        val result = mutableListOf<String>()
        var remaining = sentence.trim()
        while (remaining.length > maxLen) {
            val window = remaining.substring(0, maxLen)
            var splitAt = listOf(
                window.lastIndexOf(','),
                window.lastIndexOf('·'),
                window.lastIndexOf(' ')
            ).maxOrNull()?.takeIf { it >= maxLen / 3 } ?: (maxLen - 1)
            if (splitAt > 0 && Character.isHighSurrogate(remaining[splitAt]) &&
                splitAt + 1 < remaining.length && Character.isLowSurrogate(remaining[splitAt + 1])
            ) {
                splitAt--
            }
            val head = remaining.substring(0, splitAt + 1).trim()
            if (head.isNotEmpty()) result.add(head)
            remaining = remaining.substring(splitAt + 1).trim()
        }
        if (remaining.isNotEmpty()) result.add(remaining)
        return result
    }

    /** 전처리된 문자열을 토큰 ID 배열로 바꾼다. 인덱서에 없는(-1) 코드포인트는 건너뛰어 ONNX 오류를 막는다. */
    fun encode(preprocessedText: String, indexer: IntArray): LongArray {
        val ids = ArrayList<Long>(preprocessedText.length)
        var i = 0
        while (i < preprocessedText.length) {
            val cp = Character.codePointAt(preprocessedText, i)
            if (cp in indexer.indices) {
                val token = indexer[cp]
                if (token >= 0) ids.add(token.toLong())
            }
            i += Character.charCount(cp)
        }
        return ids.toLongArray()
    }

    fun latentLength(durationSeconds: Float, sampleRate: Int, baseChunkSize: Int, chunkCompress: Int): Int {
        val wavLen = max(1L, (durationSeconds * sampleRate).toLong())
        val chunkSize = baseChunkSize * chunkCompress
        return ((wavLen + chunkSize - 1L) / chunkSize).toInt().coerceAtLeast(1)
    }

    /** Box-Muller 정규분포 난수로 `[1, latentDim, latentLen]` 잠재 노이즈를 채운다. */
    fun sampleNoisyLatent(latentDim: Int, latentLen: Int, rng: Random = Random.Default): FloatArray {
        val out = FloatArray(latentDim * latentLen)
        for (i in out.indices) {
            val u1 = max(1e-10, rng.nextDouble())
            val u2 = rng.nextDouble()
            out[i] = (sqrt(-2.0 * ln(u1)) * cos(2.0 * PI * u2)).toFloat()
        }
        return out
    }
}
