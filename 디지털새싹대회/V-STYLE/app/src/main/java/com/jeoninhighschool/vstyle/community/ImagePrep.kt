package com.jeoninhighschool.vstyle.community

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.net.Uri
import com.jeoninhighschool.vstyle.ui.loadBitmapForAnalysis
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** 업로드할 사진. [bytes]는 새로 인코딩한 JPEG(EXIF 없음)이고, [preview]는 화면에 보여 줄 작은 그림이다. */
class PreparedImage(val bytes: ByteArray, val width: Int, val height: Int, val preview: Bitmap)

/**
 * 고른 사진을 올리기 전에 기기에서 다듬는다.
 * 긴 변을 [MAX_SIDE] 이하로 줄이고 JPEG로 다시 저장하므로 위치·기기 정보가 담긴 EXIF가 남지 않는다 (회전은 미리 반영한다).
 * 서버가 같은 처리를 한 번 더 하지만, 원본이 기기 밖으로 나가지 않도록 앱에서도 먼저 한다.
 */
object ImagePrep {
    const val MAX_SIDE = 1280
    /** 서버 한도(3MB)보다 넉넉히 낮춰서 느린 연결에서도 올라가게 한다 */
    const val MAX_BYTES = 1_500_000
    private const val PREVIEW_SIDE = 480
    private val QUALITIES = listOf(85, 75, 65, 55)

    /** 긴 변이 [maxSide]를 넘으면 비율을 지켜 줄인 크기를, 아니면 그대로 돌려준다 (키우지 않는다). */
    fun targetSize(width: Int, height: Int, maxSide: Int = MAX_SIDE): Pair<Int, Int> {
        val longest = max(width, height)
        if (longest <= maxSide) return width to height
        val scale = maxSide.toFloat() / longest
        return max(1, (width * scale).roundToInt()) to max(1, (height * scale).roundToInt())
    }

    /** 읽을 수 없는 사진이면 null */
    suspend fun prepare(context: Context, uri: Uri): PreparedImage? = withContext(Dispatchers.IO) {
        val source = loadBitmapForAnalysis(context, uri) ?: return@withContext null
        try {
            val (width, height) = targetSize(source.width, source.height)
            val flat = flattenOnWhite(source, width, height)
            try {
                val bytes = encode(flat) ?: return@withContext null
                val (previewWidth, previewHeight) = targetSize(width, height, PREVIEW_SIDE)
                PreparedImage(bytes, width, height, Bitmap.createScaledBitmap(flat, previewWidth, previewHeight, true))
            } finally {
                flat.recycle()
            }
        } finally {
            source.recycle()
        }
    }

    /**
     * 추천 코디에 포함된 옷장 아이템 사진(최대 4장)을 한 장의 정사각형 JPEG 콜라주로 합친다.
     * 로컬 이미지가 하나도 없으면 null을 돌려준다.
     */
    suspend fun prepareCollage(imagePaths: List<String>): PreparedImage? = withContext(Dispatchers.IO) {
        val loaded = imagePaths.distinct()
            .take(4)
            .mapNotNull { path -> decodeCellBitmap(path, targetSide = 480) }
        if (loaded.isEmpty()) return@withContext null

        val canvasSide = 960
        val collage = Bitmap.createBitmap(canvasSide, canvasSide, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(collage)
            canvas.drawColor(Color.WHITE)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            val gap = 16f
            val cells: List<RectF> = when (loaded.size) {
                1 -> listOf(RectF(gap, gap, canvasSide - gap, canvasSide - gap))
                2 -> {
                    val cellW = (canvasSide - gap * 3) / 2f
                    val cellH = canvasSide - gap * 2
                    listOf(
                        RectF(gap, gap, gap + cellW, gap + cellH),
                        RectF(gap * 2 + cellW, gap, canvasSide - gap, gap + cellH)
                    )
                }
                else -> {
                    val cell = (canvasSide - gap * 3) / 2f
                    listOf(
                        RectF(gap, gap, gap + cell, gap + cell),
                        RectF(gap * 2 + cell, gap, canvasSide - gap, gap + cell),
                        RectF(gap, gap * 2 + cell, gap + cell, canvasSide - gap),
                        RectF(gap * 2 + cell, gap * 2 + cell, canvasSide - gap, canvasSide - gap)
                    )
                }
            }
            loaded.forEachIndexed { index, bmp ->
                val box = cells[index]
                val scale = min(box.width() / bmp.width, box.height() / bmp.height)
                val drawW = bmp.width * scale
                val drawH = bmp.height * scale
                val left = box.left + (box.width() - drawW) / 2f
                val top = box.top + (box.height() - drawH) / 2f
                canvas.drawBitmap(
                    bmp,
                    Rect(0, 0, bmp.width, bmp.height),
                    RectF(left, top, left + drawW, top + drawH),
                    paint
                )
            }
            val bytes = encode(collage) ?: return@withContext null
            val (pw, ph) = targetSize(canvasSide, canvasSide, PREVIEW_SIDE)
            PreparedImage(bytes, canvasSide, canvasSide, Bitmap.createScaledBitmap(collage, pw, ph, true))
        } finally {
            collage.recycle()
            loaded.forEach { it.recycle() }
        }
    }

    private fun decodeCellBitmap(path: String, targetSide: Int): Bitmap? {
        val file = File(path)
        if (!file.isFile) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / sample > targetSide * 2) sample *= 2
        return BitmapFactory.decodeFile(
            file.absolutePath,
            BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
        )
    }

    /** JPEG는 투명을 못 담으므로 흰 바탕에 그려서 투명한 부분이 검게 나오지 않게 한다 */
    private fun flattenOnWhite(source: Bitmap, width: Int, height: Int): Bitmap {
        val result = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(result)
        canvas.drawColor(Color.WHITE)
        canvas.drawBitmap(Bitmap.createScaledBitmap(source, width, height, true), 0f, 0f, null)
        return result
    }

    /** 화질을 단계적으로 낮춰 [MAX_BYTES] 안에 들어오는 가장 좋은 JPEG를 만든다 */
    private fun encode(bitmap: Bitmap): ByteArray? {
        var last: ByteArray? = null
        for (quality in QUALITIES) {
            val out = ByteArrayOutputStream()
            if (!bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)) return null
            last = out.toByteArray()
            if (last.size <= MAX_BYTES) return last
        }
        return last?.takeIf { it.size <= MAX_BYTES * 2 }
    }
}
