package com.jeoninhighschool.vstyle.ui

import androidx.compose.ui.semantics.heading
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jeoninhighschool.vstyle.community.ApiResult
import com.jeoninhighschool.vstyle.community.CommunityApi
import com.jeoninhighschool.vstyle.community.VoiceCounts
import com.jeoninhighschool.vstyle.data.ClosetBackup
import com.jeoninhighschool.vstyle.share.ShareRecipient
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import com.jeoninhighschool.vstyle.ui.theme.Accent
import com.jeoninhighschool.vstyle.ui.theme.FontSizeMode
import com.jeoninhighschool.vstyle.ui.theme.LocalPalette
import com.jeoninhighschool.vstyle.ui.theme.ThemeMode

private val fontColors = listOf(
    Triple(Accent.Blue, Color(0xFFEFF6FF), Color(0xFF172554)),
    Triple(Accent.Amber, Accent.AmberBg, Accent.AmberDark),
    Triple(Accent.Rose, Color(0xFFFFF1F2), Color(0xFF881337))
)
private val speeds = listOf(
    0.8f to Triple(Accent.Sky, Accent.SkyBg, Accent.SkyDark),
    1.0f to Triple(Color(0xFF059669), Accent.EmeraldBg, Accent.EmeraldDark),
    1.2f to Triple(Accent.Amber, Accent.AmberBg, Accent.AmberDark),
    1.5f to Triple(Accent.Rose, Color(0xFFFFF1F2), Color(0xFF881337))
)
private val ageBands = listOf("10대", "20대", "30대", "40대 이상")
private val genders = listOf(
    "남성" to Triple(Accent.Blue, Color(0xFFEFF6FF), Color(0xFF172554)),
    "여성" to Triple(Color(0xFFEC4899), Accent.PinkBg, Accent.PinkDark),
    "무관" to Triple(Color(0xFF9333EA), Accent.PurpleBg, Accent.PurpleDark)
)

enum class SettingsSubPage {
    MAIN,     // 설정 메인 메뉴 (카테고리 목록)
    DISPLAY,  // 화면 및 보기
    SOUND,    // 소리 및 호출어
    PROFILE,  // 내 프로필
    BACKUP,   // 옷장 백업 및 복원
    SHARE     // 가족·지인 공유 (문자로 코디 보내기)
}

@Composable
fun SettingsScreen(
    settings: AppSettings,
    placeText: String,
    nickname: String?,
    applySpeed: (Float) -> Unit,
    onVoiceGuideChange: (Boolean) -> Unit,
    wakeEnabled: Boolean,
    onWakeChange: (Boolean) -> Unit,
    speak: (String) -> Unit,
    onOpenAppInfo: () -> Unit,
    onOpenWakeTraining: () -> Unit,
    onBack: () -> Unit,
    community: CommunityApi? = null,
    ttsDownload: TtsDownloadState = TtsDownloadState(),
    onNeuralTtsChange: (Boolean) -> Unit = {},
    onDownloadNeuralTts: () -> Unit = {},
    onCancelNeuralTtsDownload: () -> Unit = {},
    onExportCloset: (suspend (Uri) -> Result<ClosetBackup.ExportSummary>)? = null,
    onImportCloset: (suspend (Uri) -> Result<ClosetBackup.ImportResult>)? = null,
    shareRecipients: List<ShareRecipient> = emptyList(),
    smsSupported: Boolean = false,
    smsGranted: Boolean = false,
    onRequestSmsPermission: () -> Unit = {},
    onAddRecipient: (name: String, number: String) -> Boolean = { _, _ -> false },
    onRemoveRecipient: (ShareRecipient) -> Unit = {},
    sharePhoto: Boolean = true,
    onSharePhotoChange: (Boolean) -> Unit = {},
    screenReaderOn: Boolean = false,
    volumeKeys: Boolean = false,
    onVolumeKeysChange: (Boolean) -> Unit = {}
) {
    var subPage by remember { mutableStateOf(SettingsSubPage.MAIN) }
    var voiceCounts by remember { mutableStateOf<VoiceCounts?>(null) }

    // 기기 뒤로가기 버튼 처리 (서브 화면에 있을 때는 메인 목록으로 복귀)
    BackHandler(enabled = subPage != SettingsSubPage.MAIN) {
        subPage = SettingsSubPage.MAIN
    }

    LaunchedEffect(community) {
        if (community != null) {
            when (val r = community.voiceCounts()) {
                is ApiResult.Ok -> voiceCounts = r.value
                else -> Unit
            }
        }
    }

    when (subPage) {
        SettingsSubPage.MAIN -> SettingsMainMenu(
            settings = settings,
            placeText = placeText,
            nickname = nickname,
            wakeEnabled = wakeEnabled,
            shareSummary = if (shareRecipients.isEmpty()) "등록한 사람 없음" else "${shareRecipients.size}명 등록",
            onSelectPage = { subPage = it },
            onOpenAppInfo = onOpenAppInfo,
            onBack = onBack
        )

        SettingsSubPage.DISPLAY -> DisplaySettingsSubPage(
            settings = settings,
            speak = speak,
            onBack = { subPage = SettingsSubPage.MAIN }
        )

        SettingsSubPage.SOUND -> SoundSettingsSubPage(
            settings = settings,
            wakeEnabled = wakeEnabled,
            voiceCounts = voiceCounts,
            applySpeed = applySpeed,
            onVoiceGuideChange = onVoiceGuideChange,
            screenReaderOn = screenReaderOn,
            volumeKeys = volumeKeys,
            onVolumeKeysChange = onVolumeKeysChange,
            onWakeChange = onWakeChange,
            speak = speak,
            onOpenWakeTraining = onOpenWakeTraining,
            ttsDownload = ttsDownload,
            onNeuralTtsChange = onNeuralTtsChange,
            onDownloadNeuralTts = onDownloadNeuralTts,
            onCancelNeuralTtsDownload = onCancelNeuralTtsDownload,
            onBack = { subPage = SettingsSubPage.MAIN }
        )

        SettingsSubPage.PROFILE -> ProfileSettingsSubPage(
            settings = settings,
            placeText = placeText,
            nickname = nickname,
            speak = speak,
            onBack = { subPage = SettingsSubPage.MAIN }
        )

        SettingsSubPage.BACKUP -> BackupSettingsSubPage(
            speak = speak,
            onExportCloset = onExportCloset,
            onImportCloset = onImportCloset,
            onBack = { subPage = SettingsSubPage.MAIN }
        )

        SettingsSubPage.SHARE -> ShareSettingsSubPage(
            recipients = shareRecipients,
            smsSupported = smsSupported,
            smsGranted = smsGranted,
            onRequestSmsPermission = onRequestSmsPermission,
            onAdd = onAddRecipient,
            onRemove = onRemoveRecipient,
            sharePhoto = sharePhoto,
            onSharePhotoChange = onSharePhotoChange,
            speak = speak,
            onBack = { subPage = SettingsSubPage.MAIN }
        )
    }
}

/**
 * 1. 설정 메인 화면 (스마트폰 설정 앱 스타일의 큼직한 메뉴 카드 목록)
 */
@Composable
private fun SettingsMainMenu(
    settings: AppSettings,
    placeText: String,
    nickname: String?,
    wakeEnabled: Boolean,
    shareSummary: String,
    onSelectPage: (SettingsSubPage) -> Unit,
    onOpenAppInfo: () -> Unit,
    onBack: () -> Unit
) {
    val p = LocalPalette.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        ScreenHeader(title = "설정 및 접근성", onBack = onBack)

        Text(
            text = "원하시는 설정 항목을 선택해 주세요.",
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            color = p.textSub,
            modifier = Modifier.padding(bottom = 4.dp)
        )

        // 📱 화면 및 보기
        CategoryMenuItem(
            icon = "📱",
            title = "화면 및 보기",
            subtitle = "글씨 크기, 화면 색상 테마 변경",
            summary = "${settings.fontSize.label} · ${settings.theme.label}",
            onClick = { onSelectPage(SettingsSubPage.DISPLAY) }
        )

        // 🔊 소리 및 호출어
        val soundSummary = if (settings.voiceGuide) {
            "음성 켜짐 · ${settings.ttsSpeed}x · 호출어 ${if (wakeEnabled) "ON" else "OFF"}"
        } else {
            "음성 꺼짐 · 호출어 ${if (wakeEnabled) "ON" else "OFF"}"
        }
        CategoryMenuItem(
            icon = "🔊",
            title = "소리 및 호출어",
            subtitle = "음성 안내, 낭독 속도, 헤이 스타일 호출어",
            summary = soundSummary,
            onClick = { onSelectPage(SettingsSubPage.SOUND) }
        )

        // 👤 내 프로필
        val profileSummary = "📍 $placeText${nickname?.let { " · $it" } ?: ""}"
        CategoryMenuItem(
            icon = "👤",
            title = "내 프로필",
            subtitle = "활동 지역, 닉네임, 성별, 연령대 설정",
            summary = profileSummary,
            onClick = { onSelectPage(SettingsSubPage.PROFILE) }
        )

        // 💾 옷장 백업 및 복원
        CategoryMenuItem(
            icon = "💾",
            title = "옷장 백업 및 복원",
            subtitle = "옷장 목록과 사진을 파일로 내보내거나 가져오기",
            summary = "ZIP 백업 · 자동 백업",
            onClick = { onSelectPage(SettingsSubPage.BACKUP) }
        )

        // 💌 가족·지인 공유
        CategoryMenuItem(
            icon = "💌",
            title = "가족·지인 공유",
            subtitle = "코디를 문자로 보내 의견 받기, 받는 사람 등록",
            summary = shareSummary,
            onClick = { onSelectPage(SettingsSubPage.SHARE) }
        )

        // ⚙️ 앱 정보 및 AI 모듈 관리
        CategoryMenuItem(
            icon = "⚙️",
            title = "앱 정보 · AI 모듈 관리",
            subtitle = "앱 버전 확인, AI 리소스 업데이트, 오픈소스 라이선스",
            summary = "최신 상태 확인",
            onClick = onOpenAppInfo
        )

        Spacer(modifier = Modifier.height(16.dp))
    }
}

/**
 * 2. 화면 및 보기 서브 화면 (글씨 크기, 테마를 큼직하고 시원시원하게 표시)
 */
@Composable
private fun DisplaySettingsSubPage(
    settings: AppSettings,
    speak: (String) -> Unit,
    onBack: () -> Unit
) {
    val p = LocalPalette.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        ScreenHeader(title = "화면 및 보기", backLabel = "설정 목록", onBack = onBack)

        // 글씨 크기 조절
        SettingCard(
            title = "글씨 크기 조절",
            icon = "🔤",
            badge = "현재 ${settings.fontSize.label}"
        ) {
            Text(
                "앱 전체의 글씨 크기를 조절합니다. 저시력자나 큰 글씨가 편하신 분은 '크게' 또는 '아주 크게'를 추천합니다.",
                fontSize = 13.sp, fontWeight = FontWeight.Medium, color = p.textSub
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FontSizeMode.entries.forEachIndexed { i, mode ->
                    val (accent, soft, text) = fontColors[i]
                    ChoiceButton(
                        mode.label, settings.fontSize == mode, accent, soft, text,
                        onClick = {
                            settings.fontSize = mode
                            speak("글씨 크기가 ${mode.label}로 변경되었습니다.")
                        },
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // 실시간 글씨 크기 미리보기 상자
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = p.border.copy(alpha = 0.2f),
                border = BorderStroke(1.dp, p.border.copy(alpha = 0.5f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("👀 글씨 크기 미리보기", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = p.primary)
                    Text(
                        "스타일 AI가 추천하는 오늘의 코디를 확인해 보세요.",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = p.textMain
                    )
                }
            }
        }

        // 화면 색상 모드 (테마)
        SettingCard(
            title = "화면 색상 모드 (테마)",
            icon = "🎨",
            badge = "현재 ${settings.theme.label}"
        ) {
            Text(
                "눈의 피로를 덜어주는 다크 모드, 대비가 뚜렷한 고대비 모드 등 원하시는 색상을 선택할 수 있습니다.",
                fontSize = 13.sp, fontWeight = FontWeight.Medium, color = p.textSub
            )
            ThemeMode.entries.chunked(2).forEach { pair ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    pair.forEach { mode ->
                        val selected = settings.theme == mode
                        Surface(
                            onClick = {
                                settings.theme = mode
                                speak("${mode.label} 테마가 적용되었습니다.")
                            },
                            modifier = Modifier
                                .weight(1f)
                                .semantics { this.selected = selected; role = Role.RadioButton },
                            shape = RoundedCornerShape(16.dp),
                            color = mode.palette.card,
                            contentColor = mode.palette.textMain,
                            border = BorderStroke(
                                if (selected) 4.dp else 2.dp,
                                if (selected) mode.dot else mode.palette.border
                            )
                        ) {
                            Row(
                                modifier = Modifier.padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(50), color = mode.dot,
                                    border = BorderStroke(1.dp, mode.palette.textMain)
                                ) {
                                    Text("  ", fontSize = 12.sp)
                                }
                                Text(
                                    if (selected) "✓ ${mode.label}" else mode.label,
                                    fontSize = 14.sp, fontWeight = FontWeight.Black
                                )
                            }
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))
    }
}

/**
 * 3. 소리 및 호출어 서브 화면 (음성 안내, 속도, 호출어)
 */
@Composable
private fun SoundSettingsSubPage(
    settings: AppSettings,
    wakeEnabled: Boolean,
    voiceCounts: VoiceCounts?,
    applySpeed: (Float) -> Unit,
    onVoiceGuideChange: (Boolean) -> Unit,
    screenReaderOn: Boolean,
    volumeKeys: Boolean,
    onVolumeKeysChange: (Boolean) -> Unit,
    onWakeChange: (Boolean) -> Unit,
    speak: (String) -> Unit,
    onOpenWakeTraining: () -> Unit,
    ttsDownload: TtsDownloadState,
    onNeuralTtsChange: (Boolean) -> Unit,
    onDownloadNeuralTts: () -> Unit,
    onCancelNeuralTtsDownload: () -> Unit,
    onBack: () -> Unit
) {
    val p = LocalPalette.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        ScreenHeader(title = "소리 및 호출어", backLabel = "설정 목록", onBack = onBack)

        // 음성 안내 켜기/끄기
        // 토크백 같은 화면 읽기 프로그램이 켜져 있으면 앱 음성 안내는 자동으로 꺼진다(둘이 동시에 말하면 겹친다).
        // 사용자가 고른 값은 그대로 두고, 토크백을 끄면 그 값으로 돌아간다
        val guideOn = settings.voiceGuide && !screenReaderOn
        val screenReaderNotice = "토크백이 켜져 있어서 앱 음성 안내는 꺼져 있어요. 토크백이 모든 안내를 읽어 줍니다. 토크백을 끄면 이 설정을 바꿀 수 있어요."
        SettingCard(
            title = "음성 안내",
            icon = "🔈",
            badge = when {
                screenReaderOn -> "토크백 사용 중"
                settings.voiceGuide -> "켜짐"
                else -> "꺼짐"
            }
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ChoiceButton(
                    "🔈 켜기", guideOn, Color(0xFF059669), Accent.EmeraldBg, Accent.EmeraldDark,
                    onClick = { if (screenReaderOn) speak(screenReaderNotice) else onVoiceGuideChange(true) },
                    modifier = Modifier.weight(1f)
                )
                ChoiceButton(
                    "🔇 끄기", !guideOn, Color(0xFF52525B), Color(0xFFF4F4F5), Color(0xFF27272A),
                    onClick = { if (screenReaderOn) speak(screenReaderNotice) else onVoiceGuideChange(false) },
                    modifier = Modifier.weight(1f)
                )
            }
            if (screenReaderOn) {
                Text(screenReaderNotice, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = p.textMain)
            }
            Text(
                "끄면 모든 안내 소리가 꺼지고, 안내 문장은 상단 배너에 글자로만 표시됩니다.",
                fontSize = 12.sp, fontWeight = FontWeight.Bold, color = p.textSub
            )
            Text(
                "마이크가 열릴 때는 음성 안내와 관계없이 항상 \"띠딩\" 소리와 진동이, 끝날 때 \"딩동\" 소리와 진동이 나요. 소리가 난 뒤에 말하면 됩니다. 음성 안내를 켜 두면 카메라에서 옷이 인식될 때 \"옷장에 등록할까요?\"라고 묻고 마이크가 자동으로 켜져요. 토크백을 쓸 때는 화면의 \"옷장에 저장\" 버튼을 두 번 두드려 등록해요.",
                fontSize = 12.sp, fontWeight = FontWeight.Medium, color = p.textSub
            )
        }

        // 카메라 화면의 볼륨 버튼 조작
        SettingCard(title = "카메라 볼륨 버튼 조작", icon = "🔉", badge = if (volumeKeys) "켜짐" else "꺼짐") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ChoiceButton(
                    "켜기", volumeKeys, Color(0xFF059669), Accent.EmeraldBg, Accent.EmeraldDark,
                    onClick = { onVolumeKeysChange(true); speak("카메라에서 볼륨 버튼 조작을 켰어요.") },
                    modifier = Modifier.weight(1f)
                )
                ChoiceButton(
                    "끄기", !volumeKeys, Color(0xFF52525B), Color(0xFFF4F4F5), Color(0xFF27272A),
                    onClick = { onVolumeKeysChange(false); speak("카메라에서 볼륨 버튼 조작을 껐어요.") },
                    modifier = Modifier.weight(1f)
                )
            }
            Text(
                "카메라 화면에서만 쓰여요. 볼륨 올리기: 지금 보이는 옷 등록(묻고 있을 때는 \"네\"). 볼륨 내리기: 묻고 있을 때는 \"아니요\", 아니면 방금 등록한 옷 되돌리기. 켜 두면 카메라 화면에서는 볼륨 버튼으로 소리 크기를 바꿀 수 없어요. 토크백을 쓰면 처음부터 켜져 있어요.",
                fontSize = 12.sp, fontWeight = FontWeight.Medium, color = p.textSub
            )
        }

        // 음성 낭독 속도
        val isVoiceOn = settings.voiceGuide
        val speedBadge = "${settings.ttsSpeed}x"
        SettingCard(
            title = "음성 낭독 속도",
            icon = "⚡",
            badge = if (isVoiceOn) "현재 $speedBadge" else "소리 꺼짐",
            modifier = if (isVoiceOn) Modifier else Modifier.alpha(0.5f)
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                speeds.forEach { (speed, colors) ->
                    ChoiceButton(
                        "${speed}x",
                        isVoiceOn && settings.ttsSpeed == speed,
                        colors.first, colors.second, colors.third,
                        onClick = {
                            if (!isVoiceOn) {
                                speak("음성 안내를 먼저 켜야 속도를 조절할 수 있습니다.")
                                return@ChoiceButton
                            }
                            settings.ttsSpeed = speed
                            applySpeed(speed)
                            speak("음성 속도가 ${speed}배속으로 변경되었습니다.")
                        },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
            if (!isVoiceOn) {
                Text(
                    "⚠️ 음성 안내가 꺼져 있어 속도가 적용되지 않습니다. 위의 '음성 안내'를 켜면 배속이 적용됩니다.",
                    fontSize = 12.sp, fontWeight = FontWeight.Bold, color = p.textSub
                )
            }
        }

        // 자연스러운 AI 음성 (Supertonic-3 온디바이스)
        DownloadableVoiceEngineCard(
            title = "자연스러운 AI 음성",
            icon = "🗣️",
            description = "기기 내장 기계음 대신 사람처럼 자연스럽게 말하는 온디바이스 AI 음성(Supertonic)을 씁니다. 한 번만 내려받으면 오프라인에서도 동작합니다.",
            downloadState = ttsDownload,
            enabled = settings.neuralTts,
            enabledLabel = "✨ AI 음성",
            disabledLabel = "기본 음성",
            installedActiveBadge = "AI 음성 사용 중",
            installedInactiveBadge = "기본 음성 사용 중",
            notInstalledBadge = "미설치 (약 380MB)",
            downloadButtonText = "📥 AI 음성 모델 받기 (약 380MB)",
            onToggle = onNeuralTtsChange,
            onDownload = onDownloadNeuralTts,
            onCancel = onCancelNeuralTtsDownload
        )

        // 호출어로 시작하기 ("헤이 스타일")
        SettingCard(
            title = "호출어로 시작하기",
            icon = "🎙️",
            badge = if (wakeEnabled) "켜짐 (헤이 스타일)" else "꺼짐"
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ChoiceButton(
                    "👂 켜기", wakeEnabled, Accent.Indigo, Color(0xFFEEF2FF), Color(0xFF1E1B4B),
                    onClick = { onWakeChange(true) },
                    modifier = Modifier.weight(1f)
                )
                ChoiceButton(
                    "끄기", !wakeEnabled, Color(0xFF52525B), Color(0xFFF4F4F5), Color(0xFF27272A),
                    onClick = { onWakeChange(false) },
                    modifier = Modifier.weight(1f)
                )
            }
            val status = if (wakeEnabled) "켜짐: \"헤이 스타일\"이라고 부르면 언제든 음성 명령이 시작됩니다."
            else "\"헤이 스타일\"이라고 부르면 화면 터치 없이 음성 명령이 시작됩니다."
            Text(status, fontSize = 13.sp, fontWeight = FontWeight.Black, color = p.textMain, modifier = Modifier.speakAs(status))
            Text(
                "앱 화면이 켜져 있을 때만 듣고, 마이크는 호출어를 기다리는 동안에만 사용합니다. 내려받을 파일은 없고 모든 처리는 기기 안에서 이루어집니다.",
                fontSize = 12.sp, fontWeight = FontWeight.Bold, color = p.textSub
            )

            // 기여 통계 칩
            voiceCounts?.let { counts ->
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (counts.canUpload) Color(0xFFF0FDF4) else Color(0xFFFFF7ED),
                    border = BorderStroke(1.dp, if (counts.canUpload) Color(0xFFBBF7D0) else Color(0xFFFED7AA)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (counts.canUpload) "🌱 나의 호출어 기여 현황" else "🎉 오늘의 목표 달성 완료",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (counts.canUpload) Color(0xFF166534) else Color(0xFF9A3412)
                        )
                        Text(
                            text = "오늘 ${counts.today}/140개 · 누적 ${counts.total}/500개",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Black,
                            color = if (counts.canUpload) Color(0xFF15803D) else Color(0xFFC2410C)
                        )
                    }
                }
            }

            BigButton(
                "🎙 호출어 학습 돕기", onOpenWakeTraining,
                modifier = Modifier.fillMaxWidth(),
                container = Color(0xFFEEF2FF), content = Color(0xFF1E1B4B), border = Accent.Indigo
            )
            Text(
                "내 목소리로 \"헤이 스타일\"을 녹음해 올리면 호출어가 더 잘 알아듣게 됩니다. 올린 녹음은 언제든 지울 수 있습니다.",
                fontSize = 12.sp, fontWeight = FontWeight.Bold, color = p.textSub
            )
        }

        Spacer(modifier = Modifier.height(16.dp))
    }
}

/**
 * 4. 내 프로필 서브 화면 (활동 지역, 닉네임, 성별, 연령대)
 */
@Composable
private fun ProfileSettingsSubPage(
    settings: AppSettings,
    placeText: String,
    nickname: String?,
    speak: (String) -> Unit,
    onBack: () -> Unit
) {
    val p = LocalPalette.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        ScreenHeader(title = "내 프로필", backLabel = "설정 목록", onBack = onBack)

        SettingCard(
            title = "기본 프로필 정보",
            icon = "📋"
        ) {
            // 위치 & 닉네임 요약 박스
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = p.border.copy(alpha = 0.25f),
                    border = BorderStroke(1.dp, p.border.copy(alpha = 0.5f)),
                    modifier = Modifier.weight(1f)
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("📍 활동 지역 (자동)", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = p.textSub)
                        Text(placeText, fontSize = 15.sp, fontWeight = FontWeight.Black, color = p.textMain, modifier = Modifier.speakAs("위치 $placeText"))
                    }
                }
                nickname?.let { nick ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = p.border.copy(alpha = 0.25f),
                        border = BorderStroke(1.dp, p.border.copy(alpha = 0.5f)),
                        modifier = Modifier.weight(1f)
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("🏷️ 내 닉네임 (자동)", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = p.textSub)
                            Text(nick, fontSize = 15.sp, fontWeight = FontWeight.Black, color = p.textMain, modifier = Modifier.speakAs("내 닉네임 $nick"))
                        }
                    }
                }
            }
            Text(
                "커뮤니티에는 이 닉네임만 표시되며, 이름·전화번호 등 개인 식별 정보는 수집하지 않습니다.",
                fontSize = 12.sp, fontWeight = FontWeight.Medium, color = p.textSub
            )
        }

        SettingCard(
            title = "코디 추천 개인화",
            icon = "✨"
        ) {
            Text("성별", fontSize = 13.sp, fontWeight = FontWeight.Black, color = p.textMain)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                genders.forEach { (name, colors) ->
                    ChoiceButton(
                        name, settings.gender == name, colors.first, colors.second, colors.third,
                        onClick = {
                            settings.gender = name
                            speak("성별이 ${name}로 선택되었습니다.")
                        },
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            Text("연령대 (선택, 코디 추천에 참고)", fontSize = 13.sp, fontWeight = FontWeight.Black, color = p.textMain)
            ageBands.chunked(2).forEach { pair ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    pair.forEach { band ->
                        ChoiceButton(
                            band, settings.ageBand == band, Accent.Indigo, Color(0xFFEEF2FF), Color(0xFF1E1B4B),
                            onClick = {
                                settings.ageBand = if (settings.ageBand == band) "" else band
                                speak(if (settings.ageBand.isEmpty()) "연령대 선택을 해제했습니다." else "연령대가 ${band}로 선택되었습니다.")
                            },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
            Text(
                "연령대는 이 기기에만 저장되고 서버로 보내지 않습니다. 입력하지 않아도 모든 기능을 쓸 수 있습니다.",
                fontSize = 12.sp, fontWeight = FontWeight.Medium, color = p.textSub
            )
        }

        Spacer(modifier = Modifier.height(16.dp))
    }
}

@Composable
private fun DownloadableVoiceEngineCard(
    title: String,
    icon: String,
    description: String,
    downloadState: TtsDownloadState,
    enabled: Boolean,
    enabledLabel: String,
    disabledLabel: String,
    installedActiveBadge: String,
    installedInactiveBadge: String,
    notInstalledBadge: String,
    downloadButtonText: String,
    onToggle: (Boolean) -> Unit,
    onDownload: () -> Unit,
    onCancel: () -> Unit
) {
    val p = LocalPalette.current
    val badge = when {
        downloadState.downloading -> "받는 중 ${downloadState.progressPercent}%"
        downloadState.installed && enabled -> installedActiveBadge
        downloadState.installed -> installedInactiveBadge
        else -> notInstalledBadge
    }
    SettingCard(title = title, icon = icon, badge = badge) {
        Text(description, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = p.textSub)
        when {
            downloadState.downloading -> {
                LinearProgressIndicator(
                    progress = { downloadState.progressPercent / 100f },
                    modifier = Modifier.fillMaxWidth().height(8.dp)
                )
                BigButton(
                    "다운로드 멈추기 (${downloadState.progressPercent}%)",
                    onCancel,
                    modifier = Modifier.fillMaxWidth(),
                    container = Color(0xFFF4F4F5), content = Color(0xFF27272A), border = Color(0xFFA1A1AA)
                )
            }
            downloadState.installed -> {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ChoiceButton(
                        enabledLabel, enabled, Accent.Indigo, Color(0xFFEEF2FF), Color(0xFF1E1B4B),
                        onClick = { onToggle(true) },
                        modifier = Modifier.weight(1f)
                    )
                    ChoiceButton(
                        disabledLabel, !enabled, Color(0xFF52525B), Color(0xFFF4F4F5), Color(0xFF27272A),
                        onClick = { onToggle(false) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
            else -> {
                BigButton(
                    downloadButtonText,
                    onDownload,
                    modifier = Modifier.fillMaxWidth(),
                    container = Color(0xFFEEF2FF), content = Color(0xFF1E1B4B), border = Accent.Indigo
                )
            }
        }
        downloadState.error?.let { err ->
            Text(err, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color(0xFFDC2626))
        }
    }
}

/**
 * 설정 메인 화면에서 사용하는 큼직한 카테고리 메뉴 카드
 */
@Composable
private fun CategoryMenuItem(
    icon: String,
    title: String,
    subtitle: String,
    summary: String? = null,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val p = LocalPalette.current
    Surface(
        onClick = onClick,
        modifier = modifier
            .fillMaxWidth()
            .speakAs("$title 설정으로 이동. 현재 $summary"),
        shape = RoundedCornerShape(20.dp),
        color = p.card,
        border = BorderStroke(2.dp, p.border)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = p.primary.copy(alpha = 0.1f),
                modifier = Modifier.size(52.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(icon, fontSize = 24.sp)
                }
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, fontSize = 16.sp, fontWeight = FontWeight.Black, color = p.textMain)
                Text(subtitle, fontSize = 12.sp, fontWeight = FontWeight.Medium, color = p.textSub)
                if (summary != null) {
                    Spacer(modifier = Modifier.height(2.dp))
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = p.border.copy(alpha = 0.35f)
                    ) {
                        Text(
                            text = summary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = p.textSub,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                }
            }
            Text("〉", fontSize = 18.sp, fontWeight = FontWeight.Black, color = p.textSub)
        }
    }
}

@Composable
internal fun SettingCard(
    title: String,
    icon: String? = null,
    badge: String? = null,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val p = LocalPalette.current
    StyleCard(modifier = modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (icon != null) {
                        Text(icon, fontSize = 16.sp)
                    }
                    Text(
                        title, fontSize = 16.sp, fontWeight = FontWeight.Black, color = p.textMain,
                        modifier = Modifier.semantics { heading() }
                    )
                }
                if (badge != null) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = p.border.copy(alpha = 0.35f)
                    ) {
                        Text(
                            text = badge,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = p.textSub,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                }
            }
            content()
        }
    }
}

/**
 * 5. 옷장 백업 및 복원 서브 화면 (ZIP 내보내기/가져오기 + 자동 백업 안내)
 */
@Composable
private fun BackupSettingsSubPage(
    speak: (String) -> Unit,
    onExportCloset: (suspend (Uri) -> Result<ClosetBackup.ExportSummary>)?,
    onImportCloset: (suspend (Uri) -> Result<ClosetBackup.ImportResult>)?,
    onBack: () -> Unit
) {
    val p = LocalPalette.current
    val scope = rememberCoroutineScope()
    var working by remember { mutableStateOf(false) }
    var statusText by remember { mutableStateOf<String?>(null) }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip")
    ) { uri ->
        if (uri == null || onExportCloset == null) return@rememberLauncherForActivityResult
        working = true
        statusText = "옷장 백업 파일을 만드는 중입니다..."
        scope.launch {
            onExportCloset(uri)
                .onSuccess { summary ->
                    val prefNote = if (summary.preferenceCount > 0) ", 앱 설정·취향까지" else ""
                    val msg = "옷 ${summary.itemCount}벌과 사진 ${summary.photoCount}장${prefNote} 백업 파일로 저장했습니다."
                    statusText = "✅ $msg"
                    speak(msg)
                }
                .onFailure { e ->
                    val msg = "백업 파일 저장에 실패했습니다: ${e.message ?: "알 수 없는 오류"}"
                    statusText = "⚠️ $msg"
                    speak(msg)
                }
            working = false
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null || onImportCloset == null) return@rememberLauncherForActivityResult
        working = true
        statusText = "백업 파일에서 옷장을 복원하는 중입니다..."
        scope.launch {
            onImportCloset(uri)
                .onSuccess { res ->
                    val prefNote = if (res.restoredPreferenceGroupCount > 0) " 앱 설정·취향도 함께 복원했습니다." else ""
                    val skipNote = if (res.skippedCount > 0) " 중복 ${res.skippedCount}벌은 건너뛰었습니다." else ""
                    val msg = "옷 ${res.importedCount}벌(사진 ${res.restoredPhotoCount}장)을 복원했습니다.$prefNote$skipNote"
                    statusText = "✅ $msg"
                    speak(msg)
                }
                .onFailure { e ->
                    val msg = "백업 복원에 실패했습니다: ${e.message ?: "올바른 백업 파일인지 확인해 주세요."}"
                    statusText = "⚠️ $msg"
                    speak(msg)
                }
            working = false
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        ScreenHeader(title = "옷장 백업 및 복원", backLabel = "설정 목록", onBack = onBack)

        SettingCard(
            title = "파일로 백업 / 복원 (ZIP)",
            icon = "💾",
            badge = "사진·설정 포함"
        ) {
            Text(
                text = "등록한 옷 목록, 소재·스타일 태그, 옷 사진, 앱 설정·취향(AI 모델 제외)까지 하나의 ZIP 파일로 저장해 기기 변경이나 앱 재설치 후에도 그대로 복원할 수 있습니다.",
                fontSize = 13.sp,
                color = p.textSub,
                lineHeight = 19.sp
            )

            Surface(
                onClick = {
                    if (!working && onExportCloset != null) {
                        val stamp = SimpleDateFormat("yyyyMMdd", Locale.KOREA).format(Date())
                        exportLauncher.launch("vstyle_closet_backup_$stamp.zip")
                    }
                },
                shape = RoundedCornerShape(14.dp),
                color = p.primary,
                modifier = Modifier.fillMaxWidth().alpha(if (working) 0.6f else 1f)
            ) {
                Text(
                    text = if (working) "처리 중..." else "📤 내 옷장 백업 내보내기 (.zip)",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Black,
                    color = Color.White,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)
                )
            }

            Surface(
                onClick = {
                    if (!working && onImportCloset != null) {
                        importLauncher.launch(arrayOf("application/zip", "application/octet-stream", "*/*"))
                    }
                },
                shape = RoundedCornerShape(14.dp),
                color = Accent.EmeraldBg,
                border = BorderStroke(1.5.dp, Color(0xFF059669)),
                modifier = Modifier.fillMaxWidth().alpha(if (working) 0.6f else 1f)
            ) {
                Text(
                    text = if (working) "처리 중..." else "📥 백업 파일에서 가져오기 (.zip)",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Black,
                    color = Accent.EmeraldDark,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)
                )
            }

            statusText?.let { msg ->
                Text(
                    text = msg,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = p.textMain
                )
            }
        }

        SettingCard(
            title = "Android 자동 백업",
            icon = "☁️",
            badge = "모델 제외"
        ) {
            Text(
                text = "Google Play 설치 환경에서는 대용량 AI 모델을 제외하고 옷장 DB·설정·옷 사진만 자동 백업되도록 규칙이 설정되어 있습니다.",
                fontSize = 13.sp,
                color = p.textSub,
                lineHeight = 19.sp
            )
        }

        Spacer(modifier = Modifier.height(16.dp))
    }
}
