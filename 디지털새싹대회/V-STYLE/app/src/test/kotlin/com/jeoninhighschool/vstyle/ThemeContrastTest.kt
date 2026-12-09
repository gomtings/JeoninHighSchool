package com.jeoninhighschool.vstyle

import androidx.compose.ui.graphics.Color
import com.jeoninhighschool.vstyle.ui.theme.Accent
import com.jeoninhighschool.vstyle.ui.theme.ThemeMode
import com.jeoninhighschool.vstyle.ui.theme.bestContent
import com.jeoninhighschool.vstyle.ui.theme.contrastRatio
import org.junit.Assert.assertTrue
import org.junit.Test

/** 글자와 배경 조합이 WCAG AA(일반 글자 4.5:1)를 만족하는지 모든 테마에서 확인한다. */
class ThemeContrastTest {
    private val textMin = 4.5f
    private val uiMin = 3.0f

    private fun ratio(a: Color, b: Color) = contrastRatio(a, b)

    @Test
    fun `모든 테마의 글자색은 배경과 충분히 대비된다`() {
        val problems = buildList {
            for (mode in ThemeMode.entries) {
                val p = mode.palette
                val pairs = listOf(
                    "본문/배경" to ratio(p.textMain, p.bg),
                    "본문/카드" to ratio(p.textMain, p.card),
                    "보조글자/배경" to ratio(p.textSub, p.bg),
                    "보조글자/카드" to ratio(p.textSub, p.card),
                    "버튼글자/대표색" to ratio(p.onPrimary, p.primary),
                    "배너글자/배너" to ratio(p.headerText, p.headerBg),
                    "본문/테두리색 버튼" to ratio(p.textMain, p.border)
                )
                pairs.filter { it.second < textMin }.forEach { add("${mode.name} ${it.first} %.2f".format(it.second)) }
                // 대표색은 테두리와 강조에도 쓰이므로 배경과 3:1 이상이어야 구분된다
                if (ratio(p.primary, p.bg) < uiMin) add("${mode.name} 대표색/배경 %.2f".format(ratio(p.primary, p.bg)))
            }
        }
        assertTrue("대비 미달: $problems", problems.isEmpty())
    }

    @Test
    fun `포인트 색 칩의 글자는 읽을 수 있다`() {
        val chips = listOf(
            "Amber" to (Accent.AmberDark to Accent.AmberBg),
            "Sky" to (Accent.SkyDark to Accent.SkyBg),
            "Pink" to (Accent.PinkDark to Accent.PinkBg),
            "Purple" to (Accent.PurpleDark to Accent.PurpleBg),
            "Emerald" to (Accent.EmeraldDark to Accent.EmeraldBg)
        )
        val problems = chips.filter { ratio(it.second.first, it.second.second) < textMin }.map { it.first }
        assertTrue("대비 미달: $problems", problems.isEmpty())
    }

    @Test
    fun `선택된 버튼의 자동 글자색은 배경 위에서 읽을 수 있다`() {
        val accents = listOf(
            Accent.Amber, Accent.Sky, Accent.Pink, Accent.Purple, Accent.Emerald, Accent.Blue, Accent.Rose, Accent.Indigo,
            Color(0xFF059669), Color(0xFFEC4899), Color(0xFF9333EA), Color(0xFF10B981), Color(0xFF52525B)
        )
        val problems = accents.filter { ratio(it, it.bestContent()) < textMin }.map { "%08X".format(it.value.toLong() shr 32) }
        assertTrue("대비 미달: $problems", problems.isEmpty())
    }
}
