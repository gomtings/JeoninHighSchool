package com.jeoninhighschool.vstyle.speech

import android.content.Context
import com.jeoninhighschool.vstyle.ai.ResourceManifest
import com.jeoninhighschool.vstyle.ai.ResourceStore

/**
 * 호출어 모델(ko_wakeword.onnx)을 고른다. 서버에서 받아 둔 새 모델이 있고 올바르면 그것을, 아니면 앱에 들어 있는 기본 모델을 쓴다.
 */
class WakeWordModelRepository(private val context: Context, private val store: ResourceStore) {

    fun bytes(): ByteArray {
        store.file(ResourceManifest.WAKEWORD, ResourceManifest.WAKEWORD_FILE)?.let { file ->
            val downloaded = runCatching { file.readBytes() }.getOrNull()
            if (downloaded != null && WakeWordClassifier.problemWith(downloaded) == null) return downloaded
        }
        return context.assets.open(ResourceManifest.WAKEWORD_FILE).use { it.readBytes() }
    }
}
