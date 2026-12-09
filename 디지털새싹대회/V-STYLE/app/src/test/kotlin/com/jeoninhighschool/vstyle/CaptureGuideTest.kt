package com.jeoninhighschool.vstyle

import com.jeoninhighschool.vstyle.ai.CaptureCoach
import com.jeoninhighschool.vstyle.ai.CaptureCoach.Action
import com.jeoninhighschool.vstyle.ai.CaptureCoach.Answer
import com.jeoninhighschool.vstyle.ai.CaptureGuide
import com.jeoninhighschool.vstyle.ai.CaptureHint
import com.jeoninhighschool.vstyle.ai.FrameBox
import com.jeoninhighschool.vstyle.ai.FrameQuality
import com.jeoninhighschool.vstyle.speech.EarconTones
import com.jeoninhighschool.vstyle.speech.VoiceCommand
import com.jeoninhighschool.vstyle.speech.parseVoiceCommand
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class CaptureGuideTest {
    private val good = FrameQuality(640, 480, sharpness = 200f, brightness = 0.8f, glare = 0f)
    private val centered = FrameBox(160, 100, 480, 380)   // 640x480 프레임에서 면적 약 29%, 가운데

    // ---------- 촬영 점검 ----------

    @Test
    fun 가운데에_적당한_크기로_선명하고_밝으면_좋다() {
        assertEquals(CaptureHint.GOOD, CaptureGuide.evaluate(centered, good))
    }

    @Test
    fun 옷이_없으면_NO_ITEM() {
        assertEquals(CaptureHint.NO_ITEM, CaptureGuide.evaluate(null, null))
    }

    @Test
    fun 너무_작으면_멀다고_한다() {
        assertEquals(CaptureHint.TOO_FAR, CaptureGuide.evaluate(FrameBox(280, 210, 360, 270), good))
    }

    @Test
    fun 너무_크면_가깝다고_한다() {
        assertEquals(CaptureHint.TOO_CLOSE, CaptureGuide.evaluate(FrameBox(20, 20, 620, 460), good))
    }

    @Test
    fun 가장자리에_닿으면_잘렸다고_한다() {
        assertEquals(CaptureHint.CUT_OFF, CaptureGuide.evaluate(FrameBox(0, 100, 300, 380), good))
        assertEquals(CaptureHint.CUT_OFF, CaptureGuide.evaluate(FrameBox(200, 100, 640, 380), good))
        assertEquals(CaptureHint.CUT_OFF, CaptureGuide.evaluate(FrameBox(200, 0, 440, 300), good))
        assertEquals(CaptureHint.CUT_OFF, CaptureGuide.evaluate(FrameBox(200, 150, 440, 480), good))
    }

    @Test
    fun 가운데에서_벗어나면_알려_준다() {
        // 가장자리에 닿지는 않지만 한쪽으로 치우침
        assertEquals(CaptureHint.OFF_CENTER, CaptureGuide.evaluate(FrameBox(30, 120, 250, 360), good))
        assertEquals(CaptureHint.OFF_CENTER, CaptureGuide.evaluate(FrameBox(200, 20, 440, 160), good))
    }

    @Test
    fun 어둡고_반사되고_흐린_것을_구분한다() {
        assertEquals(CaptureHint.TOO_DARK, CaptureGuide.evaluate(centered, good.copy(brightness = 0.10f)))
        assertEquals(CaptureHint.GLARE, CaptureGuide.evaluate(centered, good.copy(glare = 0.30f)))
        assertEquals(CaptureHint.BLURRY, CaptureGuide.evaluate(centered, good.copy(sharpness = 5f)))
    }

    @Test
    fun 점검_순서는_위치_거리_가운데_빛_선명도() {
        val bad = good.copy(brightness = 0.05f, glare = 0.5f, sharpness = 1f)
        assertEquals(CaptureHint.CUT_OFF, CaptureGuide.evaluate(FrameBox(0, 100, 300, 380), bad))
        assertEquals(CaptureHint.TOO_FAR, CaptureGuide.evaluate(FrameBox(280, 210, 360, 270), bad))
        assertEquals(CaptureHint.TOO_DARK, CaptureGuide.evaluate(centered, bad))
        assertEquals(CaptureHint.GLARE, CaptureGuide.evaluate(centered, bad.copy(brightness = 0.8f)))
        assertEquals(CaptureHint.BLURRY, CaptureGuide.evaluate(centered, bad.copy(brightness = 0.8f, glare = 0f)))
    }

    @Test
    fun 박스가_없는_소품은_위치_점검_없이_밝기와_선명도만_본다() {
        assertEquals(CaptureHint.GOOD, CaptureGuide.evaluate(null, good))
        assertEquals(CaptureHint.TOO_DARK, CaptureGuide.evaluate(null, good.copy(brightness = 0.1f)))
    }

    @Test
    fun 안내_문구는_좋을_때_비어_있고_나쁠_때_있다() {
        assertEquals("", CaptureGuide.speech(CaptureHint.GOOD))
        assertEquals("", CaptureGuide.speech(CaptureHint.NO_ITEM))
        CaptureHint.values().filter { it != CaptureHint.GOOD && it != CaptureHint.NO_ITEM }.forEach {
            assertTrue("$it", CaptureGuide.speech(it).isNotBlank())
        }
        assertEquals(7, CaptureHint.values().map { CaptureGuide.speech(it) }.filter { it.isNotBlank() }.distinct().size)
    }

    // ---------- 밝기·선명도 계산 ----------

    private fun gray(w: Int, h: Int, v: Int) = IntArray(w * h) { v }

    @Test
    fun 밝기_변환() {
        assertEquals(255, CaptureGuide.luma(0xFFFFFFFF.toInt()))
        assertEquals(0, CaptureGuide.luma(0xFF000000.toInt()))
        assertTrue(CaptureGuide.luma(0xFF00FF00.toInt()) > CaptureGuide.luma(0xFF0000FF.toInt()))
    }

    @Test
    fun 한_색_화면은_선명도가_0이고_밝기는_그_값이다() {
        val m = CaptureGuide.measure(gray(64, 64, 128), 64, 64)
        assertEquals(0f, m.sharpness, 0.001f)
        assertEquals(128 / 255f, m.brightness, 0.01f)
        assertEquals(0f, m.glare, 0.001f)
    }

    @Test
    fun 바둑판_무늬는_매우_선명하다() {
        val w = 32
        val checker = IntArray(w * w) { if (((it % w) + (it / w)) % 2 == 0) 255 else 0 }
        val m = CaptureGuide.measure(checker, w, w)
        assertEquals(1020f, m.sharpness, 0.001f)
        assertEquals(1f, m.brightness, 0.001f)
        assertEquals(0.5f, m.glare, 0.05f)
    }

    @Test
    fun 선명한_윤곽선은_완만한_그라데이션보다_선명도가_높다() {
        val w = 64
        val step = IntArray(w * w) { if (it % w < w / 2) 0 else 255 }
        val ramp = IntArray(w * w) { (it % w) * 255 / (w - 1) }
        assertTrue(CaptureGuide.measure(step, w, w).sharpness > 100f)
        assertEquals(0f, CaptureGuide.measure(ramp, w, w).sharpness, 1f)
    }

    @Test
    fun 단색_옷은_윤곽선이_영역에_있어야_선명하다고_나온다() {
        // 흰 옷(밝은 사각형)이 어두운 바닥 위에 있고, 윤곽선은 사각형 둘레에 있다
        val w = 64
        val img = IntArray(w * w) { i ->
            val x = i % w
            val y = i / w
            if (x in 16..47 && y in 16..47) 230 else 40
        }
        val box = FrameBox(16, 16, 48, 48)
        val inside = CaptureGuide.measure(img, w, w, intArrayOf(20, 20, 44, 44))      // 옷 안쪽만: 무늬 없음
        val withEdge = CaptureGuide.measure(img, w, w, CaptureGuide.roiFor(box, w, w)) // 둘레 여유 포함: 윤곽선이 들어옴
        assertEquals(0f, inside.sharpness, 0.001f)
        assertTrue(withEdge.sharpness > CaptureGuide.Thresholds.MIN_SHARPNESS)
    }

    @Test
    fun 검은_옷도_장면이_밝으면_어둡다고_하지_않는다() {
        // 밝은 바닥(220) 위의 검은 옷(10): 옷 영역은 어둡지만 장면의 밝은 부분은 밝다
        val w = 64
        val img = IntArray(w * w) { i ->
            val x = i % w
            val y = i / w
            if (x in 16..47 && y in 16..47) 10 else 220
        }
        val m = CaptureGuide.measure(img, w, w, CaptureGuide.roiFor(FrameBox(16, 16, 48, 48), w, w))
        assertTrue(m.brightness > CaptureGuide.Thresholds.MIN_BRIGHTNESS)
    }

    @Test
    fun 하얗게_날아간_픽셀_비율을_잰다() {
        val w = 40
        val img = IntArray(w * w) { if (it % w < 10) 255 else 100 }   // 왼쪽 4분의 1이 날아감
        assertEquals(0.25f, CaptureGuide.measure(img, w, w).glare, 0.01f)
    }

    @Test
    fun 관심_영역_밖의_무늬는_선명도에_들어가지_않는다() {
        val w = 64
        val img = IntArray(w * w) { i -> if (i % w >= 32 && ((i % w) + (i / w)) % 2 == 0) 255 else 0 }
        val leftOnly = CaptureGuide.measure(img, w, w, intArrayOf(0, 0, 30, w))
        assertEquals(0f, leftOnly.sharpness, 0.001f)
    }

    @Test
    fun 영역_계산은_프레임_안으로_자른다() {
        assertEquals(listOf(0, 0, 100, 100), CaptureGuide.roiFor(FrameBox(0, 0, 90, 90), 100, 100, 0.2f).toList().map { it.coerceAtMost(100) })
        val r = CaptureGuide.roiFor(FrameBox(40, 40, 60, 60), 200, 200, 0.5f)
        assertEquals(listOf(30, 30, 70, 70), r.toList())
    }

    @Test
    fun 크기가_맞지_않는_입력은_0을_돌려준다() {
        assertEquals(0f, CaptureGuide.measure(IntArray(4), 64, 64).sharpness, 0f)
        assertEquals(0f, CaptureGuide.measure(IntArray(0), 0, 0).brightness, 0f)
    }

    // ---------- 안내·질문 타이밍 ----------

    private val step = 300L

    /** 같은 입력을 [n]프레임 넣고 나온 동작들과 마지막 시각을 돌려준다. */
    private class Run(val actions: List<Action>, val endMs: Long)

    private fun feed(
        coach: CaptureCoach, startMs: Long, n: Int, key: String? = "상의|흰색", conf: Float = 0.9f,
        hint: CaptureHint = CaptureHint.GOOD, busy: Boolean = false, stepMs: Long = step
    ): Run {
        var t = startMs
        val out = ArrayList<Action>()
        repeat(n) {
            out.add(coach.onFrame(t, key, conf, hint, busy))
            t += stepMs
        }
        return Run(out, t)
    }

    @Test
    fun 좋은_조건이_세_프레임_이어지면_한_번_묻는다() {
        val coach = CaptureCoach()
        val r = feed(coach, 1_000, 3)
        assertEquals(listOf(Action.None, Action.None, Action.Ask), r.actions)
        assertTrue(coach.isAsking)
    }

    @Test
    fun 묻는_중에는_다시_묻지_않는다() {
        val coach = CaptureCoach()
        feed(coach, 1_000, 4)
        val more = feed(coach, 3_000, 20)
        assertTrue(more.actions.all { it == Action.None })
    }

    @Test
    fun 말하는_중이면_묻지_않고_끝나면_묻는다() {
        val coach = CaptureCoach()
        val busy = feed(coach, 1_000, 8, busy = true)
        assertTrue(busy.actions.all { it == Action.None })
        val free = feed(coach, busy.endMs, 1)
        assertEquals(Action.Ask, free.actions.single())
    }

    @Test
    fun 확신이_낮으면_묻지_않는다() {
        val coach = CaptureCoach()
        assertTrue(feed(coach, 1_000, 10, conf = 0.3f).actions.all { it == Action.None })
    }

    @Test
    fun 조건이_나쁘면_묻지_않는다() {
        val coach = CaptureCoach()
        val r = feed(coach, 1_000, 10, hint = CaptureHint.BLURRY)
        assertFalse(r.actions.any { it == Action.Ask })
    }

    @Test
    fun 대답한_옷은_화면에서_사라질_때까지_다시_묻지_않는다() {
        val coach = CaptureCoach()
        feed(coach, 1_000, 4)
        coach.onAnswer(2_200, Answer.NO)
        // 같은 옷이 계속 보임: 한참 지나도 조용하다
        val same = feed(coach, 2_500, 80)
        assertTrue(same.actions.all { it == Action.None })
        // 옷이 2초 넘게 사라졌다가 다시 보이면 다시 묻는다
        val gone = feed(coach, same.endMs, 10, key = null)
        val back = feed(coach, gone.endMs, 6)
        assertTrue(back.actions.contains(Action.Ask))
    }

    @Test
    fun 잠깐_사라진_것은_사라진_것이_아니다() {
        val coach = CaptureCoach()
        feed(coach, 1_000, 4)
        coach.onAnswer(2_200, Answer.YES)
        val blink = feed(coach, 20_000, 3, key = null)       // 0.9초만 안 보임
        val back = feed(coach, blink.endMs, 10)
        assertTrue(back.actions.none { it == Action.Ask })
    }

    @Test
    fun 대답이_없어도_같은_옷을_다시_묻지_않는다() {
        val coach = CaptureCoach()
        feed(coach, 1_000, 4)
        coach.onAnswer(10_000, Answer.NONE)
        assertTrue(feed(coach, 10_300, 60).actions.none { it == Action.Ask })
    }

    @Test
    fun 다른_옷은_대기_시간이_지나면_묻는다() {
        val coach = CaptureCoach()
        feed(coach, 1_000, 4)
        coach.onAnswer(2_000, Answer.YES)
        // 6초 안에는 다른 옷도 묻지 않는다
        val soon = feed(coach, 2_100, 8, key = "하의|파란색")
        assertTrue(soon.actions.none { it == Action.Ask })
        // 대기 시간이 지나고 같은 다른 옷이 안정적으로 보이면 묻는다
        val later = feed(coach, 9_000, 6, key = "하의|파란색")
        assertTrue(later.actions.contains(Action.Ask))
    }

    @Test
    fun 질문이_끝나지_않아도_시간이_지나면_스스로_풀린다() {
        val coach = CaptureCoach()
        feed(coach, 1_000, 4)
        assertTrue(coach.isAsking)
        val r = feed(coach, 40_000, 8)       // 대답 처리가 오지 않고 40초 뒤
        assertTrue(r.actions.contains(Action.Ask))
    }

    @Test
    fun 같은_안내는_바로_되풀이하지_않는다() {
        val coach = CaptureCoach()
        val r = feed(coach, 1_000, 3, hint = CaptureHint.TOO_FAR)
        assertEquals(Action.None, r.actions[0])                                   // 한 프레임으로는 말하지 않는다
        assertEquals(Action.Say(CaptureGuide.speech(CaptureHint.TOO_FAR)), r.actions[1])
        assertEquals(Action.None, r.actions[2])                                   // 곧바로 다시 말하지 않는다
    }

    @Test
    fun 같은_상태가_오래_가면_간격을_두고_다시_안내한다() {
        val coach = CaptureCoach()
        val r = feed(coach, 1_000, 60, hint = CaptureHint.TOO_FAR)   // 18초
        val says = r.actions.filterIsInstance<Action.Say>()
        assertTrue("2~3번이어야 함: ${says.size}", says.size in 2..3)
    }

    @Test
    fun 상태가_바뀌면_간격이_지난_뒤_새_안내를_한다() {
        val coach = CaptureCoach()
        val a = feed(coach, 1_000, 3, hint = CaptureHint.TOO_FAR)
        assertTrue(a.actions.any { it is Action.Say })
        val b = feed(coach, 1_000 + 4_000, 3, hint = CaptureHint.TOO_DARK)
        assertEquals(Action.Say(CaptureGuide.speech(CaptureHint.TOO_DARK)), b.actions.filterIsInstance<Action.Say>().first())
    }

    @Test
    fun 말하는_중에는_안내하지_않는다() {
        val coach = CaptureCoach()
        assertTrue(feed(coach, 1_000, 10, hint = CaptureHint.BLURRY, busy = true).actions.all { it == Action.None })
    }

    @Test
    fun 안내를_받고_좋아지면_다른_말_없이_바로_묻는다() {
        val coach = CaptureCoach()
        feed(coach, 1_000, 3, hint = CaptureHint.TOO_FAR)
        val r = feed(coach, 5_000, 6)
        // 질문 앞에 "좋아요, 그대로 있어 주세요" 같은 말을 끼우면 그만큼 마이크가 늦게 켜진다
        assertEquals(listOf(Action.Ask), r.actions.filter { it != Action.None })
    }

    @Test
    fun 옷이_없으면_아무것도_하지_않는다() {
        val coach = CaptureCoach()
        assertTrue(feed(coach, 1_000, 30, key = null, hint = CaptureHint.NO_ITEM).actions.all { it == Action.None })
    }

    @Test
    fun reset하면_처음_상태로_돌아간다() {
        val coach = CaptureCoach()
        feed(coach, 1_000, 4)
        coach.reset()
        assertFalse(coach.isAsking)
        assertTrue(feed(coach, 2_000, 4).actions.contains(Action.Ask))
    }

    // ---------- 안내 소리 ----------

    @Test
    fun 안내_소리의_길이와_크기() {
        val notes = EarconTones.LISTEN_START
        val pcm = EarconTones.render(notes)
        val expected = notes.sumOf { (EarconTones.SAMPLE_RATE * it.ms / 1000f).toInt() }
        assertTrue(abs(pcm.size - expected) <= notes.size)
        assertTrue(pcm.all { abs(it.toInt()) <= (0.45f * Short.MAX_VALUE).toInt() + 1 })
        assertTrue(pcm.any { abs(it.toInt()) > 1000 })
    }

    @Test
    fun 안내_소리는_음마다_서서히_시작하고_끝나서_잡음이_없다() {
        val pcm = EarconTones.render(listOf(EarconTones.Note(800, 100)))
        assertTrue(abs(pcm.first().toInt()) < 200)
        assertTrue(abs(pcm.last().toInt()) < 400)
    }

    @Test
    fun 듣기_시작과_끝_소리는_서로_다르다() {
        assertNotEquals(EarconTones.LISTEN_START, EarconTones.LISTEN_END)
        assertTrue(EarconTones.LISTEN_START.first().freqHz < EarconTones.LISTEN_START.last().freqHz)   // 올라가는 음
        assertTrue(EarconTones.LISTEN_END.first().freqHz > EarconTones.LISTEN_END.last().freqHz)       // 내려가는 음
        assertTrue(EarconTones.totalMs(EarconTones.LISTEN_START) < 300)                                // 마이크를 여는 것을 오래 늦추지 않는다
    }

    @Test
    fun 크기가_0이면_무음() {
        assertTrue(EarconTones.render(EarconTones.LISTEN_START, amplitude = 0f).all { it.toInt() == 0 })
    }

    // ---------- 등록 되돌리기 음성 명령 ----------

    @Test
    fun 방금_등록한_옷을_되돌리는_말() {
        assertEquals(VoiceCommand.UNDO_REGISTER, parseVoiceCommand("방금 등록한 거 취소해"))
        assertEquals(VoiceCommand.UNDO_REGISTER, parseVoiceCommand("등록 취소해 줘"))
        assertEquals(VoiceCommand.UNDO_REGISTER, parseVoiceCommand("등록한 거 지워 줘"))
    }

    @Test
    fun 일반_등록_명령은_그대로다() {
        assertEquals(VoiceCommand.REGISTER, parseVoiceCommand("등록"))
        assertEquals(VoiceCommand.REGISTER, parseVoiceCommand("옷 등록해 줘"))
        assertEquals(VoiceCommand.SCAN, parseVoiceCommand("스캔해 줘"))
    }
}
