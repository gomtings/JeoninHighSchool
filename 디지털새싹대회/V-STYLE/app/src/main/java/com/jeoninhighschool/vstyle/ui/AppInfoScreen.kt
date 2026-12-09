package com.jeoninhighschool.vstyle.ui

import androidx.compose.ui.semantics.heading
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jeoninhighschool.vstyle.BuildConfig
import com.jeoninhighschool.vstyle.ai.ResourceStatus
import com.jeoninhighschool.vstyle.ui.theme.Accent
import com.jeoninhighschool.vstyle.ui.theme.LocalPalette

/**
 * 앱 정보 및 온디바이스 AI 리소스 상태 화면.
 * 상단에 종합 요약 카드를 배치하고, 세부 내용은 3개 기능 그룹으로 묶어 점진적으로 펼쳐볼 수 있도록 구성한다.
 */
@Composable
fun AppInfoScreen(
    viewModel: MainViewModel,
    modifier: Modifier = Modifier,
    onBack: () -> Unit = {}
) {
    val info by viewModel.appInfo.collectAsStateWithLifecycle()
    val p = LocalPalette.current
    val context = LocalContext.current
    var isExpanded by remember { mutableStateOf(false) }
    var showLicenses by remember { mutableStateOf(false) }

    BackHandler(enabled = showLicenses) {
        showLicenses = false
    }

    if (showLicenses) {
        OpenSourceLicensesScreen(
            backLabel = "앱 정보",
            onBack = { showLicenses = false }
        )
        return
    }

    LaunchedEffect(Unit) { viewModel.refreshAppInfo() }

    // 8개 리소스를 의미 있는 3대 기능 그룹으로 분류
    val groups = remember(info.rows) {
        listOf(
            ResourceGroup(
                id = "stylist",
                title = "온디바이스 코디 엔진",
                emoji = "✨",
                role = "날씨와 옷장 데이터를 결합한 실시간 코디 제안 및 연출 팁 생성",
                items = info.rows.filter { it.title.contains("Gemma") || it.title.contains("코디 설명") }
            ),
            ResourceGroup(
                id = "vision_voice",
                title = "비전 및 음성 인식 모델",
                emoji = "👁️",
                role = "옷 객체 감지, 색상·무늬 CLIP 분석, \"헤이 스타일\" 온디바이스 음성 호출어",
                items = info.rows.filter {
                    it.title.contains("CLIP") || it.title.contains("옷 인식") || it.title.contains("호출어") || it.title.contains("음성 모델")
                }
            ),
            ResourceGroup(
                id = "rules_safety",
                title = "패션 규칙 및 안전 데이터",
                emoji = "📋",
                role = "온도·상황별 매칭 가이드라인, 커뮤니티 사진 및 비속어·유해 표현 검사",
                items = info.rows.filter {
                    it.title.contains("규칙") || it.title.contains("사전") || it.title.contains("사진 검사") || it.title.contains("유해")
                }
            )
        )
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            ScreenHeader(title = "앱 정보 · AI 리소스", backLabel = "설정 목록", onBack = onBack)
        }

        // 앱 기본 정보 카드
        item {
            InfoCard(title = "V-STYLE") {
                InfoLine("앱 버전", "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
                InfoLine("기기", "${Build.MANUFACTURER} ${Build.MODEL}")
                InfoLine("안드로이드", "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
                info.nanoAvailable?.let { InfoLine("Google AI Core", if (it) "사용 가능 (온디바이스 가속)" else "내장 엔진 사용") }
            }
        }

        // 1. AI 리소스 종합 요약 카드 (한눈에 보는 핵심 상태)
        item {
            val allUpToDate = info.rows.isNotEmpty() && info.rows.all { it.status == ResourceStatus.UP_TO_DATE }
            val hasUpdate = info.rows.any { it.status == ResourceStatus.UPDATE_AVAILABLE }
            val hasMissing = info.rows.any { it.status == ResourceStatus.NOT_INSTALLED }

            val statusTitle = when {
                info.loading -> "최신 리소스 상태 확인 중..."
                allUpToDate -> "모든 AI 리소스가 최신 상태입니다"
                hasUpdate -> "새로운 AI 리소스 업데이트가 있습니다"
                hasMissing -> "일부 리소스가 설치되지 않았습니다"
                else -> "AI 리소스 확인 완료"
            }

            val statusColor = when {
                allUpToDate -> Color(0xFF16A34A)
                hasUpdate -> Color(0xFFEA580C)
                hasMissing -> Color(0xFFDC2626)
                else -> Color(0xFF0284C7)
            }

            Card(
                onClick = {
                    VStyleHaptics.optionSelect(context)
                    isExpanded = !isExpanded
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics {
                        role = Role.Button
                        contentDescription = "AI 리소스 종합 상태: $statusTitle. 탭하여 세부 내역 ${if (isExpanded) "접기" else "펼치기"}"
                    },
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = p.card),
                border = BorderStroke(2.dp, statusColor.copy(alpha = 0.5f))
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(10.dp)
                                    .background(statusColor, CircleShape)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                "AI 리소스 종합 상태",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                color = p.textSub
                            )
                        }

                        if (info.loading) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        } else {
                            OutlinedButton(
                                onClick = {
                                    VStyleHaptics.btnPressDown(context)
                                    viewModel.refreshAppInfo()
                                },
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Text("다시 확인", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }

                    Spacer(Modifier.height(10.dp))

                    Text(
                        text = statusTitle,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Black,
                        color = p.textMain
                    )

                    Spacer(Modifier.height(4.dp))

                    Text(
                        text = if (info.loading) "서버에서 최신 리소스 목록을 조회하고 있어요..."
                        else (info.serverMessage ?: "총 7개 모듈(코디, 비전, 음성, 규칙)이 준비되어 있습니다."),
                        fontSize = 13.sp,
                        color = p.textSub
                    )

                    Spacer(Modifier.height(14.dp))
                    HorizontalDivider(color = p.border.copy(alpha = 0.6f))
                    Spacer(Modifier.height(10.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (isExpanded) "▲ 세부 모듈 내역 접기 (3개 그룹)" else "▼ 세부 모듈 내역 확인 (3개 그룹)",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (isExpanded) p.textMain else Color(0xFF0284C7)
                        )
                        Text(
                            text = if (isExpanded) "접기" else "펼치기",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = p.textSub
                        )
                    }
                }
            }
        }

        // 2. 펼쳤을 때 노출되는 3대 그룹 카드
        if (isExpanded) {
            items(groups.size, key = { groups[it].id }) { index ->
                val group = groups[index]
                ResourceGroupCard(group = group)
            }
        }

        // 4. 오픈소스 라이선스 항목
        item {
            Card(
                onClick = { showLicenses = true },
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                modifier = Modifier
                    .fillMaxWidth()
                    .speakAs("오픈소스 라이선스 목록 확인하기")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(18.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = p.primary.copy(alpha = 0.1f),
                            modifier = Modifier.size(40.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text("📜", fontSize = 20.sp)
                            }
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text("오픈소스 라이선스", fontSize = 15.sp, fontWeight = FontWeight.Black)
                            Text("사용된 오픈소스 소프트웨어 및 라이선스 고지", fontSize = 12.sp, color = Color.Gray)
                        }
                    }
                    Text("〉", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Color.Gray)
                }
            }
        }

        item { Spacer(modifier = Modifier.height(32.dp)) }
    }
}

/** 7개 리소스를 묶은 기능 그룹 모델 */
private data class ResourceGroup(
    val id: String,
    val title: String,
    val emoji: String,
    val role: String,
    val items: List<ResourceInfoRow>
)

/** 그룹별 카드 UI */
@Composable
private fun ResourceGroupCard(group: ResourceGroup) {
    val p = LocalPalette.current

    val groupStatus = when {
        group.items.any { it.status == ResourceStatus.UPDATE_AVAILABLE } -> ResourceStatus.UPDATE_AVAILABLE
        group.items.any { it.status == ResourceStatus.NOT_INSTALLED } -> ResourceStatus.NOT_INSTALLED
        group.items.all { it.status == ResourceStatus.UP_TO_DATE } -> ResourceStatus.UP_TO_DATE
        else -> ResourceStatus.UNVERIFIED
    }

    val statusBadgeColor = when (groupStatus) {
        ResourceStatus.UP_TO_DATE -> Color(0xFF16A34A)
        ResourceStatus.UPDATE_AVAILABLE -> Color(0xFFEA580C)
        ResourceStatus.NOT_INSTALLED -> Color(0xFFDC2626)
        ResourceStatus.UNVERIFIED -> Color.Gray
    }

    val badgeBg = statusBadgeColor.copy(alpha = 0.12f)

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) {
                contentDescription = "${group.title}, ${groupStatus.label}. ${group.role}"
            },
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            // 그룹 헤더: 이모지 + 그룹명 + 상태 뱃지
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(group.emoji, fontSize = 20.sp)
                    Spacer(Modifier.width(8.dp))
                    Text(group.title, fontSize = 16.sp, fontWeight = FontWeight.Black)
                }

                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = badgeBg
                ) {
                    Text(
                        groupStatus.label,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = statusBadgeColor
                    )
                }
            }

            Spacer(Modifier.height(6.dp))
            Text(group.role, fontSize = 12.sp, color = Color.Gray, lineHeight = 16.sp)

            Spacer(Modifier.height(12.dp))
            HorizontalDivider(color = p.border.copy(alpha = 0.6f))
            Spacer(Modifier.height(8.dp))

            // 그룹 내부 항목 목록
            group.items.forEach { row ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(row.title, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        row.note?.let {
                            Text(it, fontSize = 11.sp, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                    val versionText = row.installedVersion?.let { "v$it" } ?: "기본내장"
                    val sizeText = row.sizeText?.let { " ($it)" } ?: ""
                    Text(
                        "$versionText$sizeText",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.Gray
                    )
                }
            }
        }
    }
}

@Composable
private fun InfoCard(title: String, content: @Composable () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                title, fontSize = 16.sp, fontWeight = FontWeight.Bold, lineHeight = 22.sp,
                modifier = Modifier.semantics { heading() }
            )
            Spacer(modifier = Modifier.height(6.dp))
            content()
        }
    }
}

@Composable
private fun InfoLine(label: String, value: String, valueColor: Color? = null) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, fontSize = 13.sp, lineHeight = 18.sp, color = Color.Gray)
        Text(
            value,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            lineHeight = 18.sp,
            color = valueColor ?: Color.Unspecified
        )
    }
}
