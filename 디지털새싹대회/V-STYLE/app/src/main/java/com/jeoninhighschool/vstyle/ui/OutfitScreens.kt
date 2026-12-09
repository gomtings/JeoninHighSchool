package com.jeoninhighschool.vstyle.ui

import com.jeoninhighschool.vstyle.weather.WEATHER_UNAVAILABLE
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.foundation.focusable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.focus.focusRequester
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jeoninhighschool.vstyle.community.PreparedImage
import com.jeoninhighschool.vstyle.ui.theme.Accent
import com.jeoninhighschool.vstyle.ui.theme.LocalPalette
import com.jeoninhighschool.vstyle.ui.theme.bestContent
import kotlinx.coroutines.delay

data class Situation(
    val name: String,
    val label: String,
    val emoji: String,
    val accent: Color,
    val soft: Color,
    val dark: Color,
    val selectedText: Color = Color.White
)

val situations = listOf(
    Situation("등교/출근", "등교 / 출근", "💼", Accent.Blue, Color(0xFFEFF6FF), Color(0xFF172554)),
    Situation("데이트", "데이트", "💗", Color(0xFFEC4899), Accent.PinkBg, Accent.PinkDark),
    Situation("운동", "운동 / 야외", "👟", Color(0xFF10B981), Accent.EmeraldBg, Accent.EmeraldDark),
    Situation("일상", "편안한 일상", "☕", Accent.Amber, Accent.AmberBg, Accent.AmberDark, Color.Black)
)

/** 1단계: 상황(컨셉) 선택 */
@Composable
fun OutfitConceptScreen(
    selected: String,
    weatherText: String,
    selectedCount: Int,
    onSelect: (Situation) -> Unit,
    onProceed: () -> Unit,
    onBack: () -> Unit
) {
    val p = LocalPalette.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        ScreenHeader(title = "1단계 / 컨셉 선택", onBack = onBack)

        Column {
            Text("어떤 상황에\n입으실 건가요?", fontSize = 28.sp, fontWeight = FontWeight.Black, color = p.textMain)
            Spacer(Modifier.height(4.dp))
            Text("원하시는 상황을 하나 선택해 주세요", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = p.textSub)
        }

        StyleCard(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("🌤️ 오늘 날씨: $weatherText", fontSize = 14.sp, fontWeight = FontWeight.Black, color = p.textMain, modifier = Modifier.speakAs("오늘 날씨: $weatherText"))
                Text(
                    if (selectedCount > 0) "👕 옷장에서 고른 ${selectedCount}벌에 맞춰 추천해요"
                    else "👕 내 옷장 전체에서 추천해요 (옷장에서 옷을 고르면 그 옷 기준)",
                    fontSize = 13.sp, fontWeight = FontWeight.Bold, color = p.textSub,
                    modifier = Modifier.speakAs(
                        if (selectedCount > 0) "옷장에서 고른 ${selectedCount}벌에 맞춰 추천해요"
                        else "내 옷장 전체에서 추천해요 (옷장에서 옷을 고르면 그 옷 기준)"
                    )
                )
            }
        }

        situations.chunked(2).forEach { rowItems ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                rowItems.forEach { s ->
                    SituationCard(s, s.name == selected) { onSelect(s) }
                }
            }
        }

        BigButton(
            text = "선택 완료하고 코디 추천받기  →",
            onClick = onProceed,
            modifier = Modifier.fillMaxWidth(),
            container = Accent.Blue,
            fontSize = 17
        )
    }
}

@Composable
private fun RowScope.SituationCard(s: Situation, selected: Boolean, onClick: () -> Unit) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val context = LocalContext.current

    LaunchedEffect(isPressed) {
        if (isPressed) {
            VStyleHaptics.btnPressDown(context)
        } else {
            VStyleHaptics.btnRelease(context)
        }
    }

    val scale by animateFloatAsState(
        targetValue = if (isPressed) 0.96f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
        label = "situationCardScale"
    )
    val translateY by animateDpAsState(
        targetValue = if (isPressed) 3.dp else 0.dp,
        animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMedium),
        label = "situationCardTranslateY"
    )

    Surface(
        onClick = {
            VStyleHaptics.optionSelect(context)
            onClick()
        },
        interactionSource = interactionSource,
        modifier = Modifier
            .weight(1f)
            .heightIn(min = 128.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                this.translationY = translateY.toPx()
            }
            // 읽는 법: 선택 전에는 "운동 야외, 라디오 버튼, 선택 안 됨", 선택하면 "운동 야외 상황으로 선택됨, 라디오 버튼".
            // 고르는 순간 어떤 상황을 골랐는지 들리도록 선택된 카드는 상황 이름을 상태 문구에 넣고, 이름 중복을 피하려고 이름 자체는 뺀다
            .semantics(mergeDescendants = true) {
                this.selected = selected
                role = Role.RadioButton
                if (selected) stateDescription = "${s.label} 상황으로 선택됨" else contentDescription = s.label
            },
        shape = RoundedCornerShape(24.dp),
        color = if (selected) s.accent else s.soft,
        contentColor = if (selected) s.accent.bestContent() else s.dark,
        border = BorderStroke(if (selected) 4.dp else 2.dp, s.accent)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            IconBox(s.emoji, s.accent.copy(alpha = 0.3f), size = 40.dp)
            Spacer(Modifier.height(12.dp))
            Text(
                if (selected) "✓ ${s.label}" else s.label,
                fontSize = 18.sp,
                fontWeight = FontWeight.Black,
                // 글자 자체는 읽지 않는다. 이름은 카드(위)가 한 번만 알린다
                modifier = Modifier.clearAndSetSemantics {}
            )
        }
    }
}

/** 2단계: 온디바이스 AI가 내 옷장으로 만든 코디. "다른 코디"는 다음 순위 코디를 보여 준다. */
@Composable
fun OutfitResultScreen(
    concept: String,
    weatherText: String,
    stylist: StylistUiState,
    onNext: () -> Unit,
    onRetry: () -> Unit,
    onOpenCloset: () -> Unit,
    onFindClothes: () -> Unit = {},
    onShareToCommunity: (() -> Unit)? = null,
    /** 등록한 가족·지인에게 코디를 문자로 보내 의견을 받는다. 음성("코디 문자로 보내줘")으로도 같은 흐름이 시작된다. */
    onShareToFamily: (() -> Unit)? = null,
    speak: (String) -> Unit,
    onBack: () -> Unit
) {
    val p = LocalPalette.current
    val r = stylist.llmResponse

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        ScreenHeader(title = "$concept 코디", backLabel = "상황 변경", onBack = onBack)

        // 화면 읽기(토크백)를 쓸 때의 순서: ① 소리는 앱 안내(speak)로 낸다. 코드로 옮긴 초점은 토크백이 읽어 주지 않기 때문이다.
        // ② 안내가 끝난 뒤에 초점을 결과 안내 글로 옮겨, 오른쪽으로 밀면 바로 추천 옷과 이유가 읽히게 한다(소리가 서로 끊지 않게 늦춘다)
        val resultReady = r != null && !stylist.isGenerating
        val screenReaderOn by rememberScreenReaderOn()
        val resultFocus = remember { androidx.compose.ui.focus.FocusRequester() }
        LaunchedEffect(resultReady, screenReaderOn) {
            if (!screenReaderOn) return@LaunchedEffect
            if (!resultReady) {
                speak("AI 코디를 만들고 있어요. 잠시만 기다려 주세요.")
                return@LaunchedEffect
            }
            speak(resultAnnouncement(weatherText.contains(WEATHER_UNAVAILABLE)))
            delay(3500)   // 위 안내가 끝날 만큼 기다린다
            // 글이 화면에 붙기 전에 요청하면 실패하므로 몇 번 다시 시도한다
            repeat(8) {
                val result = runCatching { resultFocus.requestFocus() }
                if (result.isSuccess && result.getOrNull() != false) return@LaunchedEffect
                delay(150)
            }
        }
        if (resultReady) {
            Text(
                text = resultAnnouncement(weatherText.contains(WEATHER_UNAVAILABLE)),
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                color = p.textSub,
                modifier = Modifier
                    .focusRequester(resultFocus)
                    .focusable()
            )
        }

        Text("🌤️ $weatherText", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = p.textSub, modifier = Modifier.speakAs(weatherText))

        StyleCard(modifier = Modifier.fillMaxWidth(), border = p.textMain) {
            Column(modifier = Modifier.padding(22.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (stylist.isGenerating || r == null) {
                    val stepMessages = remember(concept) {
                        listOf(
                            "🌤️ 오늘 날씨와 기온 데이터를 분석하고 있어요...",
                            "👕 내 옷장에서 어울리는 옷을 탐색하는 중...",
                            "✨ '$concept' 상황에 최적화된 조합을 구성하는 중...",
                            "📝 AI 코디 추천서와 실시간 연출 팁을 작성하고 있어요..."
                        )
                    }
                    var currentStep by remember { mutableStateOf(0) }
                    LaunchedEffect(stylist.isGenerating) {
                        currentStep = 0
                        while (true) {
                            delay(1400)
                            currentStep = (currentStep + 1).coerceAtMost(stepMessages.size - 1)
                        }
                    }

                    val infiniteTransition = rememberInfiniteTransition(label = "generatingPulse")
                    val pulseAlpha by infiniteTransition.animateFloat(
                        initialValue = 0.45f,
                        targetValue = 1f,
                        animationSpec = infiniteRepeatable(
                            animation = tween(900, easing = FastOutSlowInEasing),
                            repeatMode = RepeatMode.Reverse
                        ),
                        label = "pulseAlpha"
                    )

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        // 부드러운 펄스 애니메이션 아이콘
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(68.dp)
                                .background(Accent.SkyBg, CircleShape)
                        ) {
                            Text("✨", fontSize = 32.sp, modifier = Modifier.alpha(pulseAlpha))
                        }

                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = "온디바이스 AI 맞춤 코디 분석 중",
                                fontSize = 17.sp,
                                fontWeight = FontWeight.Black,
                                color = p.textMain
                            )
                            Spacer(Modifier.height(6.dp))
                            AnimatedContent(
                                targetState = stepMessages[currentStep],
                                transitionSpec = {
                                    (fadeIn(tween(300)) + slideInVertically { it / 2 }) togetherWith (fadeOut(tween(250)) + slideOutVertically { -it / 2 })
                                },
                                label = "stepMessage"
                            ) { msg ->
                                Text(
                                    text = msg,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Accent.SkyDark,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.padding(horizontal = 8.dp)
                                )
                            }
                        }

                        // 스텝 진행률 바
                        LinearProgressIndicator(
                            modifier = Modifier
                                .fillMaxWidth(0.85f)
                                .height(6.dp)
                                .clip(RoundedCornerShape(3.dp)),
                            color = Accent.Sky,
                            trackColor = p.border
                        )

                        // 4단계 닷(Dot) 인디케이터
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            stepMessages.indices.forEach { index ->
                                Box(
                                    modifier = Modifier
                                        .size(if (index == currentStep) 10.dp else 7.dp)
                                        .background(
                                            color = if (index <= currentStep) Accent.Sky else p.border,
                                            shape = CircleShape
                                        )
                                )
                            }
                        }

                        if (stylist.isDownloadingModel) {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                stylist.downloadStatusMessage ?: "AI 모듈 다운로드 중 ${stylist.downloadProgressPercent}%",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = p.textSub
                            )
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Pill(r.engineName, Accent.SkyBg, Accent.SkyDark)
                        stylist.outfitPosition?.let {
                            Text("추천 $it", fontSize = 14.sp, fontWeight = FontWeight.Black, color = p.textMain)
                        }
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Accent.AmberBg, RoundedCornerShape(16.dp))
                            .padding(16.dp)
                    ) {
                        Text(r.recommendedOutfits, fontSize = 17.sp, fontWeight = FontWeight.Black, color = Accent.AmberDark)
                    }
                    Text("📌 추천 이유", fontSize = 13.sp, fontWeight = FontWeight.Black, color = p.textSub, modifier = Modifier.speakAs("추천 이유"))
                    Text(r.reasoning, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = p.textMain)
                    Text("✨ 연출 팁", fontSize = 13.sp, fontWeight = FontWeight.Black, color = p.textSub, modifier = Modifier.speakAs("연출 팁"))
                    Text(r.matchingTip, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = p.textMain)

                    BigButton(
                        "🔊 음성으로 듣기",
                        onClick = {
                            speak("${r.recommendedOutfits}. 추천 이유: ${r.reasoning}. 연출 팁: ${r.matchingTip}")
                        },
                        modifier = Modifier.fillMaxWidth(),
                        container = Accent.Indigo
                    )
                    if (stylist.currentOutfitItems.isNotEmpty()) {
                        BigButton(
                            "📷 카메라로 내 옷 찾기",
                            onClick = onFindClothes,
                            modifier = Modifier.fillMaxWidth(),
                            container = Accent.EmeraldDark,
                            content = Color.White
                        )
                    }
                }
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            BigButton(
                "다른 코디  ›", onNext,
                modifier = Modifier.weight(1f),
                container = p.textMain, content = p.bg
            )
            BigButton(
                "다시 추천", onRetry,
                modifier = Modifier.weight(1f),
                container = p.border, content = p.textMain
            )
        }
        BigButton(
            "👕 옷을 골라서 추천받기 (내 옷장)", onOpenCloset,
            modifier = Modifier.fillMaxWidth(),
            container = Accent.Amber, content = Color.Black, fontSize = 14
        )
        if (!stylist.isGenerating && r != null && stylist.currentOutfitItems.isNotEmpty() && onShareToFamily != null) {
            BigButton(
                "👪 가족에게 문자로 보내 의견 받기", onShareToFamily,
                modifier = Modifier.fillMaxWidth(),
                container = Accent.Indigo, fontSize = 14
            )
        }
        if (!stylist.isGenerating && r != null && stylist.currentOutfitItems.isNotEmpty() && onShareToCommunity != null) {
            BigButton(
                "📤 이 코디 커뮤니티에 공유", onShareToCommunity,
                modifier = Modifier.fillMaxWidth(),
                container = Accent.Rose, content = Color.White, fontSize = 14
            )
        }
    }
}

/**
 * 코디 추천 결과에서 바로 공유할 때 오터치 업로드를 막고 올릴 내용·사진 여부를 음성으로 명확히 확인받는 창.
 */
@Composable
fun OutfitShareConfirmDialog(
    draft: OutfitShareDraft,
    collage: PreparedImage?,
    preparingCollage: Boolean,
    sharing: Boolean,
    errorMessage: String?,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val p = LocalPalette.current
    var contentText by remember(draft) { mutableStateOf(draft.content) }

    AlertDialog(
        onDismissRequest = { if (!sharing) onDismiss() },
        title = { Text("커뮤니티에 코디를 올릴까요?", fontWeight = FontWeight.Black) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    draft.situation?.let { sit ->
                        val match = situations.firstOrNull { it.name == sit }
                        Surface(shape = RoundedCornerShape(50), color = match?.soft ?: p.border) {
                            Text(
                                "${match?.emoji ?: "✨"} ${match?.label ?: sit}",
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Black,
                                color = match?.dark ?: p.textMain
                            )
                        }
                    }
                    Surface(shape = RoundedCornerShape(10.dp), color = p.border.copy(alpha = 0.5f)) {
                        Text(
                            "👔 ${draft.outfitSummary}",
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = p.textMain
                        )
                    }
                }

                when {
                    preparingCollage -> Text(
                        "코디 사진을 준비하는 중입니다...",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = p.textSub
                    )
                    collage != null -> Image(
                        bitmap = collage.preview.asImageBitmap(),
                        contentDescription = "공유할 코디 사진 미리보기: ${draft.imageAlt}",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(160.dp)
                            .clip(RoundedCornerShape(14.dp))
                    )
                    else -> Text(
                        "등록된 옷 사진이 없어 코디 글만 올라갑니다.",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = p.textSub
                    )
                }

                OutlinedTextField(
                    value = contentText,
                    onValueChange = { contentText = it },
                    label = { Text("공유할 글 (수정 가능)") },
                    minLines = 3,
                    modifier = Modifier.fillMaxWidth()
                )

                errorMessage?.let { err ->
                    Text(
                        "⛔ $err",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Black,
                        color = Accent.Rose,
                        modifier = Modifier.speakAs(err)
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val text = contentText.trim()
                    if (text.isNotBlank() && !preparingCollage && !sharing) {
                        onConfirm(text)
                    }
                },
                enabled = contentText.isNotBlank() && !preparingCollage && !sharing
            ) {
                Text(
                    when {
                        sharing -> "올리는 중..."
                        preparingCollage -> "사진 준비 중..."
                        else -> "올리기"
                    },
                    fontWeight = FontWeight.Black
                )
            }
        },
        dismissButton = {
            TextButton(onClick = { if (!sharing) onDismiss() }) {
                Text("취소", fontWeight = FontWeight.Bold)
            }
        }
    )
}
