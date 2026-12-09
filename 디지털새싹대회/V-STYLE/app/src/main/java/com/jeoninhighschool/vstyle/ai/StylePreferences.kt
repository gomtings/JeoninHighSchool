package com.jeoninhighschool.vstyle.ai

import android.content.SharedPreferences
import com.jeoninhighschool.vstyle.data.ClothingItem
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.math.min

/**
 * 커뮤니티 '좋아요' 글에서 추출한 단일 게시글의 패션 단서(색상, 스타일/재질/패턴 태그, 의류 키워드).
 */
@Serializable
data class PostStyleSignals(
    val colors: Set<String> = emptySet(),
    val tags: Set<String> = emptySet(),
    val keywords: Set<String> = emptySet()
) {
    val isEmpty: Boolean
        get() = colors.isEmpty() && tags.isEmpty() && keywords.isEmpty()
}

/**
 * 커뮤니티 좋아요 이력에서 집계된 로컬 사용자 취향 가중치.
 * 날씨·색 궁합을 해치지 않는 선([MAX_OUTFIT_BONUS] 이하)에서 코디 점수에 가산점을 준다.
 */
data class StylePreferences(
    val colors: Map<String, Float> = emptyMap(),
    val tags: Map<String, Float> = emptyMap(),
    val keywords: Map<String, Float> = emptyMap()
) {
    class Match(val bonus: Float, val matchedLabels: List<String>)

    val isEmpty: Boolean
        get() = colors.isEmpty() && tags.isEmpty() && keywords.isEmpty()

    /**
     * 코디 한 벌([items])이 사용자 취향과 얼마나 맞는지 점수와 일치 키워드를 돌려준다.
     * 동일 키워드/색상 중복 카운트를 피하려고 코디 내 고유 매칭 기준으로 합산 후 상한을 둔다.
     */
    fun scoreOutfit(items: List<ClothingItem>): Match {
        if (isEmpty || items.isEmpty()) return Match(0f, emptyList())

        var raw = 0f
        val hitWeights = LinkedHashMap<String, Float>()

        val outfitColors = items.map { it.colorTag }.filter { it.isNotBlank() && it != "기본" }.toSet()
        for (color in outfitColors) {
            val weight = colors[color] ?: continue
            raw += weight
            hitWeights[color] = (hitWeights[color] ?: 0f) + weight
        }

        val outfitTags = items.flatMap { it.tagList }.toSet()
        for (tag in outfitTags) {
            val weight = tags[tag] ?: continue
            raw += weight
            hitWeights[tag] = (hitWeights[tag] ?: 0f) + weight
        }

        val labels = items.map { it.label }
        for ((keyword, weight) in keywords) {
            if (labels.any { keyword in it }) {
                raw += weight
                hitWeights[keyword] = (hitWeights[keyword] ?: 0f) + weight
            }
        }

        // 단조 증가하면서 MAX_OUTFIT_BONUS를 넘지 않는 포화 곡선: 일부 항목만 맞아도 점수가 올라가고 추가 매칭 시 변별력이 유지된다.
        val bonus = if (raw <= 0f) 0f else MAX_OUTFIT_BONUS * (raw / (raw + 1f))
        val matchedLabels = hitWeights.entries
            .sortedByDescending { it.value }
            .map { it.key }
        return Match(bonus, matchedLabels)
    }

    companion object {
        const val MAX_OUTFIT_BONUS = 0.9f
    }
}

/**
 * 커뮤니티 게시글의 본문(caption), 사진 설명(imageAlt), 라벨에서 색상·태그·의류 키워드를 추출한다.
 */
object StyleSignalExtractor {

    // ClosetQueryParser.LABEL_WORDS 외에 게시글에서 자주 언급되는 대표 의류명 매핑
    private val EXTRA_GARMENT_KEYWORDS = mapOf(
        "트렌치코트" to "코트",
        "코트" to "코트",
        "블레이저" to "블레이저",
        "재킷" to "재킷",
        "자켓" to "재킷",
        "점퍼" to "점퍼",
        "가디건" to "가디건",
        "카디건" to "가디건",
        "셔츠" to "셔츠",
        "블라우스" to "블라우스",
        "맨투맨" to "맨투맨",
        "후드" to "후드",
        "니트" to "니트",
        "스웨터" to "니트",
        "청바지" to "청바지",
        "원피스" to "원피스",
        "패딩" to "패딩"
    )

    fun extract(text: String): PostStyleSignals {
        if (text.isBlank()) return PostStyleSignals()
        val normalized = text.replace(" ", "").lowercase()
        val colors = ClosetQueryParser.matchColors(text)
        val tags = ClosetQueryParser.matchTags(text)
        val baseKeywords = ClosetQueryParser.matchLabelKeywords(text)
        val extraKeywords = EXTRA_GARMENT_KEYWORDS
            .filterKeys { normalized.contains(it) }
            .values
            .toSet()
        return PostStyleSignals(
            colors = colors,
            tags = tags,
            keywords = baseKeywords + extraKeywords
        )
    }
}

/**
 * 커뮤니티 좋아요 기반 취향 저장소. 기기 내 [SharedPreferences]에만 보관하고 서버로 보내지 않는다.
 */
class CommunityPreferenceRepository(private val prefs: SharedPreferences) {

    @Serializable
    private data class StoredEntry(val postId: Long, val signals: PostStyleSignals)

    private val json = Json { ignoreUnknownKeys = true }
    private val lock = Any()
    private val entries = ArrayList<StoredEntry>().apply { addAll(readAll()) }

    fun isLiked(postId: Long): Boolean = synchronized(lock) {
        entries.any { it.postId == postId }
    }

    fun likedCount(): Int = synchronized(lock) { entries.size }

    fun setLiked(postId: Long, liked: Boolean, text: String) {
        synchronized(lock) {
            entries.removeAll { it.postId == postId }
            if (liked) {
                val signals = StyleSignalExtractor.extract(text)
                entries.add(StoredEntry(postId, signals))
                while (entries.size > MAX_STORED_LIKES) {
                    entries.removeAt(0)
                }
            }
            persist()
        }
    }

    fun preferences(): StylePreferences = synchronized(lock) {
        aggregate(entries.map { it.signals })
    }

    fun clear() {
        synchronized(lock) {
            entries.clear()
            prefs.edit().remove(KEY_ENTRIES).apply()
        }
    }

    private fun readAll(): List<StoredEntry> {
        val raw = prefs.getString(KEY_ENTRIES, null) ?: return emptyList()
        return runCatching { json.decodeFromString<List<StoredEntry>>(raw) }.getOrDefault(emptyList())
    }

    private fun persist() {
        val encoded = json.encodeToString(entries)
        prefs.edit().putString(KEY_ENTRIES, encoded).apply()
    }

    companion object {
        private const val KEY_ENTRIES = "liked_post_signals_v1"
        private const val MAX_STORED_LIKES = 100
        private const val WEIGHT_PER_LIKE = 0.25f
        private const val MAX_SIGNAL_WEIGHT = 0.5f

        /**
         * 여러 게시글의 단서를 집계해 [StylePreferences]를 만든다.
         * 한 특성이 많이 좋아요를 받을수록 가중치가 올라가되 [MAX_SIGNAL_WEIGHT]에서 포화한다.
         */
        fun aggregate(signalsList: List<PostStyleSignals>): StylePreferences {
            if (signalsList.isEmpty()) return StylePreferences()
            val colorCounts = HashMap<String, Int>()
            val tagCounts = HashMap<String, Int>()
            val keywordCounts = HashMap<String, Int>()

            for (s in signalsList) {
                s.colors.forEach { colorCounts[it] = (colorCounts[it] ?: 0) + 1 }
                s.tags.forEach { tagCounts[it] = (tagCounts[it] ?: 0) + 1 }
                s.keywords.forEach { keywordCounts[it] = (keywordCounts[it] ?: 0) + 1 }
            }

            fun toWeights(counts: Map<String, Int>): Map<String, Float> =
                counts.mapValues { (_, count) -> min(count * WEIGHT_PER_LIKE, MAX_SIGNAL_WEIGHT) }

            return StylePreferences(
                colors = toWeights(colorCounts),
                tags = toWeights(tagCounts),
                keywords = toWeights(keywordCounts)
            )
        }
    }
}
