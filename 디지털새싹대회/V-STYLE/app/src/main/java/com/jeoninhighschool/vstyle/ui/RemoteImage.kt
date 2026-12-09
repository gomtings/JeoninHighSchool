package com.jeoninhighschool.vstyle.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

private sealed interface ImageState {
    data object Loading : ImageState
    data object Failed : ImageState
    class Loaded(val bitmap: Bitmap) : ImageState
}

/** 한 번 받은 사진은 메모리에 두어, 스크롤하거나 화면을 다시 열 때 다시 받지 않는다 (최대 약 24MB) */
private val imageCache = object : LruCache<String, Bitmap>(24 * 1024 * 1024) {
    override fun sizeOf(key: String, value: Bitmap) = value.byteCount
}

private const val MAX_DECODE_WIDTH = 1080
private const val MAX_DOWNLOAD_BYTES = 6 * 1024 * 1024

private fun download(url: String): Bitmap? {
    // 보안: https 주소만 받는다
    if (!url.startsWith("https://")) return null
    val conn = URL(url).openConnection() as HttpURLConnection
    return try {
        conn.connectTimeout = 6000
        conn.readTimeout = 15000
        if (conn.responseCode != 200) return null
        val bytes = conn.inputStream.use { stream ->
            val buffer = java.io.ByteArrayOutputStream()
            val chunk = ByteArray(16 * 1024)
            while (true) {
                val n = stream.read(chunk)
                if (n < 0) break
                buffer.write(chunk, 0, n)
                if (buffer.size() > MAX_DOWNLOAD_BYTES) return null
            }
            buffer.toByteArray()
        }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0) return null
        var sample = 1
        while (bounds.outWidth / sample > MAX_DECODE_WIDTH * 2) sample *= 2
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
    } finally {
        conn.disconnect()
    }
}

/**
 * 서버에 올라온 사진을 보여 준다. [description]은 화면 읽기 기능이 읽어 주는 설명이다.
 * 받는 중과 실패는 글자로도 알린다 (색이나 그림만으로 알리지 않는다).
 */
@Composable
fun RemoteImage(url: String, description: String, modifier: Modifier = Modifier) {
    val state by produceState<ImageState>(ImageState.Loading, url) {
        value = imageCache.get(url)?.let { ImageState.Loaded(it) }
            ?: withContext(Dispatchers.IO) { runCatching { download(url) }.getOrNull() }
                ?.also { imageCache.put(url, it) }
                ?.let { ImageState.Loaded(it) }
            ?: ImageState.Failed
    }
    val shape = RoundedCornerShape(16.dp)
    when (val s = state) {
        is ImageState.Loaded -> Image(
            bitmap = s.bitmap.asImageBitmap(),
            contentDescription = description,
            contentScale = ContentScale.Crop,
            modifier = modifier.clip(shape)
        )
        else -> {
            val label = if (s is ImageState.Failed) "사진을 불러오지 못했습니다" else "사진을 불러오는 중입니다"
            Box(
                modifier = modifier
                    .clip(shape)
                    .background(Color(0xFFE4E4E7))
                    .semantics { contentDescription = "$description. $label" },
                contentAlignment = Alignment.Center
            ) {
                Text(label, fontSize = 14.sp, fontWeight = FontWeight.Black, color = Color(0xFF27272A), modifier = Modifier.clearAndSetSemantics {})
            }
        }
    }
}
