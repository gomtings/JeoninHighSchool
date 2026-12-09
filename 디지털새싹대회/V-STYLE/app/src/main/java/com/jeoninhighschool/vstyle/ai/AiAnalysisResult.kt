package com.jeoninhighschool.vstyle.ai

import android.graphics.Bitmap
import android.graphics.Rect
import com.jeoninhighschool.vstyle.data.ClothingItem

enum class AiAnalysisMode {
    FASHION_DETECTION,    // 의류 & 패션 아이템 감지
    STYLE_RECOMMENDATION  // 온디바이스 AI 스타일/코디 추천
}

data class DetectedFashionItem(
    val category: String,  // 예: 상의, 하의, 아우터, 신발, 액세서리
    val label: String,     // 예: Shirt, Jacket, Jeans, Sneakers
    val confidence: Float,
    val colorTag: String = "기본",
    val colorDetail: String = "",  // 사람에게 보여 줄 세부 색 이름(카키 등). 저장은 colorTag만 한다
    val colorConfidence: Float = 1f,  // 픽셀로 구한 색이 한 덩어리로 모인 정도. 낮으면 모델의 의견을 참고한다
    val season: String = "사계절",
    val boundingBox: Rect? = null,
    val imagePath: String? = null,
    val cutout: Bitmap? = null,  // 마스크로 배경을 제거한 옷 이미지 (알파 포함)
    val maskCoverage: Float = 1f  // 오려 낸 상자 중 옷으로 채워진 비율. 여러 프레임 중 온전한 이미지를 고를 때 쓴다
) {
    /** 여러 프레임 중 대표를 고를 때의 점수. 신뢰도가 같다면 옷이 더 온전히 오려진 쪽이 높다. */
    val quality: Float get() = confidence + maskCoverage

    fun toClothingItem(seasonOverride: String? = null, imagePathOverride: String? = null): ClothingItem {
        return ClothingItem(
            category = category,
            label = label,
            colorTag = colorTag,
            season = seasonOverride ?: season,
            confidence = confidence,
            imagePath = imagePathOverride ?: imagePath
        )
    }
}

data class StyleRecommendation(
    val styleCategory: String, // 예: 캐주얼, 미니멀, 스트릿, 포멀
    val title: String,
    val description: String,
    val recommendedColors: List<String>,
    val matchingTip: String
)

/**
 * YOLO가 옷을 찾지 못했을 때 CLIP이 판정한 신발/가방/모자. [image]는 판정에 쓴 정사각형 사진이다.
 */
class ItemGuess(
    val label: String,
    val category: String,
    val season: String,
    val confidence: Float,
    val colorTag: String,
    val colorDetail: String,
    val embedding: FloatArray,
    val image: Bitmap
)

/**
 * 한 프레임에 대한 CLIP의 판정. [guess]는 신발/가방/액세서리로 판정된 것(없으면 null)이고,
 * [objectProbability]는 옷이 아닌 일반 물체/자연 사진(동물, 병, 전자기기, 자동차 등)일 확률이다.
 * 임베딩 파일이 예전 것이라 일반 물체 후보가 없으면 항상 0이다.
 */
class FrameVerdict(val guess: ItemGuess?, val objectProbability: Float)

/** Gemma가 알려 준 세부 정보. 값은 모두 정해진 선택지 안의 것이며 모르는 항목은 null이다. */
class AccessoryDetail(val type: String?, val color: String?, val tags: List<String>) {
    companion object {
        /**
         * 선택지 밖의 값은 버린다. 특히 종류는 CLIP이 판정한 카테고리와 같은 종류일 때만 채택한다.
         * (Gemma가 신발 사진을 가방이라고 답하면 CLIP의 판정을 믿는다.)
         */
        fun validated(
            type: String?,
            color: String?,
            pattern: String?,
            material: String?,
            category: String,
            types: Map<String, String>
        ): AccessoryDetail = AccessoryDetail(
            type = type?.takeIf { types[it] == category },
            color = color?.takeIf { it in ClosetQueryParser.COLOR_NAMES },
            tags = listOfNotNull(
                pattern?.takeIf { it in ClosetQueryParser.PATTERN_NAMES },
                material?.takeIf { it in ClosetQueryParser.MATERIAL_NAMES }
            )
        )
    }
}

/**
 * 화면에 옷과 소품이 함께 보여도 등록할 "주된 항목" 하나. 검출 점수 x 화면 중앙 가중이 가장 큰 것이다 ([MainItemSelector]).
 * 옷이면 [Clothing], 소품이면 [Accessory]다.
 */
sealed interface MainItem {
    class Clothing(val item: DetectedFashionItem) : MainItem
    class Accessory(val guess: ItemGuess) : MainItem
}

data class AiAnalysisResult(
    val mode: AiAnalysisMode,
    val items: List<DetectedFashionItem> = emptyList(),
    val recommendation: StyleRecommendation? = null,
    val inferenceTimeMs: Long = 0,
    val itemGuess: ItemGuess? = null,
    /** 화면에 보이는 소품(신발/가방/모자 등)을 CLIP이 확인한 것. 옷이 보여도 함께 낸다(점수 순, 최대 3개). */
    val accessories: List<ItemGuess> = emptyList(),
    val mainItem: MainItem? = null,
    /** 카메라 프레임의 선명도·밝기·반사. 카메라 분석에서만 채운다(앨범 사진은 null). 촬영 안내([CaptureGuide])가 쓴다. */
    val frame: FrameQuality? = null,
    val isSuccess: Boolean = true,
    val errorMessage: String? = null
)
