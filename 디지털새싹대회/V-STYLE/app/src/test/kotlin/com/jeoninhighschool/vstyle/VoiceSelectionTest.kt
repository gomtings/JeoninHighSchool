package com.jeoninhighschool.vstyle

import com.jeoninhighschool.vstyle.ai.LlmStylistRequest
import com.jeoninhighschool.vstyle.ai.Outfit
import com.jeoninhighschool.vstyle.ai.OutfitPlanner
import com.jeoninhighschool.vstyle.ai.StylistUtteranceParser
import com.jeoninhighschool.vstyle.ai.buildStylistOutfitCommentPrompt
import com.jeoninhighschool.vstyle.ai.parseFreeFormVoiceJson
import com.jeoninhighschool.vstyle.ai.ruleBasedEmotionLead
import com.jeoninhighschool.vstyle.data.ClothingItem
import com.jeoninhighschool.vstyle.speech.VoiceCommand
import com.jeoninhighschool.vstyle.speech.looksLikeFailedKoreanStt
import com.jeoninhighschool.vstyle.speech.normalizeSenseVoiceEmotion
import com.jeoninhighschool.vstyle.speech.parseVoiceCommand
import com.jeoninhighschool.vstyle.speech.parseVoiceCommunityPost
import com.jeoninhighschool.vstyle.speech.parseVoteChoice
import com.jeoninhighschool.vstyle.speech.pickRefinedCandidate
import com.jeoninhighschool.vstyle.speech.selectBestVoiceMatch
import com.jeoninhighschool.vstyle.speech.stripSenseVoiceTags
import com.jeoninhighschool.vstyle.ui.parseItemNumber
import com.jeoninhighschool.vstyle.ui.selectionSpeech
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceSelectionTest {

    @Test
    fun parseVoiceCommandDistinguishesSelectClearSearchAndRecommend() {
        assertEquals(VoiceCommand.SELECT_ITEM, parseVoiceCommand("파란 청바지 골라줘"))
        assertEquals(VoiceCommand.SELECT_ITEM, parseVoiceCommand("1번 선택해줘"))
        assertEquals(VoiceCommand.CLEAR_SELECTION, parseVoiceCommand("선택 해제해줘"))
        assertEquals(VoiceCommand.CLEAR_SELECTION, parseVoiceCommand("모두 해제"))
        assertEquals(VoiceCommand.SEARCH, parseVoiceCommand("파란 청바지 찾아줘"))
        assertEquals(VoiceCommand.RECOMMEND, parseVoiceCommand("선택한 옷으로 코디 추천해줘"))
    }

    @Test
    fun parseItemNumberExtractsPositiveItemIndex() {
        assertEquals(1, parseItemNumber("1번 선택해줘"))
        assertEquals(12, parseItemNumber("12 번 골라"))
        assertNull(parseItemNumber("0번 선택해줘"))
        assertNull(parseItemNumber("파란 청바지 골라줘"))
    }

    @Test
    fun selectionSpeechIncludesColorAndMaterial() {
        val item = ClothingItem(id = 1, category = "하의", label = "슬랙스", colorTag = "네이비", material = "울 80%")
        assertEquals("네이비 울 80% 슬랙스 선택됨, 1벌 선택", selectionSpeech(item, selected = true, count = 1))
        assertEquals("네이비 울 80% 슬랙스 선택 해제, 0벌 선택", selectionSpeech(item, selected = false, count = 0))
    }

    @Test
    fun parseVoiceCommandDistinguishesCommunityPostFromNavigationAndRegister() {
        assertEquals(
            VoiceCommand.COMMUNITY_POST,
            parseVoiceCommand("내일 데이트 때 입을 옷 커뮤니티에서 추천 받아줘")
        )
        assertEquals(
            VoiceCommand.COMMUNITY_POST,
            parseVoiceCommand("커뮤니티에 글 등록해줘 오늘 흰 셔츠 입었어요")
        )
        assertEquals(
            VoiceCommand.COMMUNITY_POST,
            parseVoiceCommand("내일 면접 코디 커뮤니티에 투표 올려줘")
        )
        assertEquals(VoiceCommand.GOTO_COMMUNITY, parseVoiceCommand("커뮤니티 가줘"))
        assertEquals(VoiceCommand.GOTO_COMMUNITY, parseVoiceCommand("피드 열어줘"))
        assertEquals(VoiceCommand.REGISTER, parseVoiceCommand("옷 등록해줘"))
        assertEquals(VoiceCommand.RECOMMEND, parseVoiceCommand("코디 추천해줘"))
    }

    @Test
    fun parseVoiceCommunityPostExtractsSituationContentAndIntent() {
        val askDraft = parseVoiceCommunityPost("내일 데이트 때 입을 옷 커뮤니티에서 추천 받아줘")
        assertEquals("데이트", askDraft?.situation)
        assertEquals(true, askDraft?.wantsRecommendation)
        assertEquals(false, askDraft?.wantsVote)
        assertEquals(
            "내일 데이트 때 입을 옷 추천 부탁드려요! 코디 의견이나 댓글 남겨 주세요.",
            askDraft?.content
        )

        val voteDraft = parseVoiceCommunityPost("내일 면접 코디 커뮤니티에 투표 올려줘")
        assertEquals("등교/출근", voteDraft?.situation)
        assertEquals(true, voteDraft?.wantsRecommendation)
        assertEquals(true, voteDraft?.wantsVote)
        assertEquals(
            "내일 면접 코디, 어떤 코디가 더 잘 어울릴까요? 투표로 골라 주세요!",
            voteDraft?.content
        )

        val directDraft = parseVoiceCommunityPost("커뮤니티에 글 등록해줘 오늘 데이트 코디 너무 좋아요")
        assertEquals("데이트", directDraft?.situation)
        assertEquals(false, directDraft?.wantsRecommendation)
        assertEquals("오늘 데이트 코디 너무 좋아요", directDraft?.content)

        assertNull(parseVoiceCommunityPost("커뮤니티에 글 올려줘"))

        val recPostDraft = parseVoiceCommunityPost("커뮤니티에 내일 데이트에 입을 옷 추천 글 올려줘")
        assertEquals("데이트", recPostDraft?.situation)
        assertEquals(true, recPostDraft?.wantsRecommendation)
        assertEquals(
            "내일 데이트에 입을 옷 추천 부탁드려요! 코디 의견이나 댓글 남겨 주세요.",
            recPostDraft?.content
        )
    }

    @Test
    fun parseVoiceCommandHandlesNaturalCommunityPostVariations() {
        assertEquals(
            VoiceCommand.COMMUNITY_POST,
            parseVoiceCommand("커뮤니티에 내일 데이트에 입을 옷 추천 글 올려줘")
        )
        assertEquals(
            VoiceCommand.COMMUNITY_POST,
            parseVoiceCommand("내일 데이트에 입을 옷 글 좀 올려줘")
        )
        assertEquals(
            VoiceCommand.COMMUNITY_POST,
            parseVoiceCommand("내일 데이트에 입을 옷 글을 올려줘")
        )
        assertEquals(
            VoiceCommand.COMMUNITY_POST,
            parseVoiceCommand("커뮤니티에 내일 데이트 코디 추천")
        )
        assertEquals(
            VoiceCommand.COMMUNITY_POST,
            parseVoiceCommand("커뮤니티에서 내일 데이트 옷 골라줘")
        )
        assertEquals(VoiceCommand.SELECT_ITEM, parseVoiceCommand("추천 옷 골라줘"))
    }

    @Test
    fun communityPostWithRequestBeforeCommandKeepsRequestAsContent() {
        val spoken = "내일 데이트 때 입을 옷 추천을 받고 싶거든 커뮤니티에 글 올려 줘"
        assertEquals(VoiceCommand.COMMUNITY_POST, parseVoiceCommand(spoken))
        val draft = parseVoiceCommunityPost(spoken)
        assertEquals("데이트", draft?.situation)
        assertEquals(true, draft?.wantsRecommendation)
        // 본문에 이미 "추천"이 있으면 "추천 부탁드려요"를 또 붙이지 않는다
        assertEquals("내일 데이트 때 입을 옷 추천을 받고 싶거든. 코디 의견이나 댓글 남겨 주세요.", draft?.content)

        val question = parseVoiceCommunityPost("내일 데이트때 입을 옷 추천을 받고 싶거든? 커뮤니티에 글 올려줘.")
        assertEquals("내일 데이트때 입을 옷 추천을 받고 싶거든?", question?.content)
    }

    @Test
    fun spacedOutCommunityWordFromSttIsRemovedFromPostContent() {
        // 실제 폰에서 SenseVoice 2024가 낸 글자 사이 띄어쓰기 형태
        val spoken = "입 으로 받 고, 싶 거든 커뮤 티에 글 올려줘."
        assertEquals(VoiceCommand.COMMUNITY_POST, parseVoiceCommand(spoken))
        assertEquals("입 으로 받 고, 싶 거든", parseVoiceCommunityPost(spoken)?.content)
        assertEquals(
            "추천 했 거든. 코디 의견이나 댓글 남겨 주세요.",
            parseVoiceCommunityPost("추천 했 거든 커 뮤 니 티에 글 올려 줘.")?.content
        )
    }

    @Test
    fun appControlCommandsAreParsed() {
        assertEquals(VoiceCommand.GO_BACK, parseVoiceCommand("뒤로 가줘"))
        assertEquals(VoiceCommand.GO_BACK, parseVoiceCommand("이전 화면으로"))
        assertEquals(VoiceCommand.GUIDE_OFF, parseVoiceCommand("음성 안내 꺼줘"))
        assertEquals(VoiceCommand.GUIDE_OFF, parseVoiceCommand("소리 꺼 줘"))
        assertEquals(VoiceCommand.GUIDE_ON, parseVoiceCommand("음성 안내 켜줘"))
        assertEquals(VoiceCommand.GUIDE_ON, parseVoiceCommand("안내 켜 줘"))
    }

    @Test
    fun communityReactionCommandsAreParsed() {
        assertEquals(VoiceCommand.POST_LIKE, parseVoiceCommand("이 글 좋아요"))
        assertEquals(VoiceCommand.POST_LIKE, parseVoiceCommand("좋아요 눌러줘"))
        assertEquals(VoiceCommand.POST_LIKE, parseVoiceCommand("하트 눌러줘"))
        assertEquals(VoiceCommand.POST_VOTE, parseVoiceCommand("1번에 투표해줘"))
        assertEquals(VoiceCommand.POST_VOTE, parseVoiceCommand("두번째로 투표"))
        assertEquals(VoiceCommand.POST_COMMENT, parseVoiceCommand("댓글 달아줘"))
        assertEquals(VoiceCommand.POST_COMMENT, parseVoiceCommand("댓글 남겨줘"))
        // "남겨"가 글쓰기 단어이기도 하지만 댓글이 우선한다
        assertEquals(VoiceCommand.POST_COMMENT, parseVoiceCommand("커뮤니티에 댓글 남겨줘"))
    }

    @Test
    fun reactionCommandsDoNotStealOtherCommands() {
        // 감상 문장과 옷 이름은 좋아요 명령이 아니다
        assertNotEquals(VoiceCommand.POST_LIKE, parseVoiceCommand("오늘 데이트 코디 너무 좋아요"))
        assertEquals(VoiceCommand.SEARCH, parseVoiceCommand("하트 티셔츠 찾아줘"))
        // 글을 올리라는 말은 그대로 글쓰기
        assertEquals(VoiceCommand.COMMUNITY_POST, parseVoiceCommand("커뮤니티에 글 올려줘 댓글 많이 달아주세요"))
        assertEquals(VoiceCommand.COMMUNITY_POST, parseVoiceCommand("내일 면접 코디 커뮤니티에 투표 올려줘"))
        // 선택지 없이 투표 올려줘는 투표 명령이 아니다
        assertNotEquals(VoiceCommand.POST_VOTE, parseVoiceCommand("투표 올려줘"))
        // 옷장의 "1번 선택해줘"는 그대로
        assertEquals(VoiceCommand.SELECT_ITEM, parseVoiceCommand("1번 선택해줘"))
    }

    @Test
    fun parseVoteChoiceExtractsOptionOrNull() {
        assertEquals("A", parseVoteChoice("1번에 투표해줘"))
        assertEquals("A", parseVoteChoice("첫 번째로 골라줘"))
        assertEquals("B", parseVoteChoice("2번 선택해줘"))
        assertEquals("B", parseVoteChoice("두번째 코디에 투표"))
        assertNull(parseVoteChoice("투표해줘"))
        assertNull(parseVoteChoice("1번 2번 중에 투표"))
    }

    @Test
    fun pickRefinedCandidateChoosesFirstAcceptedNonBlankCandidate() {
        // 실제 구글 인식기가 준 후보 형태: 띄어쓰기만 다른 후보가 여러 개 온다
        val candidates = listOf(
            "내일 데이트 때 추천받고 싶거든 커뮤니티에 글 올려 줘",
            "내일 데이트 때 추천 받고 싶거든 커뮤니티에 글 올려 줘"
        )
        assertEquals(candidates[0], pickRefinedCandidate(candidates) { parseVoiceCommand(it) == VoiceCommand.COMMUNITY_POST })
        assertEquals("두번째", pickRefinedCandidate(listOf("  ", "첫번째", "두번째")) { it.startsWith("두") })
        assertNull(pickRefinedCandidate(listOf("옷장 보여줘")) { parseVoiceCommand(it) == VoiceCommand.COMMUNITY_POST })
        assertNull(pickRefinedCandidate(null) { true })
        assertNull(pickRefinedCandidate(emptyList()) { true })
    }

    @Test
    fun hangulFreeSttResultIsTreatedAsFailedRecognition() {
        assertTrue(looksLikeFailedKoreanStt("出TO"))
        assertTrue(looksLikeFailedKoreanStt("COMUIT OO"))
        assertFalse(looksLikeFailedKoreanStt("커뮤니티에 글 올려줘"))
        assertFalse(looksLikeFailedKoreanStt("1번 선택해줘"))
        assertFalse(looksLikeFailedKoreanStt("네"))
    }

    @Test
    fun misheardCommunityAliasIsRemovedFromPostContent() {
        assertEquals(VoiceCommand.COMMUNITY_POST, parseVoiceCommand("컴뮤니티에 글 올려줘"))
        assertNull(parseVoiceCommunityPost("컴뮤니티에 글 올려줘"))
        assertNull(parseVoiceCommunityPost("커뮤티에 글 올려줘"))
        assertEquals(
            "오늘 데이트 코디 너무 좋아요",
            parseVoiceCommunityPost("컴뮤니티에 글 등록해줘 오늘 데이트 코디 너무 좋아요")?.content
        )
        assertEquals(VoiceCommand.GOTO_COMMUNITY, parseVoiceCommand("컴뮤니티 가줘"))
    }

    @Test
    fun selectBestVoiceMatchPrefersCommunityPostCandidateOverMisheardTopResult() {
        val selected = selectBestVoiceMatch(
            listOf(
                "커뮤니티에 내일 데이트에 입을 옷",
                "커뮤니티에 내일 데이트에 입을 옷 추천 글 올려줘"
            )
        )
        assertEquals(VoiceCommand.COMMUNITY_POST, selected?.second)
        assertEquals("커뮤니티에 내일 데이트에 입을 옷 추천 글 올려줘", selected?.first)
    }

    @Test
    fun parseVoiceCommandHandlesPhoneticTyposAndStripsSenseVoiceTags() {
        assertEquals(VoiceCommand.RECOMMEND, parseVoiceCommand("<|ko|><|HAPPY|><|Speech|> 코디 추처내조"))
        assertEquals(VoiceCommand.RECOMMEND, parseVoiceCommand("오늘 코디 추전 좀"))
        assertEquals(VoiceCommand.GOTO_COMMUNITY, parseVoiceCommand("거뮤 니티 가줘"))
        assertEquals(VoiceCommand.COMMUNITY_POST, parseVoiceCommand("커뮤티에 내일 데이트 코디 글 올려줘"))
        assertEquals(VoiceCommand.SEARCH, parseVoiceCommand("파란 청바지 차자조"))
        assertEquals(VoiceCommand.GOTO_CLOSET, parseVoiceCommand("내 옷좡 보여줘"))
        assertEquals(VoiceCommand.SCAN, parseVoiceCommand("의류 스켄 해줘"))
        assertEquals("오늘 뭐 입지", stripSenseVoiceTags("<|ko|><|NEUTRAL|><|Speech|> 오늘   뭐   입지"))
    }

    @Test
    fun senseVoiceEmotionNormalizesAndFeedsOutfitPromptOnlyWhenNonNeutral() {
        val happyHint = normalizeSenseVoiceEmotion("<|HAPPY|>")
        assertNotNull(happyHint)
        for (tag in listOf("<|HAPPY|>", "SAD", "<|ANGRY|>", "SURPRISED", "FEARFUL", "DISGUSTED")) {
            val hint = normalizeSenseVoiceEmotion(tag)
            assertNotNull("Missing hint for $tag", hint)
            assertNotNull("Missing offline lead for $tag", ruleBasedEmotionLead(hint))
        }
        assertNull(normalizeSenseVoiceEmotion("<|NEUTRAL|>"))
        assertNull(normalizeSenseVoiceEmotion(""))

        val outfit = Outfit(
            items = listOf(ClothingItem(id = 1, category = "상의", label = "화이트 셔츠")),
            score = 90f,
            reasons = listOf("깔끔한 배색 조합이에요."),
            cautions = emptyList()
        )
        val neutralPrompt = buildStylistOutfitCommentPrompt(
            outfit,
            LlmStylistRequest(weatherInfo = "기온 20°C", situation = "일상", closetItems = emptyList(), emotionHint = null)
        )
        val happyPrompt = buildStylistOutfitCommentPrompt(
            outfit,
            LlmStylistRequest(weatherInfo = "기온 20°C", situation = "일상", closetItems = emptyList(), emotionHint = happyHint)
        )

        assertFalse(neutralPrompt.contains("사용자 목소리 톤"))
        assertTrue(happyPrompt.contains("사용자 목소리 톤"))
        assertTrue(happyPrompt.contains("공감 멘트"))
    }

    @Test
    fun stylistUtteranceParserExtractsWeatherAndSituationIntoPlannerCompatibleSlots() {
        val slots = StylistUtteranceParser.extract("오늘 영하 3도 비 오고 추운데 소개팅 갈 때 코디 추천해줘")
        assertNotNull(slots.weather)
        assertEquals(-3, OutfitPlanner.parseTemperature(slots.weather!!))
        assertTrue(slots.weather!!.contains("비"))
        assertTrue(slots.situation?.contains("소개팅") == true)

        val interview = StylistUtteranceParser.extract("쌀쌀한 날 면접 코디 추천")
        assertEquals(8, OutfitPlanner.parseTemperature(interview.weather!!))
        assertTrue(interview.situation?.contains("포멀") == true)

        // 날씨·상황 언급이 없으면 기존 UI 상태를 덮어쓰지 않도록 null 유지
        val plain = StylistUtteranceParser.extract("코디 추천해줘")
        assertNull(plain.weather)
        assertNull(plain.situation)

        // 비즈니스 미팅에 '비' 오인식이 발생하지 않아야 함
        val biz = StylistUtteranceParser.extract("내일 비즈니스 미팅 코디 추천")
        assertNull(biz.weather)
        assertTrue(biz.situation?.contains("포멀") == true)

        assertNull(parseFreeFormVoiceJson("JSON 형식이 아닌 응답", "내일 뭐 입지"))
    }
}
