package com.jeoninhighschool.vstyle.ui

import android.app.Application
import android.content.Intent
import android.net.Uri
import com.jeoninhighschool.vstyle.ai.ColorFusion
import com.jeoninhighschool.vstyle.ai.OnDeviceAiAnalyzer
import android.content.Context
import android.net.ConnectivityManager
import android.util.Log
import android.graphics.Bitmap
import androidx.camera.core.CameraSelector
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.jeoninhighschool.vstyle.ai.AiAnalysisMode
import com.jeoninhighschool.vstyle.ai.CaptureCoach
import com.jeoninhighschool.vstyle.ai.CaptureGuide
import com.jeoninhighschool.vstyle.ai.CaptureHint
import com.jeoninhighschool.vstyle.ai.FrameBox
import com.jeoninhighschool.vstyle.ai.AiAnalysisResult
import com.jeoninhighschool.vstyle.ai.ClipResources
import com.jeoninhighschool.vstyle.ai.ClipTagger
import com.jeoninhighschool.vstyle.ai.DownloadEta
import com.jeoninhighschool.vstyle.ai.ClosetFilter
import com.jeoninhighschool.vstyle.ai.ClosetQueryParser
import com.jeoninhighschool.vstyle.ai.ClothingProfile
import com.jeoninhighschool.vstyle.ai.DetectedFashionItem
import com.jeoninhighschool.vstyle.BuildConfig
import com.jeoninhighschool.vstyle.ai.FashionRules
import com.jeoninhighschool.vstyle.ai.FashionRulesRepository
import com.jeoninhighschool.vstyle.ai.GarmentMatcher
import com.jeoninhighschool.vstyle.community.ImageCheckModel
import com.jeoninhighschool.vstyle.community.ImageCheckRepository
import com.jeoninhighschool.vstyle.community.PhotoCheck
import com.jeoninhighschool.vstyle.community.PhotoDescriber
import com.jeoninhighschool.vstyle.community.PhotoInspection
import com.jeoninhighschool.vstyle.community.ProfanityFilter
import com.jeoninhighschool.vstyle.community.ProfanityRepository
import com.jeoninhighschool.vstyle.community.CommunityPenaltyStore
import com.jeoninhighschool.vstyle.community.ToxicClassifier
import com.jeoninhighschool.vstyle.community.ToxicTextCheck
import com.jeoninhighschool.vstyle.ai.ResourceManifest
import com.jeoninhighschool.vstyle.ai.ResourceStatus
import com.jeoninhighschool.vstyle.ai.ResourceStore
import com.jeoninhighschool.vstyle.ai.ResourceUpdater
import com.jeoninhighschool.vstyle.ai.SharedPrefsKeyValueStore
import com.jeoninhighschool.vstyle.ai.FrameVerdict
import com.jeoninhighschool.vstyle.ai.ItemGuess
import com.jeoninhighschool.vstyle.ai.MainItem
import com.jeoninhighschool.vstyle.ai.FashionDetailDescription
import com.jeoninhighschool.vstyle.ai.FreeFormVoiceAction
import com.jeoninhighschool.vstyle.data.ClosetBackup
import com.jeoninhighschool.vstyle.data.ClosetStorage
import com.jeoninhighschool.vstyle.ai.LlmStylistRequest
import com.jeoninhighschool.vstyle.ai.LlmStylistResponse
import com.jeoninhighschool.vstyle.ai.OnDeviceLlmEngine
import com.jeoninhighschool.vstyle.ai.OutfitPlan
import com.jeoninhighschool.vstyle.ai.OutfitPlanner
import com.jeoninhighschool.vstyle.ai.CommunityPreferenceRepository
import com.jeoninhighschool.vstyle.ai.StylePreferences
import com.jeoninhighschool.vstyle.ai.StyleSignalExtractor
import com.jeoninhighschool.vstyle.ai.StylistSpeechSlots
import com.jeoninhighschool.vstyle.ai.StylistUtteranceParser
import com.jeoninhighschool.vstyle.community.ImagePrep
import com.jeoninhighschool.vstyle.community.PreparedImage
import com.jeoninhighschool.vstyle.data.AppDatabase
import com.jeoninhighschool.vstyle.data.ClothingItem
import com.jeoninhighschool.vstyle.speech.AppVoiceAction
import com.jeoninhighschool.vstyle.speech.CommunityVoiceAction
import com.jeoninhighschool.vstyle.speech.ShareVoiceRequest
import com.jeoninhighschool.vstyle.speech.SherpaOnnxSttEngine
import com.jeoninhighschool.vstyle.speech.SpeechManager
import com.jeoninhighschool.vstyle.speech.SupertonicTtsEngine
import com.jeoninhighschool.vstyle.speech.WakeWordClassifier
import com.jeoninhighschool.vstyle.speech.WakeWordController
import com.jeoninhighschool.vstyle.speech.WakeWordModelRepository
import com.jeoninhighschool.vstyle.speech.VoiceCommand
import com.jeoninhighschool.vstyle.speech.parseVoiceYesNo
import com.jeoninhighschool.vstyle.speech.parseVoteChoice
import com.jeoninhighschool.vstyle.tag.NfcTagManager
import com.jeoninhighschool.vstyle.tag.NfcWriteResult
import com.jeoninhighschool.vstyle.weather.LocationHelper
import com.jeoninhighschool.vstyle.weather.WEATHER_UNAVAILABLE
import com.jeoninhighschool.vstyle.community.ApiResult
import com.jeoninhighschool.vstyle.community.CommunityApi
import com.jeoninhighschool.vstyle.community.RemoteWeather
import com.jeoninhighschool.vstyle.weather.WeatherManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.Locale

data class CameraUiState(
    val lensFacing: Int = CameraSelector.LENS_FACING_BACK,
    val aiMode: AiAnalysisMode = AiAnalysisMode.FASHION_DETECTION,
    val isLiveAnalysisEnabled: Boolean = true,
    val aiResult: AiAnalysisResult? = null,
    val saveSuccessMessage: String? = null,
    val pendingItem: ItemGuess? = null,  // YOLO가 옷을 못 찾았을 때 CLIP이 판정한 신발/가방/모자
    val guideHint: String? = null        // 촬영 안내("조금 더 가까이 가 주세요." 등). 좋은 상태이거나 옷이 없으면 null
)

data class StylistUiState(
    val weatherInput: String = "날씨를 불러오는 중...",
    val situationInput: String = "일상 데일리 룩",
    val isGenerating: Boolean = false,
    val isDownloadingModel: Boolean = false,
    val downloadProgressPercent: Int = 0,
    val downloadStatusMessage: String? = null,
    val llmResponse: LlmStylistResponse? = null,
    val outfitPosition: String? = null,      // 예: "1 / 3"
    val canShowNextOutfit: Boolean = false,
    val currentOutfitItems: List<ClothingItem> = emptyList()
)

enum class ModelSetupPhase { CHECKING, PROMPT, DOWNLOADING, FAILED, DONE }

/** 앱을 처음 켰을 때 AI 모듈(Gemma)을 준비하는 화면의 상태. [phase]가 DONE이면 메인으로 들어간다. */
data class ModelSetupState(
    val phase: ModelSetupPhase = ModelSetupPhase.CHECKING,
    val progressPercent: Int = 0,
    val step: Int = 0,                       // 지금 받는 묶음 번호 (1부터)
    val stepCount: Int = 0,
    val remainingText: String? = null,       // "00:12:34", 아직 모르면 null
    val sizeText: String = "",
    val message: String? = null,
    val canDownload: Boolean = true
)

/** 옷장 검색 상태. [relaxed]가 true면 태그 조건을 빼고 찾은 결과다. */
data class ClosetSearch(
    val query: String,
    val filter: ClosetFilter,
    val relaxed: Boolean = false
)

/** QR·NFC 태그 읽기/쓰기 결과 알림 */
data class TagNotice(
    val message: String,
    val isSuccess: Boolean,
    val item: ClothingItem? = null
)

/** 설정에서 온디바이스 AI 음성(Supertonic-2) 모델을 내려받는 상태. */
data class TtsDownloadState(
    val installed: Boolean = false,
    val downloading: Boolean = false,
    val progressPercent: Int = 0,
    val error: String? = null
)

private const val PENDING_ITEM_TIMEOUT_MS = 5000L
/** 인식되면 알려 주고 등록을 묻는 안내를 끄는 방법을 처음 한 번만 알려 줬는지 */
private const val KEY_AUTO_ASK_HINT_SHOWN = "auto_ask_hint_shown"
private const val VOLUME_TARGET_FRESH_MS = 2_000L
private val CONCEPT_SCREEN_COMMANDS = setOf(VoiceCommand.SELECT_ITEM, VoiceCommand.UNKNOWN, VoiceCommand.SEARCH, VoiceCommand.NEXT_OUTFIT)
private const val VOLUME_DUPLICATE_MS = 5_000L
/** "방금 등록한 거 취소해"가 되돌릴 수 있는 시간 */
private const val UNDO_WINDOW_MS = 5 * 60 * 1000L
private const val LOG_TAG = "MainViewModel"

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val db = AppDatabase.getDatabase(application)
    private val clothingDao = db.clothingDao()
    // 서버의 리소스 목록(Config/resources.json)을 읽어 무엇을 받을지 정한다. 받은 파일은 버전 폴더에 보관한다.
    private val resourceStore = ResourceStore(
        File(application.filesDir, "resources"),
        SharedPrefsKeyValueStore(application.getSharedPreferences("resources", Context.MODE_PRIVATE))
    )
    private val resourceUpdater = ResourceUpdater(
        store = resourceStore,
        manifestUrl = BuildConfig.CONFIG_BASE_URL + "resources.json",
        baseUrlFor = { group ->
            if (group == ResourceManifest.RULES || group == ResourceManifest.PROFANITY || group == ResourceManifest.IMAGE_CHECK) BuildConfig.CONFIG_BASE_URL else BuildConfig.MODELS_BASE_URL
        }
    )
    private val llmEngine = OnDeviceLlmEngine(application, resourceStore)
    private val clipResources = ClipResources(resourceStore)
    private val clipTagger = ClipTagger(clipResources)
    private var manifest: ResourceManifest? = null

    /** 서버에서 받아 설치해 둔 옷 인식 모델. 없으면 null이라 앱에 내장된 모델을 쓴다. */
    fun detectorModelFile(): File? = resourceStore.file(ResourceManifest.DETECTOR, ResourceManifest.DETECTOR_MODEL)
    /** 날씨를 묻는 서버 호출. 서버 주소가 없으면 null이다. MainActivity가 [useServerForWeather]로 정한다. */
    private var weatherRelay: (suspend (Double, Double) -> ApiResult<RemoteWeather>)? = null

    fun useServerForWeather(api: CommunityApi?) {
        weatherRelay = if (api == null) null else { lat, lon -> api.weather(lat, lon) }
    }

    private val weatherManager = WeatherManager(application) { lat, lon -> weatherRelay?.invoke(lat, lon) }

    /** 날씨 문장 아래에 작게 보여 줄 안내. 예: "45분 전 정보 · 출처: 기상청" */
    private val _weatherNote = MutableStateFlow("")
    val weatherNote: StateFlow<String> = _weatherNote.asStateFlow()

    val speechManager = SpeechManager(application, resourceStore) { command ->
        handleVoiceCommand(command)
    }

    init {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val filesDir = getApplication<Application>().filesDir
                val items = clothingDao.getAllItemsSnapshot()
                ClosetStorage.migrateLegacyPhotos(filesDir, items) { id, newPath ->
                    clothingDao.updateImagePath(id, newPath)
                }
            }
        }
    }

    suspend fun exportClosetBackup(uri: Uri): Result<ClosetBackup.ExportSummary> = withContext(Dispatchers.IO) {
        runCatching {
            val app = getApplication<Application>()
            val resolver = app.contentResolver
            val items = clothingDao.getAllItemsSnapshot()
            val prefs = ClosetBackup.ALLOWED_PREF_NAMES.associateWith { name ->
                ClosetBackup.snapshotPreferences(app.getSharedPreferences(name, Context.MODE_PRIVATE))
            }
            resolver.openOutputStream(uri)?.use { out ->
                ClosetBackup.exportToZip(items, out, preferences = prefs)
            } ?: error("백업 파일을 열 수 없습니다.")
        }
    }

    suspend fun importClosetBackup(uri: Uri): Result<ClosetBackup.ImportResult> = withContext(Dispatchers.IO) {
        runCatching {
            val app = getApplication<Application>()
            val existing = clothingDao.getAllItemsSnapshot()
            val photoDir = ClosetStorage.closetDir(app.filesDir)
            val plan = app.contentResolver.openInputStream(uri)?.use { input ->
                ClosetBackup.importFromZip(input, photoDir, existing)
            } ?: error("백업 파일을 읽을 수 없습니다.")
            for (item in plan.itemsToInsert) {
                clothingDao.insertItem(item)
            }
            for ((name, values) in plan.restoredPreferences) {
                ClosetBackup.restorePreferences(app.getSharedPreferences(name, Context.MODE_PRIVATE), values)
            }
            ClosetBackup.ImportResult(
                importedCount = plan.itemsToInsert.size,
                skippedCount = plan.skippedCount,
                restoredPhotoCount = plan.restoredPhotoCount,
                restoredPreferenceGroupCount = plan.restoredPreferences.size
            )
        }
    }

    private val _ttsDownloadState = MutableStateFlow(
        TtsDownloadState(installed = SupertonicTtsEngine.isInstalled(resourceStore))
    )
    val ttsDownloadState: StateFlow<TtsDownloadState> = _ttsDownloadState.asStateFlow()
    private var ttsDownloadJob: Job? = null

    fun downloadNeuralTts() {
        if (ttsDownloadJob?.isActive == true) return
        val group = manifest?.usableGroup(ResourceManifest.TTS) ?: ResourceManifest.defaultTtsGroup()
        ttsDownloadJob = launchOptionalModelDownload(
            groupName = ResourceManifest.TTS,
            resolveGroup = { group },
            isInstalled = { SupertonicTtsEngine.isInstalled(resourceStore) },
            stateFlow = _ttsDownloadState,
            successAnnouncement = "자연스러운 AI 음성 모델을 적용했습니다."
        )
    }

    fun cancelNeuralTtsDownload() {
        ttsDownloadJob?.cancel()
        ttsDownloadJob = null
        _ttsDownloadState.value = TtsDownloadState(
            installed = SupertonicTtsEngine.isInstalled(resourceStore)
        )
    }

    private fun launchOptionalModelDownload(
        groupName: String,
        resolveGroup: suspend () -> ResourceManifest.ResourceGroup?,
        isInstalled: () -> Boolean,
        stateFlow: MutableStateFlow<TtsDownloadState>,
        missingGroupError: String = "리소스 목록을 찾지 못했습니다.",
        successAnnouncement: String
    ): Job = viewModelScope.launch {
        val group = resolveGroup()
        if (group == null) {
            stateFlow.value = TtsDownloadState(installed = isInstalled(), error = missingGroupError)
            return@launch
        }
        val needed = resourceUpdater.remainingBytes(groupName, group)
        if (!llmEngine.hasEnoughSpace(needed)) {
            stateFlow.value = TtsDownloadState(
                installed = isInstalled(),
                error = "저장 공간이 부족합니다. 약 ${formatSize(needed)}가 더 필요해요."
            )
            return@launch
        }
        stateFlow.value = TtsDownloadState(installed = isInstalled(), downloading = true, progressPercent = 0)
        val outcome = gemmaDownloadMutex.withLock {
            if (resourceUpdater.state(groupName, group) == ResourceUpdater.State.UP_TO_DATE) {
                afterInstalled(groupName)
                return@withLock null
            }
            resourceUpdater.update(
                groupName,
                group,
                validatorFor(groupName)
            ) { done, total ->
                val pct = if (total > 0L) (done * 100 / total).toInt().coerceIn(0, 100) else 0
                stateFlow.update { it.copy(downloading = true, progressPercent = pct) }
            }.also { res ->
                if (res.ok) afterInstalled(groupName)
            }
        }
        if (outcome == null || outcome.ok) {
            stateFlow.value = TtsDownloadState(installed = true, progressPercent = 100)
            speechManager.speak(successAnnouncement)
        } else {
            stateFlow.value = TtsDownloadState(
                installed = isInstalled(),
                error = outcome.message ?: resourceUpdater.lastError ?: "다운로드에 실패했습니다."
            )
        }
    }

    private val locationHelper = LocationHelper(application)

    /** 기기 위치에서 알아낸 지역 이름. 위치 권한이 없거나 위치를 못 구하면 null이고, 이때 날씨는 서울 기준이다. */
    private val _placeName = MutableStateFlow<String?>(null)
    val placeName: StateFlow<String?> = _placeName.asStateFlow()

    /** "헤이 스타일" 호출어로 음성 명령 시작 */
    val wakeWord = WakeWordController(application, viewModelScope, speechManager, WakeWordModelRepository(application, resourceStore))

    fun fetchAutoWeather(announce: Boolean = true) {
        viewModelScope.launch {
            val location = locationHelper.currentLocation()
            // 직접 새로고침(announce=true)일 때만 저장된 값을 짧게(5분) 믿는다. 자동 호출은 30분 믿어 서버 요청을 아낀다
            val result = if (location != null) {
                weatherManager.fetchCurrentWeather(location.latitude, location.longitude, manual = announce)
            } else {
                weatherManager.fetchCurrentWeather(manual = announce)
            }
            val fetched = result?.text
            _weatherNote.value = result?.note.orEmpty()
            val weatherInfo = fetched ?: WEATHER_UNAVAILABLE
            val place = location?.let { locationHelper.placeName(it) }
            _placeName.value = place
            _stylistUiState.update {
                it.copy(weatherInput = weatherInfo)
            }
            if (announce) {
                val where = place ?: if (location == null) "서울 기준" else "현재 위치"
                speechManager.speak(
                    if (fetched == null) "날씨를 불러오지 못했습니다." else "$where 실시간 날씨 예보를 불러왔습니다. $weatherInfo"
                )
            }
        }
    }

    fun getFashionDetailDescription(item: DetectedFashionItem): FashionDetailDescription {
        return llmEngine.generateDetailedFashionAnalysis(item)
    }

    private val _selectedTab = MutableStateFlow(0)
    val selectedTab: StateFlow<Int> = _selectedTab.asStateFlow()

    /** 탭을 바꾸라는 요청. 같은 탭이어도 전달되어, 다른 화면에 있다가 음성으로 "옷장"을 말하면 옷장으로 이동한다. */
    private val _tabRequests = MutableSharedFlow<Int>(extraBufferCapacity = 1)
    // 0~2는 스캔/옷장/앱 정보 탭, 아래는 탭이 아닌 화면 요청이다
    companion object {
        const val SCREEN_OUTFIT_RESULT = 3
        const val SCREEN_HOME = 4
        const val SCREEN_COMMUNITY = 5
        const val SCREEN_SETTINGS = 6
        /** 저장 직후 이름이 바뀔 수 있음을 먼저 알리는 문장 */
        private const val ANALYZING_NOTICE = " 정밀 분석 중이라 이름이 바뀔 수 있어요."
    }

    val tabRequests: SharedFlow<Int> = _tabRequests.asSharedFlow()

    /** 음성 명령("커뮤니티에서 추천 받아줘" 등)으로 게시글을 등록할 때 인식 원문을 전달한다. */
    private val _communityVoicePostRequests = MutableSharedFlow<String>(extraBufferCapacity = 1)
    val communityVoicePostRequests: SharedFlow<String> = _communityVoicePostRequests.asSharedFlow()

    /** 음성으로 앱 전체를 조작하는 동작(뒤로 가기, 음성 안내 켜기·끄기). MainActivity가 받아 처리한다. */
    private val _appVoiceActions = MutableSharedFlow<AppVoiceAction>(extraBufferCapacity = 1)
    val appVoiceActions: SharedFlow<AppVoiceAction> = _appVoiceActions.asSharedFlow()

    // 코디 공유(문자 보내기, 받은 의견 읽기) 음성 요청. 실제 진행은 화면(MainActivity)이 한다
    /** 코디 1단계(상황 선택) 화면이 열려 있는지. 이때는 "데이트로 골라줘" 같은 말을 상황 선택으로 푼다. */
    @Volatile var conceptScreenActive: Boolean = false
    private val _conceptVoice = MutableSharedFlow<com.jeoninhighschool.vstyle.ai.ConceptVoice>(extraBufferCapacity = 2)
    val conceptVoice: SharedFlow<com.jeoninhighschool.vstyle.ai.ConceptVoice> = _conceptVoice.asSharedFlow()

    private val _shareRequests = MutableSharedFlow<ShareVoiceRequest>(extraBufferCapacity = 1)
    val shareRequests: SharedFlow<ShareVoiceRequest> = _shareRequests.asSharedFlow()

    /** 커뮤니티 화면에서 지금 보고 있는 글에 하는 음성 동작(좋아요·투표·댓글). 커뮤니티 화면이 받아 처리한다. */
    private val _communityVoiceActions = MutableSharedFlow<CommunityVoiceAction>(extraBufferCapacity = 1)
    val communityVoiceActions: SharedFlow<CommunityVoiceAction> = _communityVoiceActions.asSharedFlow()

    /** 지금 커뮤니티 화면이 열려 있는지. MainActivity가 화면이 바뀔 때마다 알려 준다. */
    @Volatile var communityScreenActive: Boolean = false

    // ---- 촬영 안내와 "등록할까요?" 질문 (카메라 화면이 열려 있고 음성 안내가 켜져 있을 때만) ----
    private val captureCoach = CaptureCoach()
    private var lastRegisteredId: Long? = null
    private var lastRegisteredAtMs = 0L

    /** 지금 카메라 화면이 열려 있는지. MainActivity가 화면이 바뀔 때마다 알려 준다. 벗어나면 진행 중이던 질문도 멈춘다. */
    var cameraScreenActive: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            if (!value && captureCoach.isAsking) speechManager.stopListening()
            captureCoach.reset()
            _cameraUiState.update { it.copy(guideHint = null) }
        }

    /**
     * 카메라 화면이 열려 있는 동안 촬영 안내와 "등록" 안내를 한다. 앱 음성 안내가 켜져 있으면 말로 묻고 마이크를 자동으로 켜고,
     * 꺼져 있으면(토크백을 쓰는 경우 포함) 말로 묻지 않고 안내 문장만 배너에 남겨 토크백이 읽게 한 뒤 화면의 저장 버튼으로 등록하게 한다.
     */
    private fun coachActive(): Boolean = cameraScreenActive

    private fun emitCommunityAction(action: CommunityVoiceAction) {
        if (!communityScreenActive) {
            speechManager.speak("커뮤니티 화면에서 말씀해 주세요. 지금은 쓸 수 없는 명령이에요.")
            return
        }
        _communityVoiceActions.tryEmit(action)
    }

    private val _cameraUiState = MutableStateFlow(CameraUiState())
    val cameraUiState: StateFlow<CameraUiState> = _cameraUiState.asStateFlow()

    private val _stylistUiState = MutableStateFlow(StylistUiState())
    val stylistUiState: StateFlow<StylistUiState> = _stylistUiState.asStateFlow()

    val closetItems: StateFlow<List<ClothingItem>> = clothingDao.getAllItems()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    private val _closetSearch = MutableStateFlow<ClosetSearch?>(null)
    val closetSearch: StateFlow<ClosetSearch?> = _closetSearch.asStateFlow()

    val visibleClosetItems: StateFlow<List<ClothingItem>> = combine(closetItems, _closetSearch) { items, search ->
        if (search == null) items else items.filter { search.filter.matches(it, includeTags = !search.relaxed) }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    fun setSelectedTab(tab: Int) {
        _selectedTab.value = tab
        _tabRequests.tryEmit(tab)
        when (tab) {
            0 -> speechManager.speak("의류 스캔 화면입니다.")
            1 -> {
                speechManager.speak("내 AI 옷장 화면입니다.")
                warmUpLlm()
            }
            else -> speechManager.speak("앱 정보 화면입니다.")
        }
    }

    /**
     * 옷장 화면은 곧 코디 추천을 받을 가능성이 높은 곳이라, 들어오면 Gemma 엔진을 미리 만들어 둔다.
     * 카메라 분석과 겹치지 않도록 카메라 화면에서는 하지 않는다.
     */
    private fun warmUpLlm() {
        viewModelScope.launch { llmEngine.warmUp() }
    }

    private var lastAnnouncedSummary: String? = null
    private var lastAnnouncedTimeMs: Long = 0L

    private var pendingSeenAt = 0L

    fun updateAiResult(result: AiAnalysisResult) {
        _cameraUiState.update { it.copy(aiResult = result) }
        updatePendingItem(result)

        // 안내와 질문이 인식 알림을 대신한다("감지된 옷: …"을 따로 말하면 질문과 겹친다)
        if (coachActive()) {
            runCaptureCoach(result)
            return
        }
        if (result.items.isNotEmpty()) {
            val clothingSummary = result.items.joinToString(", ") { "${it.category} ${it.label}" }
            // 옷과 함께 보이는 소품도 알려 준다
            val currentSummary = if (result.accessories.isEmpty()) {
                clothingSummary
            } else {
                "$clothingSummary, 소품 ${result.accessories.joinToString(", ") { it.label }}"
            }
            val now = System.currentTimeMillis()

            // Speak ONLY ONCE when a new or different item is detected in view!
            if (currentSummary != lastAnnouncedSummary && !speechManager.isSpeaking()) {
                lastAnnouncedSummary = currentSummary
                lastAnnouncedTimeMs = now
                speechManager.speak("감지된 옷: $currentSummary")
            }
        } else {
            // Reset summary after 2 seconds of no items in view
            if (System.currentTimeMillis() - lastAnnouncedTimeMs > 2000L) {
                lastAnnouncedSummary = null
            }
        }
    }

    /**
     * 화면 중앙에 가깝게 보이는 주된 항목이 소품이면 옷이 같이 보여도 등록 후보로 띄우고, 주된 항목이 옷이면 소품 후보를 접는다.
     * 같은 물건이 계속 보이면 유지하며, 오래 안 보이면 지운다.
     */
    private fun updatePendingItem(result: AiAnalysisResult) {
        val now = System.currentTimeMillis()
        val main = result.mainItem
        val guess = (main as? MainItem.Accessory)?.guess ?: result.itemGuess.takeIf { main == null }
        val pending = _cameraUiState.value.pendingItem
        when {
            main is MainItem.Clothing || (main == null && result.items.isNotEmpty()) ->
                if (pending != null) _cameraUiState.update { it.copy(pendingItem = null) }
            guess != null -> {
                pendingSeenAt = now
                _cameraUiState.update { it.copy(pendingItem = guess) }
                if (pending?.label != guess.label && !speechManager.isSpeaking() && !coachActive()) {
                    speechManager.speak("${guess.label}입니다. 등록하려면 등록이라고 말씀하시거나 화면의 등록 버튼을 눌러 주세요.")
                }
            }
            pending != null && now - pendingSeenAt > PENDING_ITEM_TIMEOUT_MS -> _cameraUiState.update { it.copy(pendingItem = null) }
        }
    }

    private class CaptureTarget(val key: String, val confidence: Float, val spoken: String, val register: () -> Unit)

    /** 말에 쓸 옷 이름. 분류와 이름이 같으면 한 번만, 색이 정해지지 않았으면("기본") 색은 뺀다. */
    private fun spokenItemName(category: String, label: String, color: String): String {
        val colorWord = color.trim().takeIf { it.isNotEmpty() && it != "기본" }
        return listOfNotNull(category.takeIf { it != label }, colorWord, label).joinToString(" ")
    }

    /** 지금 화면에서 묻거나 안내할 대상 하나(주된 항목). 옷이면 저장, 소품이면 소품 등록으로 이어진다. 없으면 null. */
    private fun captureTarget(result: AiAnalysisResult): CaptureTarget? {
        val main = result.mainItem
        val clothing = (main as? MainItem.Clothing)?.item ?: if (main == null) result.items.firstOrNull() else null
        if (clothing != null) {
            return CaptureTarget(
                key = "${clothing.category}|${clothing.colorTag}",
                confidence = clothing.confidence,
                spoken = spokenItemName(clothing.category, clothing.label, clothing.colorDetail.ifBlank { clothing.colorTag }),
                register = { saveDetectedItemToCloset(clothing) }
            )
        }
        val guess = (main as? MainItem.Accessory)?.guess ?: result.itemGuess.takeIf { main == null }
        if (guess != null) {
            return CaptureTarget(
                key = "${guess.category}|${guess.label}|${guess.colorTag}",
                confidence = guess.confidence,
                spoken = spokenItemName(guess.category, guess.label, guess.colorDetail.ifBlank { guess.colorTag }),
                register = { registerAccessory(guess) }
            )
        }
        return null
    }

    private var lastNewItemKey: String? = null
    private var lastNewItemAtMs = 0L

    private var lastTarget: CaptureTarget? = null
    private var lastTargetSeenAtMs = 0L
    private var volumeRegisteredKey: String? = null
    private var volumeRegisteredAtMs = 0L

    /**
     * 카메라 화면에서 볼륨 버튼을 눌렀을 때. 처리했으면 true(시스템 볼륨은 바뀌지 않는다).
     * 볼륨 올리기 = 지금 화면에 보이는 옷 등록(또는 묻고 있는 질문에 "네"), 볼륨 내리기 = 질문에 "아니요", 질문이 없으면 방금 등록한 옷 되돌리기.
     * 화면을 찾아 누르기 어려운 사람이 한 손으로 옷을 들고도 쓸 수 있고, 화면 읽기 프로그램과 부딪치지 않는다.
     */
    fun onVolumeKey(up: Boolean): Boolean {
        if (!cameraScreenActive) return false
        val now = System.currentTimeMillis()
        val asking = captureCoach.isAsking || speechManager.isListening.value
        if (up) {
            val target = lastTarget?.takeIf { now - lastTargetSeenAtMs <= VOLUME_TARGET_FRESH_MS }
            if (target == null) {
                speechManager.speak("등록할 옷이 보이지 않아요. 옷을 화면 가운데에 비춰 주세요.")
                return true
            }
            if (target.key == volumeRegisteredKey && now - volumeRegisteredAtMs <= VOLUME_DUPLICATE_MS) {
                speechManager.speak("방금 등록했어요.")
                return true
            }
            if (asking) speechManager.stopListening()
            volumeRegisteredKey = target.key
            volumeRegisteredAtMs = now
            captureCoach.onAnswer(now, CaptureCoach.Answer.YES)
            target.register()
        } else if (asking) {
            speechManager.stopListening()
            captureCoach.onAnswer(now, CaptureCoach.Answer.NO)
            speechManager.speak("등록하지 않았어요.")
        } else {
            undoLastRegistration()
        }
        return true
    }

    private fun runCaptureCoach(result: AiAnalysisResult) {
        val target = captureTarget(result)
        if (target != null) { lastTarget = target; lastTargetSeenAtMs = System.currentTimeMillis() }
        // 지연을 재 보기 위한 기록: 옷이 처음 보인 시각부터 질문·마이크가 열릴 때까지를 로그로 비교할 수 있다
        if (target?.key != lastNewItemKey) {
            lastNewItemKey = target?.key
            if (target != null) {
                lastNewItemAtMs = System.currentTimeMillis()
                Log.d(LOG_TAG, "옷이 보임: ${target.key}")
            }
        }
        val box = (result.mainItem as? MainItem.Clothing)?.item?.boundingBox?.let { FrameBox(it.left, it.top, it.right, it.bottom) }
        val hint = if (target == null) CaptureHint.NO_ITEM else CaptureGuide.evaluate(box, result.frame)
        val hintText = CaptureGuide.speech(hint).ifEmpty { null }
        if (_cameraUiState.value.guideHint != hintText) _cameraUiState.update { it.copy(guideHint = hintText) }

        val now = System.currentTimeMillis()
        val busy = speechManager.isSpeaking() || speechManager.isListening.value
        when (val action = captureCoach.onFrame(now, target?.key, target?.confidence ?: 0f, hint, busy)) {
            CaptureCoach.Action.None -> Unit
            is CaptureCoach.Action.Say -> speechManager.speak(action.text)
            CaptureCoach.Action.Ask -> when {
                target == null -> captureCoach.onAnswer(now, CaptureCoach.Answer.NONE)
                speechManager.guideEnabled -> askToRegister(target)
                else -> offerRegistration(target)
            }
        }
    }

    /**
     * 앱 음성 안내가 꺼져 있을 때(토크백을 쓰는 경우 포함)의 등록 안내. 말로 묻거나 마이크를 켜지 않는다.
     * 안내 문장은 배너에 남아 토크백이 읽어 주고, 사용자는 화면의 "옷장에 저장" 버튼을 두 번 두드려 등록한다. 같은 옷은 다시 알리지 않는다.
     */
    private fun offerRegistration(target: CaptureTarget) {
        speechManager.speak("인식된 옷: ${target.spoken}. 화면의 옷장에 저장 버튼으로 등록할 수 있어요.")
        captureCoach.onAnswer(System.currentTimeMillis(), CaptureCoach.Answer.NONE)
    }

    /**
     * "인식된 옷: 상의 흰색 셔츠. 옷장에 등록할까요?"를 말하고, 말이 끝나면 호출어 없이 바로 마이크를 켜서 대답을 받는다.
     * 등록은 옷장에서 지울 수 있어서, "아니요"에는 한 번만 물러나고 같은 옷은 화면에서 사라질 때까지 다시 묻지 않는다.
     */
    private fun askToRegister(target: CaptureTarget) {
        // 질문은 짧게 한다. 읽는 시간만큼 마이크가 늦게 켜진다. 끄는 방법 안내는 처음 한 번, 대답을 받은 뒤로 미룬다
        val prompt = "${target.spoken}, 등록할까요?"
        Log.d(LOG_TAG, "등록 질문 시작: \"$prompt\" (+${System.currentTimeMillis() - lastNewItemAtMs}ms 전에 옷이 처음 보임)")
        speechManager.startDictation(
            promptText = prompt,
            onNoSpeech = { captureCoach.onAnswer(System.currentTimeMillis(), CaptureCoach.Answer.NONE) }
        ) { answer ->
            val yes = parseVoiceYesNo(answer)
            val now = System.currentTimeMillis()
            speakHowToTurnOffOnce()
            when {
                yes == true -> {
                    captureCoach.onAnswer(now, CaptureCoach.Answer.YES)
                    target.register()
                }
                yes == false -> {
                    captureCoach.onAnswer(now, CaptureCoach.Answer.NO)
                    speechManager.speak("등록하지 않았어요.")
                }
                else -> {
                    captureCoach.onAnswer(now, CaptureCoach.Answer.NONE)
                    speechManager.speak("잘 못 들어서 등록하지 않았어요.")
                }
            }
        }
    }

    /** 인식되면 묻는 안내를 끄는 방법을 설치 후 처음 한 번만 알려 준다. 방금 말한 "등록했어요" 등이 끝난 뒤에 이어서 말한다. */
    private fun speakHowToTurnOffOnce() {
        val prefs = getApplication<Application>().getSharedPreferences("app_settings", android.content.Context.MODE_PRIVATE)
        if (prefs.getBoolean(KEY_AUTO_ASK_HINT_SHOWN, false)) return
        prefs.edit().putBoolean(KEY_AUTO_ASK_HINT_SHOWN, true).apply()
        viewModelScope.launch {
            delay(4_500L)
            speechManager.speak("이 질문을 끄려면 음성 안내 꺼 줘, 라고 말씀해 주세요.", android.speech.tts.TextToSpeech.QUEUE_ADD)
        }
    }

    private fun rememberRegistration(itemId: Long) {
        lastRegisteredId = itemId
        lastRegisteredAtMs = System.currentTimeMillis()
    }

    /** "방금 등록한 거 취소해": 5분 안에 등록한 마지막 옷을 옷장에서 뺀다. */
    fun undoLastRegistration() {
        val id = lastRegisteredId
        if (id == null || System.currentTimeMillis() - lastRegisteredAtMs > UNDO_WINDOW_MS) {
            speechManager.speak("되돌릴 수 있는 등록이 없어요.")
            return
        }
        lastRegisteredId = null
        viewModelScope.launch {
            val item = clothingDao.getAllItemsSnapshot().firstOrNull { it.id == id }
            if (item == null) {
                speechManager.speak("되돌릴 수 있는 등록이 없어요.")
                return@launch
            }
            clothingDao.deleteItemById(id)
            _selectedItemIds.update { it - id }
            outfitPlan = null
            speechManager.speak("방금 등록한 ${item.label}을 옷장에서 뺐어요.")
        }
    }

    /** 분석 스레드에서 부른다. 소품 박스 주변이나 옷이 보이지 않는 프레임에서 신발/가방/모자 등을 가린다. */
    fun classifyItem(frame: Bitmap, rotationDegrees: Int): FrameVerdict? = clipTagger.classifyFrame(frame, rotationDegrees)

    /** 분석 스레드에서 부른다. 오려 낸 옷 박스가 옷이 아닌 물체/가구인지, 세부 종류가 무엇인지 CLIP으로 본다. 모르면 null. */
    fun checkGarment(cutout: Bitmap, category: String): ClipTagger.GarmentCheck? = clipTagger.checkGarment(cutout, category)

    fun dismissPendingItem() {
        _cameraUiState.update { it.copy(pendingItem = null) }
    }

    /** 카메라 화면을 떠날 때 상주 중인 CLIP 세션을 닫아 메모리를 돌려준다. */
    fun onCameraClosed() {
        clipTagger.release()
    }

    /**
     * 실물 옷 찾기 화면에서 카메라가 인식한 옷들과 찾으려는 옷([target])을 비교한다.
     * 카테고리가 호환되는 옷 조각만 CLIP으로 임베딩해 불필요한 연산을 줄인다.
     */
    suspend fun matchDetectedGarments(target: ClothingItem, result: AiAnalysisResult): GarmentMatcher.Result =
        withContext(Dispatchers.Default) {
            val targetEmbedding = target.embedding?.let { ClipTagger.embeddingFromBytes(it) }
            val candidates = buildList {
                result.items.forEach { item ->
                    val emb = if (targetEmbedding != null &&
                        GarmentMatcher.isCategoryCompatible(target.category, item.category)
                    ) {
                        item.cutout?.let { clipTagger.embedCutout(it) }
                    } else {
                        null
                    }
                    add(
                        GarmentMatcher.Candidate(
                            category = item.category,
                            label = item.label,
                            colorTag = item.colorTag,
                            colorDetail = item.colorDetail,
                            embedding = emb
                        )
                    )
                }
                result.itemGuess?.let { guess ->
                    add(
                        GarmentMatcher.Candidate(
                            category = guess.category,
                            label = guess.label,
                            colorTag = guess.colorTag,
                            colorDetail = guess.colorDetail,
                            embedding = guess.embedding
                        )
                    )
                }
            }
            GarmentMatcher.match(target, targetEmbedding, candidates)
        }

    /**
     * 인식된 신발/가방/모자를 CLIP 판정 그대로 먼저 등록하고, Gemma를 이미 받아 둔 경우 세부 정보로 보강한다.
     */
    fun registerPendingItem() {
        val guess = _cameraUiState.value.pendingItem
        if (guess == null) {
            speechManager.speak("등록할 물건이 없습니다. 신발이나 가방을 카메라에 비춰 주세요.")
            return
        }
        _cameraUiState.update { it.copy(pendingItem = null) }
        registerAccessory(guess)
    }

    /**
     * 결과 카드에서 고른 소품([guess])을 옷장에 등록한다 (옷이 같이 보여도 된다). 등록 카드에 떠 있던 같은 물건이면 카드는 접는다.
     * 등록 방식은 [registerPendingItem]과 같다: CLIP 판정 그대로 먼저 등록하고, Gemma가 있으면 세부 정보로 보강한다.
     */
    fun registerAccessory(guess: ItemGuess) {
        if (_cameraUiState.value.pendingItem?.label == guess.label) {
            _cameraUiState.update { it.copy(pendingItem = null) }
        }
        viewModelScope.launch {
            val imagePath = saveCutoutImage(guess.image)
            val color = guess.colorTag
            val shownColor = guess.colorDetail.ifBlank { color }
            val item = ClothingItem(
                category = guess.category,
                label = if (shownColor != "기본") "$shownColor ${guess.label}" else guess.label,
                colorTag = color,
                season = guess.season,
                confidence = guess.confidence,
                imagePath = imagePath,
                embedding = ClipTagger.embeddingToBytes(guess.embedding)
            )
            val itemId = clothingDao.insertItem(item)
            rememberRegistration(itemId)
            val message = "'[${item.category}] ${item.label}' 옷장에 등록되었습니다!" + if (imagePath != null) ANALYZING_NOTICE else ""
            _cameraUiState.update { it.copy(saveSuccessMessage = message) }
            speechManager.speak(message)

            if (imagePath != null) refineItemInBackground(itemId, item, imagePath, guess)
        }
    }

    /** Gemma가 사진을 보고 알려 준 세부 정보로 이름, 색, 무늬/소재 태그를 갱신한다. 실패하면 CLIP 결과가 그대로 남는다. */
    private fun refineItemInBackground(itemId: Long, item: ClothingItem, imagePath: String, guess: ItemGuess) {
        viewModelScope.launch {
            // 사진 확인은 Nano가 아니라 Gemma가 하므로, 모델이 없으면 이때 내려받는다
            if (!ensureGemmaModel()) { announceFinalName(itemId, item.label); return@launch }
            val detail = llmEngine.describeAccessory(imagePath, guess, clipTagger.itemCategories())
            if (detail == null) { announceFinalName(itemId, item.label); return@launch }
            val type = detail.type ?: guess.label
            val color = detail.color ?: item.colorTag
            val label = if (color != "기본") "$color $type" else type
            // 분석하는 사이에 사용자가 이름을 직접 고쳤다면 그 값을 덮어쓰지 않는다
            val current = clothingDao.getItemById(itemId) ?: return@launch
            if (current.label == item.label) {
                clothingDao.updateDetails(itemId, label, color, detail.tags.joinToString(","))
            }
            announceFinalName(itemId, label)
        }
    }

    /** 정밀 분석이 끝난 뒤, 옷장에 최종으로 저장된 이름을 한 번만 알린다. 사용자가 고친 이름이 있으면 그 이름을 읽는다. */
    private suspend fun announceFinalName(itemId: Long, fallback: String) {
        val item = clothingDao.getItemById(itemId) ?: return
        val name = item.label.ifBlank { fallback }
        speechManager.speak("분석이 끝났어요. '$name'(으)로 저장했어요.", android.speech.tts.TextToSpeech.QUEUE_ADD)
    }

    /**
     * 앨범에서 고른 사진을 분석해 바로 옷장에 등록한다. 옷이 보이면 옷으로, 안 보이면 신발/가방/모자로 판정한다.
     * 등록할 것을 찾지 못하면 false를 돌려준다.
     */
    suspend fun registerFromAlbum(uri: Uri): Boolean = withContext(Dispatchers.Default) {
        val app = getApplication<Application>()
        val bitmap = loadBitmapForAnalysis(app, uri)
        if (bitmap == null) {
            speechManager.speak("사진을 불러오지 못했습니다.")
            return@withContext false
        }
        val analyzer = OnDeviceAiAnalyzer(
            context = app,
            detectorModel = detectorModelFile(),
            itemClassifier = { frame, rotation -> classifyItem(frame, rotation) },
            garmentChecker = { cutout, category -> checkGarment(cutout, category) }
        ) { }
        val result = try {
            analyzer.analyzeStill(bitmap)
        } finally {
            analyzer.close()
            clipTagger.release()
        }

        // 사진에 옷과 소품이 여럿 보여도 화면 중앙에 가깝고 점수가 높은 주된 항목 하나만 등록한다
        val main = result.mainItem
        val guess = (main as? MainItem.Accessory)?.guess ?: result.itemGuess.takeIf { main == null }
        val clothing = (main as? MainItem.Clothing)?.item ?: result.items.firstOrNull().takeIf { main == null }
        when {
            clothing != null -> {
                val color = clothing.colorDetail.ifBlank { clothing.colorTag }
                val named = if (color != "기본" && !clothing.label.startsWith(color)) {
                    clothing.copy(label = "$color ${clothing.label}")
                } else {
                    clothing
                }
                saveDetectedItemToCloset(named)
                true
            }
            guess != null -> {
                _cameraUiState.update { it.copy(pendingItem = guess) }
                registerPendingItem()
                true
            }
            else -> {
                speechManager.speak("사진에서 옷을 찾지 못했습니다. 이름과 종류를 직접 입력해 주세요.")
                false
            }
        }
    }

    /**
     * 커뮤니티에 올릴 사진을 기기 안에서 한 번 분석해 (1) 화면 읽기용 설명과 (2) 올려도 되는 사진인지 검사 결과를 만든다.
     * LLM은 쓰지 않는다. 옷 인식이 찾은 종류와 색으로 문장을 만들고, 옷을 못 찾았을 때만 CLIP이 코디 사진인지 본다.
     * 분석하지 못하면 사용자를 막지 않고 설명 없이 올리도록 [PhotoInspection.UNKNOWN]을 돌려준다. 사진은 기기 밖으로 나가지 않는다.
     */
    suspend fun inspectPhoto(uri: Uri): PhotoInspection = withContext(Dispatchers.Default) {
        runCatching {
            val app = getApplication<Application>()
            val bitmap = loadBitmapForAnalysis(app, uri) ?: return@runCatching PhotoInspection.UNKNOWN
            val analyzer = OnDeviceAiAnalyzer(
                context = app,
                detectorModel = detectorModelFile(),
                itemClassifier = { frame, rotation -> classifyItem(frame, rotation) },
                garmentChecker = { cutout, category -> checkGarment(cutout, category) }
            ) { }
            try {
                val result = analyzer.analyzeStill(bitmap)
                val parts = if (result.isSuccess) {
                    result.items.map { PhotoDescriber.Part(it.category, it.label, it.colorDetail, it.colorTag) }
                        .ifEmpty {
                            listOfNotNull(result.itemGuess?.let { PhotoDescriber.Part(it.category, it.label, it.colorDetail, it.colorTag) })
                        }
                } else {
                    emptyList()
                }
                val hasClothes = parts.isNotEmpty()
                val check = imageCheckRepository.current()?.let { model ->
                    // 옷을 찾았더라도 위험 판별(unsafe)을 위해 CLIP 임베딩을 항상 확인한다.
                    // 검출기 모델이 없거나 실패한 경우에도 CLIP으로 비주제/위험 여부를 검사한다.
                    model.decide(clipTagger.embedPhoto(bitmap), hasClothes)
                } ?: PhotoCheck.OK
                PhotoInspection(PhotoDescriber.describe(parts), check)
            } finally {
                analyzer.close()
                clipTagger.release()
                bitmap.recycle()
            }
        }.getOrElse { PhotoInspection.UNKNOWN }
    }

    /** 사진 없이 직접 입력한 옷을 등록한다. */
    fun addManualItem(label: String, category: String, season: String, colorTag: String, tags: List<String>, material: String) {
        viewModelScope.launch {
            val item = ClothingItem(
                category = category,
                label = label,
                colorTag = colorTag,
                season = season,
                tags = tags.joinToString(","),
                material = material
            )
            clothingDao.insertItem(item)
            speechManager.speak("'[$category] $label' 옷장에 등록되었습니다!")
        }
    }

    fun saveDetectedItemToCloset(detectedItem: DetectedFashionItem, imagePath: String? = null) {
        viewModelScope.launch {
            val savedImagePath = imagePath ?: detectedItem.cutout?.let { saveCutoutImage(it) }
            val clothingItem = detectedItem.toClothingItem(imagePathOverride = savedImagePath)
            val itemId = clothingDao.insertItem(clothingItem)
            rememberRegistration(itemId)
            val message = "'[${clothingItem.category}] ${clothingItem.label}' 옷장에 등록되었습니다!" +
                if (detectedItem.cutout != null) ANALYZING_NOTICE else ""
            _cameraUiState.update {
                it.copy(saveSuccessMessage = message)
            }
            speechManager.speak(message)

            // CLIP 태깅은 수 초 걸릴 수 있으므로 등록 안내 이후 백그라운드에서 처리한다
            detectedItem.cutout?.let { tagInBackground(itemId, it, clothingItem, detectedItem) }
        }
    }

    private fun tagInBackground(itemId: Long, cutout: Bitmap, saved: ClothingItem, detected: DetectedFashionItem) {
        viewModelScope.launch {
            val result = clipTagger.analyze(cutout)
            if (result == null) { announceFinalName(itemId, saved.label); return@launch }
            clothingDao.updateTags(
                id = itemId,
                tags = result.tags.joinToString(","),
                embedding = ClipTagger.embeddingToBytes(result.embedding)
            )
            // 픽셀로 구한 색이 불확실하고 CLIP이 다르게 확신하면 CLIP의 색으로 고친다
            val fixed = ColorFusion.correction(detected.colorTag, detected.colorConfidence, result.color)
            if (fixed != null) {
                val shown = detected.colorDetail.ifBlank { detected.colorTag }
                val label = if (saved.label.startsWith(shown)) fixed.label + saved.label.removePrefix(shown) else "${fixed.label} ${saved.label}"
                // 분석하는 사이에 사용자가 이름을 직접 고쳤다면 그 값을 덮어쓰지 않는다
                if (clothingDao.getItemById(itemId)?.label == saved.label) clothingDao.updateColor(itemId, label, fixed.coarse)
            }
            announceFinalName(itemId, saved.label)
        }
    }

    /** 배경이 제거된 옷 이미지는 투명도를 유지하기 위해 PNG로 저장한다. */
    private suspend fun saveCutoutImage(cutout: Bitmap): String? = withContext(Dispatchers.IO) {
        try {
            val file = ClosetStorage.newPhotoFile(getApplication<Application>().filesDir, "png")
            FileOutputStream(file).use { out ->
                cutout.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
            file.absolutePath
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    private var lastClosetFilter: ClosetFilter? = null

    private fun resolveClosetFilterWithPrevious(text: String, incoming: ClosetFilter): ClosetFilter {
        val previous = lastClosetFilter
        return if (ClosetQueryParser.shouldMergeFollowUp(text, previous, incoming)) {
            ClosetQueryParser.merge(previous!!, text, incoming)
        } else {
            incoming
        }
    }

    private suspend fun parseClosetFilter(text: String): ClosetFilter {
        val ruleFilter = ClosetQueryParser.parse(text)
        val mergedOrRule = resolveClosetFilterWithPrevious(text, ruleFilter)
        if (!mergedOrRule.isEmpty) return mergedOrRule
        val llmFilter = llmEngine.mapQueryToFilter(text) ?: return ClosetFilter()
        return resolveClosetFilterWithPrevious(text, llmFilter)
    }

    private fun applyClosetSearch(text: String, filter: ClosetFilter) {
        lastClosetFilter = filter
        val (search, results) = findClosetMatches(text, filter)
        _closetSearch.value = search
        _selectedTab.value = 1
        _tabRequests.tryEmit(1)
        speechManager.speak(buildSearchSpeech(search, results))
    }

    private fun findClosetMatches(text: String, filter: ClosetFilter): Pair<ClosetSearch, List<ClothingItem>> {
        val items = closetItems.value
        var search = ClosetSearch(text, filter)
        var results = items.filter { filter.matches(it) }
        // 태그는 AI가 붙인 힌트라 틀리거나 아직 없을 수 있으므로, 결과가 없으면 태그를 빼고 다시 찾는다
        if (results.isEmpty() && filter.tags.isNotEmpty()) {
            results = items.filter { filter.matches(it, includeTags = false) }
            search = search.copy(relaxed = true)
        }
        return search to results
    }

    /**
     * 한국어 문장으로 옷장을 검색한다. 규칙 표로 먼저 해석하고, 알아듣지 못했을 때만 LLM에 맡긴다.
     * 결과는 화면에 필터로 보여 주고 음성으로도 읽어 준다.
     */
    fun searchCloset(query: String) {
        viewModelScope.launch {
            val text = query.trim()
            if (text.isEmpty()) return@launch

            val filter = parseClosetFilter(text)
            if (filter.isEmpty) {
                speechManager.speak("조건을 이해하지 못했습니다. 파란 청바지, 검정 아우터처럼 말씀해 주세요.")
                return@launch
            }

            applyClosetSearch(text, filter)
        }
    }

    /**
     * 음성으로 옷장에서 코디에 쓸 옷을 바로 선택한다.
     * "1번 선택해줘"처럼 번호를 말하면 현재 목록에서 고르고, 조건을 말하면 1벌일 때 바로 선택·여러 벌이면 번호와 함께 읽어 준다.
     */
    fun selectClosetItemByVoice(query: String) {
        viewModelScope.launch {
            val text = query.trim()
            if (text.isEmpty()) return@launch

            val number = parseItemNumber(text)
            if (number != null) {
                val visible = visibleClosetItems.value
                val target = visible.getOrNull(number - 1)
                if (target == null) {
                    val msg = if (closetItems.value.isEmpty()) {
                        "옷장이 비어 있습니다. 먼저 옷을 등록해 주세요."
                    } else {
                        "목록에 ${number}번 옷이 없습니다. 현재 ${visible.size}벌이 있습니다."
                    }
                    speechManager.speak(msg)
                } else {
                    selectItem(target, navigateToCloset = true)
                }
                return@launch
            }

            val filter = parseClosetFilter(text)
            if (filter.isEmpty) {
                speechManager.speak("어떤 옷을 선택할지 이해하지 못했습니다. 파란 청바지 골라줘, 또는 1번 선택해줘처럼 말씀해 주세요.")
                return@launch
            }

            val (search, results) = findClosetMatches(text, filter)
            val condition = (if (search.relaxed) search.filter.withoutTags() else search.filter).describe()
            when (results.size) {
                0 -> speechManager.speak("$condition 조건에 맞는 옷이 옷장에 없습니다.")
                1 -> selectItem(results.first(), navigateToCloset = true)
                else -> {
                    lastClosetFilter = filter
                    _closetSearch.value = search
                    _selectedTab.value = 1
                    _tabRequests.tryEmit(1)
                    val choices = results.take(3).mapIndexed { idx, item ->
                        "${idx + 1}번 ${ClothingProfile.shortSpeechName(item)}"
                    }.joinToString(", ")
                    speechManager.speak("$condition 조건에 맞는 옷이 ${results.size}벌 있습니다. $choices. 번호로 다시 말씀해 주세요.")
                }
            }
        }
    }

    /**
     * 말로 옷을 삭제하거나 이름·계절을 바꾼다. 어떤 옷인지 하나로 정해지면 "~할까요?"로 한 번 더 묻고, "네"일 때만 실행한다.
     * 옷을 말하지 않았으면 지금 하나만 고른 옷을 쓴다. 번호는 지금 옷장 목록 기준이다.
     */
    fun editClosetItemByVoice(spoken: String) {
        viewModelScope.launch {
            val edit = com.jeoninhighschool.vstyle.ai.ClosetEditVoiceParser.parse(spoken)
            if (edit == null) {
                speechManager.speak("무엇을 바꿀지 이해하지 못했어요. 1번 옷 삭제해줘, 1번 옷 이름을 흰 셔츠로 바꿔줘, 1번 옷 계절을 겨울로 바꿔줘처럼 말씀해 주세요.")
                return@launch
            }
            val item = resolveEditTarget(edit.target) ?: return@launch
            val name = ClothingProfile.shortSpeechName(item)
            val (question, apply) = when (edit) {
                is com.jeoninhighschool.vstyle.ai.ClosetEdit.Delete ->
                    "$name, 옷장에서 삭제할까요?" to { deleteItemFromCloset(item) }
                is com.jeoninhighschool.vstyle.ai.ClosetEdit.Rename ->
                    "$name 이름을 ${edit.newName}으로 바꿀까요?" to { updateItemInCloset(item.copy(label = edit.newName)) }
                is com.jeoninhighschool.vstyle.ai.ClosetEdit.SetSeason ->
                    "$name 계절을 ${edit.season}으로 바꿀까요?" to { updateItemInCloset(item.copy(season = edit.season)) }
            }
            speechManager.startDictation(
                promptText = question,
                onNoSpeech = { speechManager.speak("대답을 듣지 못해서 바꾸지 않았어요.") }
            ) { answer ->
                when (parseVoiceYesNo(answer)) {
                    true -> apply()
                    false -> speechManager.speak("바꾸지 않았어요.")
                    null -> speechManager.speak("잘 못 들어서 바꾸지 않았어요. 다시 말씀해 주세요.")
                }
            }
        }
    }

    /** 말한 옷 하나를 정한다. 정해지지 않으면 이유를 말해 주고 null. */
    private suspend fun resolveEditTarget(target: String): ClothingItem? {
        val items = closetItems.value
        if (items.isEmpty()) {
            speechManager.speak("옷장이 비어 있어요.")
            return null
        }
        if (target.isBlank()) {
            val chosen = items.filter { it.id in _selectedItemIds.value }
            if (chosen.size == 1) return chosen.first()
            speechManager.speak("어떤 옷인지 말씀해 주세요. 예를 들어 1번 옷 삭제해줘처럼 번호나 파란 청바지처럼 설명해 주세요.")
            return null
        }
        parseItemNumber(target)?.let { number ->
            val visible = visibleClosetItems.value
            val found = visible.getOrNull(number - 1)
            if (found == null) speechManager.speak("목록에 ${number}번 옷이 없어요. 지금 ${visible.size}벌이 있어요.")
            return found
        }
        val filter = parseClosetFilter(target)
        if (filter.isEmpty) {
            speechManager.speak("어떤 옷인지 이해하지 못했어요. 번호나 파란 청바지처럼 말씀해 주세요.")
            return null
        }
        val (search, results) = findClosetMatches(target, filter)
        return when (results.size) {
            0 -> { speechManager.speak("그런 옷이 옷장에 없어요."); null }
            1 -> results.first()
            else -> {
                lastClosetFilter = filter
                _closetSearch.value = search
                _selectedTab.value = 1
                _tabRequests.tryEmit(1)
                val choices = results.take(3).mapIndexed { i, it -> "${i + 1}번 ${ClothingProfile.shortSpeechName(it)}" }.joinToString(", ")
                speechManager.speak("해당하는 옷이 ${results.size}벌이에요. $choices. 번호를 말해서 다시 시켜 주세요.")
                null
            }
        }
    }

    fun clearClosetSearch() {
        lastClosetFilter = null
        _closetSearch.value = null
        speechManager.speak("검색을 해제했습니다.")
    }

    private fun buildSearchSpeech(search: ClosetSearch, results: List<ClothingItem>): String {
        val condition = (if (search.relaxed) search.filter.withoutTags() else search.filter).describe()
        if (results.isEmpty()) return "$condition 조건에 맞는 옷이 없습니다."

        val header = if (search.relaxed) {
            "정확히 맞는 옷이 없어 $condition 조건으로 ${results.size}벌을 찾았습니다."
        } else {
            "$condition ${results.size}벌을 찾았습니다."
        }
        val details = results.take(3).mapIndexed { index, item ->
            "${index + 1}번 ${ClothingProfile.shortSpeechName(item)}"
        }
        return (listOf(header) + details).joinToString(". ")
    }

    fun clearSaveSuccessMessage() {
        _cameraUiState.update { it.copy(saveSuccessMessage = null) }
    }

    fun deleteItemFromCloset(item: ClothingItem) {
        viewModelScope.launch {
            clothingDao.deleteItem(item)
            _selectedItemIds.update { it - item.id }
            // 지운 옷이 포함된 코디를 다시 보여 주지 않도록 계산해 둔 코디를 버린다
            outfitPlan = null
            _stylistUiState.update { it.copy(canShowNextOutfit = false) }
            speechManager.speak("${item.label} 옷에서 삭제되었습니다.")
        }
    }

    fun updateItemInCloset(item: ClothingItem) {
        viewModelScope.launch {
            val before = clothingDao.getItemById(item.id)
            clothingDao.updateItem(item)
            speechManager.speak(editSavedMessage(before, item))
        }
    }

    fun updateStylistInputs(weather: String, situation: String) {
        _stylistUiState.update {
            it.copy(weatherInput = weather, situationInput = situation)
        }
    }

    private val _resourceDownloading = MutableStateFlow(false)
    /** 코디 규칙 같은 작은 리소스를 받는 중인지. 화면 위쪽 알림(ResourceBanner)에 쓴다. */
    val resourceDownloading: StateFlow<Boolean> = _resourceDownloading.asStateFlow()
    private var bannerHideJob: Job? = null

    // 코디 규칙 표. 서버에서 받은 최신본이 있으면 그것을, 없으면 앱에 내장된 기본본을 쓴다.
    private val rulesRepository = FashionRulesRepository(application, resourceStore)

    // 커뮤니티 비속어 사전. 서버에서 받은 최신본이 있으면 그것을, 없으면 앱에 내장된 사전을 쓴다.
    private val profanityRepository = ProfanityRepository(application, resourceStore)
    fun currentProfanityFilter(): ProfanityFilter = profanityRepository.current()

    // 커뮤니티 비속어 누적 벌점(일반 1.0점, 심한 욕설 1.5점)과 3.0점 도달 시 24시간 이용 제한 상태
    val communityPenaltyStore = CommunityPenaltyStore(
        SharedPrefsKeyValueStore(application.getSharedPreferences("community_penalty", Context.MODE_PRIVATE))
    )

    // 사전이 못 잡는 변형·문맥형 유해 표현을 기기 안의 AI 모델로 확인한다. 모델은 백그라운드에서 읽고, 읽기 전이나 모델이 없으면 통과시킨다.
    private val toxicTextCheck = ToxicTextCheck(application, resourceStore).also { it.warmUp() }
    fun isToxicText(text: String): Boolean = toxicTextCheck.isToxic(text)

    // 공격적·거친 어조가 감지됐을 때 일방 차단 대신 건설적 표현 대안을 온디바이스 AI로 제안한다.
    suspend fun suggestKindRewrite(text: String) = llmEngine.suggestKindRewrite(
        original = text,
        isUnsafeSuggestion = { candidate ->
            profanityRepository.current().isProfane(candidate) || toxicTextCheck.isToxic(candidate)
        }
    )

    // 커뮤니티 사진 검사 파일(코디 사진인지 판단하는 분류 문구와 임계값). 서버에서 받은 최신본이 있으면 그것을, 없으면 내장본을 쓴다.
    private val imageCheckRepository = ImageCheckRepository(application, resourceStore)

    // 커뮤니티에서 좋아요를 누른 코디 글의 색상·스타일·의류 취향을 기기 로컬에만 저장해 코디 추천에 반영한다.
    private val communityPreferences = CommunityPreferenceRepository(
        application.getSharedPreferences("community_preferences", Context.MODE_PRIVATE)
    )

    fun isCommunityPostLiked(postId: Long): Boolean = communityPreferences.isLiked(postId)

    fun onCommunityPostLiked(post: Post, liked: Boolean) {
        val text = listOfNotNull(
            post.situation,
            post.outfitSummary,
            post.caption,
            post.imageAlt,
            post.photoLabel.takeIf { post.imageUrl == null }
        ).joinToString(" ")
        communityPreferences.setLiked(post.id, liked, text)
    }

    /** 커뮤니티 글쓰기에서 선택한 상황(또는 현재 설정된 상황)으로 내 옷장 추천 코디 후보를 만든다. */
    suspend fun suggestOutfitsForCommunity(situation: String?): List<CommunityOutfitOption> = withContext(Dispatchers.Default) {
        val items = closetItems.value
        if (items.isEmpty()) return@withContext emptyList()
        val targetSituation = situation?.takeIf { it.isNotBlank() } ?: _stylistUiState.value.situationInput
        val request = LlmStylistRequest(
            weatherInfo = _stylistUiState.value.weatherInput,
            situation = targetSituation,
            closetItems = items,
            preferences = communityPreferences.preferences()
        )
        val rules = withContext(Dispatchers.IO) { rulesRepository.current() }
        val plan = OutfitPlanner.plan(request, rules)
        buildCommunityOutfitOptions(items, plan)
    }

    /** 추천 코디 아이템 사진을 한 장의 콜라주 JPEG로 합친다. */
    suspend fun prepareOutfitCollageImage(items: List<ClothingItem>): PreparedImage? =
        ImagePrep.prepareCollage(items.mapNotNull { it.imagePath })

    /** 현재 추천된 코디를 커뮤니티 확인 팝업용 초안으로 만든다. */
    fun buildOutfitShareDraft(state: StylistUiState): OutfitShareDraft? {
        val response = state.llmResponse ?: return null
        val items = state.currentOutfitItems
        val photoCount = items.mapNotNull { it.imagePath }.distinct().count { File(it).isFile }.coerceAtMost(4)
        return createOutfitShareDraft(state.situationInput, items, response, photoCount)
    }

    /** 커뮤니티 게시글의 상황·코디 단서를 반영해 내 옷장에서 바로 코디를 추천한다. */
    fun recommendFromCommunityPost(post: Post) {
        val situation = post.situation?.takeIf { it.isNotBlank() } ?: "일상"
        val hintText = listOfNotNull(
            post.outfitSummary,
            post.caption,
            post.imageAlt,
            post.photoLabel.takeIf { post.imageUrl == null }
        ).joinToString(" ")
        val postSignals = StyleSignalExtractor.extract(hintText)
        val combinedPrefs = if (postSignals.isEmpty) {
            communityPreferences.preferences()
        } else {
            val base = communityPreferences.preferences()
            val postPrefs = CommunityPreferenceRepository.aggregate(listOf(postSignals, postSignals))
            StylePreferences(
                colors = mergeWeights(base.colors, postPrefs.colors),
                tags = mergeWeights(base.tags, postPrefs.tags),
                keywords = mergeWeights(base.keywords, postPrefs.keywords)
            )
        }
        _stylistUiState.update { it.copy(situationInput = situation) }
        runRecommendation(overridePreferences = combinedPrefs)
    }

    private fun mergeWeights(base: Map<String, Float>, boost: Map<String, Float>): Map<String, Float> {
        val merged = HashMap(base)
        for ((k, v) in boost) {
            merged[k] = ((merged[k] ?: 0f) + v).coerceAtMost(0.6f)
        }
        return merged
    }

    private fun onResourceDownloading(downloading: Boolean) {
        bannerHideJob?.cancel()
        if (downloading) {
            _resourceDownloading.value = true
            announceSetup(ResourceMessages.DOWNLOADING)
        } else {
            // 작은 파일은 순식간에 끝나므로 알림을 잠깐 더 유지해 사용자가 알아볼 수 있게 한다
            bannerHideJob = viewModelScope.launch {
                delay(1500)
                _resourceDownloading.value = false
            }
        }
    }

    private val gemmaDownloadMutex = Mutex()

    private val _modelSetup = MutableStateFlow(ModelSetupState())
    val modelSetup: StateFlow<ModelSetupState> = _modelSetup.asStateFlow()
    private val _splashUpdateState = MutableStateFlow(SplashUpdateState())
    val splashUpdateState: StateFlow<SplashUpdateState> = _splashUpdateState.asStateFlow()

    private val setupPrefs = application.getSharedPreferences("model_setup", Context.MODE_PRIVATE)
    private val connectivity = application.getSystemService(ConnectivityManager::class.java)
    private var setupStarted = false
    private var setupJob: Job? = null

    // 건너뛴 Gemma·TTS·STT는 같은 버전에서는 다시 묻지 않는다. 서버에 새 버전이 올라오면(목록의 version이 바뀌면) 다시 묻는다.
    private var gemmaSkipKey: String? = null
    private var ttsSkipKey: String? = null
    private var sttSkipKey: String? = null

    // 첫 실행 준비에서 받을 묶음. 규칙, 옷 인식 모델, CLIP(작은 것들)을 먼저, Gemma(크고 선택)를 마지막에 받는다.
    private var setupGate: List<Pair<String, ResourceManifest.ResourceGroup>> = emptyList()

    /**
     * 권한 확인이 끝난 뒤 한 번 부른다. 서버의 리소스 목록을 읽어, 아직 설치되지 않은 CLIP이나 Gemma가 있으면
     * 준비 화면에서 내려받고, 모두 있거나 (Gemma는) Gemini Nano를 쓸 수 있거나 사용자가 건너뛴 적이 있으면 바로 메인으로 보낸다.
     * 이미 설치된 것의 새 버전은 메인에 들어간 뒤 백그라운드에서 받는다([startBackgroundUpdates]).
     * 건너뛴 Gemma는 필요할 때 [ensureGemmaModel]이 받는다.
     */
    fun checkModelSetup() {
        if (setupStarted) return
        setupStarted = true
        setupJob = viewModelScope.launch {
            _splashUpdateState.value = SplashUpdateState(isChecking = true, message = "최신 리소스 확인 중...")
            val fetched = resourceUpdater.fetchManifest()
            manifest = fetched
            if (fetched == null) {
                Log.w(LOG_TAG, resourceUpdater.lastError.orEmpty())
                // 서버 목록을 못 받아도 CLIP이 이미 설치되어 있으면 지금 것을 계속 쓴다
                if (clipResources.isReady()) {
                    finishSetup()
                } else {
                    failSetup("서버에 연결하지 못했습니다. 네트워크를 확인한 뒤 다시 시도하거나, 나중에 받을 수 있어요.")
                }
                _splashUpdateState.value = SplashUpdateState(
                    isChecking = false,
                    isReadyToDismiss = true,
                    message = "오프라인 모드로 시작합니다"
                )
                return@launch
            }
            withContext(Dispatchers.IO) { adoptLegacyFiles(fetched) }

            val gemmaGroup = resourceUpdater.usableGroup(fetched, ResourceManifest.GEMMA)
            gemmaSkipKey = gemmaGroup?.let { "skipped_gemma_${it.version}" }
            val gemmaSkipped = gemmaSkipKey?.let { setupPrefs.getBoolean(it, false) } == true
            val gemmaWanted = gemmaGroup != null && !(gemmaSkipped || llmEngine.isNanoAvailable())

            val ttsGroup = resourceUpdater.usableGroup(fetched, ResourceManifest.TTS)
            ttsSkipKey = ttsGroup?.let { "skipped_tts_${it.version}" }
            val ttsSkipped = ttsSkipKey?.let { setupPrefs.getBoolean(it, false) } == true
            val ttsWanted = ttsGroup != null && !ttsSkipped

            val sttGroup = resourceUpdater.usableGroup(fetched, ResourceManifest.STT)
            sttSkipKey = sttGroup?.let { "skipped_stt_${it.version}" }
            val sttSkipped = sttSkipKey?.let { setupPrefs.getBoolean(it, false) } == true
            val sttWanted = sttGroup != null && !sttSkipped

            setupGate = buildList {
                // 작은 것부터 한 번에 받는다. 규칙과 옷 인식 모델은 내장본이 있어도 처음에 같이 받아 둔다.
                for (name in listOf(ResourceManifest.RULES, ResourceManifest.DETECTOR, ResourceManifest.TOXIC, ResourceManifest.CLIP)) {
                    resourceUpdater.usableGroup(fetched, name)?.let { group ->
                        if (resourceUpdater.state(name, group) == ResourceUpdater.State.MISSING) add(name to group)
                    }
                }
                if (sttWanted && resourceUpdater.state(ResourceManifest.STT, sttGroup) == ResourceUpdater.State.MISSING) {
                    add(ResourceManifest.STT to sttGroup)
                }
                if (ttsWanted && resourceUpdater.state(ResourceManifest.TTS, ttsGroup) == ResourceUpdater.State.MISSING) {
                    add(ResourceManifest.TTS to ttsGroup)
                }
                if (gemmaWanted && resourceUpdater.state(ResourceManifest.GEMMA, gemmaGroup) == ResourceUpdater.State.MISSING) {
                    add(ResourceManifest.GEMMA to gemmaGroup)
                }
            }

            // 1) 필수 리소스가 아직 설치되지 않은 경우 (최초 실행 등):
            // 준비 화면(ModelSetupScreen)으로 전환할 수 있도록 스플래시 화면을 종료 상태로 전환
            if (setupGate.isNotEmpty()) {
                val remainingBytes = setupGate.sumOf { (name, group) -> resourceUpdater.remainingBytes(name, group) }
                val sizeText = formatSize(remainingBytes)
                if (!llmEngine.hasEnoughSpace(remainingBytes)) {
                    failSetup("저장 공간이 부족합니다. 약 $sizeText 가 더 필요해요.", canDownload = false, sizeText = sizeText)
                } else if (connectivity?.isActiveNetworkMetered == true) {
                    val message = "리소스(약 $sizeText)를 받으면 코디 설명과 사진 확인이 더 정확해져요. " +
                        "지금은 모바일 데이터라 데이터 요금이 들 수 있어요."
                    _modelSetup.value = ModelSetupState(ModelSetupPhase.PROMPT, sizeText = sizeText, message = message)
                    announceSetup("리소스 약 ${sizeText.toSpeech()}를 받을까요? 모바일 데이터라 요금이 들 수 있습니다. 화면의 지금 받기 또는 나중에 받기를 눌러 주세요.")
                } else {
                    _modelSetup.value = ModelSetupState(ModelSetupPhase.PROMPT, sizeText = sizeText)
                    startModelDownload()
                }
                _splashUpdateState.value = SplashUpdateState(isChecking = false, isReadyToDismiss = true)
                return@launch
            }

            // 2) 필수 리소스가 이미 모두 있으므로 스플래시 화면에서 업데이트 확인 및 다운로드 진행
            val metered = connectivity?.isActiveNetworkMetered == true
            val outdated = buildList {
                for (name in listOf(
                    ResourceManifest.RULES,
                    ResourceManifest.PROFANITY,
                    ResourceManifest.TOXIC,
                    ResourceManifest.IMAGE_CHECK,
                    ResourceManifest.WAKEWORD,
                    ResourceManifest.STT,
                    ResourceManifest.TTS,
                    ResourceManifest.DETECTOR,
                    ResourceManifest.CLIP,
                    ResourceManifest.GEMMA
                )) {
                    val group = resourceUpdater.usableGroup(fetched, name) ?: continue
                    val state = resourceUpdater.state(name, group)
                    if (state == ResourceUpdater.State.OUTDATED) {
                        if ((name == ResourceManifest.GEMMA || name == ResourceManifest.TTS || name == ResourceManifest.STT) && metered) continue
                        if (llmEngine.hasEnoughSpace(resourceUpdater.remainingBytes(name, group))) {
                            add(name to group)
                        }
                    }
                }
            }

            if (outdated.isNotEmpty()) {
                val totalBytes = outdated.sumOf { (name, group) -> resourceUpdater.remainingBytes(name, group) }.coerceAtLeast(1L)
                _splashUpdateState.value = SplashUpdateState(
                    isChecking = false,
                    isUpdating = true,
                    progressPercent = 0,
                    message = "리소스 업데이트 중... (0%)"
                )

                gemmaDownloadMutex.withLock {
                    var finishedBytes = 0L
                    for ((name, group) in outdated) {
                        val groupBytes = resourceUpdater.remainingBytes(name, group)
                        val outcome = resourceUpdater.update(name, group, validatorFor(name)) { done, _ ->
                            val currentTotalDone = (finishedBytes + done).coerceAtMost(totalBytes)
                            val percent = (currentTotalDone * 100 / totalBytes).toInt().coerceIn(0, 100)
                            _splashUpdateState.value = SplashUpdateState(
                                isChecking = false,
                                isUpdating = true,
                                progressPercent = percent,
                                message = "리소스 업데이트 중... ($percent%)"
                            )
                        }
                        if (outcome.ok) {
                            afterInstalled(name)
                        } else {
                            Log.w(LOG_TAG, "$name 업데이트 실패: ${resourceUpdater.lastError}")
                        }
                        finishedBytes += groupBytes
                    }
                }
            }

            finishSetup()
            startBackgroundUpdates(fetched)
            _splashUpdateState.value = SplashUpdateState(
                isChecking = false,
                isUpdating = false,
                progressPercent = 100,
                message = "최신 상태입니다",
                isReadyToDismiss = true
            )
        }
    }

    fun startModelDownload() {
        if (_modelSetup.value.phase == ModelSetupPhase.DOWNLOADING) return
        val sizeText = _modelSetup.value.sizeText
        setupJob = viewModelScope.launch {
            // 단계는 받아야 하는 파일 개수 기준이다
            val fileCount = setupGate.sumOf { (_, group) -> group.files.size }
            _modelSetup.value = ModelSetupState(ModelSetupPhase.DOWNLOADING, step = 1, stepCount = fileCount, sizeText = sizeText)
            announceSetup("${ResourceMessages.DOWNLOADING}. 약 ${sizeText.toSpeech()}입니다.")

            // 진행률은 받을 묶음 전체의 바이트 기준이다
            val totalBytes = setupGate.sumOf { (name, group) -> resourceUpdater.remainingBytes(name, group) }.coerceAtLeast(1L)
            val eta = DownloadEta()
            var announcedStep = 0
            fun report(doneBytes: Long) {
                val percent = (doneBytes * 100 / totalBytes).toInt().coerceIn(0, 100)
                val remaining = eta.remainingSeconds(doneBytes, totalBytes)?.let { DownloadEta.format(it) }
                _modelSetup.update { it.copy(progressPercent = percent, remainingText = remaining ?: it.remainingText) }
                val step = percent / 25 * 25
                if (step in 25..75 && step > announcedStep) {
                    announcedStep = step
                    announceSetup("다운로드 ${step}퍼센트${remaining?.let { ", 남은 시간 $it" } ?: ""}")
                }
            }

            val downloaded = gemmaDownloadMutex.withLock {
                var finishedBytes = 0L
                var ok = true
                var filesBefore = 0
                for ((name, group) in setupGate) {
                    val firstStep = filesBefore + 1
                    filesBefore += group.files.size
                    // 앞서 실패했다가 다시 시도하는 경우, 이미 설치된 묶음은 건너뛴다
                    if (resourceUpdater.state(name, group) == ResourceUpdater.State.UP_TO_DATE) continue
                    val groupBytes = resourceUpdater.remainingBytes(name, group)
                    val outcome = resourceUpdater.update(
                        name, group, validatorFor(name),
                        onFile = { index -> _modelSetup.update { it.copy(step = firstStep + index) } }
                    ) { done, _ -> report(finishedBytes + done) }
                    if (!outcome.ok) {
                        Log.w(LOG_TAG, "$name 다운로드 실패: ${resourceUpdater.lastError}")
                        ok = false
                        break
                    }
                    afterInstalled(name)
                    finishedBytes += groupBytes
                }
                ok
            }

            if (downloaded) {
                announceSetup(ResourceMessages.DONE)
                finishSetup()
                manifest?.let { startBackgroundUpdates(it) }
            } else {
                failSetup(ResourceMessages.INTERRUPTED, sizeText = sizeText)
            }
        }
    }

    /** 받던 것은 멈추고 메인으로 들어간다. 받은 부분은 남아 있어서 나중에 이어받는다. */
    fun skipModelSetup() {
        setupJob?.cancel()
        val editor = setupPrefs.edit()
        gemmaSkipKey?.let { editor.putBoolean(it, true) }
        ttsSkipKey?.let { editor.putBoolean(it, true) }
        sttSkipKey?.let { editor.putBoolean(it, true) }
        editor.apply()
        announceSetup("나중에 받기로 했습니다. 지금은 홈을 먼저 열고, 정밀 설명이 필요할 때 이어서 받아요.")
        finishSetup()
    }

    /**
     * 앱이 다시 화면에 나올 때 부른다. 다른 앱을 쓰는 사이 백그라운드에서 연결이 끊겨 받기가 멈춰 있으면 이어서 받는다.
     * "받는 중"으로 보이는데 실제로는 멈춘 경우와, 연결이 끊겨 중단된 경우가 해당한다. 모바일 데이터에서는 요금을 묻지 않고 받지 않는다.
     */
    fun resumeSetupIfStalled() {
        val state = _modelSetup.value
        val stalledDownload = state.phase == ModelSetupPhase.DOWNLOADING && setupJob?.isActive != true
        val interrupted = state.phase == ModelSetupPhase.FAILED && state.canDownload && connectivity?.isActiveNetworkMetered != true
        if (!stalledDownload && !interrupted) return
        if (setupGate.isEmpty()) {
            retryModelSetup()      // 서버 목록을 아직 못 받은 경우
        } else {
            _modelSetup.value = state.copy(phase = ModelSetupPhase.PROMPT)
            startModelDownload()
        }
    }

    fun retryModelSetup() {
        setupStarted = false
        _modelSetup.value = ModelSetupState()
        _splashUpdateState.value = SplashUpdateState()
        checkModelSetup()
    }

    private fun finishSetup() {
        _modelSetup.value = ModelSetupState(ModelSetupPhase.DONE)
    }

    private fun failSetup(message: String, canDownload: Boolean = true, sizeText: String = "") {
        _modelSetup.value = ModelSetupState(
            phase = ModelSetupPhase.FAILED,
            sizeText = sizeText,
            message = message,
            canDownload = canDownload
        )
        announceSetup(message)
    }

    /** 앱을 막 켠 직후에는 음성 엔진이 아직 준비 중일 수 있어서 잠깐 기다렸다가 말한다. */
    private fun announceSetup(text: String) {
        viewModelScope.launch {
            var waited = 0
            while (!speechManager.isReady() && waited < 3000) {
                delay(200)
                waited += 200
            }
            speechManager.speak(text)
        }
    }

    private fun formatSize(bytes: Long): String =
        if (bytes >= 1_000_000_000L) String.format(Locale.US, "%.1fGB", bytes / 1_000_000_000.0)
        else if (bytes >= 1_000_000L) "${bytes / 1_000_000L}MB"
        else if (bytes >= 1_000L) "${bytes / 1_000L}KB"
        else "${bytes}B"

    private fun String.toSpeech(): String = replace("GB", "기가바이트").replace("MB", "메가바이트").replace("KB", "킬로바이트")


    /**
     * Gemma 모델이 없으면 내려받는다. 코디 추천 설명과 신발/가방 사진 확인이 함께 쓰므로 어느 쪽에서든 부를 수 있고,
     * 동시에 여러 번 받지 않도록 한 번에 하나만 진행한다. 이미 있거나 받기에 성공하면 true.
     */
    private suspend fun ensureGemmaModel(): Boolean = gemmaDownloadMutex.withLock {
        if (llmEngine.isModelDownloaded()) return@withLock true

        val group = (manifest ?: resourceUpdater.fetchManifest()?.also { manifest = it })
            ?.let { resourceUpdater.usableGroup(it, ResourceManifest.GEMMA) }
        if (group == null) {
            Log.w(LOG_TAG, "Gemma 정보를 받지 못했습니다: ${resourceUpdater.lastError}")
            speechManager.speak(ResourceMessages.FAILED)
            return@withLock false
        }

        _stylistUiState.update {
            it.copy(
                isDownloadingModel = true,
                downloadProgressPercent = 0,
                downloadStatusMessage = ResourceMessages.DOWNLOADING
            )
        }
        speechManager.speak(ResourceMessages.DOWNLOADING)

        val outcome = resourceUpdater.update(ResourceManifest.GEMMA, group) { done, total ->
            val percent = if (total > 0) (done * 100 / total).toInt().coerceIn(0, 100) else 0
            _stylistUiState.update {
                it.copy(
                    downloadProgressPercent = percent,
                    downloadStatusMessage = "${ResourceMessages.DOWNLOADING} ($percent%)"
                )
            }
        }

        _stylistUiState.update { it.copy(isDownloadingModel = false) }
        if (!outcome.ok) {
            Log.w(LOG_TAG, "Gemma 다운로드 실패: ${resourceUpdater.lastError}")
            speechManager.speak(ResourceMessages.FAILED)
        }
        outcome.ok
    }

    /** 예전 방식으로 받아 둔 CLIP, Gemma 파일이 서버 목록과 같으면 다시 받지 않고 새 위치로 옮겨 쓴다. */
    private fun adoptLegacyFiles(manifest: ResourceManifest) {
        val filesDir = getApplication<Application>().filesDir
        File(filesDir, "mobileclip_s2_image.onnx").delete() // 앱 안의 모델을 복사해 두던 시절의 파일
        resourceUpdater.usableGroup(manifest, ResourceManifest.CLIP)?.let { group ->
            resourceUpdater.adoptLegacy(ResourceManifest.CLIP, group, group.files.associate { it.name to File(filesDir, "clip/${it.name}") })
        }
        resourceUpdater.usableGroup(manifest, ResourceManifest.GEMMA)?.let { group ->
            resourceUpdater.adoptLegacy(ResourceManifest.GEMMA, group, group.files.associate { it.name to File(filesDir, it.name) })
        }
    }

    /** 설치 전에 받은 파일을 검사한다. 규칙 표는 내용까지 확인하고, 문제가 있으면 그 이유를 돌려준다. */
    private fun validatorFor(name: String): (Map<String, File>) -> String? =
        when (name) {
            ResourceManifest.RULES -> { files ->
                val checked = FashionRules.check(files.getValue(ResourceManifest.RULES_FILE).readText())
                if (checked.rules == null) "규칙 표 검사에 실패했어요: ${checked.problems}" else null
            }
            ResourceManifest.IMAGE_CHECK -> { files ->
                ImageCheckModel.problemWith(files.getValue(ResourceManifest.IMAGE_CHECK_FILE).readText(Charsets.UTF_8))
                    ?.let { "사진 검사 파일 검사에 실패했어요: $it" }
            }
            ResourceManifest.PROFANITY -> { files ->
                ProfanityFilter.problemWith(files.getValue(ResourceManifest.PROFANITY_FILE).readText(Charsets.UTF_8))
                    ?.let { "비속어 사전 검사에 실패했어요: $it" }
            }
            ResourceManifest.TOXIC -> { files ->
                ToxicClassifier.problemWith(
                    files.getValue(ResourceManifest.TOXIC_CONFIG_FILE).readText(Charsets.UTF_8),
                    files.getValue(ResourceManifest.TOXIC_VOCAB_FILE).readLines(Charsets.UTF_8),
                    files.getValue(ResourceManifest.TOXIC_MODEL_FILE).readBytes()
                )?.let { "유해 표현 모델 검사에 실패했어요: $it" }
            }
            ResourceManifest.WAKEWORD -> { files ->
                WakeWordClassifier.problemWith(files.getValue(ResourceManifest.WAKEWORD_FILE).readBytes())
                    ?.let { "호출어 모델 검사에 실패했어요: $it" }
            }
            ResourceManifest.TTS -> { files ->
                SupertonicTtsEngine.problemWith(files)
                    ?.let { "AI 음성 모델 검사에 실패했어요: $it" }
            }
            ResourceManifest.STT -> { files ->
                SherpaOnnxSttEngine.problemWith(files)
                    ?.let { "온디바이스 음성인식 모델 검사에 실패했어요: $it" }
            }
            else -> { _ -> null }
        }

    /** 새 묶음이 설치된 뒤, 이미 읽어 둔 것을 버리고 새 것을 쓰게 한다. */
    private fun afterInstalled(name: String) {
        when (name) {
            ResourceManifest.RULES -> rulesRepository.reload()
            ResourceManifest.PROFANITY -> profanityRepository.reload()
            ResourceManifest.TOXIC -> toxicTextCheck.reload()
            ResourceManifest.IMAGE_CHECK -> imageCheckRepository.reload()
            ResourceManifest.WAKEWORD -> wakeWord.reloadModel()
            ResourceManifest.TTS -> {
                speechManager.reloadTtsEngine()
                _ttsDownloadState.update { it.copy(installed = SupertonicTtsEngine.isInstalled(resourceStore)) }
            }
            ResourceManifest.STT -> speechManager.reloadSttEngine()
            ResourceManifest.CLIP -> clipTagger.reload()
        }
    }

    private val _appInfo = MutableStateFlow(AppInfoState())
    val appInfo: StateFlow<AppInfoState> = _appInfo.asStateFlow()

    /** 앱 정보 화면을 열 때 부른다. 서버 목록을 다시 확인해서 설치된 버전과 최신 버전을 나란히 보여 준다. */
    fun refreshAppInfo() {
        _appInfo.update { it.copy(loading = true) }
        viewModelScope.launch {
            val fetched = resourceUpdater.fetchManifest()
            if (fetched != null) {
                manifest = fetched
                startBackgroundUpdates(fetched)
            }
            val serverMessage = if (fetched != null) "서버 리소스 목록을 확인했어요." else "서버에 연결하지 못해 최신 버전을 확인하지 못했어요."
            val nano = llmEngine.isNanoAvailable()

            val rows = withContext(Dispatchers.IO) {
                listOf(
                    Triple(ResourceManifest.RULES, "코디 규칙 표", "날씨와 상황에 맞는 코디 기준"),
                    Triple(ResourceManifest.PROFANITY, "비속어 사전", "커뮤니티 글·댓글을 올리기 전에 부적절한 표현 확인"),
                    Triple(ResourceManifest.TOXIC, "유해 표현 AI 모델", "사전이 놓치는 변형·문맥형 부적절한 표현 확인"),
                    Triple(ResourceManifest.IMAGE_CHECK, "사진 검사", "커뮤니티에 올릴 사진이 코디 사진인지 확인"),
                    Triple(ResourceManifest.WAKEWORD, "호출어 모델", "\"헤이 스타일\"이라고 부르면 음성 명령 시작"),
                    Triple(ResourceManifest.STT, "온디바이스 음성인식 (Silero VAD + SenseVoice)", "긴 문장 쉼표를 끊지 않고 오프라인에서 한국어 음성 인식"),
                    Triple(ResourceManifest.TTS, "AI 음성 모델 (Supertonic)", "기계음 대신 사람처럼 자연스러운 한국어 음성 생성"),
                    Triple(ResourceManifest.DETECTOR, "옷 인식 모델", "사진에서 옷 종류와 위치 찾기"),
                    Triple(ResourceManifest.CLIP, "사진 태그 모델 (CLIP)", "색, 무늬, 스타일 태그와 신발·가방 확인"),
                    Triple(ResourceManifest.GEMMA, "AI 코디 설명 (Gemma)", "코디 이유와 연출 팁 쓰기")
                ).map { (name, title, role) ->
                    val group = fetched?.let { resourceUpdater.usableGroup(it, name) }
                    val status = resourceUpdater.status(name, group)
                    val installedBytes = resourceUpdater.installedBytes(name)
                    ResourceInfoRow(
                        title = title,
                        role = role,
                        status = status,
                        installedVersion = resourceUpdater.installedVersion(name),
                        latestVersion = group?.version,
                        sizeText = if (installedBytes > 0) formatSize(installedBytes) else null,
                        note = infoNote(name, status, nano)
                    )
                }
            }
            _appInfo.value = AppInfoState(loading = false, serverMessage = serverMessage, rows = rows, nanoAvailable = nano)
        }
    }

    /** 설치되지 않았을 때 앱이 어떻게 동작하는지 알려 주는 문구. */
    private fun infoNote(name: String, status: ResourceStatus, nano: Boolean): String? {
        if (status != ResourceStatus.NOT_INSTALLED) return null
        return when (name) {
            ResourceManifest.RULES -> "앱에 들어 있는 기본 규칙을 쓰고 있어요."
            ResourceManifest.PROFANITY -> "앱에 들어 있는 기본 사전을 쓰고 있어요."
            ResourceManifest.IMAGE_CHECK -> "앱에 들어 있는 기본 검사 파일을 쓰고 있어요."
            ResourceManifest.TOXIC -> "없으면 사전으로만 비속어를 검사해요."
            ResourceManifest.DETECTOR -> "없으면 옷을 인식할 수 없어요."
            ResourceManifest.WAKEWORD -> "앱에 들어 있는 기본 모델을 쓰고 있어요."
            ResourceManifest.STT -> "아직 받기 전이라 기기 기본 음성인식을 쓰고 있어요. Wi-Fi에서 자동으로 받아요."
            ResourceManifest.TTS -> "설치하지 않으면 기기 기본 음성을 써요. 설정 → 소리 및 호출어에서 받을 수 있어요."
            ResourceManifest.CLIP -> "없으면 색·무늬 태그와 신발·가방 확인을 쓸 수 없어요."
            else -> if (nano) "이 기기의 Google AI Core를 쓰기 때문에 받지 않아도 돼요." else "없으면 코디 설명이 규칙 기반 문장으로 나와요."
        }
    }

    private fun startBackgroundUpdates(manifest: ResourceManifest) {
        viewModelScope.launch { updateInBackground(manifest) }
    }

    /**
     * 이미 설치된 묶음에 새 버전이 있으면 사용 중에 조용히 받는다. 규칙, 옷 인식 모델, CLIP은 작아서 자동으로 받고,
     * 큰 Gemma는 모바일 데이터에서는 받지 않는다. 처음 설치해야 하는 CLIP, Gemma는 준비 화면의 몫이라 건너뛴 사용자에게
     * 몰래 받지 않는다. 옷 인식 모델과 규칙은 앱에 내장본이 있으므로 처음 받아도 된다.
     */
    private suspend fun updateInBackground(manifest: ResourceManifest) {
        val metered = connectivity?.isActiveNetworkMetered == true
        gemmaDownloadMutex.withLock {
            var announced = false
            for (name in listOf(ResourceManifest.RULES, ResourceManifest.PROFANITY, ResourceManifest.TOXIC, ResourceManifest.IMAGE_CHECK, ResourceManifest.WAKEWORD, ResourceManifest.STT, ResourceManifest.TTS, ResourceManifest.DETECTOR, ResourceManifest.CLIP, ResourceManifest.GEMMA)) {
                val group = resourceUpdater.usableGroup(manifest, name) ?: continue
                val state = resourceUpdater.state(name, group)
                if (state == ResourceUpdater.State.UP_TO_DATE) continue
                if (state == ResourceUpdater.State.MISSING && (name == ResourceManifest.CLIP || name == ResourceManifest.GEMMA || name == ResourceManifest.TTS)) continue
                if ((name == ResourceManifest.GEMMA || name == ResourceManifest.TTS || name == ResourceManifest.STT) && metered) continue
                if (!llmEngine.hasEnoughSpace(resourceUpdater.remainingBytes(name, group))) continue

                if (!announced) {
                    announced = true
                    onResourceDownloading(true)
                }
                val outcome = resourceUpdater.update(name, group, validatorFor(name))
                if (outcome.ok) afterInstalled(name) else Log.w(LOG_TAG, "$name 업데이트 실패: ${resourceUpdater.lastError}")
            }
            if (announced) onResourceDownloading(false)
        }
    }

    private var outfitPlan: OutfitPlan? = null
    private var outfitRequest: LlmStylistRequest? = null
    private var outfitIndex = 0

    // 옷장에서 사용자가 고른 옷. 있으면 이 옷을 포함한 코디를 추천한다.
    private val _selectedItemIds = MutableStateFlow<Set<Long>>(emptySet())
    val selectedItemIds: StateFlow<Set<Long>> = _selectedItemIds.asStateFlow()

    fun toggleItemSelection(item: ClothingItem) {
        val selected = item.id !in _selectedItemIds.value
        _selectedItemIds.update { if (selected) it + item.id else it - item.id }
        speechManager.speak(selectionSpeech(item, selected, _selectedItemIds.value.size))
    }

    private fun selectItem(item: ClothingItem, navigateToCloset: Boolean = false) {
        if (navigateToCloset) {
            _selectedTab.value = 1
            _tabRequests.tryEmit(1)
        }
        val name = ClothingProfile.shortSpeechName(item)
        if (item.id in _selectedItemIds.value) {
            speechManager.speak("${name}은 이미 선택되어 있습니다. 현재 ${_selectedItemIds.value.size}벌 선택됨")
            return
        }
        _selectedItemIds.update { it + item.id }
        speechManager.speak(selectionSpeech(item, selected = true, count = _selectedItemIds.value.size))
    }

    fun clearItemSelection() {
        _selectedItemIds.value = emptySet()
        speechManager.speak("선택을 모두 해제했습니다.")
    }

    fun requestOnDeviceLlmRecommendation(emotionHint: String? = null) =
        runRecommendation(emotionHint = emotionHint)

    private fun runRecommendation(
        overridePreferences: StylePreferences? = null,
        emotionHint: String? = null
    ) {
        viewModelScope.launch {
            _stylistUiState.update { it.copy(isGenerating = true, llmResponse = null, currentOutfitItems = emptyList()) }

            val request = LlmStylistRequest(
                weatherInfo = _stylistUiState.value.weatherInput,
                situation = _stylistUiState.value.situationInput,
                closetItems = closetItems.value,
                pinned = closetItems.value.filter { it.id in _selectedItemIds.value },
                preferences = overridePreferences ?: communityPreferences.preferences(),
                emotionHint = emotionHint
            )
            val plan = OutfitPlanner.plan(request, withContext(Dispatchers.IO) { rulesRepository.current() })
            outfitPlan = plan
            outfitRequest = request
            outfitIndex = 0

            // 고른 옷끼리 함께 입을 수 없으면 이유만 알려 주고 끝낸다
            plan.problem?.let { problem ->
                _stylistUiState.update {
                    it.copy(
                        isGenerating = false,
                        llmResponse = LlmStylistResponse(
                            engineName = "시스템 안내",
                            recommendedOutfits = "고른 옷으로는 코디를 만들 수 없어요.",
                            reasoning = problem,
                            matchingTip = "옷 선택을 바꾼 뒤 다시 추천받아 보세요."
                        ),
                        outfitPosition = null,
                        canShowNextOutfit = false
                    )
                }
                speechManager.speak("고른 옷으로는 코디를 만들 수 없어요. $problem")
                return@launch
            }

            // 추천할 코디를 만들 수 없으면 AI 모듈을 내려받을 필요가 없다
            if (plan.outfits.isEmpty()) {
                // 옷이 조금이라도 있으면 가진 옷에 어울리는 옷을 제안하고, 하나도 없으면 등록을 안내한다
                val suggestion = plan.suggestion
                val response = if (suggestion != null) {
                    llmEngine.describeSuggestion(suggestion, request)
                } else {
                    buildGuidance(request, plan)
                }
                _stylistUiState.update {
                    it.copy(isGenerating = false, llmResponse = response, outfitPosition = null, canShowNextOutfit = false)
                }
                speechManager.speak(
                    if (suggestion != null) {
                        "코디를 완성할 옷이 부족해서 어울리는 옷을 제안해 드릴게요. ${response.recommendedOutfits}. 이유: ${response.reasoning}. 팁: ${response.matchingTip}"
                    } else {
                        "${response.recommendedOutfits} ${response.reasoning}"
                    }
                )
                return@launch
            }

            // Gemini Nano를 바로 쓸 수 있으면 Gemma 모델을 내려받을 필요가 없다
            if (llmEngine.isNanoAvailable() || llmEngine.isModelDownloaded()) {
                speechManager.speak("온디바이스 AI 맞춤 코디 분석을 시작합니다.")
            } else if (ensureGemmaModel()) {
                speechManager.speak("${ResourceMessages.DONE}. AI 맞춤 코디 분석을 시작합니다.")
            }

            presentOutfit(speechPrefix = "AI 코디 추천 결과입니다.")
        }
    }

    /** 다음 순위 코디를 보여 준다. 마지막 코디 다음에는 처음 코디로 돌아간다. */
    fun showNextOutfit() {
        val plan = outfitPlan
        if (plan == null || plan.outfits.size < 2) {
            speechManager.speak("다른 코디가 없습니다. 먼저 코디 추천을 받아 주세요.")
            return
        }
        viewModelScope.launch {
            outfitIndex = (outfitIndex + 1) % plan.outfits.size
            presentOutfit(speechPrefix = "다른 코디입니다.")
        }
    }

    private suspend fun presentOutfit(speechPrefix: String) {
        val plan = outfitPlan ?: return
        val request = outfitRequest ?: return
        val outfit = plan.outfits[outfitIndex]
        _stylistUiState.update { it.copy(isGenerating = true, llmResponse = null, currentOutfitItems = emptyList()) }

        val response = llmEngine.describeOutfit(outfit, request, plan.warnings)

        _stylistUiState.update {
            it.copy(
                isGenerating = false,
                llmResponse = response,
                outfitPosition = "${outfitIndex + 1} / ${plan.outfits.size}",
                canShowNextOutfit = plan.outfits.size > 1,
                currentOutfitItems = outfit.items + outfit.accessories
            )
        }
        // 화면 읽기(토크백)를 쓰면 긴 낭독을 보내지 않는다. 요약은 화면 글이 읽고, 자세한 내용은 오른쪽으로 밀어 듣는다
        if (isScreenReaderOn(getApplication())) return   // 결과 화면의 안내 글(liveRegion)이 요약을 읽는다
        speechManager.speak("$speechPrefix ${response.recommendedOutfits}. 추천 이유: ${response.reasoning}. 연출 팁: ${response.matchingTip}")
    }

    /** 코디를 만들 수 없을 때(옷이 없거나 종류가 부족할 때)의 안내. */
    private fun buildGuidance(request: LlmStylistRequest, plan: OutfitPlan): LlmStylistResponse {
        val empty = request.closetItems.isEmpty()
        return LlmStylistResponse(
            engineName = "시스템 안내",
            recommendedOutfits = if (empty) "내 옷장에 등록된 옷이 없습니다." else "코디를 만들 옷이 부족합니다.",
            reasoning = if (empty) {
                "카메라 스캔을 통해 상의, 하의, 아우터 등 옷을 먼저 옷장에 등록해 주세요."
            } else {
                "${plan.missing.joinToString(", ")}을(를) 먼저 옷장에 등록해 주세요. 상의와 하의 또는 원피스가 있으면 코디를 만들 수 있어요."
            },
            matchingTip = "홈이나 옷장의 [옷 등록하기]로 카메라를 켜고, 옷이 인식되면 [옷장에 저장]을 눌러 주세요."
        )
    }

    fun handleVoiceCommand(command: VoiceCommand) {
        // 상황 선택 화면에서는 "데이트로 골라줘", "선택 완료"를 옷장 검색/선택보다 먼저 상황 조작으로 푼다
        if (conceptScreenActive && command in CONCEPT_SCREEN_COMMANDS) {
            val action = com.jeoninhighschool.vstyle.ai.ConceptVoiceParser.parse(speechManager.lastRecognizedText.value.orEmpty())
            if (action != null) {
                _conceptVoice.tryEmit(action)
                return
            }
        }
        when (command) {
            VoiceCommand.SCAN -> {
                if (!cameraScreenActive) {
                    // 음성만으로 등록을 시작할 수 있게: 카메라 화면을 열고, 인식되면 앱이 "등록할까요?"를 묻는다
                    setSelectedTab(0)
                    speechManager.speak(
                        "옷을 화면 가운데에 비춰 주세요. 인식되면 등록할지 물어볼게요.",
                        android.speech.tts.TextToSpeech.QUEUE_ADD
                    )
                    return
                }
                val currentResult = _cameraUiState.value.aiResult
                val main = currentResult?.mainItem
                val firstItem = currentResult?.items?.firstOrNull()
                if (main is MainItem.Clothing) {
                    // 주된 항목(화면 중앙에 가깝고 점수가 높은 것)이 옷이면 그 옷을 등록한다
                    saveDetectedItemToCloset(main.item)
                } else if (main is MainItem.Accessory && _cameraUiState.value.pendingItem != null) {
                    registerPendingItem()
                } else if (firstItem != null) {
                    saveDetectedItemToCloset(firstItem)
                } else if (_cameraUiState.value.pendingItem != null) {
                    registerPendingItem()
                } else {
                    speechManager.speak("감지된 의류가 없습니다. 카메라인 중앙에 옷을 비춰주세요.")
                }
            }
            VoiceCommand.REGISTER -> handleVoiceCommand(VoiceCommand.SCAN)
            VoiceCommand.SEARCH -> searchCloset(speechManager.lastRecognizedText.value.orEmpty())
            VoiceCommand.SELECT_ITEM -> {
                val spoken = speechManager.lastRecognizedText.value.orEmpty()
                // 커뮤니티 화면에서는 "1번 선택해줘"가 옷장이 아니라 보고 있는 글의 투표 선택이다
                val voteChoice = if (communityScreenActive) parseVoteChoice(spoken) else null
                if (voteChoice != null) {
                    emitCommunityAction(CommunityVoiceAction(CommunityVoiceAction.Type.VOTE, voteChoice))
                } else {
                    selectClosetItemByVoice(spoken)
                }
            }
            VoiceCommand.CLEAR_SELECTION -> clearItemSelection()
            VoiceCommand.GOTO_CLOSET -> setSelectedTab(1)
            VoiceCommand.GOTO_CAMERA -> setSelectedTab(0)
            VoiceCommand.NEXT_OUTFIT -> showNextOutfit()
            VoiceCommand.GOTO_HOME -> _tabRequests.tryEmit(SCREEN_HOME)
            VoiceCommand.GOTO_COMMUNITY -> _tabRequests.tryEmit(SCREEN_COMMUNITY)
            VoiceCommand.COMMUNITY_POST -> {
                val spoken = speechManager.lastRecognizedText.value.orEmpty()
                _communityVoicePostRequests.tryEmit(spoken)
            }
            VoiceCommand.GOTO_SETTINGS -> _tabRequests.tryEmit(SCREEN_SETTINGS)
            VoiceCommand.GO_BACK -> _appVoiceActions.tryEmit(AppVoiceAction.BACK)
            VoiceCommand.GUIDE_ON -> _appVoiceActions.tryEmit(AppVoiceAction.GUIDE_ON)
            VoiceCommand.GUIDE_OFF -> _appVoiceActions.tryEmit(AppVoiceAction.GUIDE_OFF)
            VoiceCommand.UNDO_REGISTER -> undoLastRegistration()
            VoiceCommand.EDIT_ITEM -> editClosetItemByVoice(speechManager.lastRecognizedText.value.orEmpty())
            VoiceCommand.SHARE_OUTFIT -> _shareRequests.tryEmit(ShareVoiceRequest.SEND)
            VoiceCommand.READ_SHARE_COMMENTS -> _shareRequests.tryEmit(ShareVoiceRequest.READ)
            VoiceCommand.POST_LIKE -> emitCommunityAction(CommunityVoiceAction(CommunityVoiceAction.Type.LIKE))
            VoiceCommand.POST_COMMENT -> emitCommunityAction(CommunityVoiceAction(CommunityVoiceAction.Type.COMMENT))
            VoiceCommand.POST_VOTE -> {
                val choice = parseVoteChoice(speechManager.lastRecognizedText.value.orEmpty())
                if (choice == null) {
                    speechManager.speak("1번과 2번 중 어느 쪽에 투표할까요? 예를 들어 1번에 투표해줘, 라고 말씀해 주세요.")
                } else {
                    emitCommunityAction(CommunityVoiceAction(CommunityVoiceAction.Type.VOTE, choice))
                }
            }
            VoiceCommand.RECOMMEND -> {
                val spoken = speechManager.lastRecognizedText.value.orEmpty()
                val slots = StylistUtteranceParser.extract(spoken)
                recommendFromVoiceSlots(slots, speechManager.lastRecognizedEmotion.value)
            }
            VoiceCommand.READ_AGAIN -> {
                val llmRes = _stylistUiState.value.llmResponse
                if (llmRes != null) {
                    speechManager.speak("추천 결과: ${llmRes.recommendedOutfits}. 이유: ${llmRes.reasoning}")
                } else {
                    speechManager.speak("현재 코디 추천 결과가 없습니다.")
                }
            }
            VoiceCommand.STOP -> speechManager.stopSpeaking()
            VoiceCommand.UNKNOWN -> {
                val spoken = speechManager.lastRecognizedText.value.orEmpty()
                val emotionHint = speechManager.lastRecognizedEmotion.value
                val quickRule = ClosetQueryParser.parse(spoken)
                // 1) 옷 조건 단발 발화 또는 직전 검색 필터에 대한 가벼운 이어 말하기는 LLM 없이 즉시 처리
                if (!quickRule.isEmpty || ClosetQueryParser.shouldMergeFollowUp(spoken, lastClosetFilter, quickRule)) {
                    searchCloset(spoken)
                    return
                }
                // 2) 규칙에 안 걸리는 긴 자유 발화는 온디바이스 LLM 단발 라우터로 의도(RECOMMEND/SEARCH)와 슬롯을 추출
                viewModelScope.launch {
                    val state = _stylistUiState.value
                    when (val action = llmEngine.interpretFreeFormUtterance(spoken, state.weatherInput, state.situationInput)) {
                        is FreeFormVoiceAction.Recommend -> {
                            recommendFromVoiceSlots(
                                slots = StylistSpeechSlots(weather = action.weather, situation = action.situation),
                                emotionHint = emotionHint
                            )
                        }
                        is FreeFormVoiceAction.Search -> {
                            applyClosetSearch(spoken, resolveClosetFilterWithPrevious(spoken, action.filter))
                        }
                        null -> {
                            Log.d(LOG_TAG, "음성 명령 해석 실패(규칙·LLM 모두 없음): \"$spoken\"")
                            speechManager.speak("명령어를 이해하지 못했습니다. 스캔, 옷장, 코디 추천, 파란 청바지 찾아줘 등을 말씀해주세요.")
                        }
                    }
                }
            }
        }
    }

    private fun recommendFromVoiceSlots(slots: StylistSpeechSlots, emotionHint: String?) {
        // 발화 속 날씨·상황이 있으면 먼저 UI 입력 상태를 갱신한 뒤 runRecommendation이 읽게 한다
        _stylistUiState.update { current ->
            current.copy(
                weatherInput = slots.weather?.takeIf { it.isNotBlank() } ?: current.weatherInput,
                situationInput = slots.situation?.takeIf { it.isNotBlank() } ?: current.situationInput
            )
        }
        _tabRequests.tryEmit(SCREEN_OUTFIT_RESULT)
        requestOnDeviceLlmRecommendation(emotionHint = emotionHint)
    }

    fun toggleLiveAnalysis() {
        val newStatus = !_cameraUiState.value.isLiveAnalysisEnabled
        _cameraUiState.update { it.copy(isLiveAnalysisEnabled = newStatus) }
        if (newStatus) {
            speechManager.speak("AI 스캔을 시작합니다.")
        } else {
            speechManager.speak("AI 스캔을 정지합니다.")
        }
    }

    fun switchCameraLens() {
        _cameraUiState.update {
            val newFacing = if (it.lensFacing == CameraSelector.LENS_FACING_BACK) {
                CameraSelector.LENS_FACING_FRONT
            } else {
                CameraSelector.LENS_FACING_BACK
            }
            it.copy(lensFacing = newFacing)
        }
        speechManager.speak("카메라 전환")
    }

    private val _pendingNfcWriteItem = MutableStateFlow<ClothingItem?>(null)
    val pendingNfcWriteItem: StateFlow<ClothingItem?> = _pendingNfcWriteItem.asStateFlow()

    private val _lastTagNotice = MutableStateFlow<TagNotice?>(null)
    val lastTagNotice: StateFlow<TagNotice?> = _lastTagNotice.asStateFlow()

    fun startNfcWrite(item: ClothingItem) {
        _pendingNfcWriteItem.value = item
        val msg = "${ClothingProfile.shortSpeechName(item)} NFC 태그 쓰기 대기 중입니다. 휴대폰 뒷면에 태그를 대 주세요."
        _lastTagNotice.value = null
        speechManager.speak(msg)
    }

    fun cancelNfcWrite() {
        _pendingNfcWriteItem.value = null
    }

    fun clearTagNotice() {
        _lastTagNotice.value = null
    }

    fun handleNfcIntent(intent: Intent) {
        val target = _pendingNfcWriteItem.value
        if (target != null) {
            val tag = NfcTagManager.extractTag(intent) ?: return
            viewModelScope.launch(Dispatchers.IO) {
                when (val result = NfcTagManager.writeTag(tag, target)) {
                    is NfcWriteResult.Success -> {
                        _pendingNfcWriteItem.value = null
                        val msg = "${ClothingProfile.shortSpeechName(target)}을(를) NFC 태그에 등록했습니다."
                        _lastTagNotice.value = TagNotice(msg, isSuccess = true, item = target)
                        speechManager.speak(msg)
                    }
                    is NfcWriteResult.Error -> {
                        _lastTagNotice.value = TagNotice(result.message, isSuccess = false)
                        speechManager.speak(result.message)
                    }
                }
            }
            return
        }
        val itemId = NfcTagManager.readItemId(intent) ?: return
        handleScannedTagItem(itemId, source = "NFC")
    }

    fun handleScannedTagItem(itemId: Long, source: String): ClothingItem? {
        val item = closetItems.value.firstOrNull { it.id == itemId }
        if (item == null) {
            val msg = "태그의 옷 정보(번호 $itemId)가 내 옷장에 없습니다. 삭제되었거나 다른 기기의 태그일 수 있습니다."
            _lastTagNotice.value = TagNotice(msg, isSuccess = false)
            speechManager.speak(msg)
            return null
        }
        val name = ClothingProfile.shortSpeechName(item)
        val msg = "$source 태그 확인: $name. 종류는 ${item.category}, 입는 계절은 ${ClothingProfile.seasonText(item)}입니다."
        _lastTagNotice.value = TagNotice(msg, isSuccess = true, item = item)
        speechManager.speak(msg)
        return item
    }

    override fun onCleared() {
        super.onCleared()
        wakeWord.destroy()
        speechManager.destroy()
        clipTagger.release()
    }
}

private val ITEM_NUMBER_REGEX = Regex("(\\d+)\\s*번")

/** "1번 선택해줘" 같은 발화에서 1부터 시작하는 항목 번호를 꺼낸다. */
internal fun parseItemNumber(text: String): Int? =
    ITEM_NUMBER_REGEX.find(text)?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it > 0 }

/** 선택/해제 음성 안내 문장. 색상·소재까지 읽어 같은 종류의 옷도 구분되게 한다. */
internal fun selectionSpeech(item: ClothingItem, selected: Boolean, count: Int): String {
    val name = ClothingProfile.shortSpeechName(item)
    return if (selected) "$name 선택됨, ${count}벌 선택" else "$name 선택 해제, ${count}벌 선택"
}

/**
 * 커뮤니티 글쓰기용 추천 코디 선택 목록을 만든다.
 * 완성 코디가 있으면 상위 추천 조합을, 상·하의/원피스가 부족할 때는 보유한 아이템 묶음·단품을 돌려준다.
 */
internal fun buildCommunityOutfitOptions(items: List<ClothingItem>, plan: OutfitPlan): List<CommunityOutfitOption> {
    if (items.isEmpty()) return emptyList()
    if (plan.outfits.isNotEmpty()) {
        return plan.outfits.mapIndexed { idx, outfit ->
            val summary = outfit.items.joinToString(" + ") { it.label }.take(200)
            CommunityOutfitOption(
                title = "추천 ${idx + 1} · $summary",
                summary = summary,
                items = outfit.items,
                reasons = outfit.reasons
            )
        }
    }
    val missingNote = if (plan.missing.isNotEmpty()) {
        "아직 ${plan.missing.joinToString("·")} 조합이 부족해 보유 아이템을 보여드려요."
    } else {
        "등록된 보유 아이템을 바로 선택해 올릴 수 있어요."
    }
    return buildList {
        if (items.size >= 2) {
            val bundle = items.take(4)
            val bundleSummary = bundle.joinToString(" + ") { it.label }.take(200)
            add(
                CommunityOutfitOption(
                    title = "내 보유 아이템 묶음 (${bundle.size}개) · $bundleSummary",
                    summary = bundleSummary,
                    items = bundle,
                    reasons = listOf(missingNote)
                )
            )
        }
        items.take(6).forEach { item ->
            val summary = item.label.take(200)
            add(
                CommunityOutfitOption(
                    title = "내 아이템 · [${item.category}] $summary",
                    summary = summary,
                    items = listOf(item),
                    reasons = listOf(missingNote)
                )
            )
        }
    }
}

data class OutfitShareDraft(
    val situation: String?,
    val outfitSummary: String,
    val content: String,
    val imageAlt: String,
    val photoCount: Int
)

/** 코디 추천의 자유 입력/음성 상황 문구를 커뮤니티 서버가 허용하는 상황 값 4종으로 맞춘다. */
internal fun normalizeShareSituation(concept: String): String? = when {
    "등교" in concept || "출근" in concept || "면접" in concept -> "등교/출근"
    "데이트" in concept -> "데이트"
    "운동" in concept || "야외" in concept -> "운동"
    "일상" in concept || "데일리" in concept -> "일상"
    else -> null
}

/** 코디 추천 결과로 커뮤니티 확인 팝업에 띄울 글 초안·요약·대체 텍스트를 만든다. */
internal fun createOutfitShareDraft(
    concept: String,
    items: List<ClothingItem>,
    response: LlmStylistResponse,
    photoCount: Int
): OutfitShareDraft? {
    if (items.isEmpty()) return null
    val situation = normalizeShareSituation(concept)
    val outfitSummary = items.joinToString(" + ") { it.label }.take(200)
    val sitPrefix = situation?.let { "[$it] " } ?: ""
    val reasonSnippet = response.reasoning.lineSequence().firstOrNull()?.trim()?.take(120).orEmpty()
    val content = buildString {
        append("${sitPrefix}${outfitSummary} 코디를 추천받았어요!")
        if (reasonSnippet.isNotEmpty()) append("\n$reasonSnippet")
    }.take(900)
    return OutfitShareDraft(
        situation = situation,
        outfitSummary = outfitSummary,
        content = content,
        imageAlt = outfitSummary.take(300),
        photoCount = photoCount
    )
}
