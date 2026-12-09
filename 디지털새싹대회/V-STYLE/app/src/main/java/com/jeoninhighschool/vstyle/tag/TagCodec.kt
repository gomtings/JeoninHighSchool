package com.jeoninhighschool.vstyle.tag

import android.graphics.Bitmap
import android.graphics.Color
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.EncodeHintType
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.BitMatrix
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import com.google.zxing.qrcode.QRCodeWriter
import java.net.URI

data class TagRequestItem(
    val id: Long,
    val category: String,
    val label: String
)

/**
 * QR 및 NFC 태그에 기록하는 V-STYLE 옷 식별 URI와 QR 코드 생성·해석 도우미.
 * 형식: `vstyle://item/<id>`
 */
object TagCodec {

    private const val SCHEME = "vstyle"
    private const val HOST = "item"
    private val PHONE_REGEX = Regex("^[0-9+\\-\\s()]{7,25}$")

    fun encodeItemUri(itemId: Long): String {
        require(itemId > 0L) { "itemId must be positive" }
        return "$SCHEME://$HOST/$itemId"
    }

    /** `vstyle://item/42` 문자열에서 옷 ID(42)를 꺼낸다. 형식이 아니면 null. */
    fun parseItemId(raw: String?): Long? {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        return runCatching {
            val uri = URI(trimmed)
            if (!uri.scheme.equals(SCHEME, ignoreCase = true)) return null
            if (!uri.host.equals(HOST, ignoreCase = true)) return null
            val idText = uri.path?.trim('/') ?: return null
            idText.toLongOrNull()?.takeIf { it > 0L }
        }.getOrNull()
    }

    fun generateQrMatrix(payload: String, sizePx: Int = 512): BitMatrix {
        val hints = mapOf(
            EncodeHintType.CHARACTER_SET to "UTF-8",
            EncodeHintType.MARGIN to 2
        )
        return QRCodeWriter().encode(payload, BarcodeFormat.QR_CODE, sizePx, sizePx, hints)
    }

    fun generateQrBitmap(payload: String, sizePx: Int = 512): Bitmap {
        val matrix = generateQrMatrix(payload, sizePx)
        val pixels = IntArray(matrix.width * matrix.height)
        for (y in 0 until matrix.height) {
            val offset = y * matrix.width
            for (x in 0 until matrix.width) {
                pixels[offset + x] = if (matrix[x, y]) Color.BLACK else Color.WHITE
            }
        }
        return Bitmap.createBitmap(matrix.width, matrix.height, Bitmap.Config.ARGB_8888).apply {
            setPixels(pixels, 0, matrix.width, 0, 0, matrix.width, matrix.height)
        }
    }

    fun decodeQrFromLuminance(yPlane: ByteArray, width: Int, height: Int): String? {
        if (width <= 0 || height <= 0 || yPlane.size < width * height) return null
        val source = PlanarYUVLuminanceSource(yPlane, width, height, 0, 0, width, height, false)
        return decodeSource(source)
    }

    fun decodeQrFromRgbPixels(pixels: IntArray, width: Int, height: Int): String? {
        if (width <= 0 || height <= 0 || pixels.size < width * height) return null
        val source = RGBLuminanceSource(width, height, pixels)
        return decodeSource(source)
    }

    private fun decodeSource(source: com.google.zxing.LuminanceSource): String? {
        val binary = BinaryBitmap(HybridBinarizer(source))
        val hints = mapOf(
            DecodeHintType.CHARACTER_SET to "UTF-8",
            DecodeHintType.TRY_HARDER to true
        )
        return runCatching { QRCodeReader().decode(binary, hints).text }.getOrNull()
    }

    /** 서버로 보내기 전 태그 신청 입력값을 검사한다. 통과하면 null, 문제가 있으면 읽어 줄 안내 문구를 돌려준다. */
    fun validateTagRequest(
        recipientName: String,
        phone: String,
        address: String,
        memo: String,
        itemCount: Int,
        consent: Boolean
    ): String? {
        if (!consent) return "배송 및 사전 태그 등록을 위한 정보 수집·이용에 동의해 주세요."
        if (itemCount < 1) return "태그로 만들 옷을 1벌 이상 선택해 주세요."
        if (itemCount > 50) return "한 번에 최대 50벌까지만 신청할 수 있습니다."
        val name = recipientName.trim()
        if (name.isEmpty() || name.length > 60) return "수령인 이름을 1자 이상 60자 이하로 입력해 주세요."
        val tel = phone.trim()
        if (!PHONE_REGEX.matches(tel)) return "연락처 형식을 확인해 주세요. (예: 010-1234-5678)"
        val addr = address.trim()
        if (addr.length < 5 || addr.length > 300) return "배송 주소를 5자 이상 300자 이하로 입력해 주세요."
        if (memo.trim().length > 200) return "요청 메모는 200자 이하로 입력해 주세요."
        return null
    }
}
