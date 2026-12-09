package com.jeoninhighschool.vstyle.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jeoninhighschool.vstyle.R
import kotlinx.coroutines.delay

/** 스플래시 화면에서 표시할 리소스 업데이트 진행 상태. */
data class SplashUpdateState(
    val isChecking: Boolean = true,
    val isUpdating: Boolean = false,
    val progressPercent: Int = 0,
    val message: String = "최신 리소스 확인 중...",
    val isReadyToDismiss: Boolean = false
)

/**
 * V-STYLE 전용 스플래시 화면.
 * 앱의 전체적인 톤앤매너(밝고 깨끗한 화이트 모던 톤 / 다크 모드)에 맞추어 디자인되었으며,
 * 앱 시작 시 최신 리소스를 확인 및 업데이트한 뒤 자연스럽게 메인 화면으로 페이드 전환된다.
 */
@Composable
fun SplashScreen(
    onSplashFinished: () -> Unit,
    modifier: Modifier = Modifier,
    isDarkTheme: Boolean = false,
    updateState: SplashUpdateState = SplashUpdateState(isReadyToDismiss = true)
) {
    var startAnimation by remember { mutableStateOf(false) }
    val startTime = remember { System.currentTimeMillis() }

    val alphaAnim by animateFloatAsState(
        targetValue = if (startAnimation) 1f else 0f,
        animationSpec = tween(durationMillis = 700, easing = FastOutSlowInEasing),
        label = "splashAlpha"
    )

    val scaleAnim by animateFloatAsState(
        targetValue = if (startAnimation) 1f else 0.88f,
        animationSpec = tween(durationMillis = 800, easing = FastOutSlowInEasing),
        label = "splashScale"
    )

    val infiniteTransition = rememberInfiniteTransition(label = "pulse")
    val pulseScale by infiniteTransition.animateFloat(
        initialValue = 1f,
        targetValue = 1.08f,
        animationSpec = infiniteRepeatable(
            animation = tween(1200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulseScale"
    )

    LaunchedEffect(Unit) {
        startAnimation = true
        // 안전장치: 네트워크 지연 등으로 무한 대기하는 것을 방지 (최대 8초)
        delay(8000)
        onSplashFinished()
    }

    LaunchedEffect(updateState.isReadyToDismiss) {
        if (updateState.isReadyToDismiss) {
            // 브랜드 애니메이션이 자연스럽게 보이도록 최소 1.5초는 보장
            val elapsed = System.currentTimeMillis() - startTime
            val remaining = (1500L - elapsed).coerceAtLeast(0L)
            delay(remaining)
            onSplashFinished()
        }
    }

    // 테마에 따른 색상 구성
    val bgColors = if (isDarkTheme) {
        listOf(Color(0xFF0F172A), Color(0xFF090D16), Color(0xFF020617))
    } else {
        listOf(Color(0xFFFFFFFF), Color(0xFFF8FAFC), Color(0xFFF1F5F9))
    }

    val cardBg = if (isDarkTheme) Color(0xFF1E293B) else Color.White
    val textPrimary = if (isDarkTheme) Color.White else Color(0xFF0F172A)
    val textSecondary = if (isDarkTheme) Color(0xFF94A3B8) else Color(0xFF475569)
    val badgeBg = if (isDarkTheme) Color(0xFF1E293B).copy(alpha = 0.9f) else Color(0xFFE0F2FE)
    val badgeText = if (isDarkTheme) Color(0xFFFACC15) else Color(0xFF0369A1)
    val brandSub = if (isDarkTheme) Color(0xFF64748B) else Color(0xFF94A3B8)

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(colors = bgColors))
            .semantics {
                contentDescription = "브이스타일. 배리어프리 스마트 AI 코디네이터를 시작합니다."
            },
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier
                .alpha(alphaAnim)
                .scale(scaleAnim)
                .padding(horizontal = 24.dp)
        ) {
            // 중앙 엠블럼 심볼
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.size(136.dp)
            ) {
                // 부드러운 백그라운드 펄스 링
                Box(
                    modifier = Modifier
                        .size(126.dp)
                        .scale(pulseScale)
                        .background(
                            Brush.radialGradient(
                                colors = listOf(
                                    Color(0xFF38BDF8).copy(alpha = if (isDarkTheme) 0.25f else 0.22f),
                                    Color(0xFF818CF8).copy(alpha = if (isDarkTheme) 0.12f else 0.10f),
                                    Color.Transparent
                                )
                            ),
                            shape = CircleShape
                        )
                )

                // 아이콘 컨테이너
                Surface(
                    shape = CircleShape,
                    color = cardBg,
                    shadowElevation = if (isDarkTheme) 12.dp else 8.dp,
                    modifier = Modifier.size(98.dp)
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.fillMaxSize()
                    ) {
                        Icon(
                            painter = painterResource(id = R.drawable.ic_vstyle_splash_logo),
                            contentDescription = null,
                            tint = Color.Unspecified,
                            modifier = Modifier.size(76.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(26.dp))

            // 앱 메인 타이틀 "V-STYLE"
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Text(
                    text = "V",
                    fontSize = 38.sp,
                    fontWeight = FontWeight.Black,
                    fontFamily = FontFamily.SansSerif,
                    color = Color(0xFF0284C7),
                    letterSpacing = 2.sp
                )
                Text(
                    text = "-STYLE",
                    fontSize = 38.sp,
                    fontWeight = FontWeight.Black,
                    fontFamily = FontFamily.SansSerif,
                    color = textPrimary,
                    letterSpacing = 2.sp
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            // 서브 뱃지
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = badgeBg,
                modifier = Modifier.padding(vertical = 4.dp)
            ) {
                Text(
                    text = "AI VOICE & VISION STYLIST",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = badgeText,
                    letterSpacing = 1.5.sp,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                )
            }

            Spacer(modifier = Modifier.height(14.dp))

            // 핵심 슬로건: "배리어프리 스마트 AI 코디네이터"
            Text(
                text = "배리어프리 스마트 AI 코디네이터",
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                color = textSecondary,
                letterSpacing = 0.5.sp,
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(26.dp))

            // 중앙 리소스 확인 및 업데이트 진행 상태
            AnimatedVisibility(
                visible = updateState.isChecking || updateState.isUpdating,
                enter = fadeIn(tween(400)) + expandVertically(),
                exit = fadeOut(tween(300)) + shrinkVertically()
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.width(220.dp)
                ) {
                    if (updateState.isUpdating) {
                        val animatedProgress by animateFloatAsState(
                            targetValue = (updateState.progressPercent / 100f).coerceIn(0f, 1f),
                            animationSpec = tween(durationMillis = 300, easing = FastOutSlowInEasing),
                            label = "updateProgress"
                        )
                        LinearProgressIndicator(
                            progress = { animatedProgress },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(3.dp)),
                            color = Color(0xFF0284C7),
                            trackColor = if (isDarkTheme) Color(0xFF334155) else Color(0xFFE2E8F0)
                        )
                    } else {
                        LinearProgressIndicator(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(4.dp)
                                .clip(RoundedCornerShape(2.dp)),
                            color = Color(0xFF0284C7),
                            trackColor = if (isDarkTheme) Color(0xFF334155) else Color(0xFFE2E8F0)
                        )
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    Text(
                        text = updateState.message,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = textSecondary,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }

        // 하단 브랜딩 (들리는색깔)
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 36.dp)
                .alpha(alphaAnim),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = "들리는색깔",
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = textSecondary,
                letterSpacing = 2.5.sp
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "JEONIN HIGH SCHOOL",
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                color = brandSub,
                letterSpacing = 1.sp
            )
        }
    }
}
