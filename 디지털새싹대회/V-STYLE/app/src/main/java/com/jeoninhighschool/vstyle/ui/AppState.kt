package com.jeoninhighschool.vstyle.ui

import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.jeoninhighschool.vstyle.ui.theme.FontSizeMode
import com.jeoninhighschool.vstyle.ui.theme.ThemeMode

enum class Screen { HOME, CLOSET, SCAN, OUTFIT_CONCEPT, OUTFIT_RESULT, COMMUNITY, SETTINGS, APPINFO, WAKE_TRAIN }

/** 설정/접근성 상태. 바꾸면 기기에 저장되어 다음 실행에도 유지된다. */
class AppSettings(private val prefs: SharedPreferences) {

    private var _theme by mutableStateOf(ThemeMode.entries.firstOrNull { it.name == prefs.getString("theme", null) } ?: ThemeMode.SIMPLE)
    var theme: ThemeMode
        get() = _theme
        set(value) { _theme = value; prefs.edit().putString("theme", value.name).apply() }

    private var _fontSize by mutableStateOf(FontSizeMode.entries.firstOrNull { it.name == prefs.getString("fontSize", null) } ?: FontSizeMode.MEDIUM)
    var fontSize: FontSizeMode
        get() = _fontSize
        set(value) { _fontSize = value; prefs.edit().putString("fontSize", value.name).apply() }

    private var _voiceGuide by mutableStateOf(prefs.getBoolean("voiceGuide", true))
    var voiceGuide: Boolean
        get() = _voiceGuide
        set(value) { _voiceGuide = value; prefs.edit().putBoolean("voiceGuide", value).apply() }

    private var _ttsSpeed by mutableFloatStateOf(prefs.getFloat("ttsSpeed", 1.0f))
    var ttsSpeed: Float
        get() = _ttsSpeed
        set(value) { _ttsSpeed = value; prefs.edit().putFloat("ttsSpeed", value).apply() }

    private var _gender by mutableStateOf(prefs.getString("gender", "남성") ?: "남성")
    var gender: String
        get() = _gender
        set(value) { _gender = value; prefs.edit().putString("gender", value).apply() }

    private var _ageBand by mutableStateOf(prefs.getString("ageBand", "") ?: "")
    /** 코디 추천용 연령대(선택). 비어 있으면 입력 안 함. 이 기기에만 저장되고 서버로 보내지 않는다. */
    var ageBand: String
        get() = _ageBand
        set(value) { _ageBand = value; prefs.edit().putString("ageBand", value).apply() }

    private var _wakeWord by mutableStateOf(prefs.getBoolean("wakeWord", false))
    /** "헤이 스타일"로 음성 명령을 시작할지 */
    var wakeWord: Boolean
        get() = _wakeWord
        set(value) { _wakeWord = value; prefs.edit().putBoolean("wakeWord", value).apply() }

    private var _neuralTts by mutableStateOf(prefs.getBoolean("neuralTts", true))
    /** Supertonic 온디바이스 AI 음성이 설치되어 있을 때 기본 TTS 대신 사용할지 */
    var neuralTts: Boolean
        get() = _neuralTts
        set(value) { _neuralTts = value; prefs.edit().putBoolean("neuralTts", value).apply() }
}

/** 내가 쓴 게시글에서 이미 확인한 댓글 ID를 기기에 저장한다. */
class SeenCommentStore(private val prefs: SharedPreferences) {
    fun seenIds(): Set<Long> =
        prefs.getStringSet(KEY_SEEN_COMMENT_IDS, emptySet())
            ?.mapNotNull { it.toLongOrNull() }
            ?.toSet()
            ?: emptySet()

    fun markSeen(ids: Collection<Long>) {
        if (ids.isEmpty()) return
        val merged = (seenIds() + ids)
            .sortedDescending()
            .take(MAX_TRACKED_IDS)
            .map { it.toString() }
            .toSet()
        prefs.edit().putStringSet(KEY_SEEN_COMMENT_IDS, merged).apply()
    }

    private companion object {
        const val KEY_SEEN_COMMENT_IDS = "seen_comment_ids"
        const val MAX_TRACKED_IDS = 500
    }
}
