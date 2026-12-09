package com.jeoninhighschool.vstyle.ai

import com.jeoninhighschool.vstyle.data.ClothingItem
import kotlin.math.sqrt

/**
 * 추천된 옷([ClothingItem])과 카메라가 현재 보고 있는 옷/소품([Candidate])이 같은 실물인지 판정한다.
 * - 양쪽 다 CLIP 임베딩이 있으면 코사인 유사도 + 카테고리·색상 궁합으로 판정한다.
 * - 임베딩이 한쪽이라도 없으면(직접 입력한 옷, CLIP 미설치 등) 카테고리 + 색상 일치로 보조 안내한다.
 */
object GarmentMatcher {

    const val MATCH_COSINE_THRESHOLD = 0.78f
    const val CROSS_CATEGORY_COSINE_THRESHOLD = 0.84f
    const val CLOSE_COSINE_THRESHOLD = 0.68f

    enum class Status {
        SEARCHING,       // 화면에 옷이 안 보임
        MATCH,           // 임베딩 + 카테고리/색 모두 일치
        ATTRIBUTE_MATCH, // 임베딩 없이 카테고리 + 색상 일치 (직접 등록 옷 등)
        CLOSE,           // 비슷한 계열이지만 확신 전 (조명·각도 조정 필요)
        DIFFERENT        // 다른 옷
    }

    class Candidate(
        val category: String,
        val label: String,
        val colorTag: String,
        val colorDetail: String = "",
        val embedding: FloatArray? = null
    )

    data class Result(
        val status: Status,
        val message: String,
        val matchedName: String? = null,
        val similarity: Float? = null
    )

    // 어두운 조명이나 실내등 아래에서 서로 오인될 수 있는 인접 색상 쌍
    private val SOFT_COLOR_PAIRS = setOf(
        setOf("블랙", "네이비"),
        setOf("블랙", "그레이"),
        setOf("블랙", "브라운"),
        setOf("네이비", "블루"),
        setOf("화이트", "베이지"),
        setOf("베이지", "브라운")
    )

    fun isCategoryCompatible(targetCategory: String, seenCategory: String): Boolean {
        if (targetCategory == seenCategory) return true
        return (targetCategory == "상의" && seenCategory == "아우터") ||
            (targetCategory == "아우터" && seenCategory == "상의")
    }

    fun isColorCompatible(targetColor: String, seenColor: String): Boolean {
        val a = targetColor.trim()
        val b = seenColor.trim()
        if (a.isEmpty() || b.isEmpty() || a == "기본" || b == "기본") return true
        if (a == b) return true
        return setOf(a, b) in SOFT_COLOR_PAIRS
    }

    fun cosineSimilarity(a: FloatArray, b: FloatArray): Float {
        if (a.isEmpty() || a.size != b.size) return 0f
        var dot = 0f
        var normA = 0f
        var normB = 0f
        for (i in a.indices) {
            dot += a[i] * b[i]
            normA += a[i] * a[i]
            normB += b[i] * b[i]
        }
        val denom = sqrt(normA) * sqrt(normB)
        return if (denom == 0f) 0f else dot / denom
    }

    fun match(
        target: ClothingItem,
        targetEmbedding: FloatArray?,
        candidates: List<Candidate>
    ): Result {
        val targetName = ClothingProfile.shortSpeechName(target)
        if (candidates.isEmpty()) {
            return Result(
                status = Status.SEARCHING,
                message = "카메라 화면 가운데에 ${targetName}을(를) 비춰 주세요."
            )
        }

        val scored = candidates.map { evaluateCandidate(target, targetName, targetEmbedding, it) }
        return scored.maxWithOrNull(compareBy<Result> { priority(it.status) }.thenBy { it.similarity ?: -1f })
            ?: Result(Status.SEARCHING, "카메라 화면 가운데에 ${targetName}을(를) 비춰 주세요.")
    }

    private fun evaluateCandidate(
        target: ClothingItem,
        targetName: String,
        targetEmbedding: FloatArray?,
        candidate: Candidate
    ): Result {
        val seenName = candidateDisplayName(candidate)
        val exactCategory = candidate.category == target.category
        val compatibleCategory = isCategoryCompatible(target.category, candidate.category)
        val colorCompatible = isColorCompatible(target.colorTag, candidate.colorTag)
        val candidateEmb = candidate.embedding

        if (targetEmbedding != null && candidateEmb != null && targetEmbedding.size == candidateEmb.size && targetEmbedding.isNotEmpty()) {
            val sim = cosineSimilarity(targetEmbedding, candidateEmb)
            if (!compatibleCategory) {
                return Result(
                    status = Status.DIFFERENT,
                    message = "지금 비춘 것은 ${seenName}로 보여요. 다른 옷을 비춰 주세요.",
                    matchedName = seenName,
                    similarity = sim
                )
            }
            if (!colorCompatible) {
                return Result(
                    status = Status.DIFFERENT,
                    message = "지금 비춘 옷은 ${seenName}예요. 찾으시는 ${targetName}과 색이 달라요.",
                    matchedName = seenName,
                    similarity = sim
                )
            }
            val threshold = if (exactCategory) MATCH_COSINE_THRESHOLD else CROSS_CATEGORY_COSINE_THRESHOLD
            return when {
                sim >= threshold -> Result(
                    status = Status.MATCH,
                    message = "찾으시던 ${targetName}가 맞습니다!",
                    matchedName = seenName,
                    similarity = sim
                )
                sim >= CLOSE_COSINE_THRESHOLD -> Result(
                    status = Status.CLOSE,
                    message = "비슷한 ${seenName}가 보여요. 조금 더 밝고 가까이 비춰 보세요.",
                    matchedName = seenName,
                    similarity = sim
                )
                else -> Result(
                    status = Status.DIFFERENT,
                    message = "지금 비춘 옷은 ${seenName}로 보여요. 다른 옷을 비춰 주세요.",
                    matchedName = seenName,
                    similarity = sim
                )
            }
        }

        // 임베딩이 없을 때(직접 등록한 옷 등): 카테고리와 색 태그가 정확히 맞을 때만 보조 일치로 안내한다
        val exactColor = target.colorTag.isNotBlank() && target.colorTag != "기본" &&
            candidate.colorTag == target.colorTag
        return if (exactCategory && exactColor) {
            Result(
                status = Status.ATTRIBUTE_MATCH,
                message = "비춘 옷이 ${targetName} 조건(${candidate.colorTag} ${candidate.category})과 같아요.",
                matchedName = seenName
            )
        } else {
            Result(
                status = Status.DIFFERENT,
                message = "지금 비춘 것은 ${seenName}로 보여요. 다른 옷을 비춰 주세요.",
                matchedName = seenName
            )
        }
    }

    private fun priority(status: Status): Int = when (status) {
        Status.MATCH -> 4
        Status.ATTRIBUTE_MATCH -> 3
        Status.CLOSE -> 2
        Status.DIFFERENT -> 1
        Status.SEARCHING -> 0
    }

    private fun candidateDisplayName(candidate: Candidate): String {
        val base = candidate.label.substringBefore(" / ").trim().ifBlank { candidate.label }
        val color = candidate.colorDetail.ifBlank { candidate.colorTag }.trim()
        return if (color.isEmpty() || color == "기본" || base.startsWith(color)) base else "$color $base"
    }
}
