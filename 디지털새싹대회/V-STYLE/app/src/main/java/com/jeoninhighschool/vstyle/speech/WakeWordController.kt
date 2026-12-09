package com.jeoninhighschool.vstyle.speech

import android.content.Context
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/**
 * 호출어("헤이 스타일")로 음성 명령을 시작하게 하는 조정자.
 *
 * - 온디바이스 STT 활성([SpeechManager.onDeviceSttActive])일 때: 앱이 포그라운드이고 다른 녹음([micBusy])이
 *   없다면 `AudioRecord` 하나를 끄지 않고 유지하며 대기/일시정지(TTS 재생 중)/STT 수음 모드를 전환한다.
 * - 시스템 `SpeechRecognizer` 폴백 모드일 때: 마이크 독점 충돌을 막기 위해 듣기나 말하기 시작 시 감지기를 멈춘다.
 */
class WakeWordController(
    private val context: Context,
    private val scope: CoroutineScope,
    private val speech: SpeechManager,
    private val models: WakeWordModelRepository
) {

    private val enabled = MutableStateFlow(false)
    private val foreground = MutableStateFlow(false)
    private val micBusy = MutableStateFlow(false)   // 호출어 학습 녹음처럼 다른 곳이 마이크를 쓰는 동안 true
    private val retryTick = MutableStateFlow(0)   // 호출어 직후 명령 인식이 시작되지 못했을 때 다시 기다리기 위한 신호

    private val _active = MutableStateFlow(false)
    /** 지금 마이크로 호출어를 기다리고 있는지. 화면에 "대기 중" 표시를 하는 데 쓴다. */
    val active: StateFlow<Boolean> = _active.asStateFlow()

    private val main = Handler(Looper.getMainLooper())
    private var detector: WakeWordDetector? = null

    private data class DesiredState(
        val keepDetectorOpen: Boolean,
        val detectorPaused: Boolean,
        val showActiveBadge: Boolean,
        val onDeviceStt: Boolean
    )

    init {
        scope.launch {
            val baseReady = combine(enabled, foreground, micBusy) { on, fg, busy -> on && fg && !busy }
            val speechBusy = combine(speech.speaking, speech.isListening) { speaking, listening -> speaking to listening }
            combine(baseReady, speechBusy, speech.onDeviceSttActive, retryTick) { ready, (speaking, listening), onDevice, _ ->
                val busy = speaking || listening
                DesiredState(
                    // 온디바이스 STT 모드에서는 말하는/듣는 중에도 AudioRecord를 끄지 않는다
                    keepDetectorOpen = ready && (onDevice || !busy),
                    detectorPaused = busy,
                    showActiveBadge = ready && !busy,
                    onDeviceStt = onDevice
                )
            }.collect { desired -> apply(desired) }
        }
        scope.launch {
            // 껐거나 앱이 가려지면 모델을 메모리에서 내린다
            combine(enabled, foreground) { on, fg -> on && fg }.distinctUntilChanged().collect { keep ->
                if (!keep) {
                    speech.sharedAudioSource = null
                    detector?.stop()
                    detector = null
                }
            }
        }
    }

    /** 이 앱의 다른 기능(호출어 학습 녹음)이 마이크를 쓰는 동안 true로 두면 호출어 감지가 멈춘다. */
    fun setMicBusy(value: Boolean) {
        micBusy.value = value
    }

    fun setForeground(value: Boolean) {
        foreground.value = value
    }

    /** 호출어를 켜거나 끈다. */
    fun setEnabled(value: Boolean) {
        enabled.value = value
    }

    private fun apply(desired: DesiredState) {
        if (desired.keepDetectorOpen) {
            val d = detector ?: WakeWordDetector(
                context = context,
                wakeModel = models::bytes,
                continuous = { speech.isOnDeviceSttActive() },
                onError = ::onDetectorError,
                onWake = ::onWake
            ).also { detector = it }
            d.paused = desired.detectorPaused
            speech.sharedAudioSource = if (desired.onDeviceStt) {
                { d.attachCaptureSink() }
            } else {
                null
            }
            d.start()
            _active.value = desired.showActiveBadge
        } else {
            speech.sharedAudioSource = null
            detector?.stop()
            _active.value = false
        }
    }

    // 감지기 스레드에서 불린다
    private fun onDetectorError(error: Throwable) {
        _active.value = false
        enabled.value = false
        speech.sharedAudioSource = null
        detector = null
    }

    // 감지기 스레드에서 불린다
    private fun onWake() {
        _active.value = false
        val onDevice = speech.isOnDeviceSttActive()
        if (onDevice) {
            // AudioRecord 재활용 모드: 마이크 해제 대기가 필요 없으므로 즉시 명령 듣기를 시작한다
            main.post { speech.startListening(announcePrompt = false) }
            scope.launch {
                delay(RETRY_DELAY_MS)
                retryTick.value++
            }
        } else {
            scope.launch {
                delay(MIC_RELEASE_DELAY_MS)
                main.post { speech.startListening(announcePrompt = false) }
                launch {
                    delay(RETRY_DELAY_MS)
                    retryTick.value++
                }
            }
        }
    }

    /** 서버에서 새 모델을 받았을 때 부른다. 다음에 듣기 시작할 때 새 모델을 읽는다. */
    fun reloadModel() {
        speech.sharedAudioSource = null
        detector?.stop()
        detector = null
        retryTick.value++
    }

    fun destroy() {
        speech.sharedAudioSource = null
        detector?.stop()
        detector = null
    }

    private companion object {
        const val RETRY_DELAY_MS = 4000L
        const val MIC_RELEASE_DELAY_MS = 80L
    }
}
