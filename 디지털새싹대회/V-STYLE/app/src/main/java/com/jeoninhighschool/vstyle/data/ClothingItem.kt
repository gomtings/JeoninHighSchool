package com.jeoninhighschool.vstyle.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "clothing_items")
data class ClothingItem(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val category: String,      // 상의, 하의, 아우터, 신발, 액세서리
    val label: String,         // 셔츠, 청바지, 코트 등
    val colorTag: String = "기본",
    val season: String = "사계절",  // 봄/가을, 여름, 겨울, 사계절
    val confidence: Float = 1.0f,
    val imagePath: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val tags: String = "",              // CLIP이 붙인 스타일 태그(쉼표 구분): 무지,면,캐주얼
    val material: String = "",          // 옷감 소재/혼용률. 직접 입력하거나 라벨에서 읽은 값: 울 80% + 캐시미어 20%
    val embedding: ByteArray? = null    // CLIP 이미지 임베딩(float32 x 512, little-endian)
) {
    val tagList: List<String>
        get() = tags.split(',').filter { it.isNotBlank() }

    // ByteArray는 내용 비교가 필요하므로 data class 기본 equals/hashCode를 대체한다
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ClothingItem) return false
        return id == other.id && category == other.category && label == other.label &&
            colorTag == other.colorTag && season == other.season && confidence == other.confidence &&
            imagePath == other.imagePath && createdAt == other.createdAt && tags == other.tags && material == other.material &&
            embedding.contentEquals(other.embedding)
    }

    override fun hashCode(): Int {
        var result = id.hashCode()
        result = 31 * result + category.hashCode()
        result = 31 * result + label.hashCode()
        result = 31 * result + createdAt.hashCode()
        result = 31 * result + tags.hashCode()
        result = 31 * result + material.hashCode()
        result = 31 * result + embedding.contentHashCode()
        return result
    }
}
