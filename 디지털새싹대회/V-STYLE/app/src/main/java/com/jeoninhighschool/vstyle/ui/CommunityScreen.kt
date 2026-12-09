package com.jeoninhighschool.vstyle.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.clickable
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import com.jeoninhighschool.vstyle.speech.CommunityVoiceAction
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.jeoninhighschool.vstyle.community.ApiResult
import com.jeoninhighschool.vstyle.community.CommunityApi
import com.jeoninhighschool.vstyle.community.CommunityPenaltyStatus
import com.jeoninhighschool.vstyle.community.CommunityPenaltyStore
import com.jeoninhighschool.vstyle.community.ImagePrep
import com.jeoninhighschool.vstyle.community.KindRewriteSuggestion
import com.jeoninhighschool.vstyle.community.KindRewriter
import com.jeoninhighschool.vstyle.community.PhotoInspection
import com.jeoninhighschool.vstyle.community.PhotoVerdict
import com.jeoninhighschool.vstyle.community.PreparedImage
import com.jeoninhighschool.vstyle.community.ProfanityFilter
import com.jeoninhighschool.vstyle.community.RemoteComment
import com.jeoninhighschool.vstyle.community.RemotePoll
import com.jeoninhighschool.vstyle.community.RemotePost
import com.jeoninhighschool.vstyle.data.ClothingItem
import com.jeoninhighschool.vstyle.ui.theme.Accent
import com.jeoninhighschool.vstyle.ui.theme.LocalPalette
import kotlin.math.roundToInt

data class CommunityOutfitOption(
    val title: String,
    val summary: String,
    val items: List<ClothingItem>,
    val reasons: List<String> = emptyList()
)

data class CommunityVoiceDraft(
    val content: String,
    val situation: String? = null,
    val pollA: String? = null,
    val pollB: String? = null
)

class Comment(val author: String, val text: String, val id: Long = 0)

class PostPoll(
    val optionA: String,
    val optionB: String,
    countA: Int = 0,
    countB: Int = 0,
    myChoice: String? = null
) {
    var countA by mutableIntStateOf(countA)
    var countB by mutableIntStateOf(countB)
    var myChoice by mutableStateOf(myChoice)

    val totalVotes: Int get() = (countA + countB).coerceAtLeast(0)

    fun percent(count: Int): Int {
        val total = totalVotes
        return if (total == 0) 0 else ((count * 100.0) / total).roundToInt()
    }

    fun applyLocalVote(choice: String) {
        if (choice != "A" && choice != "B") return
        if (myChoice == choice) return
        when (myChoice) {
            "A" -> if (countA > 0) countA--
            "B" -> if (countB > 0) countB--
        }
        when (choice) {
            "A" -> countA++
            "B" -> countB++
        }
        myChoice = choice
    }

    fun syncFrom(remote: RemotePoll) {
        countA = remote.countA
        countB = remote.countB
        myChoice = remote.myChoice
    }
}

class Post(
    val id: Long,
    val user: String,
    val initial: String,
    val caption: String,
    val photoEmoji: String,
    val photoLabel: String,
    val photoBg: Color,
    likes: Int,
    comments: List<Comment>,
    val isMine: Boolean = false,
    /** 서버에 올라온 사진의 https 주소. 없으면 위의 이모지 자리표시를 보여 준다 */
    val imageUrl: String? = null,
    val imageAlt: String? = null,
    val situation: String? = null,
    val outfitSummary: String? = null,
    val poll: PostPoll? = null
) {
    var likeCount by mutableStateOf(likes)
    var liked by mutableStateOf(false)
    var following by mutableStateOf(false)
    val comments = mutableStateListOf<Comment>().apply { addAll(comments) }
}

fun initialPosts(): List<Post> = listOf(
    Post(
        1, "jieun_style", "지은", "아침저녁 쌀쌀해서 트렌치코트 꺼내 입었어요 🍂",
        "🧥", "베이지 싱글 코트 착장", Accent.AmberBg, 128,
        listOf(Comment("민우", "코트 톤이 정말 단정하고 멋져요!")),
        situation = "일상",
        outfitSummary = "베이지 싱글 코트"
    ),
    Post(
        2, "hyunwoo_fit", "현우", "출근룩 두 가지 중에 뭐가 더 단정해 보일까요? 투표로 골라 주세요! 👖",
        "👕", "스트라이프 니트 + 크림진", Color(0xFFEFF6FF), 245,
        listOf(Comment("수민", "크림진이랑 니트 색상 조합 너무 예뻐요!")),
        situation = "등교/출근",
        outfitSummary = "스트라이프 니트 + 크림진",
        poll = PostPoll(
            optionA = "스트라이프 니트 + 크림진",
            optionB = "화이트 셔츠 + 네이비 슬랙스",
            countA = 14,
            countB = 9
        )
    )
)

internal fun RemoteComment.toComment() = Comment(if (mine) "나" else nickname, text, id)

internal fun RemotePoll.toPoll() = PostPoll(a, b, countA, countB, myChoice)

internal fun RemotePost.toPost() = Post(
    id, nickname, nickname.take(2), content, "👗", "코디 이야기", Color(0xFFF4F4F5), 0,
    comments.map { it.toComment() }, isMine = mine, imageUrl = imageUrl, imageAlt = imageAlt,
    situation = situation, outfitSummary = outfitSummary, poll = poll?.toPoll()
)

@Composable
fun CommunityScreen(
    posts: MutableList<Post>,
    speak: (String) -> Unit,
    onBack: () -> Unit,
    /** 서버가 있으면 글·댓글·신고가 서버를 거친다. null이면 앱 안의 샘플 피드로만 동작한다. */
    remote: CommunityApi? = null,
    /** 서버로 보내기 전에 먼저 거르는 비속어 검사. 서버도 다시 검사한다. null이면 검사하지 않는다. */
    profanityFilter: () -> ProfanityFilter? = { null },
    /** 사전이 못 잡는 유해 표현을 기기 안의 AI 모델로 확인한다. 모델이 없으면 항상 false. */
    toxicCheck: (String) -> Boolean = { false },
    /** 공격적·거친 어조가 감지됐을 때 차단 대신 배려 표현 대안을 제안한다. */
    suggestKindRewrite: suspend (String) -> KindRewriteSuggestion = { KindRewriter.fallbackSuggestion(it) },
    /** 고른 사진을 기기 안에서 분석한다: 화면 읽기용 설명과, 코디 사진이 맞는지 검사. 분석하지 못하면 막지 않고 설명 없이 올린다. */
    inspectPhoto: suspend (android.net.Uri) -> PhotoInspection = { PhotoInspection.UNKNOWN },
    /** 로컬에 저장된 좋아요 상태 복원 및 변경 시 취향 학습 콜백 */
    isPostLiked: (Long) -> Boolean = { false },
    onPostLikeChanged: (Post, Boolean) -> Unit = { _, _ -> },
    /** 글쓰기 시 선택한 상황 기준으로 내 옷장 추천 코디 목록을 불러온다 */
    loadOutfitOptions: suspend (String?) -> List<CommunityOutfitOption> = { emptyList() },
    /** 추천 코디 아이템 사진을 한 장의 콜라주 이미지로 합친다 */
    buildOutfitCollage: suspend (List<ClothingItem>) -> PreparedImage? = { null },
    /** 게시글의 상황·코디 느낌으로 내 옷장에서 바로 코디 추천받기 */
    onTryOutfit: (Post) -> Unit = {},
    /** 상단 음성 안내 ON/OFF 상태. ON일 때만 게시글·댓글을 눌러 낭독한다. */
    voiceGuideEnabled: Boolean = true,
    /** 음성으로 새 글을 등록할 때마다 증가해 상황 필터를 해제하고 새 글이 바로 보이게 한다. */
    voicePostSeq: Int = 0,
    /** 새 댓글 알림 팝업에서 '커뮤니티에서 보기'를 눌렀을 때 바로 이동할 게시글 ID */
    focusPostId: Long? = null,
    onFocusPostConsumed: () -> Unit = {},
    /** 피드를 불러왔을 때 내 글에 달린 남의 댓글 ID를 읽음 처리한다 */
    onMyPostCommentsSeen: (Set<Long>) -> Unit = {},
    /** 이미 커뮤니티 화면이 열려 있을 때 외부에서 피드를 다시 불러오라는 신호 */
    refreshSeq: Int = 0,
    /** 음성 명령으로 생성된 게시글 초안. 전달되면 글쓰기 창을 열고 내용을 미리 채운다 */
    pendingVoiceDraft: CommunityVoiceDraft? = null,
    onVoiceDraftConsumed: () -> Unit = {},
    voiceSubmitSeq: Int = 0,
    /** 글쓰기 창 안에서 말로 본문을 받아쓰는 콜백 */
    onVoiceDictate: (((String) -> Unit) -> Unit)? = null,
    isVoiceListening: Boolean = false,
    /** 음성 명령("좋아요", "1번에 투표", "댓글 달아줘")이 지금 보고 있는 글에 하는 동작 */
    voiceActions: Flow<CommunityVoiceAction>? = null,
    /** 말로 댓글 내용을 받는다. 내용 확인까지 마치고 등록해도 될 때만 콜백을 부른다. */
    onVoiceComment: (((String) -> Unit) -> Unit)? = null,
    /** 비속어 누적 벌점 및 3점 도달 시 이용 제한 관리 저장소 */
    penaltyStore: CommunityPenaltyStore? = null
) {
    val p = LocalPalette.current
    val scope = rememberCoroutineScope()
    var showNewPost by remember { mutableStateOf(false) }
    var selectedSituationFilter by remember { mutableStateOf<String?>(null) }
    var penaltyStatus by remember { mutableStateOf(penaltyStore?.status() ?: CommunityPenaltyStatus()) }
    var showStrikeWarningDialog by remember { mutableStateOf(false) }
    var lastAddedPenalty by remember { mutableStateOf<Float?>(null) }

    LaunchedEffect(penaltyStore) {
        val current = penaltyStore?.status() ?: CommunityPenaltyStatus()
        penaltyStatus = current
        when {
            current.isRestricted() -> {
                showNewPost = false
                onVoiceDraftConsumed()
                val untilText = current.formatRestrictionUntil()
                speak("커뮤니티 이용 제한 상태입니다. 비속어 누적으로 ${untilText}까지 커뮤니티를 이용할 수 없습니다. 확인을 누르면 홈으로 이동합니다.")
            }
            current.hasActiveStrikes() -> {
                lastAddedPenalty = null
                showStrikeWarningDialog = true
                speak("현재 커뮤니티 누적 벌점이 ${current.formattedScore}점 있습니다. 앞으로 ${current.formattedRemainingScore}점이 더 쌓이면 24시간 동안 커뮤니티 이용이 제한됩니다.")
            }
        }
    }

    if (penaltyStatus.isRestricted()) {
        CommunityRestrictedDialog(
            status = penaltyStatus,
            onConfirmExit = onBack
        )
        return
    }

    if (showStrikeWarningDialog && penaltyStatus.hasActiveStrikes()) {
        CommunityStrikeStatusDialog(
            status = penaltyStatus,
            addedPenalty = lastAddedPenalty,
            onDismiss = {
                showStrikeWarningDialog = false
                lastAddedPenalty = null
            }
        )
    }

    LaunchedEffect(voicePostSeq) {
        if (voicePostSeq > 0) selectedSituationFilter = null
    }
    LaunchedEffect(pendingVoiceDraft) {
        if (pendingVoiceDraft != null) {
            selectedSituationFilter = null
            showNewPost = true
        }
    }

    // 서버가 정한 거절 이유(제한 중, 비속어 등)는 그대로 읽어 준다
    fun <T> handleFailure(result: ApiResult<T>) {
        when (result) {
            is ApiResult.Rejected -> {
                if (result.code == "restricted") {
                    penaltyStore?.enforceRestrictionFromServer()?.let { penaltyStatus = it }
                }
                speak(result.message)
            }
            is ApiResult.Failed -> speak(result.message)
            is ApiResult.Ok -> Unit
        }
    }

    LaunchedEffect(remote, selectedSituationFilter, refreshSeq) {
        if (remote == null) {
            posts.forEach { post ->
                if (!post.liked && isPostLiked(post.id)) {
                    post.liked = true
                    post.likeCount += 1
                }
            }
            return@LaunchedEffect
        }
        when (val r = remote.listPosts(selectedSituationFilter)) {
            is ApiResult.Ok -> {
                val synced = penaltyStore?.status() ?: penaltyStatus
                val wasClean = !penaltyStatus.isRestricted() && !penaltyStatus.hasActiveStrikes()
                penaltyStatus = synced
                if (synced.isRestricted()) {
                    showNewPost = false
                    speak("커뮤니티 이용 제한 상태입니다. 비속어 누적으로 ${synced.formatRestrictionUntil()}까지 커뮤니티를 이용할 수 없습니다. 확인을 누르면 홈으로 이동합니다.")
                    return@LaunchedEffect
                } else if (wasClean && synced.hasActiveStrikes()) {
                    showStrikeWarningDialog = true
                    speak("현재 커뮤니티 누적 벌점이 ${synced.formattedScore}점 있습니다. 앞으로 ${synced.formattedRemainingScore}점이 더 쌓이면 24시간 동안 커뮤니티 이용이 제한됩니다.")
                }
                onMyPostCommentsSeen(collectMyPostOtherCommentIds(r.value))
                posts.clear()
                posts.addAll(
                    r.value.map {
                        it.toPost().apply {
                            if (isPostLiked(id)) {
                                liked = true
                                likeCount += 1
                            }
                        }
                    }
                )
            }
            else -> handleFailure(r)
        }
    }

    class PendingKindRewrite(
        val suggestion: KindRewriteSuggestion,
        val onChooseText: (String) -> Unit,
        val onDismissEdit: () -> Unit
    )
    var pendingRewrite by remember { mutableStateOf<PendingKindRewrite?>(null) }

    // 1단계: 명백한 비속어·우회 욕설은 차단하고 벌점을 누적해 이유와 현재 벌점/제한 상태를 분명히 알린다.
    suspend fun blockedByProfanity(text: String): Boolean {
        val current = penaltyStore?.status()
        if (current != null && current.isRestricted()) {
            penaltyStatus = current
            showNewPost = false
            pendingRewrite = null
            speak("커뮤니티 이용이 제한된 상태입니다. ${current.formatRestrictionUntil()}까지 이용할 수 없습니다.")
            return true
        }
        val penalty = withContext(Dispatchers.Default) {
            profanityFilter()?.penalty(text) ?: 0f
        }
        if (penalty <= 0f) return false
        val outcome = penaltyStore?.recordStrike(penalty)
        scope.launch { remote?.reportStrike(penalty) }
        if (outcome != null) {
            penaltyStatus = outcome.status
            if (outcome.triggeredRestriction) {
                showNewPost = false
                pendingRewrite = null
            } else {
                lastAddedPenalty = outcome.addedPenalty
                showStrikeWarningDialog = true
            }
            speak(outcome.speechMessage())
        } else {
            speak("비속어가 포함되어 등록하지 않았습니다. 표현을 바꿔 써 주세요.")
        }
        return true
    }

    // 2단계: 욕설은 없지만 공격적·거친 어조가 감지되면 일방 차단 대신 순화 대안을 제안한다.
    suspend fun isToxicExpression(text: String): Boolean = withContext(Dispatchers.Default) {
        toxicCheck(text)
    }

    // 기타 보조 필드(투표 보기·코디 요약 등)용 통합 검사
    suspend fun blockedByFilter(text: String): Boolean {
        if (blockedByProfanity(text)) return true
        if (isToxicExpression(text)) {
            speak("공격적인 표현이 감지되어 등록하지 않았습니다. 부드러운 말로 바꿔 써 주세요.")
            return true
        }
        return false
    }

    suspend fun openKindRewriteDialog(
        original: String,
        onChooseText: (String) -> Unit,
        onDismissEdit: () -> Unit
    ) {
        speak("공격적으로 느껴질 수 있는 표현이 감지됐어요. 부드러운 대안을 준비하고 있습니다.")
        val suggestion = suggestKindRewrite(original)
        speak("${suggestion.reason} 제안 문장은, ${suggestion.suggestion} 입니다. 제안 문장으로 등록하거나, 원문 그대로 올리거나, 직접 고쳐 쓸 수 있어요.")
        pendingRewrite = PendingKindRewrite(suggestion, onChooseText, onDismissEdit)
    }

    val votingPostIds = remember { mutableStateListOf<Long>() }

    /** [onResult]는 등록되면 true, 막히거나 실패하면 false로 불린다 */
    fun submitPost(
        text: String,
        image: PreparedImage?,
        imageAlt: String?,
        situation: String?,
        outfitSummary: String?,
        pollA: String? = null,
        pollB: String? = null,
        skipToxicPrompt: Boolean = false,
        onResult: (Boolean) -> Unit
    ) {
        scope.launch {
            if (blockedByProfanity(text)) { onResult(false); return@launch }
            if (!skipToxicPrompt && isToxicExpression(text)) {
                openKindRewriteDialog(
                    original = text,
                    onChooseText = { chosen ->
                        submitPost(chosen, image, imageAlt, situation, outfitSummary, pollA, pollB, skipToxicPrompt = true, onResult = onResult)
                    },
                    onDismissEdit = { onResult(false) }
                )
                return@launch
            }
            if (outfitSummary != null && blockedByFilter(outfitSummary)) { onResult(false); return@launch }
            val cleanPollA = pollA?.trim()?.takeIf { it.isNotBlank() }?.take(120)
            val cleanPollB = pollB?.trim()?.takeIf { it.isNotBlank() }?.take(120)
            if (cleanPollA != null && blockedByFilter(cleanPollA)) { onResult(false); return@launch }
            if (cleanPollB != null && blockedByFilter(cleanPollB)) { onResult(false); return@launch }
            val localPoll = if (cleanPollA != null && cleanPollB != null) PostPoll(cleanPollA, cleanPollB) else null
            if (remote == null) {
                posts.add(
                    0,
                    Post(
                        System.currentTimeMillis(), "my_style (나)", "나", text,
                        "🖼️", outfitSummary ?: "내가 올린 코디 사진", Color(0xFFF4F4F5), 0, emptyList(),
                        isMine = true, situation = situation, outfitSummary = outfitSummary, poll = localPoll
                    )
                )
                if (selectedSituationFilter != null && situation != selectedSituationFilter) {
                    selectedSituationFilter = null
                }
                speak("내 코디가 커뮤니티 피드 최상단에 등록되었습니다.")
                onResult(true)
                return@launch
            }
            if (image != null) speak("사진을 올리는 중입니다. 잠시만 기다려 주세요.")
            when (val r = remote.createPost(text, image?.bytes, imageAlt, situation, outfitSummary, cleanPollA, cleanPollB)) {
                is ApiResult.Ok -> {
                    val created = r.value.toPost()
                    if (selectedSituationFilter != null && created.situation != selectedSituationFilter) {
                        selectedSituationFilter = null
                    } else {
                        posts.add(0, created)
                    }
                    speak("내 코디가 커뮤니티 피드 최상단에 등록되었습니다.")
                    onResult(true)
                }
                else -> { handleFailure(r); onResult(false) }
            }
        }
    }

    fun submitVote(post: Post, choice: String) {
        val poll = post.poll ?: return
        if (choice != "A" && choice != "B") return
        val label = if (choice == "A") "1번" else "2번"
        val chosenText = if (choice == "A") poll.optionA else poll.optionB
        if (poll.myChoice == choice) {
            speak("이미 $label, ${chosenText}에 투표하셨습니다. 다른 선택지를 누르면 표를 바꿀 수 있습니다.")
            return
        }
        if (post.id in votingPostIds) return
        if (remote == null) {
            poll.applyLocalVote(choice)
            speak("$label, ${chosenText}에 투표했습니다. 현재 ${poll.countA}표 대 ${poll.countB}표입니다.")
            return
        }
        votingPostIds.add(post.id)
        scope.launch {
            try {
                when (val r = remote.votePost(post.id, choice)) {
                    is ApiResult.Ok -> {
                        poll.syncFrom(r.value)
                        speak("$label, ${chosenText}에 투표했습니다. 현재 ${poll.countA}표 대 ${poll.countB}표입니다.")
                    }
                    else -> handleFailure(r)
                }
            } finally {
                votingPostIds.remove(post.id)
            }
        }
    }

    fun submitComment(post: Post, text: String, skipToxicPrompt: Boolean = false, onDone: () -> Unit) {
        scope.launch {
            if (blockedByProfanity(text)) return@launch
            if (!skipToxicPrompt && isToxicExpression(text)) {
                openKindRewriteDialog(
                    original = text,
                    onChooseText = { chosen ->
                        submitComment(post, chosen, skipToxicPrompt = true, onDone = onDone)
                    },
                    onDismissEdit = {}
                )
                return@launch
            }
            if (remote == null) {
                post.comments.add(Comment("나", text))
                speak("댓글이 등록되었습니다: \"$text\"")
                onDone()
                return@launch
            }
            when (val r = remote.addComment(post.id, text)) {
                is ApiResult.Ok -> {
                    post.comments.add(r.value.toComment())
                    speak("댓글이 등록되었습니다: \"$text\"")
                    onDone()
                }
                else -> handleFailure(r)
            }
        }
    }

    fun reportPost(post: Post) {
        if (remote == null) {
            posts.remove(post)
            speak("신고한 게시물을 숨겼습니다.")
            return
        }
        scope.launch {
            when (val r = remote.report("post", post.id)) {
                is ApiResult.Ok -> { posts.remove(post); speak("신고가 접수되어 이 게시물을 숨겼습니다.") }
                else -> handleFailure(r)
            }
        }
    }

    val visiblePosts = if (remote == null && selectedSituationFilter != null) {
        posts.filter { it.situation == selectedSituationFilter }
    } else {
        posts
    }

    val listState = rememberLazyListState()
    var lastAutoSpokenPostId by remember { mutableStateOf<Long?>(null) }
    var isEditingComment by remember { mutableStateOf(false) }
    val isScrolling by remember { derivedStateOf { listState.isScrollInProgress } }
    val focusedPostId by remember(visiblePosts) {
        derivedStateOf {
            val layout = listState.layoutInfo
            val spans = layout.visibleItemsInfo.mapNotNull { info ->
                val postId = info.key as? Long ?: return@mapNotNull null
                VisiblePostSpan(postId, info.offset, info.size)
            }
            findMostVisiblePostId(layout.viewportStartOffset, layout.viewportEndOffset, spans)
        }
    }

    // 음성 안내 ON 상태에서 특정 게시글에 3초 이상 스크롤 없이 머무르면 자동으로 글·댓글을 읽어 준다.
    LaunchedEffect(voiceGuideEnabled, showNewPost, isEditingComment, isScrolling, focusedPostId, visiblePosts) {
        if (!voiceGuideEnabled || showNewPost || isEditingComment || isScrolling) return@LaunchedEffect
        val targetId = focusedPostId ?: return@LaunchedEffect
        if (targetId == lastAutoSpokenPostId) return@LaunchedEffect
        val post = visiblePosts.firstOrNull { it.id == targetId } ?: return@LaunchedEffect
        delay(AUTO_READ_DWELL_MS)
        lastAutoSpokenPostId = targetId
        speak(formatPostSpeech(post))
    }

    // 음성 명령은 지금 가장 많이 보이는 글(없으면 맨 위 글)에 적용한다. 어느 글에 했는지 알 수 있게 작성자를 같이 알려 준다.
    LaunchedEffect(voiceActions) {
        voiceActions?.collect { action ->
            val post = visiblePosts.firstOrNull { it.id == focusedPostId } ?: visiblePosts.firstOrNull()
            if (post == null) {
                speak("대상이 되는 글이 없어요. 글이 보이는 상태에서 말씀해 주세요.")
                return@collect
            }
            lastAutoSpokenPostId = post.id // 방금 반응한 글을 곧바로 다시 읽어 주지 않는다
            when (action.type) {
                CommunityVoiceAction.Type.LIKE -> {
                    post.liked = !post.liked
                    post.likeCount += if (post.liked) 1 else -1
                    onPostLikeChanged(post, post.liked)
                    speak(
                        if (post.liked) "${post.user} 님 글에 좋아요를 눌렀습니다. 현재 ${post.likeCount}개입니다."
                        else "${post.user} 님 글의 좋아요를 취소했습니다. 현재 ${post.likeCount}개입니다."
                    )
                }
                CommunityVoiceAction.Type.VOTE -> {
                    if (post.poll == null) speak("${post.user} 님 글에는 투표가 없어요. 투표가 있는 글에서 말씀해 주세요.")
                    else action.choice?.let { submitVote(post, it) }
                }
                CommunityVoiceAction.Type.COMMENT -> {
                    if (onVoiceComment == null) {
                        speak("이 화면에서는 말로 댓글을 달 수 없어요.")
                    } else {
                        onVoiceComment { text -> submitComment(post, text) {} }
                    }
                }
            }
        }
    }

    // 새 댓글 알림 등에서 특정 내 게시글로 이동 요청이 오면 해당 카드로 스크롤한다.
    LaunchedEffect(focusPostId, visiblePosts.size) {
        val targetId = focusPostId ?: return@LaunchedEffect
        if (selectedSituationFilter != null && visiblePosts.none { it.id == targetId }) {
            selectedSituationFilter = null
            return@LaunchedEffect
        }
        val idx = visiblePosts.indexOfFirst { it.id == targetId }
        if (idx >= 0) {
            listState.animateScrollToItem(2 + idx)
            onFocusPostConsumed()
        }
    }

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        item {
            ScreenHeader(title = "스타일 피드", onBack = onBack) {
                Surface(
                    onClick = { showNewPost = true; speak("상황과 코디를 선택해 공유하는 글쓰기 창이 열렸습니다.") },
                    modifier = Modifier.minimumInteractiveComponentSize().speakAs("글쓰기"),
                    shape = RoundedCornerShape(16.dp),
                    color = Accent.Rose,
                    contentColor = Color.White
                ) {
                    Text(
                        "+ 글쓰기",
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Black
                    )
                }
            }
        }
        // 상황 필터 탭 (코디 시스템 상황과 동일)
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    val active = selectedSituationFilter == null
                    Surface(
                        onClick = {
                            selectedSituationFilter = null
                            speak("전체 상황 코디를 보여줍니다.")
                        },
                        shape = RoundedCornerShape(50),
                        color = if (active) p.textMain else p.card,
                        border = BorderStroke(1.5.dp, if (active) p.textMain else p.border),
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Text(
                            "전체",
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Black,
                            color = if (active) p.bg else p.textMain
                        )
                    }
                }
                items(situations, key = { it.name }) { s ->
                    val active = selectedSituationFilter == s.name
                    Surface(
                        onClick = {
                            selectedSituationFilter = s.name
                            speak("${s.label} 상황 코디만 봅니다.")
                        },
                        shape = RoundedCornerShape(50),
                        color = if (active) s.accent else p.card,
                        border = BorderStroke(1.5.dp, if (active) s.accent else p.border),
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Text(
                            "${s.emoji} ${s.label}",
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Black,
                            color = if (active) Color.White else p.textMain
                        )
                    }
                }
            }
        }
        if (visiblePosts.isEmpty()) {
            item {
                StyleCard(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = if (selectedSituationFilter != null) {
                            "'${selectedSituationFilter}' 상황에 올라온 글이 아직 없어요. 첫 번째 코디를 올려보세요!"
                        } else {
                            "아직 올라온 글이 없어요. 첫 번째 코디를 공유해 보세요!"
                        },
                        modifier = Modifier.padding(18.dp),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = p.textSub
                    )
                }
            }
        }
        items(visiblePosts, key = { it.id }) { post ->
            PostCard(
                post, speak,
                onComment = { text, onDone -> submitComment(post, text, onDone = onDone) },
                onReport = { reportPost(post) },
                onLikeChanged = { liked -> onPostLikeChanged(post, liked) },
                onTryOutfit = { onTryOutfit(post) },
                onVote = { choice -> submitVote(post, choice) },
                voiceGuideEnabled = voiceGuideEnabled,
                onReadPost = {
                    lastAutoSpokenPostId = post.id
                    speak(formatPostSpeech(post))
                },
                onCommentFocusChanged = { focused ->
                    isEditingComment = focused
                    if (focused) lastAutoSpokenPostId = post.id
                }
            )
        }
        item { Spacer(Modifier.height(8.dp)) }
    }

    if (showNewPost) {
        var text by remember { mutableStateOf("") }
        var selectedSituation by remember { mutableStateOf<String?>(null) }
        var showOutfitPicker by remember { mutableStateOf(false) }
        var loadingOutfits by remember { mutableStateOf(false) }
        var outfitOptions by remember { mutableStateOf<List<CommunityOutfitOption>>(emptyList()) }
        var selectedOutfit by remember { mutableStateOf<CommunityOutfitOption?>(null) }
        var picked by remember { mutableStateOf<PreparedImage?>(null) }
        var pickedAlt by remember { mutableStateOf<String?>(null) }
        var hasManualPhoto by remember { mutableStateOf(false) }
        var blockedNotice by remember { mutableStateOf<String?>(null) }
        var preparing by remember { mutableStateOf(false) }
        var describing by remember { mutableStateOf(false) }
        var posting by remember { mutableStateOf(false) }
        var inspectToken by remember { mutableIntStateOf(0) }
        var pollEnabled by remember { mutableStateOf(false) }
        var pollA by remember { mutableStateOf("") }
        var pollB by remember { mutableStateOf("") }
        var fillPollTrigger by remember { mutableIntStateOf(0) }
        val context = LocalContext.current

        LaunchedEffect(pendingVoiceDraft) {
            val draft = pendingVoiceDraft ?: return@LaunchedEffect
            text = draft.content
            selectedSituation = draft.situation
            if (!draft.pollA.isNullOrBlank() && !draft.pollB.isNullOrBlank()) {
                pollEnabled = true
                pollA = draft.pollA
                pollB = draft.pollB
            }
            onVoiceDraftConsumed()
        }

        LaunchedEffect(showOutfitPicker, selectedSituation) {
            if (!showOutfitPicker) return@LaunchedEffect
            loadingOutfits = true
            outfitOptions = loadOutfitOptions(selectedSituation)
            loadingOutfits = false
        }

        LaunchedEffect(fillPollTrigger) {
            if (fillPollTrigger == 0) return@LaunchedEffect
            val options = outfitOptions.ifEmpty {
                loadOutfitOptions(selectedSituation).also { outfitOptions = it }
            }
            if (options.size >= 2) {
                pollA = options[0].summary.take(120)
                pollB = options[1].summary.take(120)
                speak("추천 1번 ${pollA}, 2번 ${pollB}로 투표 후보를 채웠습니다.")
            } else {
                speak("옷장에 비교할 추천 코디가 2개 미만이어서 후보를 직접 입력해 주세요.")
            }
        }

        // 시스템 사진 선택기라서 저장소 권한이 필요 없다. 고른 사진만 앱에 전달된다
        val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
            if (uri != null) {
                val token = ++inspectToken
                hasManualPhoto = true
                picked = null
                pickedAlt = null
                blockedNotice = null
                preparing = true
                scope.launch {
                    val prepared = ImagePrep.prepare(context, uri)
                    if (token != inspectToken) return@launch
                    preparing = false
                    if (prepared == null) {
                        hasManualPhoto = false
                        speak("사진을 읽지 못했습니다. 다른 사진을 골라 주세요.")
                        return@launch
                    }
                    speak("사진을 골랐습니다. 올리기 전에 위치 정보는 모두 지워지며, 코디 사진인지 확인하는 중입니다.")
                    describing = true
                    val inspection = inspectPhoto(uri)
                    if (token != inspectToken) return@launch
                    describing = false
                    when (inspection.check.verdict) {
                        PhotoVerdict.BLOCKED -> {
                            hasManualPhoto = false
                            val reason = "이 사진은 올릴 수 없습니다. ${inspection.check.reason ?: "부적절한 내용"}으로 보입니다. 다른 사진을 골라 주세요."
                            blockedNotice = reason
                            VStyleHaptics.voiceStop(context)
                            speak(reason)
                        }
                        PhotoVerdict.OFF_TOPIC -> {
                            val checkReason = inspection.check.reason
                            if (checkReason != null) {
                                hasManualPhoto = false
                                // CLIP이 명확히 비주제(풍경/음식/물건 등)로 판정한 경우 첨부·업로드 자체를 차단한다.
                                val reason = "이 사진은 올릴 수 없습니다. ${checkReason}처럼 보이고 옷이 보이지 않습니다. 코디나 옷 사진을 골라 주세요."
                                blockedNotice = reason
                                VStyleHaptics.voiceStop(context)
                                speak(reason)
                            } else {
                                // CLIP 모델 자체가 없어 판단 근거가 부족할 때만 기존대로 미차단 첨부 허용
                                picked = prepared
                                pickedAlt = inspection.alt
                                speak("사진에서 옷을 찾지 못해 설명 없이 올립니다.")
                            }
                        }
                        PhotoVerdict.OK -> {
                            picked = prepared
                            pickedAlt = inspection.alt
                            val alt = inspection.alt
                            speak(if (alt != null) "사진 설명: $alt" else "사진에서 옷을 찾지 못해 설명 없이 올립니다.")
                        }
                    }
                }
            }
        }
        // 등록하기 버튼과 음성 대답("네")이 같은 검사와 등록 과정을 거친다
        fun submitNewPost(fromVoice: Boolean = false) {
            val pollReady = !pollEnabled || (pollA.isNotBlank() && pollB.isNotBlank())
            val canSubmit = (text.isNotBlank() || selectedOutfit != null || (pollEnabled && pollReady)) &&
                pollReady && !preparing && !describing && !posting
            if (pollEnabled && !pollReady) {
                speak("코디 투표의 1번과 2번 후보를 모두 입력해 주세요.")
                return
            }
            if (canSubmit) {
                val finalContent = text.trim().ifBlank {
                    val sit = selectedSituation?.let { "[$it] " } ?: ""
                    if (pollEnabled) {
                        "${sit}두 가지 코디 중 더 잘 어울리는 쪽을 골라 주세요!"
                    } else {
                        "${sit}${selectedOutfit?.summary.orEmpty()} 코디를 공유해요!"
                    }
                }
                posting = true
                submitPost(
                    finalContent,
                    picked,
                    pickedAlt,
                    selectedSituation,
                    selectedOutfit?.summary,
                    pollA.takeIf { pollEnabled },
                    pollB.takeIf { pollEnabled }
                ) { ok ->
                    posting = false
                    if (ok) showNewPost = false
                }
                return
            }
            if (fromVoice && !posting) {
                speak(
                    when {
                        preparing || describing -> "사진을 확인하는 중이라 아직 등록할 수 없습니다. 잠시 후 등록하기 버튼을 눌러 주세요."
                        else -> "등록할 내용이 없습니다. 글 내용을 입력해 주세요."
                    }
                )
            }
        }

        // 창을 연 뒤에 들어온 음성 등록 요청만 처리한다(예전 요청 번호로 새 창이 바로 등록되지 않도록)
        val openedVoiceSubmitSeq = remember { voiceSubmitSeq }
        LaunchedEffect(voiceSubmitSeq) {
            if (voiceSubmitSeq > openedVoiceSubmitSeq) submitNewPost(fromVoice = true)
        }

        AlertDialog(
            onDismissRequest = { if (!posting) showNewPost = false },
            title = { Text("새 코디 올리기", fontWeight = FontWeight.Black) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // 1. 상황 선택 탭
                    Text("상황 선택 (선택)", fontSize = 13.sp, fontWeight = FontWeight.Black, color = p.textMain)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        item {
                            val active = selectedSituation == null
                            Surface(
                                onClick = { selectedSituation = null },
                                shape = RoundedCornerShape(50),
                                color = if (active) p.textMain else p.card,
                                border = BorderStroke(1.dp, if (active) p.textMain else p.border)
                            ) {
                                Text(
                                    "선택 안 함",
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (active) p.bg else p.textMain
                                )
                            }
                        }
                        items(situations, key = { it.name }) { s ->
                            val active = selectedSituation == s.name
                            Surface(
                                onClick = {
                                    selectedSituation = s.name
                                    speak("${s.label} 상황을 선택했습니다.")
                                },
                                shape = RoundedCornerShape(50),
                                color = if (active) s.accent else p.card,
                                border = BorderStroke(1.dp, if (active) s.accent else p.border)
                            ) {
                                Text(
                                    "${s.emoji} ${s.label}",
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (active) Color.White else p.textMain
                                )
                            }
                        }
                    }

                    // 2. 내 추천 코디 선택
                    Surface(
                        onClick = {
                            if (!posting) {
                                showOutfitPicker = !showOutfitPicker
                                if (showOutfitPicker) speak("내 옷장 추천 코디 목록을 불러옵니다.")
                            }
                        },
                        shape = RoundedCornerShape(16.dp),
                        color = if (selectedOutfit != null) Accent.AmberBg else p.border,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = selectedOutfit?.let { "✨ 선택된 코디: ${it.summary}" }
                                ?: if (showOutfitPicker) "▲ 추천 코디 목록 닫기" else "✨ 내 추천 코디 불러오기 (선택)",
                            modifier = Modifier.padding(14.dp),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Black,
                            color = if (selectedOutfit != null) Accent.AmberDark else p.textMain
                        )
                    }

                    if (showOutfitPicker) {
                        when {
                            loadingOutfits -> Text("추천 코디를 계산하는 중입니다...", fontSize = 12.sp, color = p.textSub)
                            outfitOptions.isEmpty() -> Text(
                                "옷장에 등록된 옷이나 소품이 아직 없어요. 옷장이나 카메라 스캔에서 먼저 등록해 주세요.",
                                fontSize = 12.sp,
                                color = p.textSub
                            )
                            else -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                outfitOptions.forEach { option ->
                                    val chosen = selectedOutfit?.summary == option.summary
                                    Surface(
                                        onClick = {
                                            selectedOutfit = if (chosen) null else option
                                            if (chosen) {
                                                if (!hasManualPhoto) {
                                                    picked = null
                                                    pickedAlt = null
                                                }
                                                speak("추천 코디 선택을 해제했습니다.")
                                            } else {
                                                showOutfitPicker = false
                                                speak("${option.summary} 코디를 선택했습니다.")
                                                if (remote != null && !hasManualPhoto) {
                                                    val token = ++inspectToken
                                                    preparing = true
                                                    scope.launch {
                                                        val collage = buildOutfitCollage(option.items)
                                                        if (token != inspectToken) return@launch
                                                        preparing = false
                                                        if (collage != null) {
                                                            picked = collage
                                                            pickedAlt = option.summary
                                                            blockedNotice = null
                                                        }
                                                    }
                                                }
                                            }
                                        },
                                        shape = RoundedCornerShape(14.dp),
                                        color = if (chosen) Accent.AmberBg else p.card,
                                        border = BorderStroke(if (chosen) 2.dp else 1.dp, if (chosen) Accent.Amber else p.border),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                            Text(option.title, fontSize = 13.sp, fontWeight = FontWeight.Black, color = p.textMain)
                                            option.reasons.firstOrNull()?.let { reason ->
                                                Text(reason, fontSize = 11.sp, color = p.textSub)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // 3. 사진 고르기 (서버가 있을 때만 올릴 수 있다)
                    if (remote != null) {
                        val label = when {
                            preparing -> "사진을 준비하는 중입니다..."
                            describing -> "코디 사진인지 확인하는 중입니다..."
                            picked != null -> "✅ 사진 선택됨 (${(picked!!.bytes.size + 512) / 1024}KB) · 눌러서 다시 고르기"
                            else -> "📷 사진 고르기 (선택)"
                        }
                        Surface(
                            onClick = {
                                if (!preparing && !describing && !posting) {
                                    picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                }
                            },
                            shape = RoundedCornerShape(16.dp),
                            color = p.border,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                label,
                                modifier = Modifier.padding(16.dp).speakAs(label),
                                fontWeight = FontWeight.Black,
                                color = p.textMain
                            )
                        }
                        picked?.let { img ->
                            Image(
                                bitmap = img.preview.asImageBitmap(),
                                contentDescription = "고른 사진 미리보기",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxWidth().height(160.dp).clip(RoundedCornerShape(16.dp))
                            )
                            TextButton(onClick = {
                                inspectToken++
                                hasManualPhoto = false
                                picked = null
                                pickedAlt = null
                                blockedNotice = null
                                speak("사진을 뺐습니다.")
                            }) { Text("사진 빼기") }
                        }
                        blockedNotice?.let { notice ->
                            Text(
                                text = "⛔ $notice",
                                fontWeight = FontWeight.Black,
                                color = Accent.Rose,
                                modifier = Modifier.speakAs(notice)
                            )
                        }
                    }
                    Surface(
                        onClick = {
                            pollEnabled = !pollEnabled
                            speak(
                                if (pollEnabled) "A 대 B 코디 투표 만들기 모드를 켰습니다. 1번과 2번 후보를 입력해 주세요."
                                else "코디 투표를 뺐습니다."
                            )
                        },
                        shape = RoundedCornerShape(14.dp),
                        color = if (pollEnabled) Accent.Indigo.copy(alpha = 0.14f) else p.card,
                        border = BorderStroke(1.dp, if (pollEnabled) Accent.Indigo else p.border),
                        modifier = Modifier.fillMaxWidth().minimumInteractiveComponentSize()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                if (pollEnabled) "⚖️ 코디 투표(A vs B) 포함됨" else "⚖️ 코디 투표(A vs B) 추가",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Black,
                                color = if (pollEnabled) Accent.Indigo else p.textMain
                            )
                            Text(
                                if (pollEnabled) "빼기" else "추가",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = p.textSub
                            )
                        }
                    }
                    if (pollEnabled) {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .background(p.border.copy(alpha = 0.35f))
                                .padding(12.dp)
                        ) {
                            Surface(
                                onClick = { fillPollTrigger++ },
                                shape = RoundedCornerShape(12.dp),
                                color = p.card,
                                border = BorderStroke(1.dp, Accent.Indigo.copy(alpha = 0.4f)),
                                modifier = Modifier.fillMaxWidth().minimumInteractiveComponentSize()
                            ) {
                                Text(
                                    "✨ 추천 코디 1·2번으로 채우기",
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Black,
                                    color = Accent.Indigo
                                )
                            }
                            OutlinedTextField(
                                value = pollA,
                                onValueChange = { if (it.length <= 120) pollA = it },
                                label = { Text("1번 후보 (A)") },
                                placeholder = { Text("예: 스트라이프 니트 + 크림진") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = pollB,
                                onValueChange = { if (it.length <= 120) pollB = it },
                                label = { Text("2번 후보 (B)") },
                                placeholder = { Text("예: 화이트 셔츠 + 네이비 슬랙스") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            if (pollA.isBlank() || pollB.isBlank()) {
                                Text(
                                    "1번과 2번 후보를 모두 입력하면 바로 등록할 수 있어요.",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = p.textSub
                                )
                            }
                        }
                    }
                    if (onVoiceDictate != null) {
                        Surface(
                            onClick = {
                                if (!posting && !isVoiceListening) {
                                    onVoiceDictate { spoken ->
                                        val clean = spoken.trim()
                                        if (clean.isNotEmpty()) {
                                            text = if (text.isBlank()) clean else "${text.trimEnd()} $clean"
                                            speak("말씀하신 내용을 입력했습니다.")
                                        }
                                    }
                                }
                            },
                            shape = RoundedCornerShape(14.dp),
                            color = if (isVoiceListening) Accent.Rose.copy(alpha = 0.14f) else p.primary.copy(alpha = 0.12f),
                            border = BorderStroke(1.dp, if (isVoiceListening) Accent.Rose else p.primary),
                            modifier = Modifier.fillMaxWidth().minimumInteractiveComponentSize()
                        ) {
                            Text(
                                text = if (isVoiceListening) "🎙️ 듣는 중... 말씀해 주세요" else "🎙️ 음성으로 글 내용 입력하기",
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Black,
                                color = if (isVoiceListening) Accent.Rose else p.primary
                            )
                        }
                    }
                    OutlinedTextField(
                        value = text,
                        onValueChange = { text = it },
                        label = { Text("글 내용") },
                        placeholder = { Text("오늘 입은 코디를 적어보세요...") },
                        minLines = 3,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { submitNewPost() }) { Text(
                        when {
                            posting -> "올리는 중..."
                            preparing || describing -> "사진 확인 중..."
                            blockedNotice != null -> "글만 등록하기"
                            else -> "등록하기"
                        },
                        fontWeight = FontWeight.Black
                    ) }
            },
            dismissButton = { TextButton(onClick = { if (!posting) showNewPost = false }) { Text("취소") } }
        )
    }

    pendingRewrite?.let { req ->
        val s = req.suggestion
        AlertDialog(
            onDismissRequest = {
                pendingRewrite = null
                req.onDismissEdit()
            },
            title = {
                Text(
                    "표현을 조금 부드럽게 바꿔 볼까요?",
                    fontWeight = FontWeight.Black,
                    color = p.textMain
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(s.reason, fontSize = 13.sp, color = p.textSub)
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = p.bg,
                        border = BorderStroke(1.dp, p.border),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("내가 쓴 원문", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = p.textSub)
                            Text(s.original, fontSize = 13.sp, color = p.textMain)
                        }
                    }
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = p.primary.copy(alpha = 0.08f),
                        border = BorderStroke(1.5.dp, p.primary),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                if (s.byAi) "✨ 온디바이스 AI 순화 제안" else "💬 배려 표현 제안",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Black,
                                color = p.primary
                            )
                            Text(s.suggestion, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = p.textMain)
                        }
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                        Button(
                            onClick = {
                                pendingRewrite = null
                                req.onChooseText(s.suggestion)
                            },
                            modifier = Modifier.fillMaxWidth().minimumInteractiveComponentSize()
                        ) {
                            Text("제안 문장으로 등록", fontWeight = FontWeight.Black)
                        }
                        OutlinedButton(
                            onClick = {
                                pendingRewrite = null
                                req.onChooseText(s.original)
                            },
                            modifier = Modifier.fillMaxWidth().minimumInteractiveComponentSize()
                        ) {
                            Text("원문 그대로 등록", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(
                    onClick = {
                        pendingRewrite = null
                        req.onDismissEdit()
                    }
                ) {
                    Text("직접 고쳐 쓰기")
                }
            }
        )
    }
}

private const val AUTO_READ_DWELL_MS = 3000L

internal data class VisiblePostSpan(val postId: Long, val offset: Int, val size: Int)

/** 뷰포트 안에서 세로 면적이 가장 넓게 보이는 게시글 ID를 고른다. */
internal fun findMostVisiblePostId(viewportStart: Int, viewportEnd: Int, spans: List<VisiblePostSpan>): Long? {
    return spans
        .asSequence()
        .map { span ->
            val top = maxOf(span.offset, viewportStart)
            val bottom = minOf(span.offset + span.size, viewportEnd)
            span.postId to (bottom - top).coerceAtLeast(0)
        }
        .filter { it.second > 0 }
        .maxByOrNull { it.second }
        ?.first
}

/** 음성 안내 ON 상태에서 게시글 카드를 눌렀을 때 읽어 줄 전체 낭독 문장을 만든다. */
internal fun formatPostSpeech(post: Post): String = buildString {
    val author = post.user.substringBefore(' ')
    val sitPart = post.situation?.let { "$it " } ?: ""
    append("$author 님의 ${sitPart}게시글입니다.")
    post.outfitSummary?.takeIf { it.isNotBlank() }?.let { append(" 코디: $it.") }
    val photoDesc = when {
        post.imageUrl != null && !post.imageAlt.isNullOrBlank() -> "사진 설명: ${post.imageAlt}."
        post.imageUrl == null && post.photoLabel.isNotBlank() -> "사진: ${post.photoLabel}."
        else -> null
    }
    photoDesc?.let { append(" $it") }
    if (post.caption.isNotBlank()) append(" 내용: ${post.caption}.")
    post.poll?.let { poll ->
        val total = poll.totalVotes
        val pctA = poll.percent(poll.countA)
        val pctB = poll.percent(poll.countB)
        append(" 코디 투표 1번 ${poll.optionA}, ${poll.countA}표")
        if (total > 0) append(" ${pctA}%")
        append(", 2번 ${poll.optionB}, ${poll.countB}표")
        if (total > 0) append(" ${pctB}%.") else append(".")
        when (poll.myChoice) {
            "A" -> append(" 내가 1번에 투표함.")
            "B" -> append(" 내가 2번에 투표함.")
        }
    }
    append(" 좋아요 ${post.likeCount}개, 댓글 ${post.comments.size}개.")
    if (post.comments.isEmpty()) {
        append(" 아직 댓글이 없습니다.")
    } else {
        val body = post.comments.joinToString(" ") { "${it.author} 님: ${it.text}." }
        append(" 댓글: $body")
    }
}

@Composable
private fun PostCard(
    post: Post,
    speak: (String) -> Unit,
    onComment: (String, () -> Unit) -> Unit,
    onReport: () -> Unit,
    onLikeChanged: (Boolean) -> Unit = {},
    onTryOutfit: () -> Unit = {},
    onVote: (String) -> Unit = {},
    voiceGuideEnabled: Boolean = true,
    onReadPost: () -> Unit = { speak(formatPostSpeech(post)) },
    onCommentFocusChanged: (Boolean) -> Unit = {}
) {
    val p = LocalPalette.current
    var draft by remember { mutableStateOf("") }

    StyleCard(
        modifier = Modifier.fillMaxWidth(),
        border = if (post.isMine) p.textMain else p.border,
        onClick = if (voiceGuideEnabled) onReadPost else null
    ) {
        Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            // 작성자
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .background(Accent.PinkBg, CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(post.initial, fontSize = 13.sp, fontWeight = FontWeight.Black, color = Accent.PinkDark)
                    }
                    Spacer(Modifier.width(10.dp))
                    Text(post.user, fontSize = 16.sp, fontWeight = FontWeight.Black, color = p.textMain)
                }
                if (post.isMine) {
                    Text("방금 등록", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = p.textSub)
                } else {
                    Surface(
                        onClick = {
                            post.following = !post.following
                            speak(if (post.following) "${post.user} 님을 팔로우했습니다." else "팔로우를 취소했습니다.")
                        },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .semantics {
                                contentDescription = "${post.user} 님 팔로우"
                                stateDescription = if (post.following) "팔로잉 중" else "팔로우 안 함"
                            },
                        shape = RoundedCornerShape(50),
                        color = if (post.following) p.border else Color.Transparent,
                        border = androidx.compose.foundation.BorderStroke(1.dp, p.textMain)
                    ) {
                        Text(
                            if (post.following) "팔로잉" else "팔로우",
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Black,
                            color = p.textMain
                        )
                    }
                }
            }

            if (post.situation != null || post.outfitSummary != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    post.situation?.let { sit ->
                        val match = situations.firstOrNull { it.name == sit }
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = match?.soft ?: p.border
                        ) {
                            Text(
                                "${match?.emoji ?: "✨"} ${match?.label ?: sit}",
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Black,
                                color = match?.dark ?: p.textMain
                            )
                        }
                    }
                    post.outfitSummary?.let { summary ->
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = p.border.copy(alpha = 0.55f),
                            modifier = Modifier.weight(1f, fill = false)
                        ) {
                            Text(
                                "👔 $summary",
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = p.textMain
                            )
                        }
                    }
                }
            }

            // 사진 영역: 서버에 올라온 사진이 있으면 그것을, 없으면 자리표시를 보여 준다
            if (post.imageUrl != null) {
                RemoteImage(
                    url = post.imageUrl,
                    description = post.imageAlt ?: "${post.user} 님이 올린 코디 사진",
                    modifier = Modifier.fillMaxWidth().height(240.dp)
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(180.dp)
                        .background(post.photoBg, RoundedCornerShape(16.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(post.photoEmoji, fontSize = 48.sp, modifier = Modifier.clearAndSetSemantics {})
                        Text(post.photoLabel, fontSize = 16.sp, fontWeight = FontWeight.Black, color = Color.Black)
                    }
                }
            }

            // 좋아요 / 댓글 수
            Row(horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "${if (post.liked) "❤️" else "🤍"} ${post.likeCount}",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Black,
                    color = p.textMain,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clickable(role = Role.Switch) {
                            post.liked = !post.liked
                            post.likeCount += if (post.liked) 1 else -1
                            onLikeChanged(post.liked)
                            speak(if (post.liked) "좋아요를 눌렀습니다! 하트가 전달되어 코디 취향에도 반영됩니다." else "좋아요를 취소했습니다.")
                        }
                        .semantics {
                            contentDescription = "좋아요 ${post.likeCount}개"
                            stateDescription = if (post.liked) "눌림" else "누르지 않음"
                        }
                        .padding(4.dp)
                )
                Text(
                    "💬 ${post.comments.size}", fontSize = 16.sp, fontWeight = FontWeight.Black, color = p.textMain,
                    modifier = Modifier.speakAs("댓글 ${post.comments.size}개")
                )
                if (voiceGuideEnabled) {
                    Spacer(Modifier.weight(1f))
                    Text(
                        "🔈 눌러서 듣기",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = p.primary
                    )
                }
            }

            Text(
                "${post.user.substringBefore(' ')}  ${post.caption}",
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                color = p.textMain
            )

            post.poll?.let { poll ->
                val total = poll.totalVotes
                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(p.border.copy(alpha = 0.35f))
                        .padding(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "⚖️ 코디 투표 · 눌러서 고르기",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Black,
                            color = p.textMain
                        )
                        Text(
                            "총 ${total}명 참여",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = p.textSub
                        )
                    }
                    PollOptionCard(
                        numberLabel = "1번",
                        optionText = poll.optionA,
                        count = poll.countA,
                        percent = poll.percent(poll.countA),
                        totalVotes = total,
                        selected = poll.myChoice == "A",
                        onClick = { onVote("A") }
                    )
                    PollOptionCard(
                        numberLabel = "2번",
                        optionText = poll.optionB,
                        count = poll.countB,
                        percent = poll.percent(poll.countB),
                        totalVotes = total,
                        selected = poll.myChoice == "B",
                        onClick = { onVote("B") }
                    )
                }
            }

            if (post.situation != null || post.outfitSummary != null || post.imageAlt != null) {
                BigButton(
                    text = "👕 이 느낌으로 내 옷장 코디받기",
                    onClick = onTryOutfit,
                    modifier = Modifier.fillMaxWidth(),
                    container = Accent.Amber,
                    content = Color.Black,
                    fontSize = 14
                )
            }

            if (!post.isMine) {
                BigButton(
                    text = "🚩 이 게시물 신고",
                    onClick = onReport,
                    modifier = Modifier.fillMaxWidth(),
                    container = p.border,
                    content = p.textMain,
                    fontSize = 14
                )
            }

            // 댓글 목록 (음성 안내 ON일 때 댓글을 누르면 해당 댓글만 읽어 준다)
            post.comments.forEach { c ->
                val commentContent: @Composable () -> Unit = {
                    Text(
                        "${c.author}: ${c.text}",
                        modifier = Modifier.padding(12.dp),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = p.textMain
                    )
                }
                if (voiceGuideEnabled) {
                    Surface(
                        onClick = { speak("${c.author} 님 댓글: ${c.text}") },
                        shape = RoundedCornerShape(16.dp),
                        color = p.border,
                        modifier = Modifier.fillMaxWidth(),
                        content = commentContent
                    )
                } else {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = p.border,
                        modifier = Modifier.fillMaxWidth(),
                        content = commentContent
                    )
                }
            }

            // 댓글 입력
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    placeholder = { Text("댓글을 입력하세요...") },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .weight(1f)
                        .onFocusChanged { onCommentFocusChanged(it.isFocused) }
                )
                Surface(
                    onClick = {
                        if (draft.isNotBlank()) onComment(draft.trim()) { draft = "" }
                    },
                    shape = RoundedCornerShape(16.dp),
                    color = Color(0xFF059669),
                    contentColor = Color.White,
                    modifier = Modifier.size(52.dp).semantics { contentDescription = "댓글 등록" }
                ) {
                    Box(contentAlignment = Alignment.Center) { Text("➤", fontSize = 20.sp, modifier = Modifier.clearAndSetSemantics {}) }
                }
            }
        }
    }
}

@Composable
private fun PollOptionCard(
    numberLabel: String,
    optionText: String,
    count: Int,
    percent: Int,
    totalVotes: Int,
    selected: Boolean,
    onClick: () -> Unit
) {
    val p = LocalPalette.current
    val fillFraction = if (totalVotes == 0) 0f else (count.toFloat() / totalVotes.toFloat()).coerceIn(0f, 1f)
    val countSummary = if (totalVotes > 0) "${count}표 (${percent}%)" else "${count}표"
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = if (selected) Accent.Indigo.copy(alpha = 0.14f) else p.card,
        border = BorderStroke(if (selected) 2.dp else 1.dp, if (selected) Accent.Indigo else p.border),
        modifier = Modifier
            .fillMaxWidth()
            .minimumInteractiveComponentSize()
            .semantics {
                contentDescription = "$numberLabel $optionText, 현재 $countSummary"
                stateDescription = if (selected) "선택됨" else "선택 안 됨"
            }
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "${if (selected) "✅ " else ""}$numberLabel. $optionText",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Black,
                    color = if (selected) Accent.Indigo else p.textMain,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    countSummary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Black,
                    color = if (selected) Accent.Indigo else p.textSub
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(50))
                    .background(p.border.copy(alpha = 0.65f))
            ) {
                if (fillFraction > 0f) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(fillFraction)
                            .height(6.dp)
                            .clip(RoundedCornerShape(50))
                            .background(if (selected) Accent.Indigo else p.textSub.copy(alpha = 0.7f))
                    )
                }
            }
        }
    }
}

data class UnreadCommentItem(
    val postId: Long,
    val postSnippet: String,
    val commentId: Long,
    val author: String,
    val text: String
)

data class UnreadCommentsSummary(
    val items: List<UnreadCommentItem>,
    val totalNewComments: Int,
    val postCount: Int,
    val primaryPostId: Long
)

/** 내가 쓴 게시글에 달린 남의 미확인 댓글 목록을 최신 댓글 순으로 추려낸다. */
internal fun findUnreadCommentsOnMyPosts(
    posts: List<RemotePost>,
    seenCommentIds: Set<Long>
): UnreadCommentsSummary? {
    val myPosts = posts.filter { it.mine }
    if (myPosts.isEmpty()) return null
    val unread = buildList {
        for (post in myPosts) {
            val snippetBase = post.outfitSummary?.takeIf { it.isNotBlank() } ?: post.content
            val cleaned = snippetBase.replace(Regex("""\s+"""), " ").trim()
            val snippet = if (cleaned.length > 26) cleaned.take(26) + "..." else cleaned
            for (comment in post.comments) {
                if (!comment.mine && comment.id !in seenCommentIds) {
                    add(
                        UnreadCommentItem(
                            postId = post.id,
                            postSnippet = snippet.ifBlank { "내가 쓴 글" },
                            commentId = comment.id,
                            author = comment.nickname,
                            text = comment.text
                        )
                    )
                }
            }
        }
    }.sortedByDescending { it.commentId }
    if (unread.isEmpty()) return null
    return UnreadCommentsSummary(
        items = unread,
        totalNewComments = unread.size,
        postCount = unread.map { it.postId }.distinct().size,
        primaryPostId = unread.first().postId
    )
}

internal fun collectMyPostOtherCommentIds(posts: List<RemotePost>): Set<Long> =
    posts.asSequence()
        .filter { it.mine }
        .flatMap { it.comments.asSequence() }
        .filter { !it.mine && it.id > 0L }
        .map { it.id }
        .toSet()

internal fun formatUnreadCommentSpeech(summary: UnreadCommentsSummary): String {
    val first = summary.items.first()
    return if (summary.totalNewComments == 1) {
        "내가 쓴 글에 새 댓글이 달렸습니다. ${first.author} 님: ${first.text}. 커뮤니티에서 보기를 누르면 확인할 수 있습니다."
    } else {
        "내가 쓴 글에 새 댓글 ${summary.totalNewComments}개가 달렸습니다. 최근 댓글, ${first.author} 님: ${first.text}. 커뮤니티에서 보기를 누르면 확인할 수 있습니다."
    }
}

private const val COMMENT_ALERT_AUTO_CLOSE_SECONDS = 8

@Composable
fun NewCommentAlertDialog(
    summary: UnreadCommentsSummary,
    isSpeaking: Boolean = false,
    onGoToCommunity: () -> Unit,
    onDismiss: () -> Unit,
    onAutoDismiss: () -> Unit = onDismiss
) {
    val p = LocalPalette.current
    var secondsLeft by remember(summary) { mutableIntStateOf(COMMENT_ALERT_AUTO_CLOSE_SECONDS) }
    var activeSpeaking by remember { mutableStateOf(isSpeaking) }
    activeSpeaking = isSpeaking

    LaunchedEffect(summary) {
        secondsLeft = COMMENT_ALERT_AUTO_CLOSE_SECONDS
        while (secondsLeft > 0) {
            delay(1000L)
            // 음성 안내가 길어져 읽는 중일 때는 다 들을 수 있도록 2초 이하에서 잠깐 기다린다.
            if (activeSpeaking && secondsLeft <= 2) continue
            secondsLeft--
        }
        onAutoDismiss()
    }

    val previewItems = summary.items.take(3)
    val extraCount = (summary.totalNewComments - previewItems.size).coerceAtLeast(0)
    val headline = if (summary.postCount <= 1) {
        "내가 쓴 글(${previewItems.first().postSnippet})에 댓글이 달렸어요."
    } else {
        "내가 쓴 글 ${summary.postCount}개에 새 댓글이 달렸어요."
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                "💬 내 글에 새 댓글 ${summary.totalNewComments}개",
                fontWeight = FontWeight.Black,
                color = p.textMain
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    headline,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = p.textSub
                )
                previewItems.forEach { item ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = p.border.copy(alpha = 0.45f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .semantics {
                                contentDescription = "${item.postSnippet} 글에 ${item.author} 님 댓글: ${item.text}"
                            }
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                "글: ${item.postSnippet}",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = p.textSub
                            )
                            Text(
                                "${item.author}: ${item.text}",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Black,
                                color = p.textMain
                            )
                        }
                    }
                }
                if (extraCount > 0) {
                    Text(
                        "+ 외 ${extraCount}개의 새 댓글이 더 있어요.",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = p.textSub
                    )
                }
                Text(
                    "⏱️ ${secondsLeft}초 후 자동으로 닫힙니다.",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = p.textSub
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = onGoToCommunity,
                modifier = Modifier.minimumInteractiveComponentSize()
            ) {
                Text("커뮤니티에서 보기", fontWeight = FontWeight.Black)
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.minimumInteractiveComponentSize()
            ) {
                Text("닫기", fontWeight = FontWeight.Bold)
            }
        }
    )
}

@Composable
fun CommunityStrikeStatusDialog(
    status: CommunityPenaltyStatus,
    addedPenalty: Float? = null,
    onDismiss: () -> Unit
) {
    val p = LocalPalette.current
    val isNewlyAdded = addedPenalty != null && addedPenalty > 0f
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                if (isNewlyAdded) "🚨 비속어 감지 · 벌점 부과 안내" else "⚠️ 커뮤니티 벌점 현황 안내",
                fontWeight = FontWeight.Black,
                color = if (isNewlyAdded) Accent.Rose else p.textMain
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (isNewlyAdded) {
                    Text(
                        "비속어가 포함되어 등록하지 않았으며, 벌점 +${CommunityPenaltyStore.formatScore(addedPenalty!!)}점이 부과되었습니다.",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Black,
                        color = Accent.Rose
                    )
                }
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = Accent.AmberBg,
                    border = BorderStroke(1.5.dp, Accent.Amber),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            "현재 누적 벌점: ${status.formattedScore}점 / 3점",
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Black,
                            color = Accent.AmberDark
                        )
                        Text(
                            "제한까지 남은 점수: ${status.formattedRemainingScore}점",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = Accent.AmberDark
                        )
                    }
                }
                Text(
                    "부적절한 표현으로 벌점이 누적된 상태입니다. 누적 벌점이 3점에 도달하면 24시간 동안 커뮤니티 접속 및 글·댓글 작성이 제한됩니다.",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = p.textMain
                )
                Text(
                    "• 일반 비속어: 벌점 1점\n• 심한 욕설·비하 표현: 벌점 1.5점",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = p.textSub
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.minimumInteractiveComponentSize()
            ) {
                Text("확인", fontWeight = FontWeight.Black)
            }
        }
    )
}

@Composable
fun CommunityRestrictedDialog(
    status: CommunityPenaltyStatus,
    onConfirmExit: () -> Unit
) {
    val p = LocalPalette.current
    val untilText = status.formatRestrictionUntil()
    AlertDialog(
        onDismissRequest = onConfirmExit,
        title = {
            Text(
                "⛔ 커뮤니티 이용 제한",
                fontWeight = FontWeight.Black,
                color = Accent.Rose
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "비속어·부적절한 표현 누적으로 인해 커뮤니티 접속 및 글·댓글 작성이 일시 제한되었습니다.",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = p.textMain
                )
                if (untilText.isNotBlank()) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = Accent.Rose.copy(alpha = 0.12f),
                        border = BorderStroke(1.5.dp, Accent.Rose),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                "제한 해제 시각",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = p.textSub
                            )
                            Text(
                                untilText,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Black,
                                color = Accent.Rose
                            )
                        }
                    }
                }
                Text(
                    "확인을 누르거나 창을 닫으면 홈 화면으로 이동합니다.",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = p.textSub
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = onConfirmExit,
                modifier = Modifier.minimumInteractiveComponentSize()
            ) {
                Text("홈으로 이동", fontWeight = FontWeight.Black, color = Accent.Rose)
            }
        }
    )
}
