package com.jeoninhighschool.vstyle.speech

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import android.util.Log
import com.jeoninhighschool.vstyle.ai.ResourceManifest
import com.jeoninhighschool.vstyle.ai.ResourceStore
import com.jeoninhighschool.vstyle.ui.VStyleHaptics
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.Closeable
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.max

enum class VoiceCommand {
    SCAN,            // 스캔/촬영
    SEARCH,          // 옷장에서 옷 찾기 (예: 파란 청바지 찾아줘)
    SELECT_ITEM,     // 옷장에서 옷 바로 선택 (예: 파란 청바지 골라줘, 1번 선택해줘)
    CLEAR_SELECTION, // 선택한 옷 모두 해제
    REGISTER,        // 인식된 물건 등록해
    GOTO_CLOSET,     // 내 옷장 보기
    GOTO_CAMERA,     // 카메라 스캔 화면 보기
    GOTO_HOME,       // 홈 화면 보기
    GOTO_COMMUNITY,  // 커뮤니티 보기
    COMMUNITY_POST,  // 커뮤니티에 음성으로 게시글/추천 요청 등록
    GOTO_SETTINGS,   // 설정 보기
    RECOMMEND,       // 코디 추천해줘
    NEXT_OUTFIT,     // 다른 코디 보여줘
    READ_AGAIN,      // 다시 읽어줘
    STOP,            // 정지/음소거
    GO_BACK,         // 뒤로 가기
    GUIDE_ON,        // 음성 안내 켜기
    GUIDE_OFF,       // 음성 안내 끄기
    POST_LIKE,       // 커뮤니티에서 보고 있는 글에 좋아요
    POST_VOTE,       // 커뮤니티에서 보고 있는 글의 투표(1번/2번)
    POST_COMMENT,    // 커뮤니티에서 보고 있는 글에 댓글 달기
    SHARE_OUTFIT,    // 지금 코디를 가족·지인에게 문자로 보내 의견 받기
    READ_SHARE_COMMENTS, // 가족·지인이 남긴 의견 읽어 주기
    UNDO_REGISTER,   // 방금 등록한 옷을 옷장에서 빼기
    EDIT_ITEM,       // 옷장의 옷 삭제 / 이름 바꾸기 / 계절 바꾸기
    UNKNOWN
}

/** 음성으로 앱 전체를 조작하는 동작(화면과 무관). */
enum class AppVoiceAction { BACK, GUIDE_ON, GUIDE_OFF }

/** 코디 공유 음성 요청: [SEND]는 지금 코디를 문자로 보내기, [READ]는 받은 의견 읽기. */
enum class ShareVoiceRequest { SEND, READ }

/** 커뮤니티 화면에서 지금 보고 있는 글에 하는 음성 동작. [choice]는 투표일 때 "A"(1번) 또는 "B"(2번). */
data class CommunityVoiceAction(val type: Type, val choice: String? = null) {
    enum class Type { LIKE, VOTE, COMMENT }
}

data class VoiceCommunityPostDraft(
    val content: String,
    val situation: String?,
    val wantsRecommendation: Boolean,
    val wantsVote: Boolean,
    val pollA: String? = null,
    val pollB: String? = null
)

private val SENSEVOICE_TAG_REGEX = Regex("""<\|[^|>]+\|>""")

private val SENSEVOICE_EMOTION_GUIDANCE = mapOf(
    "HAPPY" to "기분 좋고 들뜬 톤(밝고 긍정적인 분위기 반영)",
    "SAD" to "다소 차분하거나 지친 톤(따뜻하고 기분 전환이 되는 위로 톤 반영)",
    "ANGRY" to "예민하거나 피로가 느껴지는 톤(부드럽고 편안한 배려 톤 반영)",
    "SURPRISED" to "설렘이나 기대감이 느껴지는 톤",
    "FEARFUL" to "긴장감이 느껴지는 톤(안정감 있는 격려 톤 반영)",
    "DISGUSTED" to "불편함이나 피로감이 느껴지는 톤(산뜻하고 부담 없는 톤 반영)"
)

/** SenseVoice 텍스트 앞뒤에 남을 수 있는 `<|...|>` 제어 태그를 제거한다. */
internal fun stripSenseVoiceTags(text: String): String =
    text.replace(SENSEVOICE_TAG_REGEX, " ").replace(Regex("""\s+"""), " ").trim()

/** 인라인 `<|HAPPY|>` 형태의 감정 태그가 텍스트 안에 남아 있으면 원시 키를 뽑는다. */
internal fun extractSenseVoiceEmotionTag(rawText: String): String? =
    SENSEVOICE_TAG_REGEX.findAll(rawText)
        .map { it.value.removePrefix("<|").removeSuffix("|>").trim().uppercase() }
        .firstOrNull { it in SENSEVOICE_EMOTION_GUIDANCE }

/**
 * SenseVoice 감정 태그(`<|HAPPY|>`, `HAPPY` 등)를 LLM 프롬프트용 한국어 톤 힌트로 바꾼다.
 * 중립(`NEUTRAL`)이거나 알 수 없는 태그면 `null`을 반환한다.
 */
internal fun normalizeSenseVoiceEmotion(rawEmotion: String, rawText: String = ""): String? {
    val cleaned = rawEmotion.removePrefix("<|").removeSuffix("|>").trim().uppercase()
        .ifEmpty { extractSenseVoiceEmotionTag(rawText).orEmpty() }
    return SENSEVOICE_EMOTION_GUIDANCE[cleaned]
}

private val POST_PHRASE_REGEX = Regex(
    """글(?:을|를|좀|하나만?|한번|도)?(?:올|써|쓰|쓸|적|작성|등록|남|공유|포스트|업로드)"""
)

private val COMMUNITY_TARGET_ALIASES = listOf(
    "커뮤니티", "피드", "게시판", "커뮤", "커뮤티", "커미니티", "거뮤", "거뮤니티", "컴뮤니티", "컴뮤"
)

private val EXPLICIT_POST_NOUNS = listOf(
    "게시글", "게시물", "추천글", "투표글", "코디글", "포스팅", "업로드"
)

private val COMMUNITY_ACTION_ALIASES = listOf(
    "올려", "올리", "올여", "올릴", "올리겠", "등록", "작성", "남겨", "남기", "공유",
    "써줘", "써줄", "써보", "쓰자", "쓸래", "쓸게", "쓰고", "적어", "적겠",
    "물어", "여쭤", "질문", "궁금", "투표", "추천", "추처내", "추전",
    "골라달", "골라봐", "골라줘", "골라주", "선택해달", "포스팅", "업로드"
)

private fun containsAny(text: String, keywords: List<String>): Boolean =
    keywords.any { text.contains(it) }

private fun isCommunityPostVoiceCommand(cleanText: String): Boolean {
    val hasCommunityTarget = containsAny(cleanText, COMMUNITY_TARGET_ALIASES)
    val hasExplicitPostNoun = containsAny(cleanText, EXPLICIT_POST_NOUNS) ||
        POST_PHRASE_REGEX.containsMatchIn(cleanText)
    val hasCommunityAction = containsAny(cleanText, COMMUNITY_ACTION_ALIASES)
    return (hasCommunityTarget && (hasCommunityAction || hasExplicitPostNoun)) ||
        (hasExplicitPostNoun && (hasCommunityAction || cleanText.contains("추천")))
}

internal fun inferCommunitySituation(text: String): String? {
    val compact = text.replace(" ", "").lowercase()
    return when {
        listOf("데이트", "소개팅", "기념일", "여친", "남친", "여자친구", "남자친구", "연인").any { compact.contains(it) } -> "데이트"
        listOf("출근", "등교", "학교", "회사", "직장", "면접", "수업", "오피스", "교복").any { compact.contains(it) } -> "등교/출근"
        listOf("운동", "헬스", "러닝", "조깅", "등산", "산책", "캠핑", "야외", "체육", "테니스", "골프").any { compact.contains(it) } -> "운동"
        listOf("일상", "외출", "카페", "주말", "여행", "나들이", "마실").any { compact.contains(it) } -> "일상"
        else -> null
    }
}

private val WAKE_PREFIX_REGEX = Regex("""^\s*헤이\s*스타일[,.\s]*""")
// 받아쓰기가 "컴뮤니티", "커뮤티"처럼 틀려도 본문에 남지 않도록 별칭 전부를 지운다(긴 것부터 맞춰야 "커뮤"가 "커뮤니티"의 앞만 지우지 않는다)
// SenseVoice 2024 모델은 "커뮤 티에", "커 뮤 니 티에"처럼 글자 사이를 띄우는 일이 있어 별칭 글자 사이의 공백도 허용한다
private val COMMUNITY_WRAPPER_REGEX = Regex(
    COMMUNITY_TARGET_ALIASES.sortedByDescending { it.length }
        .joinToString("|", prefix = "(?:", postfix = ")") { alias ->
            alias.map { Regex.escape(it.toString()) }.joinToString("""\s*""")
        } + """(?:\s*(?:에서|에다가|에다|으로|로|에|를|을))?"""
)
private val POST_NOUN_REGEX = Regex("""(?:게시글|게시물|추천글|투표글|코디글)(?:을|를|은|는|이|가|으로|로)?|(?<=^|\s)글(?:을|를|은|는|좀)?(?=\s|$)""")
private val LEADING_POST_CMD_REGEX = Regex(
    """^(?:올려\s*줘|올려\s*주세요|올려\s*줄래(?:요)?|올리고\s*싶어(?:요)?|올릴게(?:요)?|등록\s*해\s*줘|등록\s*해\s*주세요|작성\s*해\s*줘|작성\s*해\s*주세요|써\s*줘|써\s*주세요|써\s*줄래(?:요)?|남겨\s*줘|공유\s*해\s*줘|물어\s*봐\s*줘|질문\s*해\s*줘)[,.\s]*"""
)
private val TRAILING_POST_CMD_REGEX = Regex(
    """(?:^|\s*)(?:추천\s*(?:좀\s*)?(?:받아|해)\s*(?:줘|주세요|줄래(?:요)?)|추천\s*(?:좀\s*)?해\s*달라고(?:\s*해\s*줘)?|골라\s*달라고(?:\s*해\s*줘)?|골라\s*봐\s*(?:줘|주세요)|투표\s*올려\s*(?:줘|주세요|줄래(?:요)?)|투표\s*해\s*(?:줘|주세요)|물어\s*봐\s*(?:줘|주세요)|물어\s*봐|질문\s*해\s*(?:줘|주세요)|공유\s*해\s*(?:줘|주세요)|글\s*(?:하나만?\s*)?(?:올려\s*(?:줘|주세요|줄래(?:요)?)|써\s*(?:줘|주세요|줄래(?:요)?)|쓸게(?:요)?)|올리고\s*싶어(?:요)?|올려\s*(?:줘|주세요|줄래(?:요)?|줘봐)|등록\s*해\s*(?:줘|주세요|줄래(?:요)?)|등록\s*해|작성\s*해\s*(?:줘|주세요|줄래(?:요)?)|남겨\s*(?:줘|주세요)|써\s*(?:줘|주세요|줄래(?:요)?)|해\s*달라고(?:\s*해\s*줘)?)\s*[.?!]*$"""
)
private val POLL_PAIR_VS_REGEX = Regex(
    """([가-힣a-zA-Z0-9\s]{1,24}?)\s*(?:vs|VS|대)\s*([가-힣a-zA-Z0-9\s]{1,24}?)(?:\s*(?:중|중에|중에서|투표|골라|뭐가|어떤|어느|추천)|[,.?!]|$)"""
)
private val POLL_PAIR_OR_REGEX = Regex(
    """([가-힣a-zA-Z0-9]{1,18})\s*(?:이랑|랑|하고|과|와|아니면|또는)\s*([가-힣a-zA-Z0-9]{1,18})\s*(?:중|중에|중에서|둘\s*중)"""
)

/** "내일 데이트인데 트렌치코트"처럼 앞 문장이 붙어 있으면 연결 어미("~인데", "~이고", "~때") 뒤의 선택지만 남긴다. */
private val POLL_LEAD_IN_REGEX = Regex("""^.*(?:인데요?|이고|이라서|인가|일때|할때|때|에)\s+(?=\S)""")

private fun extractVoicePollPair(text: String): Pair<String, String>? {
    val match = POLL_PAIR_VS_REGEX.find(text) ?: POLL_PAIR_OR_REGEX.find(text) ?: return null
    val a = match.groupValues[1].trim().replace(POLL_LEAD_IN_REGEX, "").trim()
    val b = match.groupValues[2].trim()
    if (a.isBlank() || b.isBlank() || a == b) return null
    return a.take(120) to b.take(120)
}

/** 음성 인식 문장에서 커뮤니티 게시글 초안(본문·상황·추천/투표 의도)을 추출한다. 내용이 비어 있으면 null. */
fun parseVoiceCommunityPost(text: String): VoiceCommunityPostDraft? {
    val sanitized = stripSenseVoiceTags(text)
    val compact = sanitized.replace(" ", "").lowercase()
    val wantsVote = listOf("투표", "골라달", "골라봐", "둘중", "뭐가더", "뭐가나").any { compact.contains(it) }
    val wantsRecommendation = wantsVote || listOf(
        "추천", "추처내", "추전", "뭐입", "입을옷", "입을까", "어울릴", "물어"
    ).any { compact.contains(it) }
    val situation = inferCommunitySituation(sanitized)

    var cleaned = sanitized
        .replace(WAKE_PREFIX_REGEX, "")
        .replace(COMMUNITY_WRAPPER_REGEX, " ")
        .replace(POST_NOUN_REGEX, " ")
        .replace(Regex("""\s+"""), " ")
        .trim()
    cleaned = cleaned.replace(LEADING_POST_CMD_REGEX, "").trim()
    repeat(2) {
        cleaned = cleaned.replace(TRAILING_POST_CMD_REGEX, "").trim()
    }
    if (wantsRecommendation) {
        val withoutTrailingRec = cleaned.replace(Regex("""\s*추천(?:\s*좀)?$"""), "").trim()
        if (withoutTrailingRec.isNotBlank()) cleaned = withoutTrailingRec
    }
    cleaned = cleaned.replace(Regex("""\s+"""), " ").trim(' ', ',', '.', '"', '\'')
    if (cleaned.isBlank()) return null

    val alreadySentence = cleaned.endsWith("?") ||
        cleaned.endsWith("요") ||
        cleaned.endsWith("다") ||
        cleaned.endsWith("까") ||
        cleaned.endsWith("죠")
    val content = when {
        alreadySentence -> cleaned
        wantsVote -> "$cleaned, 어떤 코디가 더 잘 어울릴까요? 투표로 골라 주세요!"
        // "추천을 받고 싶거든"처럼 본문에 이미 추천 요청이 있으면 "추천 부탁드려요"를 또 붙이지 않는다
        wantsRecommendation && cleaned.contains("추천") -> "$cleaned. 코디 의견이나 댓글 남겨 주세요."
        wantsRecommendation -> "$cleaned 추천 부탁드려요! 코디 의견이나 댓글 남겨 주세요."
        else -> cleaned
    }
    val pollPair = if (wantsVote) extractVoicePollPair(cleaned) else null
    return VoiceCommunityPostDraft(
        content = content,
        situation = situation,
        wantsRecommendation = wantsRecommendation,
        wantsVote = wantsVote,
        pollA = pollPair?.first,
        pollB = pollPair?.second
    )
}

private val VOICE_NO_WORDS = listOf("아니", "아뇨", "안돼", "안해", "하지마", "취소", "그만", "잠깐", "됐어", "수정", "고칠", "다시", "말아", "말고", "지마", "싫어")
private val VOICE_YES_WORDS = listOf("네", "예", "응", "그래", "좋아", "맞아", "등록", "올려", "올리", "오케이", "ok", "부탁", "해줘", "해주세요")

/**
 * "이대로 등록할까요?" 같은 질문에 대한 대답을 해석한다. 긍정이면 true, 부정이면 false, 알 수 없으면 null.
 * "아니요, 등록하지 마" 처럼 두 쪽이 섞이면 부정을 우선한다.
 */
fun parseVoiceYesNo(text: String): Boolean? {
    val compact = stripSenseVoiceTags(text).replace(" ", "").lowercase().trim('.', ',', '!', '?')
    if (compact.isEmpty()) return null
    if (containsAny(compact, VOICE_NO_WORDS)) return false
    if (containsAny(compact, VOICE_YES_WORDS)) return true
    return null
}

/** 받아쓰기 대답이 "취소/그만" 같은 중단 요청인지. */
fun isVoiceCancel(text: String): Boolean {
    val compact = stripSenseVoiceTags(text).replace(" ", "").trim('.', ',', '!', '?')
    return compact.isNotEmpty() && compact.length <= 8 &&
        listOf("취소", "그만", "됐어", "안할래", "안 할래", "하지마", "멈춰").any { compact.contains(it.replace(" ", "")) }
}

private val VOICE_COMMAND_RULES: List<Pair<VoiceCommand, List<String>>> = listOf(
    VoiceCommand.CLEAR_SELECTION to listOf("선택해제", "선택해재", "선택취소", "모두해제", "전체해제", "다해제"),
    VoiceCommand.SELECT_ITEM to listOf("선택해", "선택할", "선택헤", "선택조", "골라", "골나", "고를래"),
    VoiceCommand.SEARCH to listOf("찾아", "검색", "차자", "차져", "찾어", "검섹"),
    VoiceCommand.REGISTER to listOf("등록해", "등록할", "등록헤", "등록조", "저장해", "등록하", "옷추가", "새옷"),
    VoiceCommand.SCAN to listOf("스캔", "스켄", "촬영", "찍어", "찌거"),
    VoiceCommand.GOTO_CLOSET to listOf("옷장", "내옷장", "옷좡", "오장"),
    VoiceCommand.GOTO_CAMERA to listOf("카메라", "카매라", "의류스캔", "의류스켄"),
    VoiceCommand.GOTO_HOME to listOf("홈", "처음화면", "메인화면"),
    VoiceCommand.GOTO_COMMUNITY to listOf("커뮤니티", "커뮤티", "커미니티", "거뮤니티", "컴뮤니티", "피드", "게시판"),
    VoiceCommand.GOTO_SETTINGS to listOf("설정", "세팅", "셋팅"),
    VoiceCommand.NEXT_OUTFIT to listOf("다른코디", "다음코디", "다른거", "다름코디", "다음꺼"),
    VoiceCommand.RECOMMEND to listOf("추천", "추처내", "추전", "코디", "스타일", "뭐입", "입을까"),
    VoiceCommand.READ_AGAIN to listOf("다시", "읽어", "일거", "들려줘")
)

private val VOTE_A_WORDS = listOf("1번", "일번", "첫번째", "첫째", "첫번")
private val VOTE_B_WORDS = listOf("2번", "이번째", "두번째", "둘째", "두번")

/** "1번에 투표", "두번째로 골라" 같은 말에서 투표 선택지를 뽑는다. 1번이면 "A", 2번이면 "B", 알 수 없으면 null. */
internal fun parseVoteChoice(text: String): String? {
    val compact = stripSenseVoiceTags(text).replace(" ", "").lowercase()
    val a = VOTE_A_WORDS.any { compact.contains(it) }
    val b = VOTE_B_WORDS.any { compact.contains(it) }
    return when {
        a && !b -> "A"
        b && !a -> "B"
        else -> null
    }
}

private val GUIDE_TARGETS = listOf("안내", "음성", "소리")

/**
 * 화면과 무관한 앱 조작과 커뮤니티 글 반응 명령을 해석한다. 해당하지 않으면 null.
 * 글을 올리라는 말과 헷갈리지 않도록 [parseVoiceCommand]에서 커뮤니티 글쓰기 판정 뒤에 부른다.
 */
private fun parseAppControlCommand(c: String): VoiceCommand? {
    if (c.contains("뒤로") || c.contains("이전화면")) return VoiceCommand.GO_BACK

    if (GUIDE_TARGETS.any { c.contains(it) }) {
        if (c.contains("꺼") || c.contains("끄") || c.contains("끔")) return VoiceCommand.GUIDE_OFF
        if (c.contains("켜") || c.contains("켤")) return VoiceCommand.GUIDE_ON
    }

    // "투표"는 선택지를 같이 말했을 때만. 글을 올리는 "투표 올려줘"와 구분된다
    if (c.contains("투표") && parseVoteChoice(c) != null) return VoiceCommand.POST_VOTE

    val likeWord = c.contains("좋아요") || c.contains("하트") || c.contains("좋아해")
    if (likeWord) {
        val actionWord = listOf("눌", "해줘", "해주", "표시", "취소", "추가", "남겨").any { c.contains(it) }
        // "이 글 좋아요"처럼 짧게 말해도 받는다. 긴 문장("오늘 코디 너무 좋아요")은 감상이므로 제외한다.
        // "하트"는 옷 이름("하트 티셔츠")일 수 있어 짧은 말만으로는 받지 않는다
        val shortLike = (c.contains("좋아요") || c.contains("좋아해")) && c.length <= 8
        if (actionWord || shortLike) return VoiceCommand.POST_LIKE
    }
    return null
}

private val HANGUL_REGEX = Regex("""[가-힣ㄱ-ㅎㅏ-ㅣ]""")

/** 받아쓴 글에 한글이 하나도 없으면 온디바이스 모델이 한국어를 못 알아들은 것으로 본다(예: "出TO", "COMUIT OO"). */
internal fun looksLikeFailedKoreanStt(text: String): Boolean = !HANGUL_REGEX.containsMatchIn(text)

/** 인식기가 준 후보 중 [accept]를 통과하는 첫 번째를 고른다(공백만 있는 후보는 제외). 없으면 null. */
internal fun pickRefinedCandidate(candidates: List<String>?, accept: (String) -> Boolean): String? =
    candidates.orEmpty().map { it.trim() }.firstOrNull { it.isNotEmpty() && accept(it) }

private val STOP_KEYWORDS = listOf("멈춰", "그만", "정지", "중지", "스톱", "스탑")

/** "방금 등록한 거 취소해", "등록 취소", "등록한 거 지워 줘"처럼 방금 한 옷 등록을 되돌려 달라는 말. */
internal fun isUndoRegisterCommand(cleanText: String): Boolean =
    cleanText.contains("등록") && containsAny(cleanText, listOf("취소", "지워", "삭제", "되돌", "빼줘", "빼 줘", "뺴"))

private val SHARE_READ_WORDS = listOf("받은의견", "의견읽", "의견들려", "의견확인", "의견알려", "가족의견", "지인의견")
private val SHARE_SEND_WORDS = listOf(
    "공유", "문자로보내", "문자보내", "문자로공유", "메시지보내", "가족에게보내", "가족한테보내",
    "가족에게물어", "가족한테물어", "지인에게보내", "지인한테보내", "의견물어", "의견받"
)

/**
 * 가족·지인에게 코디를 문자로 보내거나, 받은 의견을 읽어 달라는 말. 아니면 null.
 * "커뮤니티에 공유"처럼 커뮤니티를 말하면 여기서 다루지 않는다(그쪽은 커뮤니티 글쓰기 규칙이 처리한다).
 */
internal fun parseShareCommand(cleanText: String): VoiceCommand? {
    if (containsAny(cleanText, listOf("커뮤니티", "커뮤티", "게시판", "피드"))) return null
    if (containsAny(cleanText, SHARE_READ_WORDS)) return VoiceCommand.READ_SHARE_COMMENTS
    if (containsAny(cleanText, SHARE_SEND_WORDS)) return VoiceCommand.SHARE_OUTFIT
    return null
}

/** 인식된 한국어 문장을 [VoiceCommand]로 해석한다(발음 뭉개짐·연음 오타 방어 포함). */
fun parseVoiceCommand(text: String): VoiceCommand {
    val cleanText = stripSenseVoiceTags(text).replace(" ", "").lowercase()
    if (cleanText.isEmpty()) return VoiceCommand.UNKNOWN
    if (containsAny(cleanText, STOP_KEYWORDS)) return VoiceCommand.STOP
    // "댓글 달아줘/남겨줘"는 "남겨"가 글쓰기 단어이기도 해서 커뮤니티 글쓰기 판정보다 먼저 본다. 글을 올리라는 말("올려")이 있으면 글쓰기다
    if (cleanText.contains("댓글") && containsAny(cleanText, listOf("달", "남겨", "남기", "써", "쓸", "작성", "입력")) &&
        !containsAny(cleanText, listOf("올려", "올리", "올릴"))
    ) return VoiceCommand.POST_COMMENT
    if (isCommunityPostVoiceCommand(cleanText)) return VoiceCommand.COMMUNITY_POST
    // "코디 공유해 줘"의 "코디"가 아래 코디 추천 규칙에 걸리지 않도록 먼저 본다
    if (isUndoRegisterCommand(cleanText)) return VoiceCommand.UNDO_REGISTER
    parseShareCommand(cleanText)?.let { return it }
    if (com.jeoninhighschool.vstyle.ai.ClosetEditVoiceParser.looksLikeEdit(cleanText)) return VoiceCommand.EDIT_ITEM
    parseAppControlCommand(cleanText)?.let { return it }
    if (cleanText == "선택") return VoiceCommand.SELECT_ITEM
    if (cleanText == "등록") return VoiceCommand.REGISTER
    for ((command, keywords) in VOICE_COMMAND_RULES) {
        if (containsAny(cleanText, keywords)) return command
    }
    return VoiceCommand.UNKNOWN
}

/**
 * STT 다중 후보 중 가장 의도가 명확한 문장과 명령을 고른다.
 * 상위 후보에 커뮤니티 게시글 등록 의도가 잡히면 단순 이동/일반 추천 오인식을 피하기 위해 우선한다.
 */
internal fun selectBestVoiceMatch(matches: List<String>): Pair<String, VoiceCommand>? {
    val parsed = matches.mapNotNull { candidate ->
        val trimmed = candidate.trim()
        if (trimmed.isEmpty()) null else trimmed to parseVoiceCommand(trimmed)
    }
    if (parsed.isEmpty()) return null
    return parsed.firstOrNull { it.second == VoiceCommand.COMMUNITY_POST }
        ?: parsed.firstOrNull { it.second != VoiceCommand.UNKNOWN }
        ?: parsed.first()
}

class SpeechManager(
    private val context: Context,
    private val resourceStore: ResourceStore? = null,
    private val onCommandRecognized: (VoiceCommand) -> Unit
) : TextToSpeech.OnInitListener, RecognitionListener {

    private var tts: TextToSpeech? = TextToSpeech(context, this)
    private var speechRecognizer: SpeechRecognizer? = null
    private var isTtsReady = false
    private val mainHandler = Handler(Looper.getMainLooper())
    private var listenSeq = 0

    /**
     * 듣기 시작/끝 신호(소리 + 진동). 마이크가 열릴 때는 **항상** 낸다. 말이 아니라 소리라서 토크백과 겹치지 않고,
     * 토크백을 쓰면 앱 음성 안내가 꺼지므로 이 신호가 사용자가 "지금 말하면 된다"를 아는 유일한 방법이다.
     */
    private val earcon = Earcon(context)
    /** 안내 소리 뒤로 미룬 듣기 시작을 취소하기 위한 표. 듣기를 멈추거나 새로 시작하면 올라간다. */
    private var beginToken = 0
    @Volatile private var pendingListenUtteranceId: String? = null
    private var pendingStartRunnable: Runnable? = null
    @Volatile private var pendingDictationCallback: ((String) -> Unit)? = null
    /** 받아쓰기 중 조용했거나 인식에 실패했을 때 부르는 콜백. 없으면 "다시 말씀해주세요"만 안내하고 끝난다. */
    @Volatile private var pendingNoSpeechCallback: (() -> Unit)? = null
    /** 가장 최근에 SenseVoice가 인식한 음성 구간(16kHz, -1..1). [refineLastUtterance]가 읽는다. */
    @Volatile private var lastSegment: FloatArray? = null

    /** 온디바이스 인식이 한글을 못 낸 직후 한 번만 시스템 음성 인식을 쓰게 한다. 사용자가 새로 듣기를 시작하면 꺼진다. */
    @Volatile private var forceSystemStt = false

    private val neuralExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "SupertonicTts").apply { isDaemon = true }
    }
    private val neuralPlaybackEpoch = AtomicLong(0L)
    @Volatile private var neuralEngine: SupertonicTtsEngine? = null
    @Volatile private var neuralLoadAttempted = false
    @Volatile private var activeAudioTrack: AudioTrack? = null
    @Volatile private var speechRate = 1.0f

    internal interface SharedAudioCapture : Closeable {
        /**
         * @return null 이면 스트림 종료, 빈 배열이면 이번 대기 시간 내 도착한 조각 없음, 그 외 16kHz float(-1..1) 조각.
         */
        fun pollFloatChunk(timeoutMs: Long): FloatArray?
    }

    private val sttExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "SherpaOnnxStt").apply { isDaemon = true }
    }
    private val sttEpoch = AtomicLong(0L)
    @Volatile private var sherpaSttEngine: SherpaOnnxSttEngine? = null
    @Volatile private var sttLoadAttempted = false
    @Volatile private var activeVadRecord: AudioRecord? = null
    @Volatile private var activeSharedCapture: SharedAudioCapture? = null
    @Volatile internal var sharedAudioSource: (() -> SharedAudioCapture?)? = null

    /** true이고 Supertonic 모델이 설치돼 있으면 기본 TTS 대신 자연스러운 신경망 음성을 쓴다. */
    @Volatile
    var useNeuralTts: Boolean = true
        set(value) {
            field = value
            if (!value) stopNeuralPlayback()
        }

    private val _onDeviceSttActive = MutableStateFlow(false)
    val onDeviceSttActive: StateFlow<Boolean> = _onDeviceSttActive.asStateFlow()

    /** true이고 Silero VAD + SenseVoice 모델이 설치돼 있으면 시스템 SpeechRecognizer 대신 온디바이스 STT를 쓴다. */
    @Volatile
    var useOnDeviceStt: Boolean = true
        set(value) {
            field = value
            if (!value) stopVadCapture()
            refreshOnDeviceSttState()
        }

    private val _isListening = MutableStateFlow(false)
    val isListening: StateFlow<Boolean> = _isListening.asStateFlow()

    private val _lastRecognizedText = MutableStateFlow<String?>(null)
    val lastRecognizedText: StateFlow<String?> = _lastRecognizedText.asStateFlow()

    private val _lastRecognizedEmotion = MutableStateFlow<String?>(null)
    /** 직전 온디바이스 음성 인식에서 감지된 비중립 목소리 톤 힌트. */
    val lastRecognizedEmotion: StateFlow<String?> = _lastRecognizedEmotion.asStateFlow()

    private val _isSpeaking = MutableStateFlow(false)
    /** 안내 음성이 나오는 동안 true. 호출어 감지는 이 동안 멈춰서 앱이 자기 목소리에 반응하지 않게 한다. */
    val speaking: StateFlow<Boolean> = _isSpeaking.asStateFlow()

    private val _lastSpoken = MutableStateFlow<String?>(null)
    /** 가장 최근에 읽어 준 문장. 화면 상단 음성 안내 배너에 보여 준다. */
    val lastSpoken: StateFlow<String?> = _lastSpoken.asStateFlow()

    init {
        refreshOnDeviceSttState()
        if (SpeechRecognizer.isRecognitionAvailable(context)) {
            speechRecognizer = SpeechRecognizer.createSpeechRecognizer(context).apply {
                setRecognitionListener(this@SpeechManager)
            }
        }
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            val engine = tts ?: return
            val result = engine.setLanguage(Locale.KOREAN)
            if (result != TextToSpeech.LANG_MISSING_DATA && result != TextToSpeech.LANG_NOT_SUPPORTED) {
                selectBestKoreanVoice(engine)
                engine.setSpeechRate(speechRate)
                isTtsReady = true
                engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) { _isSpeaking.value = true }
                    override fun onDone(utteranceId: String?) { onUtteranceFinished(utteranceId) }
                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) { onUtteranceFinished(utteranceId) }
                    override fun onStop(utteranceId: String?, interrupted: Boolean) {
                        _isSpeaking.value = false
                        if (utteranceId != null && utteranceId == pendingListenUtteranceId) {
                            pendingListenUtteranceId = null
                        }
                    }
                })
            }
        }
    }

    private fun selectBestKoreanVoice(engine: TextToSpeech) {
        runCatching {
            val best = engine.voices
                ?.filter { it.locale?.language == Locale.KOREAN.language && !it.isNetworkConnectionRequired }
                ?.maxWithOrNull(compareBy<Voice> { it.quality }.thenByDescending { it.latency })
            if (best != null) engine.voice = best
        }
    }

    private fun onUtteranceFinished(utteranceId: String?) {
        _isSpeaking.value = false
        val pending = pendingListenUtteranceId ?: return
        if (utteranceId != pending) return
        pendingListenUtteranceId = null
        mainHandler.post {
            pendingStartRunnable?.let { mainHandler.removeCallbacks(it) }
            pendingStartRunnable = null
            if (_isListening.value) beginRecognition()
        }
    }

    fun setSpeechRate(rate: Float) {
        speechRate = rate.coerceIn(0.5f, 2.0f)
        tts?.setSpeechRate(speechRate)
    }

    /** Supertonic 모델이 새로 설치/업데이트되었을 때 호출해 다음 발화부터 새 모델을 쓰게 한다. */
    fun reloadTtsEngine() {
        stopNeuralPlayback()
        val old = neuralEngine
        neuralEngine = null
        neuralLoadAttempted = false
        if (old != null) {
            neuralExecutor.execute { runCatching { old.close() } }
        }
    }

    fun isNeuralTtsAvailable(): Boolean =
        resourceStore != null && (neuralEngine != null || SupertonicTtsEngine.isInstalled(resourceStore))

    private fun canUseNeuralTts(): Boolean = useNeuralTts && isNeuralTtsAvailable()

    /** 음성 안내 켜기/끄기. 끄면 모든 안내가 소리 없이 화면 배너에만 표시된다. */
    @Volatile
    var guideEnabled: Boolean = true
        set(value) {
            field = value
            if (!value) stopSpeaking()
        }

    /** [force]가 true면 음성 안내가 꺼져 있어도 읽는다. 켜기/끄기 확인 안내에만 쓴다. */
    fun speak(text: String, queueMode: Int = TextToSpeech.QUEUE_FLUSH, force: Boolean = false) {
        speakInternal(text, queueMode, force, "StyleAiTtsId")
    }

    private fun speakInternal(
        text: String,
        queueMode: Int,
        force: Boolean,
        utteranceId: String
    ) {
        _lastSpoken.value = text
        if (!force && !guideEnabled) {
            // 앱 음성이 꺼진 채 토크백을 쓰면, 배너 글이 바뀌는 것만으로는 읽히지 않을 수 있다. 토크백에 직접 알린다
            announceToScreenReader(text)
            return
        }
        if (canUseNeuralTts()) {
            speakWithSupertonic(text, queueMode, utteranceId)
            return
        }
        speakWithSystemTts(text, queueMode, utteranceId)
    }

    /** 접근성 알림을 보낼 때 쓰는 화면의 뷰(액티비티의 decorView). 화면이 없으면 null. */
    @Volatile
    var announceAnchor: android.view.View? = null

    /** 토크백 같은 화면 읽기 프로그램이 켜져 있을 때만, 안내 문장을 접근성 알림으로 직접 읽게 한다. */
    private fun announceToScreenReader(text: String) {
        val manager = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? android.view.accessibility.AccessibilityManager ?: return
        if (!manager.isEnabled || !manager.isTouchExplorationEnabled) return
        // 분석 코루틴 등 다른 스레드에서 불러도 되도록 주 스레드에서 보낸다
        Handler(Looper.getMainLooper()).post {
            val anchor = announceAnchor
            Log.d(TAG, "토크백 안내: anchor=${anchor != null} \"$text\"")
            if (anchor != null) {
                // 화면에 붙은 뷰로 알리는 것이 토크백이 가장 확실하게 읽는 방식이다
                anchor.announceForAccessibility(text)
                return@post
            }
            @Suppress("DEPRECATION")
            val event = android.view.accessibility.AccessibilityEvent.obtain(android.view.accessibility.AccessibilityEvent.TYPE_ANNOUNCEMENT)
            event.packageName = context.packageName
            event.className = SpeechManager::class.java.name
            event.text.add(text)
            manager.sendAccessibilityEvent(event)
        }
    }

    private fun speakWithSystemTts(text: String, queueMode: Int, utteranceId: String) {
        if (!isTtsReady) {
            onUtteranceFinished(utteranceId)
            return
        }
        _isSpeaking.value = true
        tts?.speak(text, queueMode, null, utteranceId)
    }

    private fun speakWithSupertonic(text: String, queueMode: Int, utteranceId: String) {
        val myEpoch = if (queueMode == TextToSpeech.QUEUE_FLUSH) {
            neuralPlaybackEpoch.incrementAndGet().also {
                tts?.stop()
                stopNeuralAudioOnly()
            }
        } else {
            neuralPlaybackEpoch.get()
        }
        val chunks = SupertonicTextProcessor.chunkText(text, maxLen = 120)
        if (chunks.isEmpty()) {
            onUtteranceFinished(utteranceId)
            return
        }
        _isSpeaking.value = true
        val speed = (speechRate * 1.05f).coerceIn(0.6f, 2.0f)
        neuralExecutor.execute {
            if (myEpoch != neuralPlaybackEpoch.get()) return@execute
            val engine = ensureNeuralEngine()
            if (engine == null) {
                if (myEpoch == neuralPlaybackEpoch.get()) {
                    mainHandler.post { speakWithSystemTts(text, queueMode, utteranceId) }
                }
                return@execute
            }

            var track: AudioTrack? = null
            var completedNaturally = false
            try {
                val sampleRate = engine.sampleRate
                val minBytes = AudioTrack.getMinBufferSize(
                    sampleRate,
                    AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
                ).coerceAtLeast(4096)
                val bufferBytes = max(minBytes, sampleRate) // 약 0.5초 버퍼
                track = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(sampleRate)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setBufferSizeInBytes(bufferBytes)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build()
                activeAudioTrack = track
                track.play()

                var totalFramesWritten = 0L
                val silenceGap = ShortArray((sampleRate * 0.25f).toInt())
                for ((idx, chunk) in chunks.withIndex()) {
                    if (myEpoch != neuralPlaybackEpoch.get()) break
                    val pcm = engine.synthesizeChunk(
                        chunkText = chunk,
                        speed = speed,
                        isCancelled = { myEpoch != neuralPlaybackEpoch.get() }
                    ) ?: break
                    if (myEpoch != neuralPlaybackEpoch.get()) break
                    if (pcm.isNotEmpty()) {
                        totalFramesWritten += writePcm(track, pcm, myEpoch)
                    }
                    if (idx < chunks.lastIndex && myEpoch == neuralPlaybackEpoch.get()) {
                        totalFramesWritten += writePcm(track, silenceGap, myEpoch)
                    }
                }

                if (myEpoch == neuralPlaybackEpoch.get() && totalFramesWritten > 0L) {
                    // 하드웨어 버퍼에 남은 오디오가 끝날 때까지 대기해야 호출어가 자기 목소리를 듣지 않는다
                    val deadline = System.currentTimeMillis() + (totalFramesWritten * 1000L / sampleRate) + 400L
                    while (myEpoch == neuralPlaybackEpoch.get() && System.currentTimeMillis() < deadline) {
                        val played = track.playbackHeadPosition.toLong() and 0xFFFFFFFFL
                        if (played >= totalFramesWritten) break
                        Thread.sleep(25)
                    }
                    completedNaturally = myEpoch == neuralPlaybackEpoch.get()
                }
            } catch (_: Throwable) {
                if (myEpoch == neuralPlaybackEpoch.get()) {
                    mainHandler.post { speakWithSystemTts(text, queueMode, utteranceId) }
                }
                return@execute
            } finally {
                if (activeAudioTrack === track) activeAudioTrack = null
                runCatching {
                    track?.pause()
                    track?.flush()
                    track?.stop()
                    track?.release()
                }
            }

            if (completedNaturally) {
                onUtteranceFinished(utteranceId)
            } else if (myEpoch == neuralPlaybackEpoch.get()) {
                _isSpeaking.value = false
            }
        }
    }

    private fun writePcm(track: AudioTrack, pcm: ShortArray, epoch: Long): Int {
        var offset = 0
        var writtenTotal = 0
        while (offset < pcm.size && epoch == neuralPlaybackEpoch.get()) {
            val count = minOf(4096, pcm.size - offset)
            val written = track.write(pcm, offset, count)
            if (written <= 0) break
            offset += written
            writtenTotal += written
        }
        return writtenTotal
    }

    private fun ensureNeuralEngine(): SupertonicTtsEngine? {
        neuralEngine?.let { return it }
        if (neuralLoadAttempted) return null
        val store = resourceStore ?: return null
        neuralLoadAttempted = true
        return SupertonicTtsEngine.fromStore(store)?.also { neuralEngine = it }
    }

    private fun stopNeuralAudioOnly() {
        runCatching {
            activeAudioTrack?.let {
                it.pause()
                it.flush()
            }
        }
    }

    private fun stopNeuralPlayback() {
        neuralPlaybackEpoch.incrementAndGet()
        stopNeuralAudioOnly()
    }

    /** 온디바이스 STT(sherpa-onnx Silero VAD + SenseVoice)를 현재 사용할 수 있고 켜져 있는지 여부. */
    fun isOnDeviceSttActive(): Boolean =
        useOnDeviceStt && resourceStore != null && SherpaOnnxSttEngine.isInstalled(resourceStore)

    private fun refreshOnDeviceSttState() {
        _onDeviceSttActive.value = isOnDeviceSttActive()
    }

    /** 새 Silero VAD + SenseVoice 모델이 내려받아지면 다음 음성 인식 때 다시 불러온다. */
    fun reloadSttEngine() {
        stopVadCapture()
        val oldEngine = sherpaSttEngine
        sherpaSttEngine = null
        sttLoadAttempted = false
        refreshOnDeviceSttState()
        sttExecutor.execute { runCatching { oldEngine?.close() } }
    }

    private fun stopVadCapture() {
        sttEpoch.incrementAndGet()
        runCatching { activeSharedCapture?.close() }
        activeSharedCapture = null
        runCatching { activeVadRecord?.stop() }
    }

    /** 음성 엔진이 준비되어 말할 수 있는지. 앱을 막 켠 직후에는 false일 수 있다. */
    fun isReady(): Boolean = isTtsReady || canUseNeuralTts()

    fun isSpeaking(): Boolean {
        return _isSpeaking.value || (isTtsReady && tts?.isSpeaking == true)
    }

    fun stopSpeaking() {
        pendingListenUtteranceId = null
        stopNeuralPlayback()
        if (isTtsReady) {
            tts?.stop()
        }
        _isSpeaking.value = false
    }

    /**
     * 음성 명령 듣기를 시작한다.
     * [guideEnabled]가 켜져 있고 음성 엔진이 준비되어 있으면 안내/응답 TTS("네, 말씀하세요.")가 끝난 직후
     * 바로 수음을 시작하고, 꺼져 있으면 소리 없이 즉시 수음을 시작한다.
     */
    fun startListening(announcePrompt: Boolean = true) {
        forceSystemStt = false
        pendingDictationCallback = null
        pendingNoSpeechCallback = null
        val promptText = if (announcePrompt) "음성 명령을 말씀해 주세요." else "네, 말씀하세요."
        startListeningWithPrompt(promptText)
    }

    /**
     * 명령어 해석 없이 말한 문장을 그대로 돌려받는 받아쓰기 모드로 듣기를 시작한다.
     * 커뮤니티 글쓰기 등 자유 입력란에 음성을 채울 때 사용한다.
     */
    fun startDictation(
        promptText: String = "글 내용을 말씀해 주세요.",
        // 조용했거나 알아듣지 못했을 때 부른다. 주면 이 안내 대신 호출한 쪽이 다시 묻는다(되돌릴 수 없는 일을 확인할 때 쓴다)
        onNoSpeech: (() -> Unit)? = null,
        onResult: (String) -> Unit
    ) {
        forceSystemStt = false
        pendingDictationCallback = onResult
        pendingNoSpeechCallback = onNoSpeech
        startListeningWithPrompt(promptText)
    }

    private fun startListeningWithPrompt(promptText: String) {
        val preferOnDevice = isOnDeviceSttActive()
        if (!preferOnDevice && !SpeechRecognizer.isRecognitionAvailable(context)) {
            pendingDictationCallback = null
            pendingNoSpeechCallback = null
            speak("이 기기에서는 음성 인식을 지원하지 않습니다.")
            return
        }
        clearPendingListenStart()
        stopSpeaking()
        stopVadCapture()
        speechRecognizer?.cancel()
        _isListening.value = true

        if (guideEnabled && isReady()) {
            val id = "StyleAiListenPrompt_${++listenSeq}"
            pendingListenUtteranceId = id
            speakInternal(promptText, TextToSpeech.QUEUE_FLUSH, force = false, utteranceId = id)
            val fallback = Runnable {
                if (pendingListenUtteranceId == id) {
                    pendingListenUtteranceId = null
                    _isSpeaking.value = false
                    if (_isListening.value) beginRecognition()
                }
            }
            pendingStartRunnable = fallback
            mainHandler.postDelayed(fallback, promptFallbackMs(promptText))
        } else {
            _lastSpoken.value = promptText
            beginRecognition()
        }
    }

    /**
     * 안내 음성이 끝났다는 콜백이 오지 않을 때 수음을 시작하기까지 기다리는 시간.
     * 고정 4.5초로 두면 긴 안내(커뮤니티 글 확인 질문 등)가 끝나기 전에 마이크가 열려 앱 자신의 목소리를 받아쓴다.
     * 한국어 TTS는 1배속에서 초당 약 6~7자를 읽으므로 글자 수와 말하기 속도로 대략 계산하고, 합성 지연분을 더한다.
     */
    private fun promptFallbackMs(promptText: String): Long {
        val readMs = (promptText.length * 170L / speechRate.coerceAtLeast(0.5f)).toLong()
        return (readMs + 2_000L).coerceIn(PROMPT_FALLBACK_MS, PROMPT_FALLBACK_MAX_MS)
    }

    /**
     * 듣기를 시작한다는 신호("띠딩" + 두 번 진동)를 내고, 마이크를 열기까지 기다릴 시간(ms)을 돌려준다.
     * 소리가 끝난 뒤에 마이크를 열어야 소리가 녹음에 섞이지 않는다. 앱에서 마이크를 여는 모든 곳이 같은 신호를 쓴다.
     */
    fun playListenStartCue(): Long {
        earcon.listenStart()
        VStyleHaptics.voiceStart(context)
        return earcon.listenStartMs + 60L
    }

    private fun beginRecognition() {
        Log.d(TAG, "듣기 시작 신호")
        val wait = playListenStartCue()
        val token = ++beginToken
        mainHandler.postDelayed({
            if (token == beginToken && _isListening.value) beginRecognitionNow()
        }, wait)
    }

    /** 듣기가 끝났다는 신호("딩동" + 묵직한 한 번 진동). */
    private fun endTone() {
        earcon.listenEnd()
        VStyleHaptics.voiceStop(context)
    }

    private fun beginRecognitionNow() {
        if (!forceSystemStt && isOnDeviceSttActive()) {
            val epoch = sttEpoch.incrementAndGet()
            sttExecutor.execute { runVadAndSenseVoiceCapture(epoch) }
            return
        }
        beginSystemRecognition()
    }

    private fun beginSystemRecognition() {
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            _isListening.value = false
            speak("이 기기에서는 음성 인식을 지원하지 않습니다.")
            return
        }
        if (speechRecognizer == null) {
            speechRecognizer = SpeechRecognizer.createSpeechRecognizer(context).apply {
                setRecognitionListener(this@SpeechManager)
            }
        }
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ko-KR")
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "ko-KR")
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 2000L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1500L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 2500L)
            putExtra(RecognizerIntent.EXTRA_PROMPT, "음성 명령을 말씀해주세요. (예: '스캔', '옷장', '코디 추천', '커뮤니티에 글 올려줘')")
        }
        speechRecognizer?.startListening(intent)
    }

    @SuppressLint("MissingPermission")
    private fun runVadAndSenseVoiceCapture(myEpoch: Long) {
        if (myEpoch != sttEpoch.get() || !_isListening.value) return
        val store = resourceStore ?: return
        if (!sttLoadAttempted) {
            sttLoadAttempted = true
            sherpaSttEngine = SherpaOnnxSttEngine.fromStore(store)
        }
        val engine = sherpaSttEngine
        if (engine == null) {
            mainHandler.post {
                if (myEpoch == sttEpoch.get() && _isListening.value) {
                    beginSystemRecognition()
                }
            }
            return
        }

        // 호출어 감지기가 이미 열고 있는 AudioRecord가 있으면 새 AudioRecord를 열지 않고 그대로 재활용한다
        val shared = sharedAudioSource?.invoke()
        if (shared != null) {
            activeSharedCapture = shared
            captureAndDecodeWithSherpa(engine, myEpoch) {
                shared.pollFloatChunk(VAD_POLL_TIMEOUT_MS)
            }.also {
                activeSharedCapture = null
                runCatching { shared.close() }
            }
            return
        }

        var record: AudioRecord? = null
        try {
            val minBuf = AudioRecord.getMinBufferSize(
                SherpaOnnxSttEngine.SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            )
            record = AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                SherpaOnnxSttEngine.SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                max(minBuf, SherpaOnnxSttEngine.VAD_WINDOW_SAMPLES * 16)
            )
            if (record.state != AudioRecord.STATE_INITIALIZED) {
                Log.w(TAG, "Silero VAD AudioRecord 초기화 실패")
                mainHandler.post {
                    if (myEpoch == sttEpoch.get() && _isListening.value) {
                        beginSystemRecognition()
                    }
                }
                return
            }
            activeVadRecord = record
            record.startRecording()

            val chunk = ShortArray(SherpaOnnxSttEngine.VAD_WINDOW_SAMPLES)
            captureAndDecodeWithSherpa(engine, myEpoch) {
                var filled = 0
                while (myEpoch == sttEpoch.get() && _isListening.value && filled < chunk.size) {
                    val read = record.read(chunk, filled, chunk.size - filled)
                    if (read <= 0) break
                    filled += read
                }
                if (filled < chunk.size || myEpoch != sttEpoch.get() || !_isListening.value) {
                    null
                } else {
                    WakeAudioFramer.pcm16ToFloat(chunk, filled)
                }
            }
        } catch (se: SecurityException) {
            Log.e(TAG, "마이크 권한 오류", se)
            mainHandler.post {
                if (myEpoch == sttEpoch.get()) {
                    _isListening.value = false
                    speak("마이크 권한이 필요합니다.")
                }
            }
        } catch (t: Throwable) {
            Log.e(TAG, "sherpa-onnx VAD 수음 오류", t)
            mainHandler.post {
                if (myEpoch == sttEpoch.get() && _isListening.value) {
                    beginSystemRecognition()
                }
            }
        } finally {
            activeVadRecord = null
            runCatching { record?.stop() }
            runCatching { record?.release() }
        }
    }

    private fun captureAndDecodeWithSherpa(
        engine: SherpaOnnxSttEngine,
        myEpoch: Long,
        readNextFloatChunk: () -> FloatArray?
    ) {
        engine.resetVad()
        val captureStartMs = System.currentTimeMillis()
        var speechStarted = false
        var speechSegment: FloatArray? = null

        while (myEpoch == sttEpoch.get() && _isListening.value) {
            val floats = readNextFloatChunk() ?: break
            val now = System.currentTimeMillis()
            if (floats.isNotEmpty()) {
                if (engine.acceptVadAudio(floats)) {
                    speechStarted = true
                }
                val completed = engine.popCompletedSegment()
                if (completed != null && completed.isNotEmpty()) {
                    speechSegment = completed
                    break
                }
            }
            if (!speechStarted && now - captureStartMs >= VAD_INITIAL_WAIT_MS) {
                break
            }
            if (speechStarted && now - captureStartMs >= VAD_MAX_CAPTURE_MS) {
                speechSegment = engine.flushSegment()
                break
            }
        }

        if (myEpoch != sttEpoch.get() || !_isListening.value) return

        val segment = speechSegment ?: if (speechStarted) engine.flushSegment() else null
        if (segment == null || segment.isEmpty()) {
            mainHandler.post {
                if (myEpoch == sttEpoch.get()) {
                    val wasListening = _isListening.value
                    _isListening.value = false
                    if (wasListening) {
                        // 말이 시작되지 않은 채 시간이 지났다(VAD_INITIAL_WAIT_MS). 받아쓰기를 기다리던 쪽이 있으면 알려서 다시 묻거나 물러나게 한다
                        val dictation = pendingDictationCallback
                        val noSpeech = pendingNoSpeechCallback
                        pendingDictationCallback = null
                        pendingNoSpeechCallback = null
                        endTone()
                        if (dictation != null && noSpeech != null) noSpeech() else speak("음성을 인식하지 못했습니다. 다시 말씀해주세요.")
                    }
                }
            }
            return
        }

        val sttResult = runCatching { engine.transcribe(segment) }
            .onFailure { Log.e(TAG, "SenseVoice 추론 오류", it) }
            .getOrNull()
        val recognized = sttResult?.text.orEmpty()
        // 엉뚱한 글자가 나올 때 원인을 가르는 정보: 구간이 너무 짧은지(잡음/호출어 꼬리), 소리가 너무 작은지
        val durationSec = segment.size / SherpaOnnxSttEngine.SAMPLE_RATE.toFloat()
        val peak = segment.maxOfOrNull { kotlin.math.abs(it) } ?: 0f
        val rms = kotlin.math.sqrt(segment.sumOf { (it * it).toDouble() } / segment.size).toFloat()
        Log.d(TAG, "STT 구간: %.2f초, peak=%.3f, rms=%.4f, lang=%s, 결과=\"%s\"".format(
            durationSec, peak, rms, sttResult?.lang.orEmpty(), recognized
        ))
        SttDebugRecorder.save(context, segment, SherpaOnnxSttEngine.SAMPLE_RATE, recognized)
        lastSegment = segment // 커뮤니티 글 내용처럼 정확도가 중요할 때 같은 음성을 시스템 인식기로 다시 판단하는 데 쓴다
        val moodHint = sttResult?.let { normalizeSenseVoiceEmotion(it.emotion) }

        mainHandler.post {
            if (myEpoch != sttEpoch.get()) return@post
            _isListening.value = false
            val dictation = pendingDictationCallback
            val noSpeech = pendingNoSpeechCallback
            pendingDictationCallback = null
            pendingNoSpeechCallback = null
            if (recognized.isEmpty()) {
                endTone()
                _lastRecognizedEmotion.value = null
                if (dictation != null && noSpeech != null) noSpeech() else speak("음성을 인식하지 못했습니다. 다시 말씀해주세요.")
            } else if (looksLikeFailedKoreanStt(recognized) && SpeechRecognizer.isRecognitionAvailable(context)) {
                // 한글이 하나도 없는 결과는 모델이 못 알아들은 것이다. 이번 한 번만 시스템 음성 인식으로 다시 듣는다
                Log.d(TAG, "한글 없는 결과 \"$recognized\" -> 시스템 음성 인식으로 재시도")
                pendingDictationCallback = dictation
                pendingNoSpeechCallback = noSpeech
                forceSystemStt = true
                _lastRecognizedEmotion.value = null
                startListeningWithPrompt("잘 못 들었어요. 한 번 더 말씀해 주세요.")
            } else if (dictation != null) {
                endTone()
                _lastRecognizedEmotion.value = moodHint
                _lastRecognizedText.value = recognized
                dictation(recognized)
            } else {
                endTone()
                val cmd = parseVoiceCommand(recognized)
                Log.d(TAG, "SenseVoice 인식: \"$recognized\" -> $cmd")
                _lastRecognizedEmotion.value = moodHint
                _lastRecognizedText.value = recognized
                onCommandRecognized(cmd)
            }
        }
    }

    /**
     * 방금 SenseVoice가 인식한 음성 구간을 시스템(구글) 인식기에 그대로 넣어 다시 인식하고, [accept]를 통과하는 첫 후보를 돌려준다.
     * 구글이 한국어 문장을 더 정확히 받아쓰므로 커뮤니티 글 내용처럼 정확도가 중요한 곳에서만 쓴다.
     * 후보가 없거나 인식기를 쓸 수 없으면 null이라 호출 측은 SenseVoice 결과를 그대로 쓰면 된다. 메인 스레드에서 호출한다.
     */
    fun refineLastUtterance(accept: (String) -> Boolean = { true }, onResult: (String?) -> Unit) {
        val segment = lastSegment
        if (segment == null) {
            onResult(null)
            return
        }
        recognizeSegmentWithSystem(segment) { texts ->
            val picked = pickRefinedCandidate(texts, accept)
            Log.d(TAG, "시스템 재인식 후보=$texts -> 선택=\"$picked\"")
            onResult(picked)
        }
    }

    /**
     * 이미 받아 둔 음성 구간(16kHz, -1..1)을 마이크 대신 시스템 음성 인식기에 그대로 넣어 다시 인식한다.
     * 안드로이드 13(API 33) 이상의 [RecognizerIntent.EXTRA_AUDIO_SOURCE]를 쓴다. 인식기가 이 옵션을 지원하는지는 기기마다 다르므로
     * 결과가 오지 않거나 오류면 [onResult]에 null을 돌려준다. 메인 스레드에서 호출해야 한다.
     */
    @android.annotation.SuppressLint("NewApi")
    fun recognizeSegmentWithSystem(samples: FloatArray, onResult: (List<String>?) -> Unit) {
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.TIRAMISU ||
            !SpeechRecognizer.isRecognitionAvailable(context) || samples.isEmpty()
        ) {
            Log.w(TAG, "시스템 재인식 불가: sdk=${android.os.Build.VERSION.SDK_INT} available=${SpeechRecognizer.isRecognitionAvailable(context)} samples=${samples.size}")
            onResult(null)
            return
        }
        val pipe = runCatching { android.os.ParcelFileDescriptor.createPipe() }.getOrNull()
        if (pipe == null) {
            onResult(null)
            return
        }
        val (readSide, writeSide) = pipe
        val recognizer = SpeechRecognizer.createSpeechRecognizer(context)
        var finished = false
        // 이 인식기는 최종 onResults를 빈 값으로 주고, 완성된 문장은 마지막 중간 결과에만 담아 준다(실측). 그것을 최종으로 쓴다
        var lastPartial: List<String>? = null
        fun finish(result: List<String>?) {
            if (finished) return
            finished = true
            mainHandler.removeCallbacksAndMessages(recognizer)
            runCatching { recognizer.destroy() }
            runCatching { readSide.close() }
            onResult(result)
        }
        recognizer.setRecognitionListener(object : RecognitionListener {
            override fun onResults(results: Bundle?) {
                val list = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                Log.d(TAG, "시스템 재인식 onResults: keys=${results?.keySet()} 후보=${list?.size} 마지막 중간 결과=${lastPartial?.firstOrNull()}")
                finish(list?.takeIf { it.isNotEmpty() } ?: lastPartial)
            }
            override fun onError(error: Int) {
                Log.w(TAG, "시스템 재인식 오류: $error")
                finish(lastPartial)
            }
            override fun onReadyForSpeech(params: Bundle?) { Log.d(TAG, "시스템 재인식: 준비됨") }
            override fun onBeginningOfSpeech() { Log.d(TAG, "시스템 재인식: 말 시작 감지") }
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onPartialResults(partialResults: Bundle?) {
                val list = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                if (!list.isNullOrEmpty() && list != lastPartial) {
                    lastPartial = list
                    Log.d(TAG, "시스템 재인식 중간 결과: ${list.first()}")
                }
            }
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ko-KR")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
            putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, readSide)
            putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1)
            putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
            putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, SherpaOnnxSttEngine.SAMPLE_RATE)
        }
        // 파이프에 PCM16 리틀엔디안을 실시간 속도로 쓰고, 끝에 무음을 붙인 뒤 닫는다.
        // 한꺼번에 쓰고 바로 닫으면 인식기가 문장 끝을 판단하기 전에 빈 결과로 끝난다(실측).
        Thread({
            runCatching {
                android.os.ParcelFileDescriptor.AutoCloseOutputStream(writeSide).use { out ->
                    val total = samples.size + SherpaOnnxSttEngine.SAMPLE_RATE * SYSTEM_FEED_TAIL_MS / 1000 // 뒤에 붙이는 무음
                    val chunkSamples = SherpaOnnxSttEngine.SAMPLE_RATE / 10            // 100ms
                    var pos = 0
                    while (pos < total) {
                        val n = minOf(chunkSamples, total - pos)
                        val bytes = ByteArray(n * 2)
                        for (i in 0 until n) {
                            val s = if (pos + i < samples.size) samples[pos + i] else 0f
                            val v = (s.coerceIn(-1f, 1f) * 32767f).toInt()
                            bytes[2 * i] = (v and 0xFF).toByte()
                            bytes[2 * i + 1] = ((v shr 8) and 0xFF).toByte()
                        }
                        out.write(bytes)
                        pos += n
                        Thread.sleep(SYSTEM_FEED_CHUNK_SLEEP_MS) // 100ms 분량을 이 시간마다 보낸다(작을수록 빠른 배속)
                    }
                }
            }.onFailure { Log.w(TAG, "시스템 재인식용 오디오 쓰기 실패", it) }
        }, "SystemSttFeeder").start()
        runCatching { recognizer.startListening(intent) }.onFailure {
            Log.w(TAG, "시스템 재인식 시작 실패", it)
            finish(null)
        }
        // 응답이 없으면 포기한다
        mainHandler.postAtTime({ finish(null) }, recognizer, android.os.SystemClock.uptimeMillis() + SYSTEM_RETRY_TIMEOUT_MS)
    }

    private fun clearPendingListenStart() {
        beginToken++
        pendingListenUtteranceId = null
        pendingStartRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingStartRunnable = null
    }

    fun stopListening() {
        beginToken++
        forceSystemStt = false
        pendingDictationCallback = null
        pendingNoSpeechCallback = null
        clearPendingListenStart()
        stopVadCapture()
        _isListening.value = false
        speechRecognizer?.cancel()
    }

    override fun onResults(results: Bundle?) {
        forceSystemStt = false
        _isListening.value = false
        endTone()
        val dictation = pendingDictationCallback
        val noSpeech = pendingNoSpeechCallback
        pendingDictationCallback = null
        pendingNoSpeechCallback = null
        val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
        if (dictation != null) {
            val raw = matches.firstOrNull { it.isNotBlank() }?.trim() ?: run { noSpeech?.invoke(); return }
            _lastRecognizedEmotion.value = null
            _lastRecognizedText.value = raw
            dictation(raw)
            return
        }
        val best = selectBestVoiceMatch(matches) ?: return
        Log.d(TAG, "시스템 STT 후보: $matches -> \"${best.first}\" ${best.second}")
        _lastRecognizedEmotion.value = null
        _lastRecognizedText.value = best.first
        onCommandRecognized(best.second)
    }

    override fun onReadyForSpeech(params: Bundle?) {}
    override fun onBeginningOfSpeech() {}
    override fun onRmsChanged(rmsdB: Float) {}
    override fun onBufferReceived(buffer: ByteArray?) {}
    // 결과 콜백(onResults/onError)이 올 때까지 listening 상태를 유지해야 호출어 감지기가 마이크를 먼저 뺏지 않는다
    override fun onEndOfSpeech() {}
    override fun onError(error: Int) {
        forceSystemStt = false
        val dictation = pendingDictationCallback
        val noSpeech = pendingNoSpeechCallback
        pendingDictationCallback = null
        pendingNoSpeechCallback = null
        val wasListening = _isListening.value
        _isListening.value = false
        if (wasListening) {
            endTone()
            if (dictation != null && noSpeech != null) noSpeech() else speak("음성을 인식하지 못했습니다. 다시 말씀해주세요.")
        }
    }
    override fun onPartialResults(partialResults: Bundle?) {}
    override fun onEvent(eventType: Int, params: Bundle?) {}

    fun destroy() {
        clearPendingListenStart()
        stopVadCapture()
        stopNeuralPlayback()
        tts?.stop()
        tts?.shutdown()
        speechRecognizer?.destroy()
        val engine = neuralEngine
        neuralEngine = null
        neuralExecutor.execute { runCatching { engine?.close() } }
        neuralExecutor.shutdown()
        val stt = sherpaSttEngine
        sherpaSttEngine = null
        sttExecutor.execute { runCatching { stt?.close() } }
        sttExecutor.shutdown()
    }

    private companion object {
        const val TAG = "SpeechManager"
        const val PROMPT_FALLBACK_MS = 4500L
        const val PROMPT_FALLBACK_MAX_MS = 25_000L
        const val SYSTEM_RETRY_TIMEOUT_MS = 15_000L
        const val SYSTEM_FEED_CHUNK_SLEEP_MS = 25L   // 4배속. 실시간(100)에서 줄여 가며 인식이 유지되는 한계를 본다
        const val SYSTEM_FEED_TAIL_MS = 800
        const val VAD_POLL_TIMEOUT_MS = 100L
        const val VAD_INITIAL_WAIT_MS = 7000L
        const val VAD_MAX_CAPTURE_MS = 28_000L         // 긴 자유 발화 최대 수음 대기 시간
    }
}
