package com.jeoninhighschool.vstyle.community

import com.jeoninhighschool.vstyle.identity.InstallIdentity
import com.jeoninhighschool.vstyle.tag.TagCodec
import com.jeoninhighschool.vstyle.tag.TagRequestItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.UUID

data class RemoteComment(val id: Long, val nickname: String, val text: String, val mine: Boolean)

data class RemotePoll(
    val a: String,
    val b: String,
    val countA: Int = 0,
    val countB: Int = 0,
    val myChoice: String? = null
)

data class RemotePost(
    val id: Long,
    val nickname: String,
    val content: String,
    val mine: Boolean,
    val comments: List<RemoteComment>,
    /** 사진의 전체 주소(https). 사진이 없으면 null */
    val imageUrl: String? = null,
    /** 사진 설명(화면 읽기용). 없으면 null */
    val imageAlt: String? = null,
    /** 선택한 상황(등교/출근, 데이트, 운동, 일상). 없으면 null */
    val situation: String? = null,
    /** 함께 올린 추천 코디 요약. 없으면 null */
    val outfitSummary: String? = null,
    /** A vs B 코디 투표 정보. 없으면 null */
    val poll: RemotePoll? = null
)

/** 내가 올린 호출어 학습용 녹음 수. wake: 호출어, other: 그 밖의 문장 */
data class VoiceCounts(
    val wake: Int,
    val other: Int,
    val today: Int = 0,
    val canUpload: Boolean = true,
    val limitMessage: String? = null
) {
    val total: Int get() = wake + other
}

/** QR·NFC 태그 신청 결과 요약 (개인정보는 서버에 저장만 하고 응답으로 되돌려 받지 않는다) */
data class TagRequestSummary(
    val id: Long,
    val tagType: String,
    val quantity: Int,
    val status: String,
    val createdAt: String
)

/**
 * 서버가 기상청·Open-Meteo에서 받아 전해 준 날씨. [condition]은 clear, cloudy, rain, snow, fog, thunder 중 하나이고,
 * [source]는 kma 또는 open_meteo, [ageSec]는 값이 만들어진 지 몇 초 지났는지, [stale]은 서버가 새로 받지 못해 낡은 값을 준 경우이다.
 * [attribution]은 화면에 밝혀야 하는 출처 문구이다(비어 있을 수 있음).
 */
data class RemoteWeather(
    val temp: Int,
    val condition: String,
    val source: String,
    val ageSec: Int,
    val stale: Boolean,
    val attribution: String
)

/** 만들어진 코디 공유 링크. [url]은 문자로 보낼 주소이고 https만 받는다. */
data class ShareLink(val id: Long, val token: String, val url: String, val expiresAt: String)

/** 공유한 코디에 가족·지인이 남긴 의견. [reaction]은 "잘 어울려요" 같은 선택 항목의 문구(없을 수 있음). */
data class ShareComment(
    val id: Long,
    val name: String,
    val reaction: String?,
    val content: String,
    val createdAt: String,
    val isNew: Boolean
)

data class ShareEntry(
    val id: Long,
    val summary: String,
    val createdAt: String,
    val expiresAt: String,
    val isOpen: Boolean,
    val comments: List<ShareComment>
)

data class ShareInbox(val newCount: Int, val shares: List<ShareEntry>)

/** 위도·경도를 0.05도(약 5km) 단위로 뭉쳐 서버로 보내는 문자열로 만든다. 정확한 위치는 서버가 알 필요가 없다. */
internal fun roundWeatherCoord(v: Double): String = String.format(java.util.Locale.US, "%.2f", Math.round(v * 20) / 20.0)

sealed interface ApiResult<out T> {
    data class Ok<T>(val value: T) : ApiResult<T>

    /** 서버가 이유를 알리며 거절함 (제한 중, 비속어, 너무 자주 올림 등). [message]는 그대로 읽어 줄 수 있는 문장이다. */
    data class Rejected(val code: String, val message: String) : ApiResult<Nothing>

    /** 연결 실패 등 */
    data class Failed(val message: String) : ApiResult<Nothing>
}

/** multipart/form-data 본문. 글자 항목과 파일 하나를 담는다. */
internal class MultipartBody(val boundary: String = "----vstyle" + UUID.randomUUID().toString().replace("-", "")) {
    private val out = ByteArrayOutputStream()

    val contentType: String get() = "multipart/form-data; boundary=$boundary"

    fun field(name: String, value: String): MultipartBody {
        out.write("--$boundary\r\nContent-Disposition: form-data; name=\"$name\"\r\n\r\n".toByteArray(Charsets.UTF_8))
        out.write(value.toByteArray(Charsets.UTF_8))
        out.write("\r\n".toByteArray(Charsets.UTF_8))
        return this
    }

    fun file(name: String, fileName: String, mimeType: String, bytes: ByteArray): MultipartBody {
        out.write(
            ("--$boundary\r\nContent-Disposition: form-data; name=\"$name\"; filename=\"$fileName\"\r\n" +
                "Content-Type: $mimeType\r\n\r\n").toByteArray(Charsets.UTF_8)
        )
        out.write(bytes)
        out.write("\r\n".toByteArray(Charsets.UTF_8))
        return this
    }

    fun build(): ByteArray {
        val result = ByteArrayOutputStream()
        result.write(out.toByteArray())
        result.write("--$boundary--\r\n".toByteArray(Charsets.UTF_8))
        return result.toByteArray()
    }
}

/**
 * 커뮤니티 서버(server/api.php) 클라이언트.
 * 로그인이나 입력 없이 설치 ID를 헤더에 실어 보내고, 처음 한 번 자동으로 등록한다.
 * 서버로 가는 정보는 설치 ID, 자동 닉네임, 사용자가 쓴 글·댓글, 올리기로 한 사진(EXIF 없음)과,
 * 날씨를 물을 때의 대략적인 위치(0.05도, 약 5km 단위로 뭉친 좌표)뿐이다.
 * 성별·연령대·정확한 위치·옷장 정보는 보내지 않는다.
 */
class CommunityApi(
    baseUrl: String,
    private val identity: InstallIdentity,
    private val onPenaltySynced: ((Float, Long) -> Unit)? = null
) {
    private val base = baseUrl.trimEnd('/')
    private val endpoint = "$base/api.php"
    private val registerLock = Mutex()
    private var registered = false

    private fun parseAndSyncPenalty(penaltyJson: JSONObject?): CommunityPenaltyStatus {
        val score = penaltyJson?.optDouble("strike_score", 0.0)?.toFloat() ?: 0f
        val untilMs = penaltyJson?.optLong("restricted_until_ms", 0L) ?: 0L
        if (penaltyJson != null) {
            onPenaltySynced?.invoke(score, untilMs)
        }
        return CommunityPenaltyStatus(strikeScore = score, restrictedUntilMs = untilMs)
    }

    suspend fun listPosts(situation: String? = null): ApiResult<List<RemotePost>> {
        val query = if (situation.isNullOrBlank()) emptyMap() else mapOf("situation" to situation)
        return call("GET", "posts", query = query) { json ->
            parseAndSyncPenalty(json.optJSONObject("penalty"))
            val array = json.getJSONArray("posts")
            (0 until array.length()).map { parsePost(array.getJSONObject(it)) }
        }
    }

    /** 온디바이스 필터가 비속어를 감지했을 때 서버 DB에도 벌점을 누적 기록한다. */
    suspend fun reportStrike(penalty: Float): ApiResult<CommunityPenaltyStatus> =
        call("POST", "strike", JSONObject().put("penalty", penalty.toDouble())) { json ->
            parseAndSyncPenalty(json.optJSONObject("penalty"))
        }

    /** [image]가 있으면 사진과 함께(multipart), 없으면 글만(JSON) 올린다. */
    suspend fun createPost(
        content: String,
        image: ByteArray? = null,
        imageAlt: String? = null,
        situation: String? = null,
        outfitSummary: String? = null,
        pollA: String? = null,
        pollB: String? = null
    ): ApiResult<RemotePost> {
        if (image == null) {
            val body = JSONObject().put("content", content)
            if (!situation.isNullOrBlank()) body.put("situation", situation)
            if (!outfitSummary.isNullOrBlank()) body.put("outfit_summary", outfitSummary)
            if (!pollA.isNullOrBlank() && !pollB.isNullOrBlank()) {
                body.put("poll_a", pollA)
                body.put("poll_b", pollB)
            }
            return call("POST", "post", body) { parsePost(it.getJSONObject("post")) }
        }
        val form = MultipartBody().field("content", content)
        if (!imageAlt.isNullOrBlank()) form.field("image_alt", imageAlt)
        if (!situation.isNullOrBlank()) form.field("situation", situation)
        if (!outfitSummary.isNullOrBlank()) form.field("outfit_summary", outfitSummary)
        if (!pollA.isNullOrBlank() && !pollB.isNullOrBlank()) {
            form.field("poll_a", pollA)
            form.field("poll_b", pollB)
        }
        form.file("image", "photo.jpg", "image/jpeg", image)
        return call("POST", "post", form = form) { parsePost(it.getJSONObject("post")) }
    }

    suspend fun votePost(postId: Long, choice: String): ApiResult<RemotePoll> =
        call("POST", "vote", JSONObject().put("post_id", postId).put("choice", choice)) {
            parsePoll(it.getJSONObject("poll"))
        }

    suspend fun addComment(postId: Long, content: String): ApiResult<RemoteComment> =
        call("POST", "comment", JSONObject().put("post_id", postId).put("content", content)) {
            parseComment(it.getJSONObject("comment"))
        }

    suspend fun report(type: String, targetId: Long): ApiResult<Unit> =
        call("POST", "report", JSONObject().put("type", type).put("id", targetId)) { }

    /**
     * 호출어 학습용 녹음 한 개를 올린다. 사용자가 설정에서 동의하고 직접 녹음한 것만 보낸다.
     * [kind]는 "wake"(헤이 스타일) 또는 "other"(호출어가 아닌 문장, [text]에 읽은 문장).
     */
    suspend fun uploadVoice(kind: String, text: String, wav: ByteArray): ApiResult<VoiceCounts> {
        val form = MultipartBody().field("consent", "1").field("kind", kind).field("text", text)
        form.file("audio", "voice.wav", "audio/wav", wav)
        return call("POST", "voice_upload", form = form) { parseVoiceCounts(it) }
    }

    suspend fun voiceCounts(): ApiResult<VoiceCounts> = call("GET", "voice_stats") { parseVoiceCounts(it) }

    /**
     * 현재 날씨를 서버에 묻는다. 서버가 기상청(한국)과 Open-Meteo에서 받아 오므로 앱에는 날씨 제공처의 키가 없다.
     * 정확한 위치는 보내지 않고 0.05도(약 5km) 단위로 뭉쳐서 보낸다.
     */
    suspend fun weather(lat: Double, lon: Double): ApiResult<RemoteWeather> {
        val query = mapOf("lat" to roundWeatherCoord(lat), "lon" to roundWeatherCoord(lon))
        return call("GET", "weather", query = query) { o ->
            RemoteWeather(
                temp = o.getInt("temp"),
                condition = o.getString("condition"),
                source = o.optString("source"),
                ageSec = o.optInt("ageSec"),
                stale = o.optBoolean("stale"),
                attribution = o.optString("attribution")
            )
        }
    }

    /** 지금 코디(옷 목록 글)로 공유 링크를 만든다. 사진과 전화번호는 보내지 않는다. */
    suspend fun createShare(summary: String): ApiResult<ShareLink> =
        call("POST", "share_create", JSONObject().put("summary", summary)) { o ->
            val url = o.getString("url")
            // 문자로 보낼 주소라서 https가 아니면 쓰지 않는다
            require(url.startsWith("https://")) { "https가 아닌 공유 주소" }
            ShareLink(o.getLong("id"), o.getString("token"), url, o.optString("expiresAt"))
        }

    /** 공유 링크에 옷 사진(콜라주 JPEG 한 장)을 붙인다. 공유마다 한 번만 되고, 서버가 EXIF를 지우고 다시 인코딩한다. */
    suspend fun uploadShareImage(shareId: Long, jpeg: ByteArray): ApiResult<Unit> {
        val form = MultipartBody().field("share_id", shareId.toString())
        form.file("image", "outfit.jpg", "image/jpeg", jpeg)
        return call("POST", "share_image", form = form) { }
    }

    /** 내가 공유한 코디와 받은 의견. 새 의견 수([ShareInbox.newCount])도 함께 온다. */
    suspend fun shareInbox(): ApiResult<ShareInbox> = call("GET", "share_inbox") { o ->
        val shares = o.getJSONArray("shares")
        ShareInbox(
            newCount = o.optInt("newCount"),
            shares = (0 until shares.length()).map { i ->
                val s = shares.getJSONObject(i)
                val comments = s.getJSONArray("comments")
                ShareEntry(
                    id = s.getLong("id"),
                    summary = s.optString("summary"),
                    createdAt = s.optString("createdAt"),
                    expiresAt = s.optString("expiresAt"),
                    isOpen = s.optBoolean("isOpen"),
                    comments = (0 until comments.length()).map { j ->
                        val c = comments.getJSONObject(j)
                        ShareComment(
                            id = c.getLong("id"),
                            name = c.optString("name"),
                            reaction = c.optStringOrNull("reaction"),
                            content = c.optString("content"),
                            createdAt = c.optString("createdAt"),
                            isNew = c.optBoolean("isNew")
                        )
                    }
                )
            }
        )
    }

    /** 받은 의견을 확인했다고 표시한다. [shareId]가 없으면 전부. */
    suspend fun markShareSeen(shareId: Long? = null): ApiResult<Unit> =
        call("POST", "share_seen", JSONObject().apply { if (shareId != null) put("share_id", shareId) }) { }

    /** 공유 링크를 닫는다. 닫으면 가족·지인이 더는 의견을 남길 수 없다. */
    suspend fun revokeShare(shareId: Long): ApiResult<Unit> =
        call("POST", "share_revoke", JSONObject().put("share_id", shareId)) { }

    /** 받은 의견 하나를 숨긴다. */
    suspend fun hideShareComment(commentId: Long): ApiResult<Unit> =
        call("POST", "share_hide", JSONObject().put("comment_id", commentId)) { }

    /** 내가 올린 녹음을 서버에서 모두 지운다. */
    suspend fun deleteMyVoices(): ApiResult<VoiceCounts> =
        call("POST", "voice_delete", JSONObject()) { parseVoiceCounts(it) }

    /** QR·NFC 태그를 신청한다. 선택한 옷들의 식별번호·종류·이름도 함께 보내 미리 태그에 기록해 받을 수 있게 한다. */
    suspend fun submitTagRequest(
        tagType: String,
        items: List<TagRequestItem>,
        recipientName: String,
        phone: String,
        address: String,
        memo: String,
        consent: Boolean
    ): ApiResult<TagRequestSummary> {
        val itemsArray = JSONArray().apply {
            items.forEach { item ->
                put(
                    JSONObject()
                        .put("id", item.id)
                        .put("uri", TagCodec.encodeItemUri(item.id))
                        .put("category", item.category)
                        .put("label", item.label)
                )
            }
        }
        val body = JSONObject()
            .put("tag_type", tagType)
            .put("quantity", items.size)
            .put("items", itemsArray)
            .put("recipient_name", recipientName.trim())
            .put("phone", phone.trim())
            .put("address", address.trim())
            .put("memo", memo.trim())
            .put("consent", consent)
        return call("POST", "tag_request", body) { parseTagRequest(it.getJSONObject("request")) }
    }

    /** 내가 신청한 QR·NFC 태그 내역을 가져온다. */
    suspend fun listTagRequests(): ApiResult<List<TagRequestSummary>> = call("GET", "tag_requests") { json ->
        val array = json.optJSONArray("requests") ?: JSONArray()
        (0 until array.length()).map { parseTagRequest(array.getJSONObject(it)) }
    }

    private fun parseTagRequest(o: JSONObject) = TagRequestSummary(
        id = o.getLong("id"),
        tagType = o.getString("tag_type"),
        quantity = o.getInt("quantity"),
        status = o.getString("status"),
        createdAt = o.optString("created_at", "")
    )

    private fun parseVoiceCounts(o: JSONObject) = VoiceCounts(
        wake = o.optInt("wake"),
        other = o.optInt("other"),
        today = o.optInt("today", 0),
        canUpload = o.optBoolean("can_upload", true),
        limitMessage = if (o.has("limit_message") && !o.isNull("limit_message")) o.optString("limit_message") else null
    )

    private suspend fun <T> call(
        method: String,
        route: String,
        body: JSONObject? = null,
        form: MultipartBody? = null,
        query: Map<String, String> = emptyMap(),
        parse: (JSONObject) -> T
    ): ApiResult<T> {
        val id = identity.resolve()
        if (route != "register") {
            val ready = ensureRegistered(id)
            if (ready != null) return ready
        }
        return request(id, method, route, body, form, query, parse)
    }

    /** 처음 한 번 닉네임을 서버에 등록한다. 실패하면 그 결과를 돌려주고, 성공이면 null. */
    private suspend fun ensureRegistered(id: String): ApiResult<Nothing>? = registerLock.withLock {
        if (registered) return null
        val nickname = identity.nickname()
        when (val r = request(id, "POST", "register", JSONObject().put("nickname", nickname), null, emptyMap()) { }) {
            is ApiResult.Ok -> { registered = true; null }
            is ApiResult.Rejected -> r
            is ApiResult.Failed -> r
        }
    }

    private suspend fun <T> request(
        id: String,
        method: String,
        route: String,
        body: JSONObject?,
        form: MultipartBody?,
        query: Map<String, String>,
        parse: (JSONObject) -> T
    ): ApiResult<T> = withContext(Dispatchers.IO) {
        try {
            val querySuffix = buildString {
                for ((k, v) in query) {
                    append("&${URLEncoder.encode(k, "UTF-8")}=${URLEncoder.encode(v, "UTF-8")}")
                }
            }
            val url = URL("$endpoint?r=${URLEncoder.encode(route, "UTF-8")}$querySuffix")
            val conn = url.openConnection() as HttpURLConnection
            conn.requestMethod = method
            conn.connectTimeout = 6000
            // 사진을 올릴 때는 느린 연결을 감안해 더 기다린다
            conn.readTimeout = if (form != null) 30000 else 8000
            conn.setRequestProperty("X-Install-Id", id)
            conn.setRequestProperty("Accept", "application/json")
            val payload: ByteArray? = when {
                form != null -> { conn.setRequestProperty("Content-Type", form.contentType); form.build() }
                body != null -> { conn.setRequestProperty("Content-Type", "application/json; charset=utf-8"); body.toString().toByteArray(Charsets.UTF_8) }
                else -> null
            }
            if (payload != null) {
                conn.doOutput = true
                conn.setFixedLengthStreamingMode(payload.size)
                conn.outputStream.use { it.write(payload) }
            }
            val status = conn.responseCode
            val text = (if (status in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            val json = runCatching { JSONObject(text) }.getOrNull()
            when {
                json == null -> ApiResult.Failed(SERVER_ERROR)
                json.optBoolean("ok") -> ApiResult.Ok(parse(json))
                else -> ApiResult.Rejected(json.optString("code"), json.optString("message").ifBlank { SERVER_ERROR })
            }
        } catch (e: Exception) {
            ApiResult.Failed(NETWORK_ERROR)
        }
    }

    /** 서버가 알려 준 사진 주소(api.php 폴더 기준 상대 주소)를 전체 https 주소로 바꾼다. https가 아니면 쓰지 않는다. */
    internal fun resolveImageUrl(path: String?): String? {
        if (path.isNullOrBlank()) return null
        val full = if (path.startsWith("http://") || path.startsWith("https://")) path else "$base/${path.trimStart('/')}"
        return full.takeIf { it.startsWith("https://") }
    }

    private fun parsePost(o: JSONObject): RemotePost {
        val comments: JSONArray = o.optJSONArray("comments") ?: JSONArray()
        return RemotePost(
            id = o.getLong("id"),
            nickname = o.getString("nickname"),
            content = o.getString("content"),
            mine = o.optBoolean("mine"),
            comments = (0 until comments.length()).map { parseComment(comments.getJSONObject(it)) },
            imageUrl = resolveImageUrl(o.optStringOrNull("image_url")),
            imageAlt = o.optStringOrNull("image_alt")?.takeIf { it.isNotBlank() },
            situation = o.optStringOrNull("situation")?.takeIf { it.isNotBlank() },
            outfitSummary = o.optStringOrNull("outfit_summary")?.takeIf { it.isNotBlank() },
            poll = o.optJSONObject("poll")?.let { parsePoll(it) }
        )
    }

    private fun parsePoll(o: JSONObject) = RemotePoll(
        a = o.getString("a"),
        b = o.getString("b"),
        countA = o.optInt("count_a", 0),
        countB = o.optInt("count_b", 0),
        myChoice = o.optStringOrNull("my_choice")?.takeIf { it == "A" || it == "B" }
    )

    private fun parseComment(o: JSONObject) = RemoteComment(
        id = o.getLong("id"),
        nickname = o.getString("nickname"),
        text = o.getString("content"),
        mine = o.optBoolean("mine")
    )

    /** org.json은 JSON null을 문자열 "null"로 돌려주므로 따로 거른다 */
    private fun JSONObject.optStringOrNull(key: String): String? = if (isNull(key)) null else getString(key)

    private companion object {
        const val NETWORK_ERROR = "커뮤니티 서버에 연결하지 못했습니다. 잠시 뒤에 다시 시도해 주세요."
        const val SERVER_ERROR = "커뮤니티 서버에서 올바르지 않은 응답이 왔습니다."
    }
}
