package com.jeoninhighschool.vstyle.ui

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager

/**
 * V-STYLE 전용 햅틱 피드백 엔진.
 * 배리어프리 사용자 및 시각 보조를 위해 각 메뉴 및 조작마다 고유한 촉각 패턴(진동 길이, 강도, 리듬)을 제공하며,
 * 물리 버튼을 실제로 누르고 떼는 듯한 스위치 반발력(Press Down & Release)을 연출한다.
 */
object VStyleHaptics {

    private fun getVibrator(context: Context): Vibrator? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val manager = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
            manager?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
    }

    private fun vibrate(context: Context, effect: (Vibrator) -> Unit) {
        val vibrator = getVibrator(context) ?: return
        if (!vibrator.hasVibrator()) return
        try {
            effect(vibrator)
        } catch (_: Exception) {
            // 무음 모드나 기기 햅틱 제한 상태 등 예외 안전 처리
        }
    }

    /** 1. 물리 버튼 누름 (Press Down): 기계식 스위치가 걸리며 쑥 들어가는 날카로운 틱 */
    fun btnPressDown(context: Context) {
        vibrate(context) { v ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                v.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_CLICK))
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                v.vibrate(VibrationEffect.createOneShot(14, 180))
            } else {
                @Suppress("DEPRECATION")
                v.vibrate(14)
            }
        }
    }

    /** 2. 물리 버튼 릴리스 (Release Up): 손가락을 뗄 때 스프링이 튀어 오르는 가벼운 반발 틱 */
    fun btnRelease(context: Context) {
        vibrate(context) { v ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                v.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK))
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                v.vibrate(VibrationEffect.createOneShot(8, 90))
            } else {
                @Suppress("DEPRECATION")
                v.vibrate(8)
            }
        }
    }

    /** 3. 음성 시작 (마이크 ON): 경쾌하게 깨어나는 상승 2단 탭 (띡-띡!) */
    fun voiceStart(context: Context) {
        vibrate(context) { v ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                v.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_DOUBLE_CLICK))
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val timings = longArrayOf(0, 16, 40, 26)
                val amplitudes = intArrayOf(0, 150, 0, 255)
                v.vibrate(VibrationEffect.createWaveform(timings, amplitudes, -1))
            } else {
                @Suppress("DEPRECATION")
                v.vibrate(longArrayOf(0, 16, 40, 26), -1)
            }
        }
    }

    /** 4. 음성 종료 (마이크 OFF): 명확한 종료를 알리는 묵직한 단발 진동 (툭-) */
    fun voiceStop(context: Context) {
        vibrate(context) { v ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                v.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_HEAVY_CLICK))
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                v.vibrate(VibrationEffect.createOneShot(45, 230))
            } else {
                @Suppress("DEPRECATION")
                v.vibrate(45)
            }
        }
    }

    /** 5. 하단 탭 전환: 서랍 탭을 가볍게 넘기는 초소형 틱 */
    fun tabSelect(context: Context) {
        vibrate(context) { v ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                v.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK))
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                v.vibrate(VibrationEffect.createOneShot(10, 80))
            } else {
                @Suppress("DEPRECATION")
                v.vibrate(10)
            }
        }
    }

    /** 6. 메인 4대 메뉴 카드 진입: 탄력 있고 쫀득한 중형 클릭 */
    fun menuClick(context: Context) {
        vibrate(context) { v ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                v.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_CLICK))
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                v.vibrate(VibrationEffect.createOneShot(24, 200))
            } else {
                @Suppress("DEPRECATION")
                v.vibrate(24)
            }
        }
    }

    /** 7. 옵션 / 컨셉 선택: 자석처럼 찰칵하고 걸리는 스냅 틱 */
    fun optionSelect(context: Context) {
        vibrate(context) { v ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                v.vibrate(VibrationEffect.createOneShot(18, 140))
            } else {
                @Suppress("DEPRECATION")
                v.vibrate(18)
            }
        }
    }

    /** 8. 코디 추천받기 / 주요 동작 확정: 긍정적이고 확신을 주는 성공 피니시 펄스 */
    fun actionConfirm(context: Context) {
        vibrate(context) { v ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val timings = longArrayOf(0, 22, 35, 45)
                val amplitudes = intArrayOf(0, 160, 0, 255)
                v.vibrate(VibrationEffect.createWaveform(timings, amplitudes, -1))
            } else {
                @Suppress("DEPRECATION")
                v.vibrate(longArrayOf(0, 22, 35, 45), -1)
            }
        }
    }
}

