package com.jeoninhighschool.vstyle.ai

/**
 * RGB를 색 이름으로 바꾼다. 안드로이드 클래스를 쓰지 않아 단위 테스트가 가능하다.
 *
 * - [Named.tag]: 코디 규칙표와 옷장 검색이 쓰는 큰 분류 11가지(블랙, 네이비, 퍼플/핑크 …). 저장되는 값이라 함부로 바꾸지 않는다.
 * - [Named.detail]: 사람에게 보여 주는 세부 이름(카키, 버건디, 스카이 블루 …). 색각 이상 사용자가 색을 글로 알 수 있게 한다.
 */
object ColorNamer {
    const val DEFAULT = "기본"

    /** [confidence]: 옷 색이 한 덩어리로 모여 있는 정도(0~1). 낮으면 무늬가 섞였거나 음영이 커서 판단이 불확실하다. */
    class Named(val tag: String, val detail: String, val confidence: Float = 1f) {
        companion object {
            val Default = Named(DEFAULT, DEFAULT)
        }
    }

    private const val HUE_BINS = 18  // 20도 단위
    private const val CHROMA_MIN_SAT = 0.15f
    private const val DARK_MAX_V = 0.22f

    /**
     * 옷 픽셀(0xRRGGBB 또는 ARGB) 여러 개에서 대표 색을 구한다.
     *
     * - 무채색(검정/흰색/회색)이 절반 이상이면 무채색 옷으로 보고, 가장 많은 분류를 고른다.
     * - 아니면 유채색 픽셀만 모아 색상각이 가장 몰린 곳(이웃 칸 포함)을 고르고, 그 안에서 밝은 하이라이트와
     *   어두운 그림자를 덜어낸 가운데 픽셀의 평균을 쓴다. 음영 때문에 같은 옷이 베이지/브라운으로 갈리는 것을 막는다.
     */
    fun fromPixels(pixels: IntArray, count: Int = pixels.size): Named {
        if (count <= 0) return Named.Default
        val hues = FloatArray(count)
        val sats = FloatArray(count)
        val vals = FloatArray(count)
        var achromatic = 0
        for (i in 0 until count) {
            val hsv = hsv((pixels[i] shr 16) and 0xFF, (pixels[i] shr 8) and 0xFF, pixels[i] and 0xFF)
            hues[i] = hsv[0]; sats[i] = hsv[1]; vals[i] = hsv[2]
            if (vals[i] < DARK_MAX_V || sats[i] < CHROMA_MIN_SAT) achromatic++
        }

        if (achromatic * 2 >= count) return achromaticResult(pixels, count, vals, sats)

        val binCount = IntArray(HUE_BINS)
        var chromatic = 0
        for (i in 0 until count) {
            if (vals[i] < DARK_MAX_V || sats[i] < CHROMA_MIN_SAT) continue
            binCount[bin(hues[i])]++
            chromatic++
        }
        var bestBin = 0
        var bestScore = -1
        for (b in 0 until HUE_BINS) {
            val score = binCount[(b + HUE_BINS - 1) % HUE_BINS] + binCount[b] + binCount[(b + 1) % HUE_BINS]
            if (score > bestScore) { bestScore = score; bestBin = b }
        }

        val picked = ArrayList<Int>(bestScore)
        for (i in 0 until count) {
            if (vals[i] < DARK_MAX_V || sats[i] < CHROMA_MIN_SAT) continue
            val d = (bin(hues[i]) - bestBin + HUE_BINS) % HUE_BINS
            if (d == 0 || d == 1 || d == HUE_BINS - 1) picked += i
        }
        picked.sortBy { vals[it] }
        val from = picked.size * 20 / 100
        val to = maxOf(from + 1, picked.size * 80 / 100)
        var r = 0L; var g = 0L; var b = 0L; var n = 0
        for (k in from until minOf(to, picked.size)) {
            val p = pixels[picked[k]]
            r += (p shr 16) and 0xFF; g += (p shr 8) and 0xFF; b += p and 0xFF; n++
        }
        val avg = hsv((r / n).toInt(), (g / n).toInt(), (b / n).toInt())
        return Named(coarse(avg), detail(avg), bestScore.toFloat() / chromatic)
    }

    private fun bin(hue: Float): Int = ((hue / 360f * HUE_BINS).toInt()).coerceIn(0, HUE_BINS - 1)

    /** 무채색 옷: 검정/화이트/그레이 중 가장 많은 분류와 그 분류의 평균 색으로 세부 이름을 정한다. */
    private fun achromaticResult(pixels: IntArray, count: Int, vals: FloatArray, sats: FloatArray): Named {
        val n = HashMap<String, Int>()
        val sum = HashMap<String, LongArray>()
        var total = 0
        for (i in 0 until count) {
            if (!(vals[i] < DARK_MAX_V || sats[i] < CHROMA_MIN_SAT)) continue
            val r = (pixels[i] shr 16) and 0xFF; val g = (pixels[i] shr 8) and 0xFF; val b = pixels[i] and 0xFF
            val name = coarse(hsv(r, g, b))
            n[name] = (n[name] ?: 0) + 1
            val acc = sum.getOrPut(name) { LongArray(3) }
            acc[0] += r.toLong(); acc[1] += g.toLong(); acc[2] += b.toLong()
            total++
        }
        val best = n.maxByOrNull { it.value } ?: return Named.Default
        val acc = sum.getValue(best.key)
        val avg = hsv((acc[0] / best.value).toInt(), (acc[1] / best.value).toInt(), (acc[2] / best.value).toInt())
        return Named(best.key, detail(avg), best.value.toFloat() / total)
    }

    fun name(r: Int, g: Int, b: Int): Named {
        val hsv = hsv(r, g, b)
        return Named(coarse(hsv), detail(hsv))
    }

    /** 0..255 RGB → (색상각 0..360, 채도 0..1, 명도 0..1) */
    fun hsv(r: Int, g: Int, b: Int): FloatArray {
        val rf = r / 255f
        val gf = g / 255f
        val bf = b / 255f
        val max = maxOf(rf, gf, bf)
        val min = minOf(rf, gf, bf)
        val delta = max - min
        val hue = when {
            delta == 0f -> 0f
            max == rf -> 60f * (((gf - bf) / delta + 6f) % 6f)
            max == gf -> 60f * ((bf - rf) / delta + 2f)
            else -> 60f * ((rf - gf) / delta + 4f)
        }
        val sat = if (max == 0f) 0f else delta / max
        return floatArrayOf(hue, sat, max)
    }

    /** 주황: 채도가 충분하고 밝은 따뜻한 색. 옅은 살구색(채도가 조금 낮지만 아주 밝은 것)도 포함한다. */
    private fun isOrange(hue: Float, sat: Float, v: Float): Boolean =
        hue >= 10f && hue < 41f && ((sat >= 0.5f && v >= 0.6f) || (hue < 28f && sat >= 0.4f && v >= 0.8f))

    fun coarse(hsv: FloatArray): String {
        val hue = hsv[0]
        val sat = hsv[1]
        val brightness = hsv[2]
        // 색상각 구간은 모두 [이상, 미만)이라 어떤 값도 빠지지 않는다 (예전에는 9.5도, 40.5도 등이 "기본"이 됐다)
        return when {
            brightness < 0.22f -> "블랙"
            brightness > 0.88f && sat < 0.12f -> "화이트"
            sat < 0.15f -> "그레이"
            // 따뜻한 색: 채도가 높고 밝으면 오렌지, 어둡거나 탁하면 브라운, 채도가 낮고 밝을 때만 베이지
            hue >= 10f && hue < 41f -> when {
                isOrange(hue, sat, brightness) -> "오렌지"
                brightness < 0.65f || sat >= 0.4f -> "브라운"
                else -> "베이지"
            }
            // 빨강 계열: 채도가 낮으면 밝은 것은 핑크, 어두운 것은 브라운
            hue < 10f || hue >= 341f -> when {
                sat > 0.35f -> "레드"
                brightness >= 0.7f -> "퍼플/핑크"
                else -> "브라운"
            }
            // 노랑 계열: 어두우면 갈색/올리브, 채도가 낮고 밝으면 크림(베이지)
            hue < 71f -> when {
                brightness < 0.55f -> if (hue < 55f) "브라운" else "그린"
                sat < 0.35f && brightness >= 0.65f -> "베이지"
                else -> "옐로우"
            }
            hue < 161f -> "그린"
            // 어두운 청록은 남색이 아니라 짙은 초록으로 본다
            hue < 261f -> if (brightness < 0.45f) (if (hue < 200f) "그린" else "네이비") else "블루"
            else -> "퍼플/핑크"
        }
    }

    fun detail(hsv: FloatArray): String {
        val hue = hsv[0]
        val sat = hsv[1]
        val v = hsv[2]
        return when {
            v < 0.22f -> "블랙"
            v > 0.88f && sat < 0.12f -> "화이트"
            sat < 0.15f -> when {
                v < 0.4f -> "차콜 그레이"
                v < 0.65f -> "그레이"
                else -> "라이트 그레이"
            }
            hue < 10f || hue >= 341f -> when {
                sat <= 0.35f -> if (v >= 0.7f) "연한 핑크" else "더스티 로즈"
                v < 0.5f -> "버건디"
                sat < 0.6f && v > 0.8f -> "코랄 핑크"
                else -> "레드"
            }
            hue < 41f -> when {
                v < 0.35f -> "다크 브라운"
                isOrange(hue, sat, v) -> when {
                    sat < 0.5f -> "살구색"
                    v < 0.75f -> "진한 오렌지"
                    else -> "오렌지"
                }
                sat < 0.4f -> when {
                    v < 0.65f -> "브라운"
                    sat < 0.25f -> "아이보리 베이지"
                    else -> "베이지"
                }
                v < 0.5f -> "브라운"
                hue >= 24f -> "카멜"
                else -> "테라코타"
            }
            hue < 71f -> when {
                v < 0.55f -> if (hue < 55f) (if (v < 0.35f) "다크 브라운" else "브라운") else "올리브"
                sat < 0.35f && v >= 0.65f -> if (v > 0.8f) "크림" else "베이지"
                v < 0.8f -> "머스터드"
                else -> "옐로우"
            }
            hue < 161f -> when {
                hue < 101f -> if (v < 0.55f) "카키" else "라임 그린"
                hue < 151f -> if (v < 0.4f) "다크 그린" else if (v < 0.7f) "그린" else "라이트 그린"
                else -> "에메랄드"
            }
            hue < 186f -> if (v < 0.45f) "다크 틸" else if (v > 0.8f && sat < 0.5f) "민트" else "청록"
            hue < 261f -> when {
                v < 0.45f -> if (hue < 200f) "다크 틸" else "네이비"
                hue < 206f -> if (v >= 0.7f && sat < 0.6f) "스카이 블루" else "블루"
                sat < 0.35f && v >= 0.7f -> "라벤더 블루"
                v >= 0.7f && sat < 0.5f -> "라이트 블루"
                else -> "블루"
            }
            hue < 301f -> when {
                v < 0.45f -> "다크 퍼플"
                sat < 0.4f && v >= 0.7f -> "라벤더"
                else -> "퍼플"
            }
            else -> when {
                v < 0.45f -> "와인"
                sat < 0.55f && v >= 0.75f -> "핑크"
                v >= 0.75f -> "핫 핑크"
                else -> "자주"
            }
        }
    }
}
