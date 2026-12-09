package com.jeoninhighschool.vstyle.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.jeoninhighschool.vstyle.community.ApiResult
import com.jeoninhighschool.vstyle.community.CommunityApi
import com.jeoninhighschool.vstyle.community.VoiceCounts
import com.jeoninhighschool.vstyle.speech.SpeechManager
import com.jeoninhighschool.vstyle.speech.VoiceSampleRecorder
import com.jeoninhighschool.vstyle.ui.theme.Accent
import com.jeoninhighschool.vstyle.ui.theme.LocalPalette
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** 한 번 녹음할 항목. [kind]는 서버에 보내는 종류(wake / other), [text]는 사용자가 말할 문장. */
private data class VoicePrompt(val kind: String, val text: String, val hint: String)

private val wakeHints = listOf(
    "평소 말투로", "조금 천천히", "조금 빠르게", "작은 목소리로", "또박또박",
    "휴대폰을 팔 길이만큼 떨어뜨리고", "편하게 한 번 더", "밝은 목소리로",
    "낮은 목소리로", "가볍게 부르듯이", "친구를 부르듯이", "조금 크게",
    "휴대폰을 책상에 두고", "걸어가면서", "속삭이듯이", "무심하게"
)

// 호출어와 비슷하게 들리는 말. 오작동을 줄이는 데 가장 도움이 된다. ("헤이 스타일"로 시작하는 말은 넣지 않는다)
private val confusableWords = listOf(
    "헤이", "스타일", "헤어 스타일", "새 스타일", "스타일 좋다", "헤이 거기",
    "헤이 친구", "하이 파이브", "에이 설마", "스타벅스 갈까요", "스타디움에 갔어요", "스케줄 확인해 줘"
)
private val dailySentences = listOf(
    "오늘 날씨가 정말 좋네요", "점심에 뭐 먹을까요", "이 옷은 어디서 샀어요", "내일 아침에 일찍 일어나야 해요",
    "주말에 영화 보러 갈래요", "버스가 아직 안 왔어요", "커피 한 잔 마시고 갈게요", "숙제 다 했어요",
    "저는 파란색을 좋아해요", "비가 올 것 같아요", "이 신발 편해 보여요", "조금만 기다려 주세요",
    "불 좀 꺼 주세요", "볼륨 좀 줄여 주세요"
)

private const val WAKE_PER_ROUND = 8
private const val CONFUSABLE_PER_ROUND = 3
private const val DAILY_PER_ROUND = 3

/** [round]번째 묶음(14개). 묶음이 바뀔 때마다 다른 말투와 다른 말이 나오고, 호출어 4번과 다른 말 3개를 번갈아 낸다. */
private fun buildRound(round: Int): List<VoicePrompt> {
    fun <T> pick(list: List<T>, count: Int) = List(count) { list[(round * count + it) % list.size] }
    val wake = pick(wakeHints, WAKE_PER_ROUND).map { VoicePrompt("wake", "헤이 스타일", it) }
    val others = pick(confusableWords, CONFUSABLE_PER_ROUND).map { VoicePrompt("other", it, "비슷하게 들리는 말이에요. 또박또박 읽어 주세요") } +
        pick(dailySentences, DAILY_PER_ROUND).map { VoicePrompt("other", it, "평소처럼 읽어 주세요") }
    return wake.take(4) + others.take(3) + wake.drop(4) + others.drop(3)
}

private enum class Stage { INTRO, RECORD, DONE }
private enum class Step {
    READY,        // 시작 전 대기
    PROMPTING,    // 음성 안내 재생 중
    RECORDING,    // 사용자 발화 녹음 중
    PROCESSING,   // 서버 업로드 및 저장 중
    PAUSED        // 일시정지 (다시 녹음 / 들어보기 / 계속 진행)
}

/**
 * 설정 > 호출어로 시작하기 > "호출어 학습 돕기".
 * 연속 자동 녹음 모드로 14개 문항을 안내에 맞춰 쉬지 않고 편안하게 녹음하여 기여할 수 있다.
 */
@Composable
fun WakeWordTrainingScreen(
    api: CommunityApi?,
    speech: SpeechManager,
    setMicBusy: (Boolean) -> Unit,
    onBack: () -> Unit
) {
    val p = LocalPalette.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val recorder = remember { VoiceSampleRecorder() }

    var stage by remember { mutableStateOf(Stage.INTRO) }
    var step by remember { mutableStateOf(Step.READY) }
    var round by remember { mutableIntStateOf(0) }
    var index by remember { mutableIntStateOf(0) }
    val prompts = remember(round) { buildRound(round) }
    var pcm by remember { mutableStateOf<ShortArray?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var counts by remember { mutableStateOf<VoiceCounts?>(null) }
    var uploadedThisTime by remember { mutableIntStateOf(0) }
    var job by remember { mutableStateOf<Job?>(null) }

    fun say(text: String) {
        message = text
        speech.speak(text)
    }

    // 이 화면에 있는 동안 호출어 감지가 마이크를 쓰지 않게 한다
    DisposableEffect(Unit) {
        setMicBusy(true)
        onDispose {
            job?.cancel()
            setMicBusy(false)
        }
    }
    LaunchedEffect(api) {
        if (api != null) {
            when (val r = api.voiceCounts()) {
                is ApiResult.Ok -> {
                    counts = r.value
                    if (!r.value.canUpload) {
                        message = r.value.limitMessage ?: "오늘 참여할 수 있는 녹음 한도에 도달했습니다. 내일 다시 참여해 주세요!"
                        speech.speak(message!!)
                    }
                }
                else -> Unit
            }
        }
    }
    LaunchedEffect(Unit) {
        speech.speak("호출어 학습 돕기 화면입니다. 안내에 맞춰 연속으로 편안하게 목소리를 녹음해 호출어를 개선할 수 있습니다.")
    }

    // 연속 자동 녹음 루프 시작 (startIndex부터 끝까지 쉬지 않고 진행)
    fun startAutoLoop(startIndex: Int = index) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            say("마이크 권한이 필요합니다. 앱 설정에서 마이크를 허용해 주세요.")
            return
        }
        job?.cancel()
        job = scope.launch {
            for (i in startIndex until prompts.size) {
                index = i
                val prompt = prompts[i]

                // 1. 안내 단계 (음성 안내가 켜져 있으면 TTS 재생, 꺼져 있으면 화면만 확인 후 바로 녹음)
                step = Step.PROMPTING
                pcm = null
                message = "🔊 안내를 확인하고 준비해 주세요."
                val promptNotice = "${prompt.hint}, \"${prompt.text}\", 라고 말씀해 주세요."
                if (speech.guideEnabled) {
                    speech.speak(promptNotice)
                    delay(300)
                    withTimeoutOrNull(10_000) { speech.speaking.first { !it } }
                    delay(250) // TTS 오디오 잔향이 마이크에 들어가지 않도록 짧게 대기
                } else {
                    delay(500)
                }

                // 2. 녹음 단계
                step = Step.RECORDING
                message = "🔴 지금 말씀하세요! (\"${prompt.text}\")"

                var retryCount = 0
                var recordSuccess = false

                while (!recordSuccess && retryCount < 2) {
                    // 다른 음성 기능과 같은 "지금 말하세요" 신호. 소리가 녹음에 섞이지 않게 끝난 뒤에 녹음을 시작한다
                    val cueMs = speech.playListenStartCue()
                    if (cueMs > 0L) delay(cueMs)
                    when (val r = recorder.record()) {
                        is VoiceSampleRecorder.Result.Ok -> {
                            pcm = r.pcm
                            recordSuccess = true
                        }
                        VoiceSampleRecorder.Result.TooQuiet -> {
                            retryCount++
                            if (retryCount < 2) {
                                message = "소리가 작게 녹음되었습니다. 조금 더 크게 다시 말씀해 주세요."
                                if (speech.guideEnabled) {
                                    speech.speak("소리가 작았어요. 더 크게 다시 말씀해 주세요.")
                                    delay(300)
                                    withTimeoutOrNull(8_000) { speech.speaking.first { !it } }
                                    delay(250)
                                } else {
                                    delay(800)
                                }
                                message = "🔴 지금 다시 말씀하세요!"
                            } else {
                                step = Step.PAUSED
                                say("소리가 작아서 잠시 멈췄습니다. 확인 후 [이어서 계속하기]를 눌러주세요.")
                                return@launch
                            }
                        }
                        VoiceSampleRecorder.Result.Failed -> {
                            step = Step.PAUSED
                            say("마이크를 사용하지 못해 잠시 멈췄습니다. 다시 시도해 주세요.")
                            return@launch
                        }
                    }
                }

                // 3. 업로드 및 자동 저장 단계
                step = Step.PROCESSING
                message = "☁ 저장하는 중…"
                val data = pcm ?: continue
                val remote = api ?: continue

                when (val uploadRes = remote.uploadVoice(prompt.kind, prompt.text, VoiceSampleRecorder.toWav(data))) {
                    is ApiResult.Ok -> {
                        counts = uploadRes.value
                        uploadedThisTime++
                        pcm = null

                        if (i + 1 < prompts.size) {
                            message = "✓ 저장 완료! 다음 문장으로 넘어갑니다."
                            delay(600) // 문항 간 자연스러운 호흡을 위한 대기
                        } else {
                            message = "✓ 마지막 녹음 저장 완료!"
                            delay(400)
                        }
                    }
                    is ApiResult.Rejected -> {
                        step = Step.PAUSED
                        say(uploadRes.message)
                        return@launch
                    }
                    is ApiResult.Failed -> {
                        step = Step.PAUSED
                        say("전송에 실패했습니다. 인터넷 연결을 확인해 주세요.")
                        return@launch
                    }
                }
            }

            // 모든 문항 완료
            stage = Stage.DONE
            step = Step.READY
            message = "✓ 모든 녹음 저장이 완료되었습니다!"
            speech.speak("모든 녹음이 끝났습니다! 참여해 주셔서 정말 고맙습니다.")
        }
    }

    fun pause() {
        job?.cancel()
        step = Step.PAUSED
        message = "⏸ 잠시 일시정지했습니다. 준비되시면 [이어서 계속하기]를 눌러주세요."
        speech.speak("잠시 멈췄습니다.")
    }

    fun skip() {
        job?.cancel()
        pcm = null
        if (index + 1 >= prompts.size) {
            stage = Stage.DONE
            step = Step.READY
        } else {
            index++
            startAutoLoop(index)
        }
    }

    fun retryCurrent() {
        startAutoLoop(index)
    }

    fun deleteAll() {
        val remote = api ?: return
        scope.launch {
            when (val r = remote.deleteMyVoices()) {
                is ApiResult.Ok -> { counts = r.value; say("올린 녹음을 모두 지웠습니다.") }
                is ApiResult.Rejected -> say(r.message)
                is ApiResult.Failed -> say(r.message)
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        ScreenHeader(title = "호출어 학습 돕기", backLabel = "설정", onBack = onBack)

        if (api == null) {
            Notice("지금은 사용할 수 없어요", "녹음을 받는 서버가 설정되어 있지 않습니다.")
            return@Column
        }

        message?.let {
            val isSuccess = step == Step.PROCESSING || stage == Stage.DONE
            val bg = when {
                step == Step.RECORDING -> Color(0xFFFEE2E2)
                isSuccess -> Color(0xFFDCFCE7)
                step == Step.PAUSED -> Color(0xFFFEF3C7)
                else -> Accent.SkyBg
            }
            val border = when {
                step == Step.RECORDING -> Color(0xFFDC2626)
                isSuccess -> Color(0xFF16A34A)
                step == Step.PAUSED -> Color(0xFFD97706)
                else -> Accent.SkyDark
            }
            val textColor = when {
                step == Step.RECORDING -> Color(0xFF991B1B)
                isSuccess -> Color(0xFF166534)
                step == Step.PAUSED -> Color(0xFF92400E)
                else -> Accent.SkyDark
            }
            StyleCard(modifier = Modifier.fillMaxWidth(), container = bg, border = border) {
                Text(it, modifier = Modifier.padding(14.dp), fontSize = 15.sp, fontWeight = FontWeight.Black, color = textColor)
            }
        }

        when (stage) {
            Stage.INTRO -> {
                Notice(
                    "이 기능은 무엇인가요?",
                    "\"헤이 스타일\"이라고 부르면 앱이 알아듣는 기능(호출어)을 더 정확하게 만들기 위해 여러분의 목소리 녹음을 모읍니다."
                )
                Notice(
                    "어떻게 진행되나요? (자동 연속 녹음)",
                    "• 시작 버튼을 누르면 화면과 음성 안내에 따라 총 14개 문장을 연속으로 녹음합니다.\n" +
                        "• 매번 버튼을 누르지 않아도 자동으로 다음 문장으로 이어지며, 녹음된 소리는 즉시 안전하게 서버로 전송됩니다.\n" +
                        "• 도중에 언제든 [일시정지]하거나 [건너뛰기]를 할 수 있습니다."
                )
                Notice(
                    "무엇이 함께 저장되나요?",
                    "녹음 파일, 읽은 문장, 앱이 만든 익명 번호만 저장합니다 (개인정보는 절대 저장하지 않아요). " +
                        "녹음은 호출어 모델 개선에만 사용됩니다."
                )
                Notice(
                    "언제든 그만둘 수 있어요",
                    "참여는 자유이며, 올린 녹음은 아래 \"올린 녹음 모두 지우기\"로 언제든 지울 수 있습니다. " +
                        "만 14세 미만이면 보호자와 함께 읽고 동의해 주세요."
                )
                counts?.takeIf { it.total > 0 }?.let { c ->
                    Text(
                        "지금까지 올린 녹음: 호출어 ${c.wake}개, 문장 ${c.other}개",
                        fontSize = 13.sp, fontWeight = FontWeight.Black, color = p.textMain,
                        modifier = Modifier.speakAs("지금까지 올린 녹음: 호출어 ${c.wake}개, 문장 ${c.other}개")
                    )
                    BigButton("🗑 올린 녹음 모두 지우기", ::deleteAll, Modifier.fillMaxWidth(), container = Color(0xFFE5E5E5), content = Color(0xFF262626), border = Color(0xFFD4D4D4))
                }
                if (counts?.canUpload == false) {
                    Notice(
                        "오늘 녹음 한도에 도달했어요",
                        counts?.limitMessage ?: "오늘 참여할 수 있는 녹음 한도에 모두 도달했습니다. 도와주셔서 정말 감사합니다! 내일 다시 참여해 주세요."
                    )
                    BigButton("오늘 참여 완료 (내일 다시 만나요)", {
                        speech.speak("오늘 녹음 한도를 모두 채웠습니다. 내일 다시 참여해 주세요.")
                    }, Modifier.fillMaxWidth(), container = p.border, content = p.textMain, fontSize = 16)
                } else {
                    BigButton("동의하고 연속 녹음 시작", {
                        stage = Stage.RECORD
                        index = 0
                        message = null
                        speech.speak("연속 녹음을 시작합니다. 조용한 곳에서 안내에 맞춰 차례대로 말씀해 주세요.")
                        startAutoLoop(0)
                    }, Modifier.fillMaxWidth(), container = Accent.Indigo, fontSize = 17)
                }
                BigButton("동의하지 않고 돌아가기", onBack, Modifier.fillMaxWidth(), container = p.border, content = p.textMain)
            }

            Stage.RECORD -> {
                val prompt = prompts[index]
                val progressFraction = (index + 1).toFloat() / prompts.size

                // 상단 진행률 프로그레스 바
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(
                            "진행: ${index + 1} / ${prompts.size}",
                            fontSize = 14.sp, fontWeight = FontWeight.Black, color = p.textMain,
                            modifier = Modifier.speakAs("${prompts.size}개 중 ${index + 1}번째 진행 중")
                        )
                        Text(
                            "${(progressFraction * 100).toInt()}%",
                            fontSize = 14.sp, fontWeight = FontWeight.Black, color = Accent.Indigo
                        )
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(8.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(p.border)
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxHeight()
                                .fillMaxWidth(progressFraction)
                                .clip(RoundedCornerShape(4.dp))
                                .background(Accent.Indigo)
                        )
                    }
                }

                // 현재 문장 표시 카드
                val cardBorder = when (step) {
                    Step.RECORDING -> Color(0xFFDC2626)
                    Step.PROCESSING -> Color(0xFF16A34A)
                    else -> p.textMain
                }
                val cardBg = when (step) {
                    Step.RECORDING -> Color(0xFFFEF2F2)
                    Step.PROCESSING -> Color(0xFFF0FDF4)
                    else -> p.card
                }
                StyleCard(modifier = Modifier.fillMaxWidth(), container = cardBg, border = cardBorder) {
                    Column(modifier = Modifier.padding(22.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            if (prompt.kind == "wake") "호출어 읽기" else "일상 문장 읽기",
                            fontSize = 13.sp, fontWeight = FontWeight.Black, color = p.textSub
                        )
                        Text(
                            "\"${prompt.text}\"",
                            fontSize = 28.sp,
                            fontWeight = FontWeight.Black,
                            color = if (step == Step.RECORDING) Color(0xFFDC2626) else p.textMain
                        )
                        Text(
                            prompt.hint,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = Accent.Indigo
                        )
                    }
                }

                // 제어 컨트롤 버튼 영역
                when (step) {
                    Step.PROMPTING, Step.RECORDING -> {
                        BigButton(
                            if (step == Step.RECORDING) "🔴 녹음 중… (⏸ 잠시 멈추기)" else "🔊 안내 중… (⏸ 잠시 멈추기)",
                            ::pause,
                            Modifier.fillMaxWidth(),
                            container = if (step == Step.RECORDING) Color(0xFFDC2626) else Accent.Indigo,
                            fontSize = 17
                        )
                    }
                    Step.PROCESSING -> {
                        BigButton("☁ 저장 후 다음 문장으로 이동 중…", {}, Modifier.fillMaxWidth(), container = Color(0xFF16A34A), fontSize = 16)
                    }
                    Step.PAUSED -> {
                        BigButton("▶ 이어서 계속 녹음하기", { startAutoLoop(index) }, Modifier.fillMaxWidth(), container = Accent.Indigo, fontSize = 17)
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            BigButton("이 문장 다시 녹음", ::retryCurrent, Modifier.weight(1f), container = p.border, content = p.textMain)
                            BigButton("다음으로 건너뛰기", ::skip, Modifier.weight(1f), container = p.border, content = p.textMain)
                        }
                        pcm?.let { data ->
                            BigButton("▶ 방금 녹음 들어보기", {
                                scope.launch { recorder.play(data) }
                            }, Modifier.fillMaxWidth(), container = Accent.Amber, content = Color.Black)
                        }
                    }
                    Step.READY -> {
                        BigButton("🎙 연속 녹음 시작", { startAutoLoop(index) }, Modifier.fillMaxWidth(), container = Accent.Indigo, fontSize = 17)
                    }
                }

                BigButton("그만하기", {
                    job?.cancel()
                    stage = Stage.DONE
                    step = Step.READY
                }, Modifier.fillMaxWidth(), container = p.border, content = p.textMain)
            }

            Stage.DONE -> {
                Notice(
                    "모두 끝났습니다! 고맙습니다 🎉",
                    if (uploadedThisTime > 0) "이번 참여로 총 ${uploadedThisTime}개의 음성을 기여해 주셨어요. 여러분 덕분에 \"헤이 스타일\" 호출어가 한층 더 똑똑해집니다."
                    else "올린 녹음이 없어요. 다음에 시간 나실 때 언제든 도와주세요!"
                )
                counts?.let { c ->
                    Text(
                        "지금까지 올린 누적 녹음: 호출어 ${c.wake}개, 문장 ${c.other}개",
                        fontSize = 13.sp, fontWeight = FontWeight.Black, color = p.textMain,
                        modifier = Modifier.speakAs("지금까지 올린 녹음: 호출어 ${c.wake}개, 문장 ${c.other}개")
                    )
                    if (c.total > 0) {
                        BigButton("🗑 올린 녹음 모두 지우기", ::deleteAll, Modifier.fillMaxWidth(), container = Color(0xFFE5E5E5), content = Color(0xFF262626), border = Color(0xFFD4D4D4))
                    }
                }
                BigButton("한 번 더 하기 (다른 문장으로)", {
                    round++
                    index = 0
                    step = Step.READY
                    pcm = null
                    message = null
                    stage = Stage.RECORD
                    speech.speak("새로운 문장 묶음입니다. 준비되시면 시작해 주세요.")
                    startAutoLoop(0)
                }, Modifier.fillMaxWidth(), container = Accent.Amber, content = Color.Black)
                BigButton("설정으로 돌아가기", onBack, Modifier.fillMaxWidth(), container = Accent.Indigo)
            }
        }
    }
}

@Composable
private fun Notice(title: String, body: String) {
    val p = LocalPalette.current
    StyleCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, fontSize = 16.sp, fontWeight = FontWeight.Black, color = p.textMain)
            Text(body, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = p.textSub, modifier = Modifier.speakAs("$title. $body"))
        }
    }
}
