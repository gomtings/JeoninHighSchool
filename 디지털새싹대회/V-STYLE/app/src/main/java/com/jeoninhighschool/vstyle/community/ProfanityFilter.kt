package com.jeoninhighschool.vstyle.community

import android.content.Context
import com.jeoninhighschool.vstyle.ai.ResourceManifest
import com.jeoninhighschool.vstyle.ai.ResourceStore
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * 글·댓글을 서버로 보내기 전에 하는 비속어 검사. 서버가 기다리지 않고 바로 안내하기 위한 편의 기능이다.
 * 서버(server/lib.php)도 같은 사전으로 다시 검사하므로, 이 검사를 건너뛰어도 등록은 서버에서 막힌다.
 * 사전은 server/profanity.json과 같은 내용이어야 한다 (ProfanityFilterTest가 두 파일이 같은지 확인한다).
 */
class ProfanityFilter(private val general: List<String>, private val immediate: List<String>) {

    // 사전 단어들의 자모 분해형 및 쌍자음 단순화형 캐싱
    private val decomposedImmediate = immediate.flatMap { word ->
        val d = decompose(normalize(word))
        listOf(d, simplifyJamo(d))
    }.filter { it.isNotBlank() }.toSet()

    private val decomposedGeneral = general.flatMap { word ->
        val d = decompose(normalize(word))
        listOf(d, simplifyJamo(d))
    }.filter { it.isNotBlank() }.toSet()

    /** 비속어면 경고 점수(1.0 또는 1.5), 아니면 0 */
    fun penalty(text: String): Float {
        if (general.isEmpty() && immediate.isEmpty()) return 0f

        // 1. 화이트리스트(정상 단어) 마스킹으로 오탐 방지 (예: 시발점, 개나리, classic, sunglasses)
        val masked = maskWhitelist(text)

        // 2. 검사 대상 변형 텍스트 생성 (반복 축약, 영타 변환, Leet 변환, 기호/숫자 끼워넣기 제거 등)
        val variants = generateVariants(masked)

        // 3. 즉시 차단 표현 검사 (1.5점)
        for (variant in variants) {
            if (immediate.any { variant.contains(it) }) return 1.5f
            val decomp = decompose(variant)
            val simplified = simplifyJamo(decomp)
            if (decomposedImmediate.any { decomp.contains(it) || simplified.contains(it) }) return 1.5f
        }

        // 4. 일반 비속어 검사 (1.0점)
        for (variant in variants) {
            if (general.any { variant.contains(it) }) return 1.0f
            val decomp = decompose(variant)
            val simplified = simplifyJamo(decomp)
            if (decomposedGeneral.any { decomp.contains(it) || simplified.contains(it) }) return 1.0f
        }

        return 0f
    }

    fun isProfane(text: String): Boolean = penalty(text) > 0f

    companion object {
        private val IGNORED = Regex("""[\s~!@#$%^&*()_+\-=\[\]{};':"\\|,.<>/?]""")
        private val IN_BETWEEN_NUM_SYMBOL = Regex("""(?<=[가-힣ㄱ-ㅎa-zA-Z])[0-9!@#$^&*~_](?=[가-힣ㄱ-ㅎa-zA-Z])""")
        private val ELONGATED_VOWEL = Regex("""(?<=[가-힣])[이으아어오우애예]{2,}""")
        private val REPEATED_CHAR = Regex("""(.)\1+""")

        // 정상 문맥에서 쓰이는 단어 (금지어 오탐 방지 화이트리스트 - 한국어 및 영어)
        private val WHITELIST = listOf(
            // 한국어
            "시발점", "시발역", "시발유",
            "개나리", "개살구", "개미", "개발", "개혁", "개인", "개성", "개구리", "개선", "개방", "개최",
            "보좌관", "보조배터리", "보조지갑",
            "성기능", "변신", "병사",
            // 영어
            "classic", "sunglasses", "glasses", "glass", "class", "grass", "pass", "passion",
            "assistant", "associate", "cocktail", "peacock", "title", "assume", "hello", "bass"
        )

        private val LEET_MAP = mapOf(
            '@' to 'a',
            '$' to 's',
            '0' to 'o',
            '1' to 'i',
            '3' to 'e',
            '4' to 'a',
            '5' to 's',
            '7' to 't',
            '8' to 'b',
            '!' to 'i'
        )

        private val CHOSUNG = charArrayOf(
            'ㄱ', 'ㄲ', 'ㄴ', 'ㄷ', 'ㄸ', 'ㄹ', 'ㅁ', 'ㅂ', 'ㅃ', 'ㅅ', 'ㅆ', 'ㅇ', 'ㅈ', 'ㅉ', 'ㅊ', 'ㅋ', 'ㅌ', 'ㅍ', 'ㅎ'
        )
        private val JUNGSUNG = charArrayOf(
            'ㅏ', 'ㅐ', 'ㅑ', 'ㅒ', 'ㅓ', 'ㅔ', 'ㅕ', 'ㅖ', 'ㅗ', 'ㅘ', 'ㅙ', 'ㅚ', 'ㅛ', 'ㅜ', 'ㅝ', 'ㅞ', 'ㅟ', 'ㅠ', 'ㅡ', 'ㅢ', 'ㅣ'
        )
        private val JONGSUNG = arrayOf(
            "", "ㄱ", "ㄲ", "ㄳ", "ㄴ", "ㄵ", "ㄶ", "ㄷ", "ㄹ", "ㄺ", "ㄻ", "ㄼ", "ㄽ", "ㄾ", "ㄿ", "ㅀ", "ㅁ", "ㅂ", "ㅄ", "ㅅ", "ㅆ", "ㅇ", "ㅈ", "ㅊ", "ㅋ", "ㅌ", "ㅍ", "ㅎ"
        )

        private val QWERTY_TO_JAMO = mapOf(
            'r' to "ㄱ", 'R' to "ㄲ", 's' to "ㄴ", 'e' to "ㄷ", 'E' to "ㄸ",
            'f' to "ㄹ", 'a' to "ㅁ", 'q' to "ㅂ", 'Q' to "ㅃ", 't' to "ㅅ",
            'T' to "ㅆ", 'd' to "ㅇ", 'w' to "ㅈ", 'W' to "ㅉ", 'c' to "ㅊ",
            'z' to "ㅋ", 'x' to "ㅌ", 'v' to "ㅍ", 'g' to "ㅎ",
            'k' to "ㅏ", 'o' to "ㅐ", 'i' to "ㅑ", 'O' to "ㅒ", 'j' to "ㅓ",
            'p' to "ㅔ", 'u' to "ㅕ", 'P' to "ㅖ", 'h' to "ㅗ", 'y' to "ㅛ",
            'n' to "ㅜ", 'b' to "ㅠ", 'm' to "ㅡ", 'l' to "ㅣ"
        )

        /** 서버와 같은 규칙: 공백·기호를 지우고 영문은 소문자로 맞춘다 (띄어 쓰거나 기호를 끼워 넣은 우회 대비) */
        internal fun normalize(text: String): String = IGNORED.replace(text.lowercase(), "")

        internal fun maskWhitelist(text: String): String {
            var result = text
            for (word in WHITELIST) {
                // 대소문자 무시하고 화이트리스트 어휘 공백 치환
                result = result.replace(Regex(Regex.escape(word), RegexOption.IGNORE_CASE), " ")
            }
            return result
        }

        /** 영문 Leet 변환 (@ -> a, $ -> s, 1 -> i, 0 -> o 등) */
        internal fun normalizeLeet(text: String): String {
            val sb = StringBuilder()
            for (ch in text.lowercase()) {
                val mapped = LEET_MAP[ch]
                if (mapped != null) sb.append(mapped) else sb.append(ch)
            }
            return sb.toString()
        }

        internal fun qwertyToJamo(text: String): String {
            val sb = StringBuilder()
            for (ch in text) {
                val jamo = QWERTY_TO_JAMO[ch]
                if (jamo != null) sb.append(jamo) else sb.append(ch)
            }
            return sb.toString()
        }

        /** 한글 음절을 초성, 중성, 종성 자모로 분해 */
        internal fun decompose(text: String): String {
            val sb = StringBuilder()
            for (ch in text) {
                if (ch in '\uAC00'..'\uD7A3') {
                    val code = ch.code - 0xAC00
                    val cho = code / (21 * 28)
                    val jung = (code % (21 * 28)) / 28
                    val jong = code % 28
                    sb.append(CHOSUNG[cho])
                    sb.append(JUNGSUNG[jung])
                    if (jong > 0) sb.append(JONGSUNG[jong])
                } else {
                    sb.append(ch)
                }
            }
            return sb.toString()
        }

        /** 쌍자음(ㄲ, ㄸ, ㅃ, ㅆ, ㅉ)을 단자음으로 단순화하여 변형 매칭 허용 */
        internal fun simplifyJamo(text: String): String {
            val sb = StringBuilder()
            for (ch in text) {
                when (ch) {
                    'ㄲ' -> sb.append('ㄱ')
                    'ㄸ' -> sb.append('ㄷ')
                    'ㅃ' -> sb.append('ㅂ')
                    'ㅆ' -> sb.append('ㅅ')
                    'ㅉ' -> sb.append('ㅈ')
                    else -> sb.append(ch)
                }
            }
            return sb.toString()
        }

        internal fun generateVariants(text: String): Set<String> {
            val variants = mutableSetOf<String>()
            val base = normalize(text)
            if (base.isNotBlank()) variants.add(base)

            // 영문 Leet 치환 변형본 (예: b1tch -> bitch, sh1t -> shit, a$$hole -> asshole)
            val leetText = normalizeLeet(text)
            val normalizedLeet = normalize(leetText)
            if (normalizedLeet.isNotBlank()) {
                variants.add(normalizedLeet)
                // Leet 치환 후 반복 문자 축약
                val collapsedLeet = normalize(REPEATED_CHAR.replace(normalizedLeet, "$1"))
                if (collapsedLeet.isNotBlank()) variants.add(collapsedLeet)
            }

            // 문자 사이에 낀 숫자/기호 제거 (예: 시1발 -> 시발, ㅅ1ㅂ -> ㅅㅂ, f*ck -> fck)
            val withoutInBetween = normalize(IN_BETWEEN_NUM_SYMBOL.replace(text, ""))
            if (withoutInBetween.isNotBlank()) variants.add(withoutInBetween)

            // 장음/연속 모음 반복 제거 (예: 시이이발 -> 시발, 개애애새끼 -> 개새끼)
            val withoutElongated = normalize(ELONGATED_VOWEL.replace(text, ""))
            if (withoutElongated.isNotBlank()) variants.add(withoutElongated)

            // 연속된 동일 문자 축약 (예: fuuuuck -> fuck, shiiiit -> shit, 시발ㅋㅋㅋㅋ -> 시발ㅋ)
            val collapsed = normalize(REPEATED_CHAR.replace(base, "$1"))
            if (collapsed.isNotBlank()) variants.add(collapsed)

            // 영타를 한글 자모로 변환 (예: tlqkf -> ㅅㅣㅂㅏㄹ)
            val qwertyJamo = qwertyToJamo(text.trim())
            val normalizedQwerty = normalize(qwertyJamo)
            if (normalizedQwerty.isNotBlank()) variants.add(normalizedQwerty)

            return variants
        }

        fun fromJson(json: String): ProfanityFilter {
            val root = Json.parseToJsonElement(json).jsonObject
            fun list(key: String) = root.getValue(key).jsonArray.map { it.jsonPrimitive.content }
            return ProfanityFilter(list("general"), list("immediate"))
        }

        /**
         * 서버에서 받은 사전을 설치하기 전에 검사한다. 읽을 수 없거나 비어 있으면(잘못 올린 파일) 이유를 돌려주고, 통과하면 null.
         * 빈 사전을 그대로 설치하면 비속어가 모두 통과하므로 막는다.
         */
        fun problemWith(json: String): String? = try {
            val filter = fromJson(json)
            if (filter.general.isEmpty()) "general 목록이 비어 있어요"
            else if (filter.general.any { it.isBlank() } || filter.immediate.any { it.isBlank() }) "빈 단어가 들어 있어요"
            else null
        } catch (e: Exception) {
            "사전을 읽지 못했어요: ${e.message}"
        }

        /** 앱에 들어 있는 사전을 읽는다. 읽지 못하면 아무것도 막지 않는 필터를 돌려준다 (서버가 다시 검사한다). */
        fun fromAssets(context: Context): ProfanityFilter =
            runCatching {
                fromJson(context.assets.open("profanity.json").bufferedReader(Charsets.UTF_8).use { it.readText() })
            }.getOrElse { ProfanityFilter(emptyList(), emptyList()) }
    }
}

/**
 * 지금 쓸 비속어 사전을 가져온다. 서버에서 받아 설치해 둔 최신본이 있으면 그것을, 없거나 쓸 수 없으면 앱에 내장된 사전을 쓴다.
 * 받는 것은 ResourceUpdater가 하고(설치 전에 [ProfanityFilter.problemWith]로 검사), 새로 설치되면 [reload]를 불러 다시 읽게 한다.
 */
class ProfanityRepository(private val context: Context, private val store: ResourceStore) {
    private val lock = Any()
    private var cached: ProfanityFilter? = null

    fun current(): ProfanityFilter = synchronized(lock) { cached ?: load().also { cached = it } }

    fun reload() = synchronized(lock) { cached = null }

    private fun load(): ProfanityFilter {
        store.file(ResourceManifest.PROFANITY, ResourceManifest.PROFANITY_FILE)?.let { file ->
            val text = file.readText(Charsets.UTF_8)
            if (ProfanityFilter.problemWith(text) == null) return ProfanityFilter.fromJson(text)
        }
        return ProfanityFilter.fromAssets(context)
    }
}
