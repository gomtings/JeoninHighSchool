package com.jeoninhighschool.vstyle.ai

import ai.onnxruntime.OrtEnvironment
import android.util.Log

/**
 * ONNX Runtime 환경. 이 라이브러리(onnxruntime-android)는 의존성을 추가하는 것만으로 Microsoft 텔레메트리(1DS)가
 * 자동으로 켜지는 구조라서, 기기 정보를 보내지 않도록 두 겹으로 막는다.
 * 1) AndroidManifest에서 자동 시작 장치(TelemetryInitializer)를 제거해 텔레메트리 클라이언트가 만들어지지 않게 한다.
 * 2) 환경을 만들 때 setTelemetry(false)로 명시적으로 끈다.
 * ONNX 환경은 반드시 여기서 가져온다.
 */
object OrtRuntime {
    private const val TAG = "OrtRuntime"

    val environment: OrtEnvironment by lazy {
        OrtEnvironment.getEnvironment().also { env ->
            try {
                env.setTelemetry(false)
            } catch (e: Exception) {
                Log.w(TAG, "텔레메트리를 끄지 못했습니다", e)
            }
        }
    }
}
