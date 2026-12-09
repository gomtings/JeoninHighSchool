package com.jeoninhighschool.vstyle

import com.jeoninhighschool.vstyle.ui.shareSentMessage
import com.jeoninhighschool.vstyle.ui.SHARE_NEED_OUTFIT_MESSAGE
import com.jeoninhighschool.vstyle.ui.ShareNeedOutfitDialog
import com.jeoninhighschool.vstyle.ui.parseItemNumber
import com.jeoninhighschool.vstyle.share.extractShareTarget
import com.jeoninhighschool.vstyle.share.matchRecipient
import com.jeoninhighschool.vstyle.share.ContactLookup
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.heightIn
import androidx.compose.animation.animateContentSize
import com.jeoninhighschool.vstyle.ui.isScreenReaderOn
import android.view.KeyEvent
import android.Manifest
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import android.content.Context
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.DisposableEffect
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.height
import androidx.compose.material3.HorizontalDivider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume
import com.jeoninhighschool.vstyle.community.ApiResult
import com.jeoninhighschool.vstyle.community.PreparedImage
import com.jeoninhighschool.vstyle.tag.NfcTagManager
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.accompanist.permissions.ExperimentalPermissionsApi
import com.google.accompanist.permissions.PermissionStatus
import com.google.accompanist.permissions.isGranted
import com.google.accompanist.permissions.rememberMultiplePermissionsState
import com.google.accompanist.permissions.rememberPermissionState
import com.jeoninhighschool.vstyle.BuildConfig
import com.jeoninhighschool.vstyle.community.CommunityApi
import com.jeoninhighschool.vstyle.community.CommunityPenaltyStore
import com.jeoninhighschool.vstyle.identity.BlockStoreBackend
import com.jeoninhighschool.vstyle.identity.InstallIdentity
import com.jeoninhighschool.vstyle.identity.PrefsInstallIdBackend
import com.jeoninhighschool.vstyle.community.ImagePrep
import com.jeoninhighschool.vstyle.community.ShareInbox
import com.jeoninhighschool.vstyle.data.ClothingItem
import com.jeoninhighschool.vstyle.share.ShareDialog
import com.jeoninhighschool.vstyle.share.ShareRecipient
import com.jeoninhighschool.vstyle.share.ShareRecipientStore
import com.jeoninhighschool.vstyle.share.ShareStep
import com.jeoninhighschool.vstyle.share.SmsSender
import com.jeoninhighschool.vstyle.share.buildShareSms
import com.jeoninhighschool.vstyle.share.buildShareSummary
import com.jeoninhighschool.vstyle.share.speakShareInbox
import com.jeoninhighschool.vstyle.share.speakShareSummary
import com.jeoninhighschool.vstyle.speech.AppVoiceAction
import com.jeoninhighschool.vstyle.speech.ShareVoiceRequest
import com.jeoninhighschool.vstyle.ui.MAX_SHARE_RECIPIENTS
import com.jeoninhighschool.vstyle.ui.ShareHubDialog
import com.jeoninhighschool.vstyle.ui.ShareConfirmDialog
import com.jeoninhighschool.vstyle.ui.ShareInboxDialog
import com.jeoninhighschool.vstyle.ui.rememberScreenReaderOn
import com.jeoninhighschool.vstyle.speech.effectiveVoiceGuide
import com.jeoninhighschool.vstyle.speech.VoiceCommand
import com.jeoninhighschool.vstyle.speech.VoiceCommunityPostDraft
import com.jeoninhighschool.vstyle.speech.isVoiceCancel
import com.jeoninhighschool.vstyle.speech.parseVoiceCommand
import com.jeoninhighschool.vstyle.speech.parseVoiceCommunityPost
import com.jeoninhighschool.vstyle.speech.parseVoiceYesNo
import com.jeoninhighschool.vstyle.ui.AppInfoScreen
import com.jeoninhighschool.vstyle.ui.AppSettings
import com.jeoninhighschool.vstyle.ui.CameraScreen
import com.jeoninhighschool.vstyle.ui.ClosetScreen
import com.jeoninhighschool.vstyle.ui.CommunityRestrictedDialog
import com.jeoninhighschool.vstyle.ui.CommunityScreen
import com.jeoninhighschool.vstyle.ui.CommunityStrikeStatusDialog
import com.jeoninhighschool.vstyle.ui.CommunityVoiceDraft
import com.jeoninhighschool.vstyle.ui.FindClothDialog
import com.jeoninhighschool.vstyle.ui.HomeScreen
import com.jeoninhighschool.vstyle.ui.MainViewModel
import com.jeoninhighschool.vstyle.ui.ModelDownloadDialog
import com.jeoninhighschool.vstyle.ui.ModelSetupPhase
import com.jeoninhighschool.vstyle.ui.ModelSetupScreen
import com.jeoninhighschool.vstyle.ui.NewCommentAlertDialog
import com.jeoninhighschool.vstyle.ui.OutfitConceptScreen
import com.jeoninhighschool.vstyle.ui.OutfitResultScreen
import com.jeoninhighschool.vstyle.ui.OutfitShareConfirmDialog
import com.jeoninhighschool.vstyle.ui.OutfitShareDraft
import com.jeoninhighschool.vstyle.ui.Post
import com.jeoninhighschool.vstyle.ui.PostPoll
import com.jeoninhighschool.vstyle.ui.ResourceBanner
import com.jeoninhighschool.vstyle.ui.Screen
import com.jeoninhighschool.vstyle.ui.SeenCommentStore
import com.jeoninhighschool.vstyle.ui.SettingsScreen
import com.jeoninhighschool.vstyle.ui.SplashScreen
import com.jeoninhighschool.vstyle.ui.UnreadCommentsSummary
import com.jeoninhighschool.vstyle.ui.VStyleHaptics
import com.jeoninhighschool.vstyle.ui.WakeWordTrainingScreen
import com.jeoninhighschool.vstyle.ui.findUnreadCommentsOnMyPosts
import com.jeoninhighschool.vstyle.ui.formatUnreadCommentSpeech
import com.jeoninhighschool.vstyle.ui.initialPosts
import com.jeoninhighschool.vstyle.ui.toPost
import com.jeoninhighschool.vstyle.ui.theme.LocalPalette

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        hideSystemStatusBar()
        // 토크백 사용 중에는 앱 안내를 이 뷰로 직접 알린다
        viewModel.speechManager.announceAnchor = window.decorView
        setContent {
            VStyleApp(viewModel)
        }
    }

    override fun onDestroy() {
        viewModel.speechManager.announceAnchor = null
        super.onDestroy()
    }

    // 시스템 상태바는 숨기고, 앱 안의 상태 줄(시간 · 음성 안내)을 대신 보여 준다.
    // 위로 쓸어내리면 잠깐 나타났다가 사라진다.
    private fun hideSystemStatusBar() {
        WindowCompat.getInsetsController(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.statusBars())
        }
    }

    override fun onResume() {
        super.onResume()
        NfcTagManager.enableForegroundDispatch(this)
    }

    override fun onPause() {
        NfcTagManager.disableForegroundDispatch(this)
        super.onPause()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        viewModel.handleNfcIntent(intent)
    }

    private var volumeKeyConsumed = false

    /** 카메라 화면에서만, 설정이 켜져 있을 때만 볼륨 버튼을 앱 조작으로 쓴다. 설정을 고른 적이 없으면 토크백을 쓸 때만 켜진다. */
    private fun volumeKeysEnabled(): Boolean {
        val prefs = getSharedPreferences("app_settings", MODE_PRIVATE)
        return if (prefs.contains(KEY_VOLUME_KEYS)) prefs.getBoolean(KEY_VOLUME_KEYS, false) else isScreenReaderOn(this)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if ((keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) &&
            viewModel.cameraScreenActive && volumeKeysEnabled()
        ) {
            // 꾹 눌러 반복되는 입력은 무시하고(한 번에 한 동작), 손을 뗄 때까지 시스템 볼륨도 막는다
            if (event.repeatCount == 0) viewModel.onVolumeKey(keyCode == KeyEvent.KEYCODE_VOLUME_UP)
            volumeKeyConsumed = true
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if ((keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) && volumeKeyConsumed) {
            volumeKeyConsumed = false
            return true
        }
        return super.onKeyUp(keyCode, event)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        // 대화상자나 권한 창을 닫고 돌아오면 상태바가 다시 보일 수 있다
        if (hasFocus) hideSystemStatusBar()
    }
}

/** 기존 탭 번호(viewModel.selectedTab)와 새 화면의 대응: 0 스캔, 1 옷장, 2 앱 정보 */
private fun tabToScreen(tab: Int): Screen = when (tab) {
    0 -> Screen.SCAN
    1 -> Screen.CLOSET
    else -> Screen.APPINFO
}

/** 코디를 공유한 적이 있으면 true. 공유한 적 없는 사람은 새 의견을 확인하려고 서버를 부르지 않는다. */
private const val KEY_SHARE_EVER = "share_ever"

/** 토크백 모드의 코디 공유 확인 대화상자에 보여 줄 내용. */
private class ShareConfirmState(
    val items: List<ClothingItem>,
    val summary: String,
    /** 연락처에서 찾은 사람들. null이면 등록해 둔 받는 사람을 보여 준다. */
    val recipients: List<ShareRecipient>? = null
)

/** 코디를 공유할 때 옷 사진(콜라주 한 장)도 함께 보낼지. 기본은 켜짐이고 설정에서 끌 수 있다. */
private const val KEY_SHARE_PHOTO = "share_photo"

/** 카메라 화면에서 볼륨 버튼으로 등록/취소하기. 저장된 값이 없으면 토크백을 쓸 때만 켜진다. */
private const val KEY_VOLUME_KEYS = "volume_keys_camera"

@OptIn(ExperimentalPermissionsApi::class)
@Composable
private fun VStyleApp(viewModel: MainViewModel) {
    val context = LocalContext.current
    val appPrefs = remember { context.getSharedPreferences("app_settings", Context.MODE_PRIVATE) }
    val settings = remember { AppSettings(appPrefs) }
    val seenCommentStore = remember { SeenCommentStore(appPrefs) }
    val speech = viewModel.speechManager
    val speak: (String) -> Unit = { speech.speak(it) }

    // 입력 없이 자동으로 만드는 설치 ID와 닉네임. Block Store가 없는 기기에서는 앱 설정 파일(자동 백업 대상)만 쓴다
    val identity = remember {
        InstallIdentity(listOf(BlockStoreBackend(context), PrefsInstallIdBackend(context)))
    }
    val myNickname by produceState<String?>(null) { value = identity.nickname() }
    // 서버 주소가 없으면 null이고, 커뮤니티는 앱 안의 샘플 피드로 동작한다
    val community = remember {
        BuildConfig.COMMUNITY_BASE_URL.takeIf { it.isNotBlank() }?.let { url ->
            CommunityApi(url, identity) { score, untilMs ->
                viewModel.communityPenaltyStore.syncFromServer(score, untilMs)
            }
        }
    }
    // 날씨는 우리 서버가 기상청·Open-Meteo에서 받아 전해 준다(앱에는 날씨 키가 없다). 서버 주소가 없으면 날씨를 불러오지 않는다
    remember(community) { viewModel.useServerForWeather(community) }
    // 토크백이 켜져 있는지. 켜져 있으면 앱 음성 안내는 자동으로 꺼져서 한쪽만 말한다
    val screenReaderOn by rememberScreenReaderOn()
    fun setVoiceGuide(on: Boolean) {
        if (screenReaderOn) {
            // 앱 음성은 꺼져 있으므로 이 문장은 배너에 남고, 토크백이 읽어 준다
            speech.speak("토크백이 켜져 있어서 앱 음성 안내는 꺼져 있어요. 토크백을 끄면 바꿀 수 있어요.")
            return
        }
        settings.voiceGuide = on
        speech.guideEnabled = on
        speech.speak(
            if (on) "음성 안내를 켰습니다." else "음성 안내를 껐습니다. 안내 문장은 화면 위쪽에 표시됩니다.",
            force = true
        )
    }

    val isListening by speech.isListening.collectAsStateWithLifecycle()
    val isSpeaking by speech.speaking.collectAsStateWithLifecycle()
    val lastSpoken by speech.lastSpoken.collectAsStateWithLifecycle()
    val stylist by viewModel.stylistUiState.collectAsStateWithLifecycle()
    val weatherNote by viewModel.weatherNote.collectAsStateWithLifecycle()
    val placeName by viewModel.placeName.collectAsStateWithLifecycle()
    val placeText = placeName ?: "위치 확인 안 됨 · 서울 날씨"
    val selectedIds by viewModel.selectedItemIds.collectAsStateWithLifecycle()
    val modelSetup by viewModel.modelSetup.collectAsStateWithLifecycle()
    val closetItems by viewModel.closetItems.collectAsStateWithLifecycle()

    val permissionsState = rememberMultiplePermissionsState(
        permissions = listOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
    )
    // 권한 확인 뒤 AI 모듈 준비가 끝나야 메인으로 들어간다
    val setupDone = modelSetup.phase == ModelSetupPhase.DONE
    val showMain = permissionsState.allPermissionsGranted && setupDone
    val showChrome = !permissionsState.allPermissionsGranted || setupDone

    var initialNfcHandled by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(showMain, closetItems) {
        if (showMain && closetItems.isNotEmpty() && !initialNfcHandled) {
            initialNfcHandled = true
            (context as? android.app.Activity)?.intent?.let { viewModel.handleNfcIntent(it) }
        }
    }

    LaunchedEffect(Unit) {
        viewModel.checkModelSetup()
    }
    LaunchedEffect(permissionsState.allPermissionsGranted) {
        if (permissionsState.allPermissionsGranted) viewModel.checkModelSetup()
    }
    ModelDownloadDialog(viewModel = viewModel)

    val coroutineScope = rememberCoroutineScope()
    var showSplash by rememberSaveable { mutableStateOf(true) }
    var screen by rememberSaveable { mutableStateOf(Screen.HOME) }
    var concept by rememberSaveable { mutableStateOf("등교/출근") }
    val posts = remember { mutableStateListOf(*initialPosts().toTypedArray()) }

    // 음성 명령("옷장", "스캔")이 탭을 바꾸면 화면도 따라간다
    LaunchedEffect(settings.ttsSpeed) { speech.setSpeechRate(settings.ttsSpeed) }
    // 저장된 음성 안내 설정을 앱을 켤 때 음성 엔진에 적용한다
    LaunchedEffect(Unit) { speech.useNeuralTts = settings.neuralTts }
    // 토크백이 켜지면 앱 음성 안내는 꺼지고, 토크백을 끄면 사용자가 정해 둔 설정으로 돌아간다
    LaunchedEffect(screenReaderOn, settings.voiceGuide) {
        speech.guideEnabled = effectiveVoiceGuide(settings.voiceGuide, screenReaderOn)
    }
    val ttsDownload by viewModel.ttsDownloadState.collectAsStateWithLifecycle()
    fun setNeuralTts(on: Boolean) {
        settings.neuralTts = on
        speech.useNeuralTts = on
        speech.speak(if (on) "자연스러운 AI 음성을 사용합니다." else "기기 기본 음성을 사용합니다.")
    }

    // 호출어: 앱 화면이 켜져 있고(RESUMED) 메인 화면일 때만 듣는다. 시스템 음성 입력 창이 뜨면 멈춘다
    val wake = viewModel.wakeWord
    val wakeActive by wake.active.collectAsStateWithLifecycle()
    val lifecycleOwner = LocalLifecycleOwner.current
    var resumed by remember { mutableStateOf(false) }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) resumed = true
            if (event == Lifecycle.Event.ON_PAUSE) resumed = false
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(resumed, showMain) { wake.setForeground(resumed && showMain) }
    LaunchedEffect(Unit) { if (settings.wakeWord) wake.setEnabled(true) }   // 저장된 설정 복원
    fun setWakeWord(on: Boolean) {
        settings.wakeWord = on
        wake.setEnabled(on)
        // 토크백이 켜져 있으면 앱 음성으로 억지로 말하지 않는다(토크백과 겹친다). 배너에 남아 토크백이 읽는다
        speech.speak(if (on) "호출어를 켰습니다. 헤이 스타일이라고 불러 보세요." else "호출어를 껐습니다.", force = !screenReaderOn)
    }
    // 메인에 들어오면 실시간 날씨를 조용히 가져온다 (홈 날씨 위젯과 코디 추천에 쓰인다)
    val locationPermission = rememberMultiplePermissionsState(
        permissions = listOf(Manifest.permission.ACCESS_COARSE_LOCATION)
    ) { viewModel.fetchAutoWeather(announce = false) }
    LaunchedEffect(showMain) {
        if (showMain) {
            // 위치 권한은 선택 사항이다. 거부해도 서울 기준 날씨로 앱을 쓸 수 있다
            if (!locationPermission.allPermissionsGranted && !locationPermission.shouldShowRationale) {
                locationPermission.launchMultiplePermissionRequest()
            }
            viewModel.fetchAutoWeather(announce = false)
        }
    }

    val guides = mapOf(
        Screen.HOME to "홈 화면입니다. 옷 등록하기, 내 옷장, AI 코디, 커뮤니티, 설정 메뉴가 있습니다. 음성 명령은 오른쪽 아래 버튼으로 시작하세요.",
        Screen.OUTFIT_CONCEPT to "AI 코디 1단계 컨셉 선택 화면입니다. 상황을 선택하고 아래 완료 버튼을 누르세요.",
        Screen.COMMUNITY to "스타일 커뮤니티입니다. 게시글이나 댓글을 누르면 음성으로 읽어줍니다. 글쓰기 버튼으로 내 코디를 올릴 수 있습니다.",
        Screen.SETTINGS to "설정 화면입니다. 글씨 크기와 테마, 음성 속도를 조절하세요."
    )

    fun navigate(target: Screen, guide: String? = guides[target]) {
        when (target) {
            // 스캔/옷장/앱 정보는 기존 탭 로직(안내 음성, 모델 예열)을 그대로 쓴다
            Screen.SCAN -> { screen = target; viewModel.setSelectedTab(0) }
            Screen.CLOSET -> { screen = target; viewModel.setSelectedTab(1) }
            Screen.APPINFO -> { screen = target; viewModel.setSelectedTab(2) }
            else -> { screen = target; speak(guide ?: "화면이 이동되었습니다.") }
        }
    }

    var unreadCommentAlert by remember { mutableStateOf<UnreadCommentsSummary?>(null) }
    var focusCommunityPostId by remember { mutableStateOf<Long?>(null) }
    var communityRefreshSeq by remember { mutableIntStateOf(0) }
    var lastCommentCheckAtMs by remember { mutableStateOf(0L) }

    // 앱 접속(스플래시 종료 후) 및 포그라운드 복귀 시 내가 쓴 글에 새 댓글이 있는지 확인해 팝업으로 알린다.
    LaunchedEffect(showMain, showSplash, resumed, community) {
        if (!showMain || showSplash || !resumed) return@LaunchedEffect
        val remote = community ?: return@LaunchedEffect
        val now = System.currentTimeMillis()
        if (now - lastCommentCheckAtMs < 60_000L) return@LaunchedEffect
        lastCommentCheckAtMs = now
        when (val r = remote.listPosts()) {
            is ApiResult.Ok -> {
                val summary = findUnreadCommentsOnMyPosts(r.value, seenCommentStore.seenIds())
                if (summary != null) {
                    unreadCommentAlert = summary
                    speak(formatUnreadCommentSpeech(summary))
                }
            }
            else -> Unit
        }
    }

    // ---- 코디 공유: 등록한 가족·지인에게 문자로 보내고, 받은 의견을 읽어 준다 ----
    // 되돌릴 수 없는 일이라서 ShareDialog의 규칙을 따른다: 명확한 "네"를 들은 뒤에만 보내고, "아니요"는 다시 묻는다.
    val smsSender = remember { SmsSender(context) }
    val recipientStore = remember { ShareRecipientStore(context) }
    var shareRecipients by remember { mutableStateOf(recipientStore.load()) }
    var shareInbox by remember { mutableStateOf<ShareInbox?>(null) }
    var shareBusyUntilMs by remember { mutableStateOf(0L) }          // 진행 중인 흐름이 끊겨도 잠시 뒤 다시 시작할 수 있게 시한을 둔다
    var shareAfterPermission by remember { mutableStateOf(false) }
    var sharePhoto by remember { mutableStateOf(appPrefs.getBoolean(KEY_SHARE_PHOTO, true)) }
    var volumeKeys by remember {
        mutableStateOf(if (appPrefs.contains(KEY_VOLUME_KEYS)) appPrefs.getBoolean(KEY_VOLUME_KEYS, false) else isScreenReaderOn(context))
    }
    var shareConfirm by remember { mutableStateOf<ShareConfirmState?>(null) }
    var showShareHub by remember { mutableStateOf(false) }
    // 보낼 코디가 없어서 AI 코디로 보낸 경우: 추천이 끝나면 앱이 가족에게 보낼지 물어본다
    var showNeedOutfit by remember { mutableStateOf(false) }
    var shareAfterOutfit by remember { mutableStateOf(false) }
    var smsPermissionSeq by remember { mutableIntStateOf(0) }
    val smsPermission = rememberPermissionState(Manifest.permission.SEND_SMS) { smsPermissionSeq++ }
    // 이름을 말하면 연락처에서 찾아 주는 기능(선택)에만 쓴다
    val contactsPermission = rememberPermissionState(Manifest.permission.READ_CONTACTS)

    fun touchShare() { shareBusyUntilMs = System.currentTimeMillis() + 90_000L }
    fun finishShare() { shareBusyUntilMs = 0L }

    fun sendOutfitByText(recipient: ShareRecipient, items: List<ClothingItem>) {
        val api = community
        if (api == null) {
            speak("서버에 연결할 수 없어 보내지 못했어요.")
            finishShare()
            return
        }
        if (!smsSender.reserveSlot(recipient.number)) {
            speak("방금 같은 분께 보냈거나 오늘 보낼 수 있는 문자를 모두 썼어요. 잠시 뒤에 다시 시도해 주세요.")
            finishShare()
            return
        }
        coroutineScope.launch {
            when (val r = api.createShare(buildShareSummary(items))) {
                is ApiResult.Ok -> {
                    appPrefs.edit().putBoolean(KEY_SHARE_EVER, true).apply()
                    // 옷 사진은 글보다 먼저 올려 둔다(받는 사람이 링크를 열었을 때 바로 보이도록). 실패해도 옷 목록 글만으로 보낸다
                    if (sharePhoto) {
                        val collage = ImagePrep.prepareCollage(items.mapNotNull { it.imagePath })
                        if (collage != null) {
                            api.uploadShareImage(r.value.id, collage.bytes)
                            collage.preview.recycle()
                        }
                    }
                    smsSender.send(recipient.number, buildShareSms(r.value.url)) { result ->
                        when (result) {
                            SmsSender.Result.Sent -> speak(shareSentMessage(recipient.name))
                            is SmsSender.Result.Failed -> {
                                speak("${result.reason} 만든 공유 링크는 닫았어요.")
                                coroutineScope.launch { api.revokeShare(r.value.id) }
                            }
                        }
                        finishShare()
                    }
                }
                is ApiResult.Rejected -> { speak(r.message); finishShare() }
                is ApiResult.Failed -> { speak(r.message); finishShare() }
            }
        }
    }

    /** 연락처에서 찾아 "네"라고 확인한 사람은 다음에도 쓰도록 받는 사람 목록에 남긴다(이미 있거나 가득 찼으면 그대로). */
    fun rememberRecipient(r: ShareRecipient) {
        if (shareRecipients.any { it.number == r.number } || shareRecipients.size >= MAX_SHARE_RECIPIENTS) return
        if (recipientStore.add(r.name, r.number)) shareRecipients = recipientStore.load()
    }

    // 질문 -> 대답 -> 다음 질문을 이어 간다. 조용하거나 못 알아들어도 흐름을 끊지 않고 ShareDialog가 다시 묻는다
    fun handleShareStep(dialog: ShareDialog, step: ShareStep, items: List<ClothingItem>) {
        touchShare()
        when (step) {
            is ShareStep.AskRecipient -> speech.startDictation(
                promptText = step.prompt,
                onNoSpeech = { handleShareStep(dialog, dialog.onAnswer(""), items) }
            ) { answer -> handleShareStep(dialog, dialog.onAnswer(answer), items) }
            is ShareStep.ConfirmSend -> speech.startDictation(
                promptText = step.prompt,
                onNoSpeech = { handleShareStep(dialog, dialog.onAnswer(""), items) }
            ) { answer -> handleShareStep(dialog, dialog.onAnswer(answer), items) }
            is ShareStep.Send -> {
                rememberRecipient(step.recipient)
                sendOutfitByText(step.recipient, items)
            }
            is ShareStep.Cancelled -> { speak(step.message); finishShare() }
            is ShareStep.GiveUp -> { speak(step.message); finishShare() }
        }
    }

    /** "엄마에게 공유해줘"의 엄마가 등록해 둔 사람이 아닐 때: 연락처에서 이름으로 찾아, 번호 끝자리까지 말해 확인받고 보낸다. */
    fun startContactShare(target: String, items: List<ClothingItem>, spoken: String) {
        if (!contactsPermission.status.isGranted) {
            // 권한 창은 음성으로 허용할 수 없어서 여기서 띄우지 않는다. 준비 창에서 미리 허용하게 한다
            speak("연락처에서 ${target}님을 찾으려면 연락처 읽기 권한이 필요해요. 가족 공유 창에서 허용하거나, 설정에서 받는 사람을 직접 추가해 주세요.")
            showShareHub = true
            return
        }
        coroutineScope.launch {
            val found = withContext(Dispatchers.IO) { ContactLookup.find(context.contentResolver, target) }
            val exact = found.filter { it.name.replace(" ", "").equals(target.replace(" ", ""), ignoreCase = true) }
            val choices = if (exact.size == 1) exact else found.take(3)
            val withPhoto = sharePhoto && items.any { !it.imagePath.isNullOrBlank() }
            val summary = speakShareSummary(items) + if (withPhoto) ", 옷 사진도 함께 보냅니다" else ""
            when {
                choices.isEmpty() ->
                    speak("연락처에서 ${target}님을 찾지 못했어요. 설정에서 연락처에서 골라 추가하거나 직접 추가해 주세요.")
                screenReaderOn -> {
                    // 토크백을 쓰면 말로 묻지 않고, 찾은 사람 버튼 중에서 고르게 한다
                    shareConfirm = ShareConfirmState(items, summary, choices.map { ShareRecipient(it.name, it.number) })
                }
                choices.size == 1 -> {
                    val c = choices.first()
                    val r = ShareRecipient(c.name, c.number)
                    val dialog = ShareDialog(listOf(r), summary = summary,
                        nameFor = { "연락처의 ${it.name}(번호 끝자리 ${it.number.takeLast(4)})님" })
                    handleShareStep(dialog, dialog.start(r), items)
                }
                else -> {
                    val list = choices.mapIndexed { i, c -> "${i + 1}번 ${c.name} 번호 끝자리 ${c.last4}" }.joinToString(", ")
                    touchShare()
                    speech.startDictation(
                        promptText = "연락처에 ${target}님이 ${choices.size}명 있어요. $list. 몇 번에게 보낼까요?",
                        onNoSpeech = { speak("대답을 듣지 못해서 문자를 보내지 않았어요."); finishShare() }
                    ) { answer ->
                        val picked = parseItemNumber(answer)?.let { choices.getOrNull(it - 1) }
                        if (picked == null) {
                            speak("번호를 알아듣지 못해서 문자를 보내지 않았어요."); finishShare()
                        } else {
                            val r = ShareRecipient(picked.name, picked.number)
                            val dialog = ShareDialog(listOf(r), summary = summary,
                                nameFor = { "연락처의 ${it.name}(번호 끝자리 ${it.number.takeLast(4)})님" })
                            handleShareStep(dialog, dialog.start(r), items)
                        }
                    }
                }
            }
        }
    }

    fun startShareFlow(spoken: String = "") {
        if (System.currentTimeMillis() < shareBusyUntilMs) {
            speak("이미 코디를 보내는 중이에요.")
            return
        }
        val items = stylist.currentOutfitItems
        if (items.isEmpty()) {
            // 말만 하고 끝내지 않고, AI 코디로 옮길지 팝업으로 알린다(안내 문장은 팝업이 열리며 읽어 준다)
            showNeedOutfit = true
            return
        }
        if (community == null) {
            speak("서버에 연결되어 있지 않아 코디를 공유할 수 없어요.")
            return
        }
        if (!smsSender.isSupported()) {
            speak("이 기기에서는 문자를 보낼 수 없어요.")
            return
        }
        val target = extractShareTarget(spoken)
        val known = target?.let { matchRecipient(it, shareRecipients) }
        val canFindContacts = contactsPermission.status.isGranted
        if (!smsSender.hasPermission() || (shareRecipients.isEmpty() && !canFindContacts && target == null)) {
            // 권한 창은 음성으로 허용할 수 없어서, 코디를 보내는 도중에 갑자기 띄우지 않는다. 준비 창에서 미리 마치게 한다
            speak("가족 공유를 쓰려면 먼저 준비가 필요해요. 가족 공유 창에서 문자 권한과 받는 사람을 정해 주세요.")
            showShareHub = true
            return
        }
        if (target != null && known == null) {
            startContactShare(target, items, spoken)
            return
        }
        if (shareRecipients.isEmpty()) {
            if (screenReaderOn) {
                // 토크백에서는 이름을 말해 찾는 대신, 설정의 "연락처에서 골라 추가"로 등록하게 한다
                // 이동 안내를 설정 화면의 일반 안내로 덮어쓰지 않도록, 이 경로의 안내 문장을 그대로 넘긴다
                navigate(Screen.SETTINGS, guide = "받는 사람이 아직 없어요. 가족·지인 공유 설정입니다. 받는 사람을 추가할 수 있어요. 연락처에서 골라 추가해 주세요.")
                return
            }
            touchShare()
            speech.startDictation(
                promptText = "누구에게 보낼까요? 연락처에 저장된 이름을 말씀해 주세요.",
                onNoSpeech = { speak("대답을 듣지 못해서 문자를 보내지 않았어요."); finishShare() }
            ) { answer ->
                val name = extractShareTarget(answer) ?: answer.trim().trimEnd('.', '!', '?', ' ')
                    .removeSuffix("에게").removeSuffix("한테").removeSuffix("께").trim()
                if (name.isBlank()) {
                    speak("이름을 알아듣지 못해서 문자를 보내지 않았어요."); finishShare()
                } else {
                    startContactShare(name, items, spoken)
                }
            }
            return
        }
        val withPhoto = sharePhoto && items.any { !it.imagePath.isNullOrBlank() }
        val spoken = speakShareSummary(items) + if (withPhoto) ", 옷 사진도 함께 보냅니다" else ""
        if (screenReaderOn) {
            // 토크백을 쓰면 음성 대화 대신 버튼으로 고른다(앱이 말하지 않고, 토크백이 대화상자를 읽어 준다)
            shareConfirm = ShareConfirmState(items, spoken)
            return
        }
        val dialog = ShareDialog(shareRecipients, summary = spoken)
        handleShareStep(dialog, dialog.start(preselected = known), items)
    }

    // 권한 창에서 돌아오면, 코디 공유를 하다 요청한 경우에만 이어서 진행한다
    LaunchedEffect(smsPermissionSeq) {
        if (smsPermissionSeq == 0 || !shareAfterPermission) return@LaunchedEffect
        shareAfterPermission = false
        if (smsSender.hasPermission()) startShareFlow()
        else speak("문자 보내기 권한이 없어 보내지 못했어요. 설정의 가족 지인 공유에서 허용해 주세요.")
    }

    // 권한 창이 아예 뜨지 않는 경우(두 번 이상 거부했거나, 앱을 설치 파일로 직접 설치해 문자 권한이 제한된 경우)에는
    // 버튼을 눌러도 아무 반응이 없어 보인다. 이때는 말로 알리고 앱 정보 화면을 열어 직접 허용하게 한다
    LaunchedEffect(smsPermissionSeq) {
        if (smsPermissionSeq == 0) return@LaunchedEffect
        val status = smsPermission.status
        if (status.isGranted) return@LaunchedEffect
        if (status is PermissionStatus.Denied && !status.shouldShowRationale) {
            speak("문자 보내기 권한을 앱에서 바로 허용할 수 없어요. 앱 정보 화면을 열게요. 권한에서 문자를 허용해 주세요. 허용이 막혀 있으면 오른쪽 위 더보기 메뉴에서 제한된 설정 허용을 먼저 선택해 주세요.")
            runCatching {
                context.startActivity(
                    Intent(
                        android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        android.net.Uri.parse("package:${context.packageName}")
                    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }
        }
    }

    // AI 코디 추천이 끝나면(보낼 코디가 생기면) 가족에게 보낼지 이어서 묻는다. 공유하려고 시작한 경우에만
    LaunchedEffect(screen) {
        if (screen != Screen.OUTFIT_CONCEPT && screen != Screen.OUTFIT_RESULT) shareAfterOutfit = false
    }
    LaunchedEffect(shareAfterOutfit, screen, stylist.isGenerating, stylist.currentOutfitItems.size, isSpeaking) {
        if (!shareAfterOutfit || screen != Screen.OUTFIT_RESULT) return@LaunchedEffect
        if (stylist.isGenerating || stylist.llmResponse == null || stylist.currentOutfitItems.isEmpty()) return@LaunchedEffect
        if (isSpeaking) return@LaunchedEffect          // 추천 결과를 읽어 주는 동안은 기다린다
        delay(500)
        if (!shareAfterOutfit) return@LaunchedEffect
        shareAfterOutfit = false
        if (screenReaderOn) {
            // 토크백에서는 마이크를 저절로 켜지 않는다. 안내 글(배너)을 읽어 주고, 화면의 버튼으로 보내게 한다
            speak("코디가 준비됐어요. 가족에게 보내려면 화면 아래의 가족에게 문자로 보내 의견 받기 버튼을 눌러 주세요.")
        } else {
            speech.startDictation(
                promptText = "코디가 준비됐어요. 가족에게 문자로 보낼까요? 네 또는 아니요로 말씀해 주세요.",
                onNoSpeech = { speak("보내지 않았어요. 화면 아래의 버튼으로 언제든 보낼 수 있어요.") }
            ) { answer ->
                if (parseVoiceYesNo(answer) == true) startShareFlow()
                else speak("보내지 않았어요. 화면 아래의 버튼으로 언제든 보낼 수 있어요.")
            }
        }
    }

    fun readShareInbox() {
        val api = community
        if (api == null) {
            speak("서버에 연결되어 있지 않아요.")
            return
        }
        coroutineScope.launch {
            when (val r = api.shareInbox()) {
                is ApiResult.Ok -> {
                    shareInbox = r.value
                    speak(speakShareInbox(r.value))
                    if (r.value.newCount > 0) api.markShareSeen()
                }
                is ApiResult.Rejected -> speak(r.message)
                is ApiResult.Failed -> speak(r.message)
            }
        }
    }

    LaunchedEffect(Unit) {
        viewModel.shareRequests.collect { request ->
            when (request) {
                ShareVoiceRequest.SEND -> startShareFlow(speech.lastRecognizedText.value.orEmpty())
                ShareVoiceRequest.READ -> readShareInbox()
            }
        }
    }

    // 코디를 공유한 적이 있으면 앱을 켤 때 새 의견이 왔는지 확인한다(푸시 알림 대신). 공유한 적 없는 사람은 서버를 부르지 않는다
    var lastShareCheckAtMs by remember { mutableStateOf(0L) }
    LaunchedEffect(showMain, showSplash, resumed, community) {
        if (!showMain || showSplash || !resumed) return@LaunchedEffect
        val api = community ?: return@LaunchedEffect
        if (!appPrefs.getBoolean(KEY_SHARE_EVER, false)) return@LaunchedEffect
        val now = System.currentTimeMillis()
        if (now - lastShareCheckAtMs < 60_000L) return@LaunchedEffect
        lastShareCheckAtMs = now
        delay(4_000L) // 커뮤니티 새 댓글 안내와 겹치지 않게 잠시 기다린다
        val r = api.shareInbox()
        if (r is ApiResult.Ok && r.value.newCount > 0) {
            shareInbox = r.value
            speak("코디 공유에 새 의견이 ${r.value.newCount}개 도착했어요. 받은 의견 읽어 줘, 라고 말하면 읽어 드려요.")
        }
    }

    var voicePostSeq by remember { mutableIntStateOf(0) }
    var postingVoicePost by remember { mutableStateOf(false) }
    var pendingCommunityVoiceDraft by remember { mutableStateOf<CommunityVoiceDraft?>(null) }
    var voiceSubmitSeq by remember { mutableIntStateOf(0) }   // 음성 "네"로 글쓰기 창의 등록하기를 누른다
    var externalPenaltyAlert by remember { mutableStateOf<CommunityPenaltyStore.StrikeOutcome?>(null) }

    // 상황 선택 화면의 음성 조작: "데이트로 골라줘"는 카드 선택, "선택 완료"는 추천받기
    LaunchedEffect(Unit) {
        viewModel.conceptVoice.collect { action ->
            when (action) {
                is com.jeoninhighschool.vstyle.ai.ConceptVoice.Select -> {
                    concept = action.name
                    viewModel.updateStylistInputs(viewModel.stylistUiState.value.weatherInput, action.name)
                    speak("${action.name} 상황을 선택했어요. 이대로 추천받으려면 선택 완료라고 말씀해 주세요.")
                }
                com.jeoninhighschool.vstyle.ai.ConceptVoice.Proceed -> {
                    viewModel.updateStylistInputs(viewModel.stylistUiState.value.weatherInput, concept)
                    viewModel.requestOnDeviceLlmRecommendation()
                    screen = Screen.OUTFIT_RESULT
                }
            }
        }
    }

    // 음성 명령이 요청한 화면 이동 (홈에서 쓰는 "음성으로 시작하기"와 다른 화면의 음성 버튼은 같은 SpeechManager를 쓴다)
    LaunchedEffect(Unit) {
        viewModel.tabRequests.collect { request ->
            when (request) {
                MainViewModel.SCREEN_OUTFIT_RESULT -> screen = Screen.OUTFIT_RESULT
                MainViewModel.SCREEN_HOME -> navigate(Screen.HOME)
                MainViewModel.SCREEN_COMMUNITY -> navigate(Screen.COMMUNITY)
                MainViewModel.SCREEN_SETTINGS -> navigate(Screen.SETTINGS)
                else -> screen = tabToScreen(request)
            }
        }
    }

    // "헤이 스타일" + "내일 데이트 때 입을 옷 커뮤니티에서 추천 받아줘" 같은 음성 게시글 등록 처리
    // 1) 명령만 있고 내용이 없으면("커뮤니티에 글 올려줘") 호출어 없이 바로 내용을 받아쓴다
    // 2) 글쓰기 창을 채운 뒤 음성 안내가 켜져 있으면 "이대로 등록할까요?"를 묻고 대답으로 등록까지 마친다
    // 예/아니요를 묻고 대답을 받는다. 대답을 알아듣지 못하면(짧은 대답은 인식이 자주 틀린다) 바로 포기하지 않고 [retriesLeft]번 더 묻는다
    fun askYesNoByVoice(prompt: String, retriesLeft: Int, onYes: () -> Unit, onNo: () -> Unit, onGiveUp: () -> Unit) {
        speech.startDictation(promptText = prompt) { answer ->
            when (parseVoiceYesNo(answer)) {
                true -> onYes()
                false -> onNo()
                null -> if (retriesLeft > 0) {
                    askYesNoByVoice("잘 못 들었어요. 네 또는 아니요로 말씀해 주세요.", retriesLeft - 1, onYes, onNo, onGiveUp)
                } else {
                    onGiveUp()
                }
            }
        }
    }

    fun askToSubmitByVoice(prompt: String, retriesLeft: Int) = askYesNoByVoice(
        prompt, retriesLeft,
        onYes = { voiceSubmitSeq++ },
        onNo = { speak("등록하지 않았습니다. 내용을 고친 뒤 등록하기 버튼을 눌러 주세요.") },
        onGiveUp = { speak("대답을 알아듣지 못했습니다. 내용을 확인한 뒤 등록하기 버튼을 눌러 주세요.") }
    )

    fun fillCommunityVoiceDraft(draft: VoiceCommunityPostDraft) {
        if (postingVoicePost) {
            speak("이미 커뮤니티에 글을 준비하고 있습니다. 잠시만 기다려 주세요.")
            return
        }
        postingVoicePost = true
        coroutineScope.launch {
            try {
                val currentPenaltyStatus = viewModel.communityPenaltyStore.status()
                if (currentPenaltyStatus.isRestricted()) {
                    screen = Screen.COMMUNITY
                    return@launch
                }
                val profanityPenalty = withContext(Dispatchers.Default) {
                    viewModel.currentProfanityFilter().penalty(draft.content)
                }
                if (profanityPenalty > 0f) {
                    val outcome = viewModel.communityPenaltyStore.recordStrike(profanityPenalty)
                    launch { community?.reportStrike(profanityPenalty) }
                    speak(outcome.speechMessage())
                    if (outcome.triggeredRestriction) {
                        screen = Screen.COMMUNITY
                    } else {
                        externalPenaltyAlert = outcome
                    }
                    return@launch
                }
                val isToxic = withContext(Dispatchers.Default) {
                    viewModel.isToxicText(draft.content)
                }
                if (isToxic) {
                    speak("부적절한 표현이 있어 커뮤니티에 올리지 않았습니다. 다른 말로 바꿔 말씀해 주세요.")
                    return@launch
                }
                var pollA: String? = draft.pollA?.trim()?.take(120)
                var pollB: String? = draft.pollB?.trim()?.take(120)
                if ((pollA.isNullOrBlank() || pollB.isNullOrBlank()) && draft.wantsRecommendation) {
                    val options = viewModel.suggestOutfitsForCommunity(draft.situation)
                    if (options.size >= 2) {
                        val candA = options[0].summary.trim().take(120)
                        val candB = options[1].summary.trim().take(120)
                        val pollSafe = candA.isNotBlank() && candB.isNotBlank() && withContext(Dispatchers.Default) {
                            val filter = viewModel.currentProfanityFilter()
                            !filter.isProfane(candA) && !viewModel.isToxicText(candA) &&
                                !filter.isProfane(candB) && !viewModel.isToxicText(candB)
                        }
                        if (pollSafe) {
                            pollA = candA
                            pollB = candB
                        }
                    }
                } else if (!pollA.isNullOrBlank() && !pollB.isNullOrBlank()) {
                    val checkA: String = pollA
                    val checkB: String = pollB
                    val pollSafe = withContext(Dispatchers.Default) {
                        val filter = viewModel.currentProfanityFilter()
                        !filter.isProfane(checkA) && !viewModel.isToxicText(checkA) &&
                            !filter.isProfane(checkB) && !viewModel.isToxicText(checkB)
                    }
                    if (!pollSafe) {
                        pollA = null
                        pollB = null
                    }
                }
                pendingCommunityVoiceDraft = CommunityVoiceDraft(
                    content = draft.content,
                    situation = draft.situation,
                    pollA = pollA,
                    pollB = pollB
                )
                voicePostSeq++
                screen = Screen.COMMUNITY
                val sitPrefix = draft.situation?.let { "$it 상황으로 " } ?: ""
                val pollNote = if (!pollA.isNullOrBlank() && !pollB.isNullOrBlank()) {
                    " 투표 후보 1번 ${pollA}, 2번 ${pollB}도 채웠습니다."
                } else ""
                val filled = "${sitPrefix}커뮤니티 글쓰기 창에 내용을 채웠습니다. 내용은 ${draft.content.take(80)}.$pollNote"
                if (!settings.voiceGuide) {
                    speak("$filled 확인 후 등록하기 버튼을 눌러 주세요.")
                    return@launch
                }
                askToSubmitByVoice("$filled 이대로 등록할까요? 네 또는 아니요로 말씀해 주세요.", retriesLeft = 1)
            } finally {
                postingVoicePost = false
            }
        }
    }

    // 커뮤니티 글 내용은 정확도가 중요해서, 방금 말한 음성을 시스템(구글) 인식기로 한 번 더 판단한다.
    // 명령 자체는 SenseVoice가 이미 알아들었으므로 기다리지 않고, 글 내용만 몇 초 기다린다. 실패하거나 늦으면 null이라 SenseVoice 결과를 쓴다.
    suspend fun refineWithSystemStt(accept: (String) -> Boolean): String? =
        withTimeoutOrNull(9_000L) {
            suspendCancellableCoroutine<String?> { cont ->
                speech.refineLastUtterance(accept) { text -> if (cont.isActive) cont.resume(text) }
            }
        }

    LaunchedEffect(Unit) {
        viewModel.communityVoicePostRequests.collect { spoken ->
            val firstDraft = parseVoiceCommunityPost(spoken)
            val draft = if (firstDraft == null) null else {
                val refined = refineWithSystemStt {
                    parseVoiceCommand(it) == VoiceCommand.COMMUNITY_POST && parseVoiceCommunityPost(it) != null
                }
                (refined?.let { parseVoiceCommunityPost(it) }) ?: firstDraft
            }
            if (draft != null) {
                fillCommunityVoiceDraft(draft)
                return@collect
            }
            // 무엇을 올릴지 말하지 않았다. 호출어를 다시 부르지 않아도 되도록 곧바로 내용을 받아쓴다
            speech.startDictation(
                promptText = "어떤 내용으로 글을 올릴까요? 예를 들어, 내일 데이트 때 입을 옷 추천해 줘, 라고 말씀해 주세요."
            ) { content ->
                if (isVoiceCancel(content)) {
                    speak("커뮤니티 글쓰기를 취소했습니다.")
                    return@startDictation
                }
                coroutineScope.launch {
                    val refined = refineWithSystemStt { parseVoiceCommunityPost(it) != null }
                    val followUp = parseVoiceCommunityPost(refined ?: content)
                    if (followUp != null) {
                        fillCommunityVoiceDraft(followUp)
                    } else {
                        speak("글 내용을 알아듣지 못했습니다. 다시 한 번 헤이 스타일이라고 부른 뒤 말씀해 주세요.")
                    }
                }
            }
        }
    }

    // 화면 버튼의 뒤로 가기와 음성 명령("뒤로 가줘")이 같은 이동 규칙을 쓴다
    fun goBack() {
        when (screen) {
            Screen.SCAN -> navigate(Screen.CLOSET)
            Screen.OUTFIT_RESULT -> screen = Screen.OUTFIT_CONCEPT
            Screen.APPINFO, Screen.WAKE_TRAIN -> navigate(Screen.SETTINGS)
            else -> navigate(Screen.HOME)
        }
    }

    BackHandler(enabled = screen != Screen.HOME && showMain) { goBack() }

    // 음성 명령으로 앱 전체를 조작한다: 뒤로 가기, 음성 안내 켜기·끄기
    LaunchedEffect(Unit) {
        viewModel.appVoiceActions.collect { action ->
            when (action) {
                AppVoiceAction.BACK ->
                    if (!showMain) speak("먼저 AI 모듈 준비를 마쳐 주세요.")
                    else if (screen == Screen.HOME) speak("첫 화면이에요. 더 이상 뒤로 갈 곳이 없어요.")
                    else goBack()
                AppVoiceAction.GUIDE_ON -> setVoiceGuide(true)
                AppVoiceAction.GUIDE_OFF -> setVoiceGuide(false)
            }
        }
    }

    // 커뮤니티 음성 명령(좋아요·투표·댓글)은 커뮤니티 화면에서만 받는다
    LaunchedEffect(screen) { viewModel.communityScreenActive = screen == Screen.COMMUNITY }
    // 옷 인식 안내와 "등록할까요?" 질문은 카메라 화면이 열려 있는 동안에만 한다
    LaunchedEffect(screen, showMain) { viewModel.cameraScreenActive = showMain && screen == Screen.SCAN }
    LaunchedEffect(screen, showMain) { viewModel.conceptScreenActive = showMain && screen == Screen.OUTFIT_CONCEPT }

    val palette = settings.theme.palette
    val baseDensity = LocalDensity.current
    val scaledDensity = Density(baseDensity.density, baseDensity.fontScale * settings.fontSize.scale)



    CompositionLocalProvider(
        LocalDensity provides scaledDensity,
        LocalPalette provides palette
    ) {
        MaterialTheme(colorScheme = palette.toColorScheme()) {
            Box(modifier = Modifier.fillMaxSize()) {
                Scaffold(
                modifier = Modifier.fillMaxSize(),
                containerColor = palette.bg,
                topBar = {
                    Column {
                        val guideShown = effectiveVoiceGuide(settings.voiceGuide, screenReaderOn)
                        StatusRow(
                            guideShown, screenReaderOn,
                            onToggle = { setVoiceGuide(!settings.voiceGuide) },
                            // 배너를 숨기는 동안(앱이 말로 안내할 때)에도 방금 안내를 다시 들을 수 있게 한다
                            onReplay = if (showMain && guideShown && lastSpoken != null) ({ lastSpoken?.let(speak) }) else null
                        )
                        // 앱이 말로 안내하면 배너는 필요 없다. 음성 안내를 끄거나 토크백을 쓰면 글자(와 토크백)가 유일한 안내 통로라서 보여 준다
                        if (showMain && !guideShown) TtsBanner(lastSpoken, enabled = guideShown, showReplay = !screenReaderOn, onReplay = { lastSpoken?.let(speak) })
                    }
                },
                // 홈은 큰 카드로 이동하는 화면이라 하단 탭을 숨긴다(같은 버튼이 두 번 나오지 않게). 다른 화면에는 탭이 있다
                // 하단 탭이 홈에서 사라지고 다른 화면에서 나타날 때도 화면 전환과 같은 속도로 부드럽게 바뀐다
                bottomBar = {
                    AnimatedVisibility(
                        visible = showChrome && !(showMain && screen == Screen.HOME),
                        enter = fadeIn(tween(320, easing = FastOutSlowInEasing)) + expandVertically(tween(320, easing = FastOutSlowInEasing)),
                        exit = fadeOut(tween(240, easing = FastOutSlowInEasing)) + shrinkVertically(tween(240, easing = FastOutSlowInEasing))
                    ) { StyleBottomBar(screen, onSelect = ::navigate) }
                },
                floatingActionButton = {
                    // 음성 명령 버튼은 홈을 포함한 모든 화면에서 같은 모양과 자리에 둔다
                    if (showChrome) FloatingActionButton(
                        onClick = {
                            if (permissionsState.allPermissionsGranted) {
                                if (isListening) speech.stopListening() else speech.startListening()
                            } else {
                                permissionsState.launchMultiplePermissionRequest()
                            }
                        },
                        shape = CircleShape,
                        containerColor = if (isListening) Color.Red else Color(0xFF6200EE),
                        contentColor = Color.White,
                        elevation = FloatingActionButtonDefaults.elevation(8.dp),
                        modifier = Modifier.semantics {
                            contentDescription = if (isListening) "음성 인식 중 정지 버튼" else "음성 제어 시작 버튼"
                        }
                    ) {
                        Text(
                            text = if (isListening) "🎙️ 듣는중..." else "🎙️ 음성 명령",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 8.dp)
                        )
                    }
                }
            ) { innerPadding ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .background(palette.bg)
                ) {
                    if (permissionsState.allPermissionsGranted && !showMain) {
                        ModelSetupScreen(viewModel = viewModel)
                    } else if (!permissionsState.allPermissionsGranted) {
                        PermissionRequestContent(
                            onRequestPermission = { permissionsState.launchMultiplePermissionRequest() }
                        )
                    } else {
                        AnimatedContent(
                            targetState = screen,
                            transitionSpec = {
                                // 홈으로 돌아올 때는 반대 방향으로 밀려 들어와서, 들어가고 나오는 움직임이 짝이 맞는다
                                val dir = if (targetState == Screen.HOME) -1 else 1
                                (fadeIn(animationSpec = tween(320, easing = FastOutSlowInEasing)) + slideInHorizontally(
                                    animationSpec = tween(320, easing = FastOutSlowInEasing),
                                    initialOffsetX = { fullWidth -> (dir * fullWidth * 0.12f).toInt() }
                                )) togetherWith (fadeOut(animationSpec = tween(240, easing = FastOutSlowInEasing)) + slideOutHorizontally(
                                    animationSpec = tween(240, easing = FastOutSlowInEasing),
                                    targetOffsetX = { fullWidth -> (-dir * fullWidth * 0.12f).toInt() }
                                ))
                            },
                            label = "ScreenTransition"
                        ) { currentScreen ->
                            when (currentScreen) {
                            Screen.HOME -> HomeScreen(
                                settings = settings,
                                placeText = placeText,
                                weatherText = stylist.weatherInput,
                                weatherNote = weatherNote,
                                onSyncWeather = { viewModel.fetchAutoWeather() },
                                onNavigate = ::navigate,
                                onOpenShare = { showShareHub = true },
                                shareReady = smsSender.isSupported() && smsPermission.status.isGranted &&
                                    (shareRecipients.isNotEmpty() || contactsPermission.status.isGranted),
                                closetCount = closetItems.size
                            )

                            Screen.CLOSET -> ClosetScreen(
                                viewModel = viewModel,
                                onBack = { navigate(Screen.HOME) },
                                onRegister = { navigate(Screen.SCAN) },
                                onRecommendSelected = { navigate(Screen.OUTFIT_CONCEPT) },
                                community = community,
                                hasCameraPermission = permissionsState.allPermissionsGranted,
                                onRequestCameraPermission = { permissionsState.launchMultiplePermissionRequest() }
                            )

                            Screen.SCAN -> {
                                CameraScreen(viewModel = viewModel)
                                Surface(
                                    onClick = { navigate(Screen.CLOSET) },
                                    modifier = Modifier
                                        .align(Alignment.TopStart)
                                        .padding(12.dp),
                                    shape = RoundedCornerShape(16.dp),
                                    color = Color.Black.copy(alpha = 0.7f),
                                    contentColor = Color.White
                                ) {
                                    Text(
                                        "← 옷장",
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                        fontWeight = FontWeight.Black,
                                        fontSize = 14.sp
                                    )
                                }
                            }

                            Screen.OUTFIT_CONCEPT -> OutfitConceptScreen(
                                selected = concept,
                                weatherText = stylist.weatherInput,
                                selectedCount = selectedIds.size,
                                onSelect = {
                                    concept = it.name
                                    speak("${it.name} 상황을 선택하셨습니다. 하단 완료 버튼을 누르세요.")
                                },
                                onProceed = {
                                    viewModel.updateStylistInputs(stylist.weatherInput, concept)
                                    viewModel.requestOnDeviceLlmRecommendation()
                                    screen = Screen.OUTFIT_RESULT
                                },
                                onBack = { navigate(Screen.HOME) }
                            )

                            Screen.OUTFIT_RESULT -> {
                                var showFindCloth by remember { mutableStateOf(false) }
                                var shareDraft by remember { mutableStateOf<OutfitShareDraft?>(null) }
                                var shareCollage by remember { mutableStateOf<PreparedImage?>(null) }
                                var preparingCollage by remember { mutableStateOf(false) }
                                var sharingPost by remember { mutableStateOf(false) }
                                var shareError by remember { mutableStateOf<String?>(null) }

                                OutfitResultScreen(
                                    concept = stylist.situationInput,
                                    weatherText = stylist.weatherInput,
                                    stylist = stylist,
                                    onNext = viewModel::showNextOutfit,
                                    onRetry = viewModel::requestOnDeviceLlmRecommendation,
                                    onOpenCloset = { navigate(Screen.CLOSET) },
                                    onShareToFamily = { startShareFlow() },
                                    onFindClothes = {
                                        if (permissionsState.allPermissionsGranted) {
                                            showFindCloth = true
                                        } else {
                                            permissionsState.launchMultiplePermissionRequest()
                                        }
                                    },
                                    onShareToCommunity = {
                                        val draft = viewModel.buildOutfitShareDraft(stylist)
                                        if (draft != null) {
                                            shareDraft = draft
                                            shareCollage = null
                                            shareError = null
                                            val photoDesc = if (community != null && draft.photoCount > 0) {
                                                "내 옷 사진 ${draft.photoCount}장을 합친 이미지와 함께"
                                            } else {
                                                "사진 없이 글만"
                                            }
                                            speak("${draft.situation ?: "추천"} 코디, ${draft.outfitSummary}를 ${photoDesc} 커뮤니티에 올릴까요? 아래 올리기 버튼을 누르면 등록됩니다.")
                                            if (community != null && draft.photoCount > 0) {
                                                preparingCollage = true
                                                val targetItems = stylist.currentOutfitItems
                                                coroutineScope.launch {
                                                    val built = viewModel.prepareOutfitCollageImage(targetItems)
                                                    if (shareDraft === draft) {
                                                        shareCollage = built
                                                        preparingCollage = false
                                                    }
                                                }
                                            } else {
                                                preparingCollage = false
                                            }
                                        }
                                    },
                                    speak = speak,
                                    onBack = { screen = Screen.OUTFIT_CONCEPT }
                                )
                                if (showFindCloth) {
                                    FindClothDialog(
                                        items = stylist.currentOutfitItems,
                                        viewModel = viewModel,
                                        speak = speak,
                                        onDismiss = { showFindCloth = false }
                                    )
                                }
                                shareDraft?.let { draft ->
                                    OutfitShareConfirmDialog(
                                        draft = draft,
                                        collage = shareCollage,
                                        preparingCollage = preparingCollage,
                                        sharing = sharingPost,
                                        errorMessage = shareError,
                                        onConfirm = { finalText ->
                                            sharingPost = true
                                            shareError = null
                                            coroutineScope.launch {
                                                val currentPenaltyStatus = viewModel.communityPenaltyStore.status()
                                                if (currentPenaltyStatus.isRestricted()) {
                                                    sharingPost = false
                                                    val msg = "커뮤니티 이용 제한 상태입니다. ${currentPenaltyStatus.formatRestrictionUntil()}까지 이용할 수 없습니다."
                                                    shareError = msg
                                                    speak(msg)
                                                    return@launch
                                                }
                                                val profanityPenalty = withContext(Dispatchers.Default) {
                                                    val filter = viewModel.currentProfanityFilter()
                                                    maxOf(filter.penalty(finalText), filter.penalty(draft.outfitSummary))
                                                }
                                                if (profanityPenalty > 0f) {
                                                    sharingPost = false
                                                    val outcome = viewModel.communityPenaltyStore.recordStrike(profanityPenalty)
                                                    launch { community?.reportStrike(profanityPenalty) }
                                                    val msg = outcome.speechMessage()
                                                    shareError = msg
                                                    externalPenaltyAlert = outcome
                                                    speak(msg)
                                                    return@launch
                                                }
                                                val toxic = withContext(Dispatchers.Default) {
                                                    viewModel.isToxicText(finalText) || viewModel.isToxicText(draft.outfitSummary)
                                                }
                                                if (toxic) {
                                                    sharingPost = false
                                                    val msg = "부적절한 표현이 있어 올리지 않았습니다. 표현을 바꿔 주세요."
                                                    shareError = msg
                                                    speak(msg)
                                                    return@launch
                                                }
                                                val remote = community
                                                if (remote == null) {
                                                    posts.add(
                                                        0,
                                                        Post(
                                                            System.currentTimeMillis(), "my_style (나)", "나", finalText,
                                                            "🖼️", draft.outfitSummary, Color(0xFFF4F4F5), 0, emptyList(),
                                                            isMine = true, situation = draft.situation, outfitSummary = draft.outfitSummary
                                                        )
                                                    )
                                                    sharingPost = false
                                                    shareDraft = null
                                                    shareCollage = null
                                                    speak("내 코디가 커뮤니티에 등록되었습니다.")
                                                    return@launch
                                                }
                                                when (val r = remote.createPost(finalText, shareCollage?.bytes, draft.imageAlt, draft.situation, draft.outfitSummary)) {
                                                    is ApiResult.Ok -> {
                                                        posts.add(0, r.value.toPost())
                                                        sharingPost = false
                                                        shareDraft = null
                                                        shareCollage = null
                                                        speak("내 코디가 커뮤니티에 등록되었습니다.")
                                                    }
                                                    is ApiResult.Rejected -> {
                                                        sharingPost = false
                                                        shareError = r.message
                                                        speak(r.message)
                                                    }
                                                    is ApiResult.Failed -> {
                                                        sharingPost = false
                                                        shareError = r.message
                                                        speak(r.message)
                                                    }
                                                }
                                            }
                                        },
                                        onDismiss = {
                                            shareDraft = null
                                            shareCollage = null
                                            shareError = null
                                            speak("커뮤니티 공유를 취소했습니다.")
                                        }
                                    )
                                }
                            }

                            Screen.COMMUNITY -> CommunityScreen(
                                posts,
                                speak,
                                onBack = { navigate(Screen.HOME) },
                                remote = community,
                                profanityFilter = viewModel::currentProfanityFilter,
                                toxicCheck = viewModel::isToxicText,
                                suggestKindRewrite = viewModel::suggestKindRewrite,
                                inspectPhoto = viewModel::inspectPhoto,
                                isPostLiked = viewModel::isCommunityPostLiked,
                                onPostLikeChanged = viewModel::onCommunityPostLiked,
                                loadOutfitOptions = viewModel::suggestOutfitsForCommunity,
                                buildOutfitCollage = viewModel::prepareOutfitCollageImage,
                                onTryOutfit = { post ->
                                    viewModel.recommendFromCommunityPost(post)
                                    screen = Screen.OUTFIT_RESULT
                                },
                                voiceGuideEnabled = settings.voiceGuide,
                                voicePostSeq = voicePostSeq,
                                focusPostId = focusCommunityPostId,
                                onFocusPostConsumed = { focusCommunityPostId = null },
                                onMyPostCommentsSeen = { ids -> seenCommentStore.markSeen(ids) },
                                refreshSeq = communityRefreshSeq,
                                pendingVoiceDraft = pendingCommunityVoiceDraft,
                                onVoiceDraftConsumed = { pendingCommunityVoiceDraft = null },
                                voiceSubmitSeq = voiceSubmitSeq,
                                onVoiceDictate = { onResult -> speech.startDictation(onResult = onResult) },
                                isVoiceListening = isListening,
                                voiceActions = viewModel.communityVoiceActions,
                                penaltyStore = viewModel.communityPenaltyStore,
                                onVoiceComment = { onResult ->
                                    // 댓글 내용을 받아쓰고, 음성 안내가 켜져 있으면 읽어 주며 등록 여부를 묻는다. 잘못 인식된 댓글이 바로 올라가지 않게 한다
                                    speech.startDictation(promptText = "댓글 내용을 말씀해 주세요.") { heard ->
                                        if (isVoiceCancel(heard)) {
                                            speak("댓글 작성을 취소했습니다.")
                                            return@startDictation
                                        }
                                        coroutineScope.launch {
                                            val text = (refineWithSystemStt { it.isNotBlank() } ?: heard).trim()
                                            if (!settings.voiceGuide) {
                                                onResult(text)
                                            } else {
                                                askYesNoByVoice(
                                                    "댓글 내용은 $text 입니다. 등록할까요? 네 또는 아니요로 말씀해 주세요.", 1,
                                                    onYes = { onResult(text) },
                                                    onNo = { speak("댓글을 등록하지 않았습니다.") },
                                                    onGiveUp = { speak("대답을 알아듣지 못해 댓글을 등록하지 않았습니다.") }
                                                )
                                            }
                                        }
                                    }
                                }
                            )

                            Screen.SETTINGS -> SettingsScreen(
                                settings = settings,
                                placeText = placeText,
                                nickname = myNickname,
                                applySpeed = speech::setSpeechRate,
                                onVoiceGuideChange = ::setVoiceGuide,
                                wakeEnabled = settings.wakeWord,
                                onWakeChange = ::setWakeWord,
                                speak = speak,
                                onOpenAppInfo = { navigate(Screen.APPINFO) },
                                onOpenWakeTraining = {
                                    coroutineScope.launch {
                                        val r = community?.voiceCounts()
                                        if (r is ApiResult.Ok && !r.value.canUpload) {
                                            val msg = r.value.limitMessage ?: "오늘 참여할 수 있는 녹음 한도에 도달했습니다. 내일 다시 참여해 주세요!"
                                            speak(msg)
                                        } else {
                                            screen = Screen.WAKE_TRAIN
                                        }
                                    }
                                },
                                onBack = { navigate(Screen.HOME) },
                                community = community,
                                ttsDownload = ttsDownload,
                                onNeuralTtsChange = ::setNeuralTts,
                                onDownloadNeuralTts = viewModel::downloadNeuralTts,
                                onCancelNeuralTtsDownload = viewModel::cancelNeuralTtsDownload,
                                onExportCloset = viewModel::exportClosetBackup,
                                onImportCloset = viewModel::importClosetBackup,
                                shareRecipients = shareRecipients,
                                smsSupported = smsSender.isSupported(),
                                smsGranted = smsPermission.status.isGranted,
                                onRequestSmsPermission = { smsPermission.launchPermissionRequest() },
                                onAddRecipient = { n, num ->
                                    if (shareRecipients.size >= MAX_SHARE_RECIPIENTS) false
                                    else recipientStore.add(n, num).also { if (it) shareRecipients = recipientStore.load() }
                                },
                                onRemoveRecipient = { r ->
                                    recipientStore.remove(r.number)
                                    shareRecipients = recipientStore.load()
                                },
                                screenReaderOn = screenReaderOn,
                                volumeKeys = volumeKeys,
                                onVolumeKeysChange = { on ->
                                    volumeKeys = on
                                    appPrefs.edit().putBoolean(KEY_VOLUME_KEYS, on).apply()
                                },
                                sharePhoto = sharePhoto,
                                onSharePhotoChange = { on ->
                                    sharePhoto = on
                                    appPrefs.edit().putBoolean(KEY_SHARE_PHOTO, on).apply()
                                }
                            )

                            Screen.APPINFO -> AppInfoScreen(viewModel = viewModel, onBack = { navigate(Screen.SETTINGS) })

                            Screen.WAKE_TRAIN -> WakeWordTrainingScreen(
                                api = community,
                                speech = speech,
                                setMicBusy = wake::setMicBusy,
                                onBack = { navigate(Screen.SETTINGS) }
                            )
                        }
                    }
                    }

                    if (showMain) {
                        ResourceBanner(
                            viewModel = viewModel,
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .padding(top = 12.dp)
                        )
                    }
                    if (showMain && !showSplash) {
                        if (showNeedOutfit) {
                            LaunchedEffect(Unit) { speak(SHARE_NEED_OUTFIT_MESSAGE) }
                            ShareNeedOutfitDialog(
                                onGo = {
                                    showNeedOutfit = false
                                    shareAfterOutfit = true
                                    navigate(Screen.OUTFIT_CONCEPT)
                                },
                                onDismiss = { showNeedOutfit = false },
                                // 앱이 말로 읽어 주면 다 읽은 뒤 6초. 화면 읽기 프로그램은 언제 읽기를 끝냈는지 앱이 알 수 없으므로,
                                // 글자 수로 읽는 시간을 넉넉히 어림하고(1초에 약 6글자) 8초를 더 기다린다. 버튼을 찾아 누르는 것보다 낫다
                                autoGoSeconds = if (screenReaderOn) (SHARE_NEED_OUTFIT_MESSAGE.length + 13) / 6 + 8 else 6,
                                isSpeaking = isSpeaking
                            )
                        }
                        if (showShareHub) {
                            ShareHubDialog(
                                smsSupported = smsSender.isSupported(),
                                smsGranted = smsPermission.status.isGranted,
                                contactsGranted = contactsPermission.status.isGranted,
                                recipientCount = shareRecipients.size,
                                hasOutfit = stylist.currentOutfitItems.isNotEmpty(),
                                onGoRecommend = { showNeedOutfit = true },
                                onRequestSms = { smsPermission.launchPermissionRequest() },
                                onRequestContacts = { contactsPermission.launchPermissionRequest() },
                                onSend = { startShareFlow() },
                                onReadInbox = { readShareInbox() },
                                onOpenSettings = { navigate(Screen.SETTINGS) },
                                onDismiss = { showShareHub = false }
                            )
                        }
                        shareConfirm?.let { c ->
                            ShareConfirmDialog(
                                summary = c.summary,
                                recipients = c.recipients ?: shareRecipients,
                                onSend = { r ->
                                    shareConfirm = null
                                    touchShare()
                                    rememberRecipient(r)
                                    sendOutfitByText(r, c.items)
                                },
                                onDismiss = {
                                    shareConfirm = null
                                    speak("문자를 보내지 않았어요.")
                                }
                            )
                        }
                        shareInbox?.let { inbox ->
                            val api = community
                            fun refreshInbox() {
                                if (api == null) return
                                coroutineScope.launch {
                                    val r = api.shareInbox()
                                    if (r is ApiResult.Ok) shareInbox = r.value
                                }
                            }
                            ShareInboxDialog(
                                inbox = inbox,
                                onReadAloud = { speak(speakShareInbox(inbox)) },
                                onHide = { commentId ->
                                    coroutineScope.launch {
                                        api?.hideShareComment(commentId)
                                        refreshInbox()
                                    }
                                },
                                onRevoke = { shareId ->
                                    coroutineScope.launch {
                                        api?.revokeShare(shareId)
                                        speak("공유 링크를 닫았어요. 더는 의견을 받지 않아요.")
                                        refreshInbox()
                                    }
                                },
                                onDismiss = {
                                    shareInbox = null
                                    coroutineScope.launch { api?.markShareSeen() }
                                }
                            )
                        }
                        externalPenaltyAlert?.let { outcome ->
                            if (outcome.triggeredRestriction) {
                                CommunityRestrictedDialog(
                                    status = outcome.status,
                                    onConfirmExit = {
                                        externalPenaltyAlert = null
                                        if (screen == Screen.COMMUNITY) navigate(Screen.HOME)
                                    }
                                )
                            } else {
                                CommunityStrikeStatusDialog(
                                    status = outcome.status,
                                    addedPenalty = outcome.addedPenalty,
                                    onDismiss = { externalPenaltyAlert = null }
                                )
                            }
                        }
                        unreadCommentAlert?.let { summary ->
                            fun acknowledge() {
                                seenCommentStore.markSeen(summary.items.map { it.commentId })
                                unreadCommentAlert = null
                            }
                            NewCommentAlertDialog(
                                summary = summary,
                                isSpeaking = isSpeaking,
                                onGoToCommunity = {
                                    acknowledge()
                                    focusCommunityPostId = summary.primaryPostId
                                    if (screen == Screen.COMMUNITY) {
                                        communityRefreshSeq++
                                    } else {
                                        screen = Screen.COMMUNITY
                                    }
                                    speak("${summary.items.first().author} 님 댓글이 달린 글로 이동했습니다.")
                                },
                                onDismiss = {
                                    acknowledge()
                                    speak("새 댓글 알림을 닫았습니다.")
                                },
                                onAutoDismiss = { acknowledge() }
                            )
                        }
                    }
                }
            }

            // 스플래시 화면: 메인 화면 위에 겹쳐서 부드럽게 페이드 아웃/스케일 아웃
            AnimatedVisibility(
                visible = showSplash,
                enter = EnterTransition.None,
                exit = fadeOut(animationSpec = tween(600, easing = FastOutSlowInEasing)) +
                        scaleOut(targetScale = 1.05f, animationSpec = tween(600, easing = FastOutSlowInEasing))
            ) {
                val splashUpdate by viewModel.splashUpdateState.collectAsStateWithLifecycle()
                SplashScreen(
                    updateState = splashUpdate,
                    onSplashFinished = { showSplash = false },
                    isDarkTheme = palette.isDark
                )
            }
        }
    }
}
}

/** index.html의 상태 줄: 왼쪽에 현재 시각, 오른쪽에 음성 안내 상태 */
@Composable
private fun StatusRow(voiceGuide: Boolean, screenReader: Boolean, onToggle: () -> Unit, onReplay: (() -> Unit)? = null) {
    val p = LocalPalette.current
    var time by remember { mutableStateOf(currentTimeText()) }
    LaunchedEffect(Unit) {
        while (true) {
            time = currentTimeText()
            delay(60_000L - System.currentTimeMillis() % 60_000L)
        }
    }
    Column(
        modifier = Modifier
            .background(p.card)
            .windowInsetsPadding(WindowInsets.displayCutout)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .padding(horizontal = 24.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(time, fontSize = 13.sp, fontWeight = FontWeight.Black, color = p.textMain, maxLines = 1)
            if (onReplay != null) {
                Text(
                    "🔊 다시 듣기",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Black,
                    color = Color(0xFF0284C7),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clickable(role = Role.Button, onClick = onReplay)
                        .semantics { contentDescription = "방금 안내 다시 듣기" }
                        .padding(vertical = 8.dp)
                )
            }
            Text(
                when {
                    screenReader -> "🔇 앱 음성 OFF · 토크백 사용 중"
                    voiceGuide -> "🔈 음성 안내 ON"
                    else -> "🔇 음성 안내 OFF"
                },
                fontSize = 13.sp,
                fontWeight = FontWeight.Black,
                color = if (voiceGuide) p.textMain else p.textSub,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .clickable(role = Role.Switch, onClick = onToggle)
                    .semantics {
                        contentDescription = "음성 안내"
                        stateDescription = when {
                            screenReader -> "토크백이 켜져 있어 꺼짐"
                            voiceGuide -> "켜짐"
                            else -> "꺼짐"
                        }
                    }
                    .padding(vertical = 8.dp)
            )
        }
        HorizontalDivider(color = p.border)
    }
}

private fun currentTimeText(): String =
    SimpleDateFormat("HH:mm", Locale.KOREA).format(Date())

/** 상단 음성 안내 배너: 마지막으로 읽어 준 문장을 보여 주고, 스피커 버튼으로 다시 듣기 */
@Composable
private fun TtsBanner(text: String?, enabled: Boolean, showReplay: Boolean, onReplay: () -> Unit) {
    val p = LocalPalette.current
    val context = LocalContext.current
    Surface(
        color = if (p.isDark) Color(0xFF1E293B) else Color(0xFF0F172A),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // 토크백을 쓸 때는 "다시 듣기" 버튼이 필요 없다(앱이 말하지 않는다). 배너 글자를 토크백으로 다시 읽으면 된다
            if (showReplay) Surface(
                onClick = {
                    VStyleHaptics.btnPressDown(context)
                    onReplay()
                },
                shape = CircleShape,
                color = if (enabled) Color(0xFF38BDF8) else Color(0xFF64748B),
                contentColor = Color.White,
                modifier = Modifier
                    .size(36.dp)
                    .semantics { contentDescription = if (enabled) "방금 안내 다시 듣기" else "음성 안내가 꺼져 있습니다. 방금 안내 다시 듣기" }
            ) {
                Box(contentAlignment = Alignment.Center, modifier = Modifier.clearAndSetSemantics {}) {
                    Text(if (enabled) "🔊" else "🔇", fontSize = 15.sp)
                }
            }
            if (showReplay) Spacer(Modifier.width(10.dp))
            // 네 줄까지는 그대로 다 보여 주고, 그보다 긴 안내만 잘려 보이므로, 눌러서 전체를 펼친다(긴 안내는 이 안에서 스크롤). 새 안내가 오면 다시 접힌다.
            // 화면 읽기 기능은 보이는 줄 수와 상관없이 전체 문장을 읽는다
            var expanded by remember(text) { mutableStateOf(false) }
            var overflowing by remember(text) { mutableStateOf(false) }
            Column(
                modifier = Modifier
                    .weight(1f)
                    // 새 안내는 SpeechManager가 접근성 알림으로 직접 읽게 하므로, 여기서 liveRegion을 또 쓰면 두 번 읽힌다
                    .then(
                        if (overflowing || expanded) Modifier.clickable(
                            onClickLabel = if (expanded) "안내 접기" else "안내 전체 보기"
                        ) { expanded = !expanded } else Modifier
                    )
                    .animateContentSize()
            ) {
                Text(
                    text ?: "오른쪽 아래의 음성 명령 버튼을 누르고 말씀하세요.",
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = if (expanded) Int.MAX_VALUE else 4,
                    overflow = TextOverflow.Ellipsis,
                    onTextLayout = { if (!expanded) overflowing = it.hasVisualOverflow },
                    modifier = if (expanded) Modifier.heightIn(max = 220.dp).verticalScroll(rememberScrollState()) else Modifier
                )
                if (overflowing || expanded) {
                    Text(
                        if (expanded) "▲ 접기" else "▼ 전체 보기",
                        color = Color(0xFF7DD3FC),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.clearAndSetSemantics {}
                    )
                }
            }
        }
    }
}

@Composable
private fun StyleBottomBar(current: Screen, onSelect: (Screen) -> Unit) {
    val p = LocalPalette.current
    val tabs = listOf(
        Triple(Screen.HOME, "🏠", "홈"),
        Triple(Screen.CLOSET, "👕", "옷장"),
        Triple(Screen.OUTFIT_CONCEPT, "✨", "AI 코디"),
        Triple(Screen.COMMUNITY, "💬", "커뮤니티"),
        Triple(Screen.SETTINGS, "⚙️", "설정")
    )
    val activeKey = when (current) {
        Screen.SCAN -> Screen.CLOSET
        Screen.OUTFIT_RESULT -> Screen.OUTFIT_CONCEPT
        Screen.APPINFO, Screen.WAKE_TRAIN -> Screen.SETTINGS
        else -> current
    }
    val activePillColor = if (p.isDark) Color(0xFF334155) else Color(0xFFE0F2FE)
    val context = LocalContext.current
    NavigationBar(containerColor = p.card, contentColor = p.textMain) {
        tabs.forEach { (target, emoji, label) ->
            val isSelected = activeKey == target
            NavigationBarItem(
                selected = isSelected,
                onClick = {
                    if (!isSelected) VStyleHaptics.tabSelect(context)
                    onSelect(target)
                },
                icon = { Text(emoji, fontSize = 22.sp, modifier = Modifier.clearAndSetSemantics {}) },
                label = {
                    Text(
                        label,
                        fontSize = 12.5.sp,
                        fontWeight = if (isSelected) FontWeight.Black else FontWeight.Bold,
                        maxLines = 1
                    )
                },
                modifier = Modifier.semantics { contentDescription = "$label 탭" },
                colors = NavigationBarItemDefaults.colors(
                    selectedIconColor = Color.Unspecified,
                    unselectedIconColor = Color.Unspecified,
                    selectedTextColor = if (p.isDark) Color(0xFF38BDF8) else Color(0xFF0284C7),
                    unselectedTextColor = p.textSub,
                    indicatorColor = activePillColor
                )
            )
        }
    }
}

@Composable
fun PermissionRequestContent(
    onRequestPermission: () -> Unit
) {
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text(
                text = "✨ 시각/음성 접근성을 위해 카메라 및 마이크 권한이 필요합니다.",
                style = MaterialTheme.typography.bodyLarge
            )
            Button(onClick = onRequestPermission) {
                Text("카메라 및 마이크 권한 허용")
            }
        }
    }
}
