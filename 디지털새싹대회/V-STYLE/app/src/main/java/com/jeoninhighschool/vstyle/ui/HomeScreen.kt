package com.jeoninhighschool.vstyle.ui

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jeoninhighschool.vstyle.ui.theme.Accent
import com.jeoninhighschool.vstyle.ui.theme.LocalPalette

@Composable
fun HomeScreen(
    settings: AppSettings,
    placeText: String,
    weatherText: String,
    onSyncWeather: () -> Unit,
    onNavigate: (Screen) -> Unit,
    /** 가족 공유 카드를 눌렀을 때(코디 보내기·받은 의견 보기를 고르는 창을 연다). null이면 카드를 보이지 않는다. */
    onOpenShare: (() -> Unit)? = null,
    /** 가족 공유를 바로 쓸 수 있는지(문자 권한과 받는 사람이 준비됨). 아니면 카드에 "준비가 필요해요"를 보여 준다. */
    shareReady: Boolean = true,
    closetCount: Int = 0,
    /** 날씨 아래에 작게 보여 줄 안내(예: "45분 전 정보 · 출처: 기상청"). 비어 있으면 보여 주지 않는다. */
    weatherNote: String = ""
) {
    val p = LocalPalette.current
    val context = LocalContext.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // 날씨 위젯 (정돈된 카드 레이아웃)
        val weatherLabel = buildString {
            append("날씨 새로고침 버튼. 위치 ").append(placeText).append(", ").append(weatherText)
            if (weatherNote.isNotBlank()) append(". ").append(weatherNote)
        }
        StyleCard(modifier = Modifier.fillMaxWidth().speakAs(weatherLabel), onClick = onSyncWeather) {
            Row(
                modifier = Modifier.padding(18.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    val main = weatherText.substringBefore(" (")
                    val condition = weatherText.substringAfter(" (", "").substringBefore(")")

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = p.border.copy(alpha = 0.6f),
                            modifier = Modifier.padding(end = 8.dp)
                        ) {
                            Text(
                                "📍 $placeText",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Black,
                                color = p.textMain,
                                modifier = Modifier
                                    .padding(horizontal = 8.dp, vertical = 3.dp)
                                    .speakAs("위치 $placeText")
                            )
                        }
                        if (condition.isNotEmpty()) {
                            Text(
                                condition,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                color = p.textSub,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Spacer(Modifier.height(8.dp))

                    Text(
                        main,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Black,
                        color = p.textMain,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )

                    Spacer(Modifier.height(6.dp))

                    Text(
                        "🔄 눌러서 실시간 날씨 새로고침",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFF0284C7),
                        maxLines = 1,
                        modifier = Modifier.speakAs("눌러서 날씨 새로고침")
                    )

                    if (weatherNote.isNotBlank()) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            weatherNote,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            color = p.textSub,
                            maxLines = 2
                        )
                    }
                }

                Spacer(Modifier.width(12.dp))
                IconBox("☀️", Color(0xFFFEF3C7), size = 52.dp)
            }
        }

        // 옷 등록은 이 앱의 첫 단계라 가장 먼저 둔다(카메라 화면으로 바로 간다)
        WideMenuCard(
            emoji = "📷",
            title = "옷 등록하기",
            subtitle = "카메라로 비추면 옷장에 저장해요",
            accent = Accent.Emerald,
            soft = Accent.EmeraldBg,
            dark = Accent.EmeraldDark,
            spoken = "옷 등록하기. 카메라로 비추면 옷장에 저장해요",
            onClick = { onNavigate(Screen.SCAN) }
        )

        // 하단 탭 없이 홈의 카드로 이동한다
        val closetSubtitle = if (closetCount > 0) "${closetCount}벌 등록됨" else "새 옷 등록하기"
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            MenuCard(
                emoji = "👕",
                title = "내 옷장",
                subtitle = closetSubtitle,
                accent = Accent.Amber,
                soft = Accent.AmberBg,
                dark = Accent.AmberDark
            ) { onNavigate(Screen.CLOSET) }

            MenuCard(
                emoji = "✨",
                title = "AI 코디",
                subtitle = "날씨 맞춤 추천",
                accent = Accent.Sky,
                soft = Accent.SkyBg,
                dark = Accent.SkyDark
            ) { onNavigate(Screen.OUTFIT_CONCEPT) }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            MenuCard(
                emoji = "💬",
                title = "커뮤니티",
                subtitle = "스타일 둘러보기",
                accent = Accent.Pink,
                soft = Accent.PinkBg,
                dark = Accent.PinkDark
            ) { onNavigate(Screen.COMMUNITY) }

            MenuCard(
                emoji = "⚙️",
                title = "설정",
                subtitle = "음성 및 환경 설정",
                accent = Accent.Purple,
                soft = Accent.PurpleBg,
                dark = Accent.PurpleDark
            ) { onNavigate(Screen.SETTINGS) }
        }

        if (onOpenShare != null) {
            WideMenuCard(
                emoji = "👪",
                title = "가족 공유",
                subtitle = if (shareReady) "코디를 문자로 보내고 의견 받기" else "처음 한 번 준비가 필요해요",
                accent = Accent.Indigo,
                soft = Color(0xFFEEF2FF),
                dark = Color(0xFF1E1B4B),
                spoken = if (shareReady) "가족 공유. 코디를 문자로 보내고 받은 의견을 봐요" else "가족 공유. 처음 한 번 준비가 필요해요. 문자 권한과 받는 사람을 정해 주세요",
                onClick = onOpenShare
            )
        }

        // 오른쪽 아래의 음성 명령 버튼이 마지막 카드를 가리지 않게 여백을 둔다
        Spacer(Modifier.height(8.dp))
    }
}

/** 한 줄을 가득 채우는 낮은 카드(아이콘 + 제목 + 설명). 세로로 큰 카드보다 화면을 덜 차지한다. */
@Composable
private fun WideMenuCard(
    emoji: String,
    title: String,
    subtitle: String,
    accent: Color,
    soft: Color,
    dark: Color,
    spoken: String,
    onClick: () -> Unit
) {
    val context = LocalContext.current
    Surface(
        onClick = {
            VStyleHaptics.menuClick(context)
            onClick()
        },
        shape = RoundedCornerShape(20.dp),
        color = soft,
        border = BorderStroke(2.dp, accent),
        modifier = Modifier.fillMaxWidth().heightIn(min = 76.dp).speakAs(spoken)
    ) {
        Row(modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            IconBox(emoji, accent.copy(alpha = 0.3f))
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(title, fontSize = 18.sp, fontWeight = FontWeight.Black, color = dark)
                Text(subtitle, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = dark.copy(alpha = 0.8f))
            }
            Text("›", fontSize = 20.sp, fontWeight = FontWeight.Black, color = accent)
        }
    }
}

@Composable
private fun RowScope.MenuCard(
    emoji: String,
    title: String,
    subtitle: String,
    accent: Color,
    soft: Color,
    dark: Color,
    onClick: () -> Unit
) {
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
        label = "menuCardScale"
    )
    val translateY by animateDpAsState(
        targetValue = if (isPressed) 3.dp else 0.dp,
        animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMedium),
        label = "menuCardTranslateY"
    )

    Surface(
        onClick = {
            VStyleHaptics.menuClick(context)
            onClick()
        },
        interactionSource = interactionSource,
        modifier = Modifier
            .weight(1f)
            .heightIn(min = 142.dp)
            .speakAs("$title, $subtitle")
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                this.translationY = translateY.toPx()
            },
        shape = RoundedCornerShape(24.dp),
        color = soft,
        border = BorderStroke(2.dp, accent)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconBox(emoji, accent.copy(alpha = 0.35f))
                Text("›", fontSize = 20.sp, fontWeight = FontWeight.Black, color = accent)
            }
            Spacer(Modifier.height(10.dp))
            Column {
                Text(title, fontSize = 18.sp, fontWeight = FontWeight.Black, color = dark)
                Spacer(Modifier.height(2.dp))
                Text(
                    subtitle,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = dark.copy(alpha = 0.8f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
