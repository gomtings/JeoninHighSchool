package com.jeoninhighschool.vstyle.ai

import com.jeoninhighschool.vstyle.ai.ResourceManifest.Companion.CLIP
import com.jeoninhighschool.vstyle.ai.ResourceManifest.Companion.CLIP_ITEM_EMBEDDINGS
import com.jeoninhighschool.vstyle.ai.ResourceManifest.Companion.CLIP_MODEL
import com.jeoninhighschool.vstyle.ai.ResourceManifest.Companion.CLIP_TAG_EMBEDDINGS
import java.io.File

/**
 * 서버에서 받아 [ResourceStore]에 설치해 둔 CLIP 이미지 인코더와 그 모델에 맞춰 만든 태그/품목 임베딩 파일.
 * 세 파일은 한 묶음이라 함께 받고 함께 교체되므로, 모델과 임베딩이 서로 다른 버전이 되는 일이 없다.
 * 무엇을 언제 받을지는 서버의 리소스 목록(ResourceManifest)이 정한다.
 */
class ClipResources(private val store: ResourceStore) {

    val modelFile: File get() = installed(CLIP_MODEL)
    val tagFile: File get() = installed(CLIP_TAG_EMBEDDINGS)
    val itemFile: File get() = installed(CLIP_ITEM_EMBEDDINGS)

    /** 세 파일이 모두 설치되어 있는지. 받을 때 이미 SHA-256을 검사했으므로 여기서는 있는지만 본다. */
    fun isReady(): Boolean = listOf(CLIP_MODEL, CLIP_TAG_EMBEDDINGS, CLIP_ITEM_EMBEDDINGS).all { store.file(CLIP, it) != null }

    private fun installed(name: String): File = checkNotNull(store.file(CLIP, name)) { "CLIP 리소스($name)가 아직 설치되지 않았어요" }
}
