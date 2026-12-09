package com.jeoninhighschool.vstyle

import com.jeoninhighschool.vstyle.speech.effectiveVoiceGuide
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceGuidePolicyTest {
    @Test
    fun 토크백이_꺼져_있으면_사용자_설정을_따른다() {
        assertTrue(effectiveVoiceGuide(userSetting = true, screenReaderOn = false))
        assertFalse(effectiveVoiceGuide(userSetting = false, screenReaderOn = false))
    }

    @Test
    fun 토크백이_켜져_있으면_앱_음성은_항상_꺼진다() {
        assertFalse(effectiveVoiceGuide(userSetting = true, screenReaderOn = true))
        assertFalse(effectiveVoiceGuide(userSetting = false, screenReaderOn = true))
    }

    @Test
    fun 앱_음성과_토크백이_동시에_켜지는_경우는_없다() {
        for (setting in listOf(true, false)) {
            val screenReader = true
            assertFalse("setting=$setting", effectiveVoiceGuide(setting, screenReader) && screenReader)
        }
    }

    @Test
    fun 토크백을_껐다_켜도_사용자가_고른_값은_그대로_돌아온다() {
        val saved = true
        // 토크백 켜짐: 앱 음성은 꺼지지만 저장된 값(saved)은 바뀌지 않는다
        assertFalse(effectiveVoiceGuide(saved, screenReaderOn = true))
        // 토크백 끔: 같은 저장값이 다시 적용된다
        assertTrue(effectiveVoiceGuide(saved, screenReaderOn = false))
    }
}
