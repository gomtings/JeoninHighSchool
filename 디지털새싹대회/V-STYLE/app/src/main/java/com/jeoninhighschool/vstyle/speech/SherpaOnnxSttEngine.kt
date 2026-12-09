package com.jeoninhighschool.vstyle.speech

import com.jeoninhighschool.vstyle.ai.ResourceManifest
import com.jeoninhighschool.vstyle.ai.ResourceStore
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineSenseVoiceModelConfig
import com.k2fsa.sherpa.onnx.SileroVadModelConfig
import com.k2fsa.sherpa.onnx.Vad
import com.k2fsa.sherpa.onnx.VadModelConfig
import java.io.Closeable
import java.io.File

/**
 * sherpa-onnx 기반 온디바이스 VAD(Silero VAD) + STT(SenseVoice-Small) 통합 엔진.
 *
 * 전처리(Mel-spectrogram, LFR, CMVN), 음성 구간 검출(Silero VAD), CTC 디코딩, ITN 및
 * 감정/이벤트 태그 추출을 모두 sherpa-onnx 네이티브 레이어에서 처리한다.
 */
class SherpaOnnxSttEngine private constructor(
    private val vad: Vad,
    private val recognizer: OfflineRecognizer
) : Closeable {

    data class RecognitionResult(
        val text: String,
        val lang: String = "",
        val emotion: String = "",
        val event: String = ""
    )

    /** 새 발화 수음을 시작하기 전에 VAD 내부 상태와 버퍼를 비운다. */
    fun resetVad() {
        vad.reset()
        vad.clear()
    }

    /** 16kHz float(-1.0..1.0) 오디오 조각을 Silero VAD에 넣고 현재 발화 감지 여부를 돌려준다. */
    fun acceptVadAudio(samples: FloatArray): Boolean {
        vad.acceptWaveform(samples)
        return vad.isSpeechDetected()
    }

    /** VAD가 끝맺은 발화 구간이 있으면 꺼내 돌려준다. 아직 없으면 null. */
    fun popCompletedSegment(): FloatArray? {
        if (vad.empty()) return null
        val samples = vad.front().samples
        vad.pop()
        return samples
    }

    /** 최대 수음 시간 도달 시 아직 끝나지 않은 발화를 강제로 마감해 꺼낸다. */
    fun flushSegment(): FloatArray? {
        vad.flush()
        return popCompletedSegment()
    }

    /** VAD가 잘라 준 발화 구간을 SenseVoice로 인식한다. */
    fun transcribe(samples: FloatArray): RecognitionResult {
        if (samples.isEmpty()) return RecognitionResult(text = "")
        val stream = recognizer.createStream()
        return try {
            stream.acceptWaveform(samples, SAMPLE_RATE)
            recognizer.decode(stream)
            val result = recognizer.getResult(stream)
            val rawText = result.text
            val emotion = result.emotion.trim().ifEmpty {
                extractSenseVoiceEmotionTag(rawText).orEmpty()
            }
            RecognitionResult(
                text = stripSenseVoiceTags(rawText),
                lang = result.lang.trim(),
                emotion = emotion,
                event = result.event.trim()
            )
        } finally {
            runCatching { stream.release() }
        }
    }

    override fun close() {
        runCatching { vad.release() }
        runCatching { recognizer.release() }
    }

    companion object {
        const val SAMPLE_RATE = 16_000
        const val VAD_WINDOW_SAMPLES = 512      // 32ms @ 16kHz (Silero VAD 표준 윈도우)

        private const val VAD_THRESHOLD = 0.50f
        private const val VAD_MIN_SILENCE_SEC = 2.2f   // 문장 중간 짧은 쉼(2.2초 미만) 허용
        private const val VAD_MIN_SPEECH_SEC = 0.20f
        private const val VAD_MAX_SPEECH_SEC = 25.0f   // 긴 자유 발화 최대 25초

        private val REQUIRED_FILES = listOf(
            ResourceManifest.STT_VAD_MODEL,
            ResourceManifest.STT_MODEL,
            ResourceManifest.STT_TOKENS
        )

        /** [ResourceStore]에 Silero VAD + SenseVoice 파일 3개가 모두 설치되어 있는지 확인한다. */
        fun isInstalled(store: ResourceStore): Boolean =
            REQUIRED_FILES.all { store.file(ResourceManifest.STT, it) != null }

        /** [ResourceUpdater] 설치 전 유효성 검사. 문제가 있으면 이유 문자열, 통과면 null. */
        fun problemWith(files: Map<String, File>): String? {
            for (name in REQUIRED_FILES) {
                val f = files[name] ?: return "$name 파일이 없습니다"
                if (!f.isFile || f.length() <= 0L) return "$name 파일이 비어 있습니다"
            }
            val vadFile = files.getValue(ResourceManifest.STT_VAD_MODEL)
            val modelFile = files.getValue(ResourceManifest.STT_MODEL)
            val tokensFile = files.getValue(ResourceManifest.STT_TOKENS)
            val hasTokens = try {
                tokensFile.bufferedReader(Charsets.UTF_8).use { reader ->
                    reader.lineSequence().any { it.isNotBlank() }
                }
            } catch (e: Exception) {
                return "${ResourceManifest.STT_TOKENS}을 읽지 못했어요: ${e.message}"
            }
            if (!hasTokens) return "${ResourceManifest.STT_TOKENS}에 토큰이 없습니다"

            return try {
                fromFiles(vadFile, modelFile, tokensFile).close()
                null
            } catch (e: Throwable) {
                "sherpa-onnx STT 모델 검사 실패: ${e.message}"
            }
        }

        /** [ResourceStore]에서 sherpa-onnx VAD + SenseVoice 엔진을 연다. 미설치거나 손상 시 null. */
        fun fromStore(store: ResourceStore): SherpaOnnxSttEngine? {
            if (!isInstalled(store)) return null
            val vadFile = store.file(ResourceManifest.STT, ResourceManifest.STT_VAD_MODEL) ?: return null
            val modelFile = store.file(ResourceManifest.STT, ResourceManifest.STT_MODEL) ?: return null
            val tokensFile = store.file(ResourceManifest.STT, ResourceManifest.STT_TOKENS) ?: return null
            return runCatching { fromFiles(vadFile, modelFile, tokensFile) }.getOrNull()
        }

        private fun fromFiles(vadFile: File, modelFile: File, tokensFile: File): SherpaOnnxSttEngine {
            var vad: Vad? = null
            var recognizer: OfflineRecognizer? = null
            return try {
                vad = Vad(
                    assetManager = null,
                    config = VadModelConfig(
                        sileroVadModelConfig = SileroVadModelConfig(
                            model = vadFile.absolutePath,
                            threshold = VAD_THRESHOLD,
                            minSilenceDuration = VAD_MIN_SILENCE_SEC,
                            minSpeechDuration = VAD_MIN_SPEECH_SEC,
                            windowSize = VAD_WINDOW_SAMPLES,
                            maxSpeechDuration = VAD_MAX_SPEECH_SEC
                        ),
                        sampleRate = SAMPLE_RATE,
                        numThreads = 1,
                        provider = "cpu",
                        debug = false
                    )
                )
                recognizer = OfflineRecognizer(
                    assetManager = null,
                    config = OfflineRecognizerConfig(
                        featConfig = FeatureConfig(sampleRate = SAMPLE_RATE, featureDim = 80),
                        modelConfig = OfflineModelConfig(
                            senseVoice = OfflineSenseVoiceModelConfig(
                                model = modelFile.absolutePath,
                                language = "ko",
                                useInverseTextNormalization = true
                            ),
                            tokens = tokensFile.absolutePath,
                            numThreads = 2,
                            provider = "cpu",
                            debug = false
                        )
                    )
                )
                SherpaOnnxSttEngine(vad = vad, recognizer = recognizer)
            } catch (t: Throwable) {
                runCatching { recognizer?.release() }
                runCatching { vad?.release() }
                throw t
            }
        }
    }
}
