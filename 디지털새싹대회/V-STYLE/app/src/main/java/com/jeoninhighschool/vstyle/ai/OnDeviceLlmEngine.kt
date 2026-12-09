package com.jeoninhighschool.vstyle.ai

import android.content.Context
import android.util.Log
import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.prompt.Generation
import com.jeoninhighschool.vstyle.community.KindRewriteSuggestion
import com.jeoninhighschool.vstyle.community.KindRewriter
import com.jeoninhighschool.vstyle.data.ClothingItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.io.File
import kotlin.coroutines.cancellation.CancellationException

data class LlmStylistRequest(
    val weatherInfo: String,       // 예: "기온 5°C, 쌀쌀한 겨울 날씨"
    val situation: String,         // 예: "중요한 미팅 및 격식 있는 자리"
    val closetItems: List<ClothingItem>,
    val pinned: List<ClothingItem> = emptyList(),   // 사용자가 직접 고른 옷. 있으면 이 옷을 포함한 코디만 만든다
    val preferences: StylePreferences = StylePreferences(), // 커뮤니티 좋아요 기반 로컬 취향
    val emotionHint: String? = null // SenseVoice에서 감지된 비중립 목소리 톤 힌트
)

data class LlmStylistResponse(
    val engineName: String,        // 예: "✨ 온디바이스 AI 패션 엔진"
    val recommendedOutfits: String,
    val reasoning: String,
    val matchingTip: String
)

data class FashionDetailDescription(
    val title: String,              // 예: "미드컷 가죽 안전화 (작업화)"
    val structureAndDesign: String, // 예: "발목 위까지 올라오는 가죽 소재와 발목 보호용 패딩 칼라 적용 구조"
    val featuresAndFunction: String,// 예: "낙하물/충격 방지 단단한 토캡 및 튼튼한 금속 D링 아일렛/지퍼 체결"
    val usageAndStatusTip: String   // 예: "거친 작업 현장 및 아웃도어용 고내구성 워커/안전화 룩"
)

/** 규칙/명령 분류에 걸리지 않은 자유 발화를 온디바이스 LLM이 해석한 실행 결과. */
sealed interface FreeFormVoiceAction {
    data class Recommend(val weather: String? = null, val situation: String? = null) : FreeFormVoiceAction
    data class Search(val filter: ClosetFilter) : FreeFormVoiceAction
}

class OnDeviceLlmEngine(private val context: Context, private val store: ResourceStore) {

    /** 생성된 텍스트와 그것을 만든 엔진 이름. 화면에 어떤 엔진이 썼는지 보여 주는 데 쓴다. */
    private class GeneratedText(val text: String, val engineName: String)

    private val gemma = GemmaRuntime(context) { getGemmaModelFile() }

    private companion object {
        const val TAG = "OnDeviceLlmEngine"
        const val NANO_TIMEOUT_MS = 60_000L
        const val COMMENT_TIMEOUT_MS = 20_000L  // 설명 문장은 없어도 되므로 오래 기다리지 않는다
        const val REWRITE_TIMEOUT_MS = 8_000L   // 표현 순화 제안은 대화 흐름을 끊지 않도록 빠르게 응답한다
        const val MAX_CACHED_ANSWERS = 20
    }

    /** 서버에서 받아 설치해 둔 Gemma 모델 파일. 아직 없으면 존재하지 않는 경로를 돌려준다. */
    fun getGemmaModelFile(): File =
        store.files(ResourceManifest.GEMMA).firstOrNull { it.name.endsWith(".litertlm") }
            ?: File(context.filesDir, "gemma-not-installed")

    /**
     * Gemma 엔진을 미리 준비한다. Gemini Nano를 쓸 수 있으면 글쓰기에 Gemma가 필요 없으므로 메모리를 아끼려고 건너뛴다.
     * 모델이 없으면 아무 일도 하지 않는다(내려받지 않는다).
     */
    suspend fun warmUp() = withContext(Dispatchers.IO) {
        if (!isModelDownloaded() || isNanoAvailable()) return@withContext
        gemma.warmUp()
    }

    suspend fun isModelDownloaded(): Boolean = withContext(Dispatchers.IO) {
        val file = getGemmaModelFile()
        file.exists() && file.length() > 0
    }

    /** 내려받을 만큼의 저장 공간이 남아 있는지 본다. 여유분(200MB)을 더해서 확인한다. */
    fun hasEnoughSpace(remainingBytes: Long): Boolean =
        context.filesDir.usableSpace >= remainingBytes + 200L * 1024 * 1024

    fun generateDetailedFashionAnalysis(item: DetectedFashionItem): FashionDetailDescription {
        val lower = item.label.lowercase()
        return when {
            lower.contains("안전화") || lower.contains("작업화") || lower.contains("boot") || lower.contains("부츠") -> {
                FashionDetailDescription(
                    title = "미드컷/하이컷 가죽 안전화 (작업화)",
                    structureAndDesign = "발목 위까지 올라오는 고강도 가죽 소재의 작업화 형태로, 발목 부분에 도톰한 패딩 칼라가 덧대어진 구조입니다.",
                    featuresAndFunction = "낙하물이나 충격으로부터 발가락을 보호하는 단단한 토캡(스틸토) 내장 및 튼튼한 금속 D링 아일렛 체결 방식입니다.",
                    usageAndStatusTip = "내구성이 뛰어난 현장/아웃도어 겸용 워커로, 스트레이트 데님 팬츠 및 작업용 의류와 매치하기 좋습니다."
                )
            }
            lower.contains("크록스") || lower.contains("클로그") || lower.contains("샌들") || lower.contains("슬리퍼") -> {
                FashionDetailDescription(
                    title = "시그니처 폼 클로그 (크록스 스타일)",
                    structureAndDesign = "경량 합성수지 폼 바디에 발등 및 측면 통기성 타공 홀과 뒤꿈치 힐 스트랩이 결합된 슬리퍼/샌들 겸용 구조입니다.",
                    featuresAndFunction = "배수와 통기성이 뛰어나며, 발등 홀에 지비츠(Jibbitz) 캐릭터 참을 장식하여 나만의 개성 있는 커스텀이 가능합니다.",
                    usageAndStatusTip = "일상 및 실내외 겸용으로 편안하고 가볍게 착용할 수 있는 데일리 스포티 클로그 룩입니다."
                )
            }
            lower.contains("스니커즈") || lower.contains("운동화") -> {
                FashionDetailDescription(
                    title = "로우탑 쿠셔닝 스니커즈 / 운동화",
                    structureAndDesign = "유연한 어퍼 소재와 완충 미드솔 쿠셔닝이 접목된 로우탑 실루엣 디자인입니다.",
                    featuresAndFunction = "충격을 흡수하는 미드솔과 접지력이 뛰어난 아웃솔 패턴이 접목되어 활동성을 극대화합니다.",
                    usageAndStatusTip = "청바지, 조거 팬츠, 슬랙스 등 대부분의 데일리 캐주얼 룩에 매치하기 좋은 스탠다드 슈즈입니다."
                )
            }
            lower.contains("구두") || lower.contains("로퍼") -> {
                FashionDetailDescription(
                    title = "클래식 가죽 더비 / 로퍼 구두",
                    structureAndDesign = "매끄러운 천연/합성 가죽 어퍼와 깔끔한 토캡 라인이 돋보이는 드레스 슈즈 형태입니다.",
                    featuresAndFunction = "격식 있는 정장이나 세미 포멀 스타일링에 탁월한 정돈된 실루엣과 고급스러운 광택감을 제공합니다.",
                    usageAndStatusTip = "면접, 비즈니스 미팅, 경조사 등 포멀한 자리에 슈트 세트업과 매치하는 것을 추천합니다."
                )
            }
            lower.contains("셔츠") || lower.contains("티셔츠") || lower.contains("상의") -> {
                FashionDetailDescription(
                    title = "모던 핏 텍스처 상의",
                    structureAndDesign = "드롭 숄더 오버핏 체형 보정 실루엣과 정교한 단추/넥라인 디테일이 들어간 셔츠/티셔츠 디자인입니다.",
                    featuresAndFunction = "통기성과 촉감이 뛰어난 원단으로 제작되어 쾌적한 착용감과 내구성을 지닙니다.",
                    usageAndStatusTip = "단독으로 착용하거나 아우터 안에 인너로 레이어드하여 깔끔한 스타일을 연출할 수 있습니다."
                )
            }
            else -> {
                FashionDetailDescription(
                    title = "${item.label} 디자인 디테일",
                    structureAndDesign = "중앙 핏과 컬러감을 살려 체형을 돋보이게 해주는 오리지널 디테일 실루엣입니다.",
                    featuresAndFunction = "실용적인 재봉과 포켓/마감 처리로 일상 활동성을 극대화한 구조입니다.",
                    usageAndStatusTip = "다양한 계절 의류와 매치하여 포인트를 줄 수 있는 유용한 아이템입니다."
                )
            }
        }
    }

    /**
     * 코드가 고른 코디([outfit])에 대한 이유와 팁을 만든다. LLM이 쓰는 건 설명 문장뿐이고 옷은 바꾸지 못한다.
     * LLM을 쓸 수 없거나 답변을 해석하지 못하면 OutfitPlanner가 계산한 근거로 같은 형식의 문장을 만든다.
     */
    suspend fun describeOutfit(
        outfit: Outfit,
        request: LlmStylistRequest,
        warnings: List<String>
    ): LlmStylistResponse = withContext(Dispatchers.IO) {
        val ruleTip = ruleBasedTip(request.weatherInfo)
        val notes = (outfit.cautions + warnings).joinToString(" ")
        val generated = generateText(
            buildOutfitCommentPrompt(outfit, request),
            nanoTimeoutMs = COMMENT_TIMEOUT_MS
        )
        val comment = generated?.let { parseOutfitComment(it.text) }
        if (generated != null && comment == null) {
            Log.w(TAG, "LLM 답변을 해석하지 못해 규칙 기반 설명을 씁니다: ${generated.text}")
        }

        if (generated != null && comment != null) {
            LlmStylistResponse(
                engineName = generated.engineName,
                recommendedOutfits = outfit.describeItems(),
                reasoning = listOf(comment.first, notes).filter { it.isNotBlank() }.joinToString(" "),
                matchingTip = comment.second.ifBlank { ruleTip }
            )
        } else {
            val reason = outfit.reasons.joinToString(" ").ifBlank { "옷장에 있는 옷으로 만든 가장 무난한 조합이에요." }
            val lead = ruleBasedEmotionLead(request.emotionHint)
            LlmStylistResponse(
                engineName = "📋 규칙 기반 코디 엔진",
                recommendedOutfits = outfit.describeItems(),
                reasoning = listOfNotNull(lead, reason, notes.takeIf { it.isNotBlank() }).joinToString(" "),
                matchingTip = ruleTip
            )
        }
    }

    /**
     * 코디를 만들 옷이 부족할 때, 가진 옷에 어울리는 옷 제안([suggestion])을 만든다.
     * 코드가 만든 후보 풀에서 LLM이 번호로 고르고 이유와 팁까지 한 번에 쓴다. 고른 번호가 규칙에 맞지 않거나
     * LLM을 쓸 수 없으면, LLM의 답은 통째로 버리고 코드가 고른 기본 선택과 규칙 기반 설명을 쓴다.
     */
    suspend fun describeSuggestion(
        suggestion: OutfitSuggestion,
        request: LlmStylistRequest
    ): LlmStylistResponse = withContext(Dispatchers.IO) {
        val generated = generateText(
            buildSuggestionPrompt(suggestion, request),
            nanoTimeoutMs = COMMENT_TIMEOUT_MS
        )
        val answer = generated?.let { parseSuggestionAnswer(it.text) }
        val chosen = answer?.let { suggestion.withPicks(it.picks) }
        if (generated != null && chosen == null) {
            Log.w(TAG, "LLM 답변이 후보 규칙에 맞지 않아 규칙 기반 제안을 씁니다: ${generated.text}")
        }

        val note = "아직 상의와 하의가 모두 있어야 완성된 코디를 만들 수 있어요. 옷을 더 등록하면 옷장 안의 옷으로 코디해 드려요."
        val usedLlm = generated != null && answer != null && chosen != null
        val reason = answer?.reason?.takeIf { usedLlm && it.isNotBlank() } ?: suggestion.reasons.joinToString(" ")
        LlmStylistResponse(
            engineName = if (usedLlm) generated!!.engineName else "📋 규칙 기반 코디 엔진",
            recommendedOutfits = (chosen ?: suggestion).describe(),
            reasoning = "$reason $note",
            matchingTip = answer?.tip?.takeIf { usedLlm && it.isNotBlank() } ?: ruleBasedTip(request.weatherInfo)
        )
    }

    private fun buildSuggestionPrompt(suggestion: OutfitSuggestion, request: LlmStylistRequest): String {
        val candidates = suggestion.pool.joinToString("\n") { (category, items) ->
            val count = suggestion.suggestions.first { it.first == category }.second.size
            "$category (정확히 ${count}개 선택)\n" + items.mapIndexed { i, item -> "  ${i + 1}) $item" }.joinToString("\n")
        }
        val example = suggestion.suggestions.joinToString(", ") { (category, picks) ->
            "\"$category\": [${(1..picks.size).joinToString(", ")}]"
        }
        return """
            너는 패션 스타일리스트야. 사용자의 옷장에는 코디를 완성할 옷이 아직 부족해서, 아래 후보 중에서 가진 옷에 어울리는 아이템을 골라 줘.
            반드시 후보 번호로만 고르고, 후보에 없는 옷을 만들거나 바꾸지 마. 같은 번호를 두 번 고르지 마.
            고른 아이템이 가진 옷과 왜 어울리는지 reason에 한 문장(60자 이내), 연출 팁을 tip에 한 문장(40자 이내)으로 써 줘. 존댓말로 써.${emotionToneInstruction(request.emotionHint)}
            ```나 줄바꿈 없이 JSON을 한 줄로 출력해.
            반드시 JSON 한 개만 출력하고 다른 설명은 쓰지 마.

            [오늘의 상황]
            ${buildSituationalContext(request)}

            [가진 옷]
            ${suggestion.owned.joinToString("\n") { "• ${it.category}: ${it.label}" }}

            [후보]
            $candidates

            [참고]
            ${suggestion.reasons.joinToString(" ")}

            [출력 형식]
            {"picks": {$example}, "reason": "", "tip": ""}
        """.trimIndent()
    }

    private class SuggestionAnswer(val picks: Map<String, List<Int>>, val reason: String, val tip: String)

    /** LLM 답변(JSON)에서 고른 번호와 설명을 읽는다. JSON이 아니거나 picks가 없으면 null. */
    private fun parseSuggestionAnswer(response: String): SuggestionAnswer? {
        val start = response.indexOf('{')
        val end = response.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        return try {
            val json = JSONObject(response.substring(start, end + 1))
            val picksJson = json.optJSONObject("picks") ?: return null
            val picks = picksJson.keys().asSequence().associateWith { category ->
                val array = picksJson.optJSONArray(category) ?: return null
                (0 until array.length()).map { array.optInt(it, -1) }
            }
            SuggestionAnswer(picks, json.optString("reason").trim(), json.optString("tip").trim())
        } catch (_: Exception) {
            null
        }
    }

    private fun buildOutfitCommentPrompt(outfit: Outfit, request: LlmStylistRequest): String =
        buildStylistOutfitCommentPrompt(outfit, request)

    /** LLM 답변(JSON)에서 이유와 팁을 읽는다. 이유가 없거나 JSON이 아니면 null. */
    private fun parseOutfitComment(response: String): Pair<String, String>? {
        val start = response.indexOf('{')
        val end = response.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        return try {
            val json = JSONObject(response.substring(start, end + 1))
            val reason = json.optString("reason").trim()
            if (reason.isEmpty()) null else reason to json.optString("tip").trim()
        } catch (_: Exception) {
            null
        }
    }

    private fun ruleBasedTip(weatherInfo: String): String {
        val temperature = OutfitPlanner.parseTemperature(weatherInfo)
        return when {
            temperature != null && temperature < 15 -> "쌀쌀하니 따뜻한 목도리나 장갑을 함께 챙기면 좋아요."
            temperature != null && temperature >= 26 -> "더운 날이니 통풍이 잘되는 신발과 가벼운 가방을 추천해요."
            else -> "깔끔하게 정돈된 신발을 신으면 전체 인상이 좋아져요."
        }
    }

    /**
     * Gemini Nano(AICore)를 이 기기에서 바로 쓸 수 있는지 확인한다.
     * 지원하지 않는 기기이거나 모델을 아직 받지 않았다면 false이고, 확인만 할 뿐 다운로드는 시작하지 않는다.
     */
    suspend fun isNanoAvailable(): Boolean = withContext(Dispatchers.IO) {
        try {
            val model = Generation.getClient()
            try {
                val status = model.checkStatus()
                Log.i(TAG, "Gemini Nano 상태: $status (0=지원 안 함, 1=다운로드 필요, 2=다운로드 중, 3=사용 가능)")
                status == FeatureStatus.AVAILABLE
            } finally {
                model.close()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Log.w(TAG, "Gemini Nano 상태를 확인하지 못했습니다.", e)
            false
        }
    }

    /** Gemini Nano로 텍스트를 생성한다. 사용할 수 없는 상태이거나 실패하면 null이라 다음 엔진으로 넘어간다. */
    private suspend fun generateWithNano(prompt: String, timeoutMs: Long = NANO_TIMEOUT_MS): String? {
        return try {
            val model = Generation.getClient()
            try {
                if (model.checkStatus() != FeatureStatus.AVAILABLE) {
                    Log.i(TAG, "Gemini Nano를 사용할 수 없는 상태입니다. 다음 엔진으로 넘어갑니다.")
                    return null
                }
                withTimeoutOrNull(timeoutMs) {
                    model.generateContent(prompt).candidates.firstOrNull()?.text?.trim()?.takeIf { it.isNotEmpty() }
                }
            } finally {
                model.close()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Log.w(TAG, "Gemini Nano 생성 실패", e)
            null
        }
    }

    // 같은 질문(프롬프트)에는 같은 답이 나오므로, 최근 답을 보관해 두고 다시 묻지 않는다. 기기에서 한 번에 수십 초가 걸린다.
    // 코디, 날씨, 상황이 하나라도 다르면 프롬프트가 달라져서 새로 만든다.
    private val answerCache = object : LinkedHashMap<String, GeneratedText>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, GeneratedText>?) = size > MAX_CACHED_ANSWERS
    }

    /** 짧은 텍스트 생성. 보관해 둔 답이 있으면 그것을, 없으면 Gemini Nano를 먼저 쓰고 안 되면 Gemma를 쓴다. */
    private suspend fun generateText(
        prompt: String,
        nanoTimeoutMs: Long = NANO_TIMEOUT_MS
    ): GeneratedText? {
        synchronized(answerCache) { answerCache[prompt] }?.let {
            Log.i(TAG, "보관해 둔 답을 씁니다.")
            return it
        }
        val generated = generateWithNano(prompt, nanoTimeoutMs)?.let { GeneratedText(it, "✨ 온디바이스 AI 패션 엔진") }
            ?: generateWithGemma(prompt)?.let { GeneratedText(it, "⚡ 온디바이스 AI 패션 엔진") }
        if (generated != null) synchronized(answerCache) { answerCache[prompt] = generated }
        return generated
    }

    /**
     * 공격적·거친 어조의 커뮤니티 글/댓글을 상대를 존중하는 건설적 표현으로 순화 제안한다.
     * 온디바이스 LLM이 없거나 시간 초과·부적절한 출력이면 규칙 기반 안전한 대안으로 즉시 폴백한다.
     */
    suspend fun suggestKindRewrite(
        original: String,
        isUnsafeSuggestion: (String) -> Boolean = { false }
    ): KindRewriteSuggestion = withContext(Dispatchers.IO) {
        val prompt = KindRewriter.buildPrompt(original)
        val generated = runCatching {
            withTimeoutOrNull(REWRITE_TIMEOUT_MS) {
                generateText(prompt, nanoTimeoutMs = REWRITE_TIMEOUT_MS)
            }
        }.getOrNull()
        val parsed = KindRewriter.parseResponse(generated?.text, original)
            ?.takeUnless { isUnsafeSuggestion(it) }
        if (parsed != null) {
            KindRewriteSuggestion(
                original = original,
                suggestion = parsed,
                reason = KindRewriter.DEFAULT_REASON,
                byAi = true
            )
        } else {
            KindRewriter.fallbackSuggestion(original)
        }
    }

    /**
     * 한국어 검색어를 옷장 조건으로 해석한다. 규칙 표(ClosetQueryParser)로 못 알아들었을 때만 쓰는 보조 수단이다.
     * 모델이 없거나 답변을 해석하지 못하면 null.
     */
    suspend fun mapQueryToFilter(query: String): ClosetFilter? = withContext(Dispatchers.IO) {
        val prompt = """
            사용자가 옷장에서 옷을 찾으려고 말한 문장을 검색 조건으로 바꿔 줘.
            아래 선택지에 있는 값만 사용하고, 해당 없는 항목은 빈 문자열(tags는 빈 배열)로 둬.
            반드시 JSON 한 개만 출력하고 다른 설명은 쓰지 마.

            [선택지]
            ${ClosetQueryParser.vocabularyPrompt()}

            [출력 형식]
            {"category": "", "color": "", "tags": [], "season": ""}

            [사용자 문장]
            $query
        """.trimIndent()

        val response = generateText(prompt) ?: return@withContext null
        ClosetQueryParser.parseLlmJson(response.text)?.takeIf { !it.isEmpty }
    }

    /**
     * 규칙 기반 명령과 옷장 검색 표에 모두 걸리지 않은 자유 발화(예: "내일 결혼식인데 뭐 입지?")를
     * 단발 JSON 프롬프트로 해석해 [FreeFormVoiceAction.Recommend] 또는 [FreeFormVoiceAction.Search]로 바꾼다.
     * 대화 히스토리를 쌓지 않아 온디바이스 추론 지연을 최소화한다.
     */
    suspend fun interpretFreeFormUtterance(
        utterance: String,
        currentWeather: String,
        currentSituation: String
    ): FreeFormVoiceAction? = withContext(Dispatchers.IO) {
        val clean = utterance.trim()
        if (clean.isEmpty()) return@withContext null
        val prompt = """
            너는 패션 앱의 음성 명령 라우터야. 사용자의 자연어 발화를 보고 의도(intent)와 슬롯을 JSON 한 줄로 뽑아 줘.
            - intent는 "RECOMMEND"(옷차림/코디 조언이나 추천 필요), "SEARCH"(옷장에서 특정 조건의 옷 찾기), "UNKNOWN"(패션과 무관) 중 하나만 써.
            - RECOMMEND일 때만 발화에서 새로 언급된 날씨(weather)와 상황(situation)을 적고, 언급이 없으면 빈 문자열 ""로 둬.
            - SEARCH일 때만 아래 선택지 값으로 filter를 채워. 해당 없는 항목은 "" 또는 []로 둬.
            ```나 줄바꿈 없이 반드시 JSON 한 개만 출력해.

            [현재 앱 상태 참고]
            - 날씨: $currentWeather
            - 상황: $currentSituation

            [filter 선택지]
            ${ClosetQueryParser.vocabularyPrompt()}

            [출력 형식]
            {"intent": "RECOMMEND", "weather": "", "situation": "", "filter": {"category": "", "color": "", "tags": [], "season": ""}}

            [사용자 발화]
            $clean
        """.trimIndent()

        val response = generateText(prompt, nanoTimeoutMs = COMMENT_TIMEOUT_MS) ?: return@withContext null
        parseFreeFormVoiceJson(response.text, clean)
    }

    /**
     * 사진 속 물건(신발, 가방, 모자)의 종류, 색, 무늬, 소재를 Gemma에게 묻는다. CLIP이 먼저 큰 분류를 판정했고,
     * Gemma의 종류가 그 분류와 같을 때만 세부 종류를 채택한다. 이미 받아 둔 모델이 없으면 다운로드하지 않고 null.
     *
     * @param types 품목 이름 -> 카테고리 (예: "운동화" -> "신발")
     */
    suspend fun describeAccessory(
        imagePath: String,
        guess: ItemGuess,
        types: Map<String, String>
    ): AccessoryDetail? = withContext(Dispatchers.IO) {
        val prompt = """
            사진 속 물건의 정보를 알려 줘. 이 물건은 ${guess.category}(${guess.label})일 가능성이 높다고 미리 분석되었어.
            아래 선택지에 있는 값만 사용하고, 확실하지 않은 항목은 빈 문자열로 둬.
            반드시 JSON 한 개만 출력하고 다른 설명은 쓰지 마.

            [선택지]
            type: ${types.keys.joinToString(", ")}
            color: ${ClosetQueryParser.COLOR_NAMES.joinToString(", ")}
            pattern: ${ClosetQueryParser.PATTERN_NAMES.joinToString(", ")}
            material: ${ClosetQueryParser.MATERIAL_NAMES.joinToString(", ")}

            [출력 형식]
            {"type": "", "color": "", "pattern": "", "material": ""}
        """.trimIndent()

        val response = generateWithGemma(prompt, imagePath)
            ?: return@withContext null
        parseAccessoryDetail(response, guess, types)
    }

    private fun parseAccessoryDetail(response: String, guess: ItemGuess, types: Map<String, String>): AccessoryDetail? {
        val start = response.indexOf('{')
        val end = response.lastIndexOf('}')
        if (start < 0 || end <= start) {
            Log.w(TAG, "Gemma 답변을 해석하지 못했습니다: $response")
            return null
        }
        return try {
            val json = JSONObject(response.substring(start, end + 1))
            AccessoryDetail.validated(
                type = json.optString("type"),
                color = json.optString("color"),
                pattern = json.optString("pattern"),
                material = json.optString("material"),
                category = guess.category,
                types = types
            )
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Gemma로 텍스트를 생성한다. 모델은 첫 실행 준비나 필요할 때 받아 두며, 짧은 요청이 대용량 다운로드를
     * 몰래 시작하지 않도록 이미 설치된 경우에만 쓴다. [imagePath]를 주면 그 이미지를 보고 답한다.
     */
    private suspend fun generateWithGemma(prompt: String, imagePath: String? = null): String? {
        if (!isModelDownloaded()) return null
        return gemma.generate(prompt, imagePath)
    }
}

private fun emotionToneInstruction(emotionHint: String?): String =
    if (emotionHint.isNullOrBlank()) "" else " 사용자의 목소리 톤 정보가 있다면 공감 멘트를 자연스럽게 녹여 줘."

internal fun buildSituationalContext(request: LlmStylistRequest): String = buildString {
    appendLine("- 날씨: ${request.weatherInfo}")
    append("- 목적/상황: ${request.situation}")
    if (!request.emotionHint.isNullOrBlank()) {
        appendLine()
        append("- 사용자 목소리 톤: ${request.emotionHint}")
    }
}

internal fun ruleBasedEmotionLead(emotionHint: String?): String? {
    val hint = emotionHint?.takeIf { it.isNotBlank() } ?: return null
    return when {
        hint.contains("기분 좋고 들뜬") || hint.contains("밝고 기분 좋은") -> "오늘 기분이 좋아 보이시네요!"
        hint.contains("차분하거나 지친") || hint.contains("위로") -> "조금 지쳐 보이시는데 기분이 산뜻해질 조합으로 골라 봤어요."
        hint.contains("예민") || hint.contains("불편함") -> "편안하고 부담 없는 느낌으로 입기 좋게 맞춰 봤어요."
        hint.contains("긴장") -> "안정감 있고 차분한 인상을 주는 조합이에요."
        hint.contains("설렘") -> "설레는 기분에 어울리는 화사한 조합이에요."
        else -> null
    }
}

internal fun buildStylistOutfitCommentPrompt(outfit: Outfit, request: LlmStylistRequest): String {
    return """
        너는 패션 스타일리스트야. 아래 코디는 이미 확정되었으니 옷을 바꾸거나 다른 옷을 추가하지 마.
        이 코디가 왜 어울리는지 reason에 한 문장(60자 이내), 연출 팁을 tip에 한 문장(40자 이내)으로 써 줘. 존댓말로 써.${emotionToneInstruction(request.emotionHint)}
        ```나 줄바꿈 없이 JSON을 한 줄로 출력해.
        반드시 JSON 한 개만 출력하고 다른 설명은 쓰지 마.

        [오늘의 상황]
        ${buildSituationalContext(request)}

        [확정된 코디]
        ${outfit.describeItems()}

        [참고]
        ${outfit.reasons.joinToString(" ")}

        [출력 형식]
        {"reason": "", "tip": ""}
    """.trimIndent()
}

internal fun parseFreeFormVoiceJson(response: String, originalUtterance: String): FreeFormVoiceAction? {
    val start = response.indexOf('{')
    val end = response.lastIndexOf('}')
    if (start < 0 || end <= start) return null
    return try {
        val json = JSONObject(response.substring(start, end + 1))
        when (json.optString("intent").trim().uppercase()) {
            "RECOMMEND" -> {
                val fallbackSlots = StylistUtteranceParser.extract(originalUtterance)
                val weather = json.optString("weather").trim().takeIf { it.isNotEmpty() } ?: fallbackSlots.weather
                val situation = json.optString("situation").trim().takeIf { it.isNotEmpty() } ?: fallbackSlots.situation
                FreeFormVoiceAction.Recommend(weather = weather, situation = situation)
            }
            "SEARCH" -> {
                val filterObj = json.optJSONObject("filter") ?: json
                val parsed = ClosetQueryParser.parseFilterJsonObject(filterObj)
                val resolved = if (parsed.isEmpty) ClosetQueryParser.parse(originalUtterance) else parsed
                resolved.takeIf { !it.isEmpty }?.let { FreeFormVoiceAction.Search(it) }
            }
            else -> null
        }
    } catch (_: Exception) {
        null
    }
}
