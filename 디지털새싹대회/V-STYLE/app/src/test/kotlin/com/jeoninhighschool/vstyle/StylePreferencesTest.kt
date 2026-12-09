package com.jeoninhighschool.vstyle

import com.jeoninhighschool.vstyle.ai.CommunityPreferenceRepository
import com.jeoninhighschool.vstyle.ai.FashionRules
import com.jeoninhighschool.vstyle.ai.LlmStylistRequest
import com.jeoninhighschool.vstyle.ai.LlmStylistResponse
import com.jeoninhighschool.vstyle.ai.OutfitPlanner
import com.jeoninhighschool.vstyle.ai.PostStyleSignals
import com.jeoninhighschool.vstyle.ai.StylePreferences
import com.jeoninhighschool.vstyle.ai.StyleSignalExtractor
import com.jeoninhighschool.vstyle.community.RemoteComment
import com.jeoninhighschool.vstyle.community.RemotePost
import com.jeoninhighschool.vstyle.data.ClothingItem
import com.jeoninhighschool.vstyle.ui.Comment
import com.jeoninhighschool.vstyle.ui.Post
import com.jeoninhighschool.vstyle.ui.PostPoll
import com.jeoninhighschool.vstyle.ui.VisiblePostSpan
import com.jeoninhighschool.vstyle.ui.buildCommunityOutfitOptions
import com.jeoninhighschool.vstyle.ui.collectMyPostOtherCommentIds
import com.jeoninhighschool.vstyle.ui.createOutfitShareDraft
import com.jeoninhighschool.vstyle.ui.findMostVisiblePostId
import com.jeoninhighschool.vstyle.ui.findUnreadCommentsOnMyPosts
import com.jeoninhighschool.vstyle.ui.formatPostSpeech
import com.jeoninhighschool.vstyle.ui.formatUnreadCommentSpeech
import com.jeoninhighschool.vstyle.ui.normalizeShareSituation
import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class StylePreferencesTest {

    private val rules = FashionRules.parse(File("src/main/assets/fashion_rules.json").readText())

    private fun item(
        id: Long,
        category: String,
        label: String,
        color: String,
        season: String = "사계절",
        tags: String = ""
    ) = ClothingItem(id = id, category = category, label = label, colorTag = color, season = season, tags = tags)

    @Test
    fun `게시글 본문과 사진 설명에서 색상과 태그와 의류 키워드를 추출한다`() {
        val signals = StyleSignalExtractor.extract("아침저녁 쌀쌀해서 네이비 니트랑 베이지 트렌치코트 입었어요 캐주얼 느낌")

        assertTrue("네이비" in signals.colors)
        assertTrue("베이지" in signals.colors)
        assertTrue("니트" in signals.tags)
        assertTrue("캐주얼" in signals.tags)
        assertTrue("코트" in signals.keywords)
    }

    @Test
    fun `좋아요 집계 가중치는 최대 상한에서 포화된다`() {
        val many = List(10) { PostStyleSignals(colors = setOf("네이비"), tags = setOf("니트")) }
        val prefs = CommunityPreferenceRepository.aggregate(many)

        assertEquals(0.5f, prefs.colors["네이비"] ?: 0f, 0.001f)
        assertEquals(0.5f, prefs.tags["니트"] ?: 0f, 0.001f)
    }

    @Test
    fun `비슷한 조건의 코디 중 커뮤니티 좋아요 취향에 맞는 조합이 우선 추천된다`() {
        val whiteShirt = item(1, "상의", "화이트 긴팔 셔츠", "화이트", "봄/가을", "포멀")
        val navyKnit = item(2, "상의", "네이비 니트", "네이비", "봄/가을", "캐주얼,니트")
        val graySlacks = item(3, "하의", "그레이 슬랙스", "그레이", "사계절", "포멀")
        val beigePants = item(4, "하의", "베이지 면바지", "베이지", "사계절", "캐주얼")

        val prefs = CommunityPreferenceRepository.aggregate(
            listOf(
                StyleSignalExtractor.extract("네이비 니트에 베이지 바지 캐주얼 코디 좋아요"),
                StyleSignalExtractor.extract("네이비 상의, 베이지 하의")
            )
        )

        val plan = OutfitPlanner.plan(
            LlmStylistRequest(
                weatherInfo = "기온 18°C, 선선함",
                situation = "일상",
                closetItems = listOf(whiteShirt, navyKnit, graySlacks, beigePants),
                preferences = prefs
            ),
            rules
        )

        val best = plan.outfits.first()
        assertEquals(setOf(navyKnit, beigePants), best.items.toSet())
        assertTrue(best.reasons.any { it.contains("커뮤니티에서 좋아요를 누르신 취향") })
    }

    @Test
    fun `취향 가산점은 날씨 적합성이나 색 충돌 규칙을 뒤집지 않는다`() {
        val whiteShirt = item(1, "상의", "화이트 긴팔 셔츠", "화이트", "봄/가을")
        val navySlacks = item(2, "하의", "네이비 슬랙스", "네이비", "사계절")
        val redShorts = item(3, "하의", "레드 반바지", "레드", "여름")
        val blackCoat = item(4, "아우터", "블랙 코트", "블랙", "겨울/봄가을")

        val prefs = StylePreferences(
            colors = mapOf("레드" to 0.5f),
            keywords = mapOf("반바지" to 0.5f)
        )

        val plan = OutfitPlanner.plan(
            LlmStylistRequest(
                weatherInfo = "기온 3°C, 매우 추움",
                situation = "일상",
                closetItems = listOf(whiteShirt, navySlacks, redShorts, blackCoat),
                preferences = prefs
            ),
            rules
        )

        val best = plan.outfits.first()
        assertFalse(redShorts in best.items)
        assertTrue(navySlacks in best.items)
    }

    @Test
    fun `안경과 시계만 있어도 부족 사유와 함께 보유 아이템 묶음과 단품 목록을 보여준다`() {
        val glasses = item(1, "액세서리", "블랙 안경", "블랙")
        val watch = item(2, "액세서리", "실버 시계", "그레이")
        val items = listOf(glasses, watch)
        val plan = OutfitPlanner.plan(
            LlmStylistRequest(weatherInfo = "기온 18°C", situation = "일상", closetItems = items),
            rules
        )

        val options = buildCommunityOutfitOptions(items, plan)
        assertEquals(3, options.size)
        assertTrue(options[0].title.contains("내 보유 아이템 묶음"))
        assertEquals("블랙 안경 + 실버 시계", options[0].summary)
        assertTrue(options[0].reasons.first().contains("상의·하의 조합이 부족해"))
        assertTrue(options[1].title.contains("블랙 안경"))
        assertTrue(options[2].title.contains("실버 시계"))
    }

    @Test
    fun `추천 코디 공유 초안은 허용된 상황값과 요약과 사진 개수를 포함한다`() {
        assertEquals("등교/출근", normalizeShareSituation("면접 및 출근 룩"))
        assertEquals("데이트", normalizeShareSituation("주말 데이트"))
        assertEquals("일상", normalizeShareSituation("일상 데일리 룩"))
        assertEquals(null, normalizeShareSituation("결혼식 하객"))

        val top = item(1, "상의", "네이비 니트", "네이비")
        val bottom = item(2, "하의", "베이지 면바지", "베이지")
        val draft = createOutfitShareDraft(
            concept = "데이트",
            items = listOf(top, bottom),
            response = LlmStylistResponse("엔진", "네이비 니트 + 베이지 면바지", "네이비와 베이지가 단정하게 어울려요.", "팁"),
            photoCount = 2
        )!!

        assertEquals("데이트", draft.situation)
        assertEquals("네이비 니트 + 베이지 면바지", draft.outfitSummary)
        assertEquals(2, draft.photoCount)
        assertTrue(draft.content.contains("[데이트] 네이비 니트 + 베이지 면바지"))
        assertTrue(draft.content.contains("네이비와 베이지가 단정하게 어울려요."))
    }

    @Test
    fun `게시글 낭독 문장은 작성자와 상황과 코디와 사진설명과 본문과 댓글을 포함한다`() {
        val post = Post(
            id = 10L,
            user = "지은",
            initial = "지은",
            caption = "오늘 데이트 코디예요",
            photoEmoji = "🧥",
            photoLabel = "코디",
            photoBg = Color.White,
            likes = 5,
            comments = listOf(Comment("민우", "색 조합이 좋아요")),
            imageUrl = "https://example.com/a.jpg",
            imageAlt = "네이비 니트, 베이지 바지",
            situation = "데이트",
            outfitSummary = "네이비 니트 + 베이지 바지"
        )

        val speech = formatPostSpeech(post)
        assertTrue(speech.contains("지은 님의 데이트 게시글"))
        assertTrue(speech.contains("코디: 네이비 니트 + 베이지 바지"))
        assertTrue(speech.contains("사진 설명: 네이비 니트, 베이지 바지"))
        assertTrue(speech.contains("내용: 오늘 데이트 코디예요"))
        assertTrue(speech.contains("좋아요 5개, 댓글 1개"))
        assertTrue(speech.contains("민우 님: 색 조합이 좋아요"))
    }

    @Test
    fun `체류 자동 낭독 대상은 뷰포트 안에서 가장 넓게 보이는 게시글을 고른다`() {
        val spans = listOf(
            VisiblePostSpan(postId = 1L, offset = -300, size = 400), // 100px 노출
            VisiblePostSpan(postId = 2L, offset = 120, size = 600),  // 600px 노출
            VisiblePostSpan(postId = 3L, offset = 740, size = 500)   // 260px 노출
        )
        assertEquals(2L, findMostVisiblePostId(viewportStart = 0, viewportEnd = 1000, spans = spans))
        assertEquals(null, findMostVisiblePostId(viewportStart = 0, viewportEnd = 1000, spans = emptyList()))
    }

    @Test
    fun `PostPoll은 투표 전환 시 표 수와 백분율을 정확히 갱신한다`() {
        val poll = PostPoll(
            optionA = "베이지 트렌치코트",
            optionB = "네이비 블레이저",
            countA = 3,
            countB = 1
        )
        assertEquals(4, poll.totalVotes)
        assertEquals(75, poll.percent(poll.countA))
        assertEquals(25, poll.percent(poll.countB))

        poll.applyLocalVote("B")
        assertEquals("B", poll.myChoice)
        assertEquals(3, poll.countA)
        assertEquals(2, poll.countB)
        assertEquals(60, poll.percent(poll.countA))
        assertEquals(40, poll.percent(poll.countB))

        // 같은 선택지 재클릭 시 중복 집계 없음, 다른 선택지로 변경 시 기존 표 차감
        poll.applyLocalVote("B")
        assertEquals(2, poll.countB)
        poll.applyLocalVote("A")
        assertEquals("A", poll.myChoice)
        assertEquals(4, poll.countA)
        assertEquals(1, poll.countB)
    }

    @Test
    fun `코디 투표가 포함된 게시글 낭독은 선택지·득표·내 선택을 모두 읽어 준다`() {
        val post = Post(
            id = 99L,
            user = "hyunwoo_fit",
            initial = "현우",
            caption = "출근룩 골라 주세요!",
            photoEmoji = "👕",
            photoLabel = "코디 비교",
            photoBg = Color(0xFFEFF6FF),
            likes = 7,
            comments = emptyList(),
            situation = "등교/출근",
            poll = PostPoll(
                optionA = "스트라이프 니트",
                optionB = "화이트 셔츠",
                countA = 3,
                countB = 1,
                myChoice = "A"
            )
        )

        val speech = formatPostSpeech(post)
        assertTrue(speech.contains("코디 투표 1번 스트라이프 니트, 3표 75%"))
        assertTrue(speech.contains("2번 화이트 셔츠, 1표 25%"))
        assertTrue(speech.contains("내가 1번에 투표함"))
    }

    @Test
    fun `내가 쓴 글의 남의 미확인 댓글만 추려 최신순 요약과 낭독 문장을 만든다`() {
        val posts = listOf(
            RemotePost(
                id = 10L,
                nickname = "other_user",
                content = "남의 게시글",
                mine = false,
                comments = listOf(RemoteComment(id = 100L, nickname = "민우", text = "무시 대상", mine = false))
            ),
            RemotePost(
                id = 20L,
                nickname = "나",
                content = "내일 데이트 때 입을 옷 추천 부탁드려요!",
                mine = true,
                outfitSummary = "베이지 코트",
                comments = listOf(
                    RemoteComment(id = 101L, nickname = "나", text = "내 답글", mine = true),
                    RemoteComment(id = 102L, nickname = "지은", text = "이미 본 댓글", mine = false),
                    RemoteComment(id = 105L, nickname = "현우", text = "네이비 슬랙스가 깔끔해요!", mine = false)
                )
            )
        )

        val summary = findUnreadCommentsOnMyPosts(posts, seenCommentIds = setOf(102L))
        assertEquals(1, summary?.totalNewComments)
        assertEquals(1, summary?.postCount)
        assertEquals(20L, summary?.primaryPostId)
        assertEquals(105L, summary?.items?.first()?.commentId)
        assertEquals("베이지 코트", summary?.items?.first()?.postSnippet)

        val speech = formatUnreadCommentSpeech(summary!!)
        assertTrue(speech.contains("현우 님: 네이비 슬랙스가 깔끔해요!"))

        val allOtherIds = collectMyPostOtherCommentIds(posts)
        assertEquals(setOf(102L, 105L), allOtherIds)
        assertNull(findUnreadCommentsOnMyPosts(posts, seenCommentIds = allOtherIds))
    }
}
