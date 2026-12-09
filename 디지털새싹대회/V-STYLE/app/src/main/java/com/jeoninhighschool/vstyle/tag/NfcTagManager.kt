package com.jeoninhighschool.vstyle.tag

import android.app.Activity
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.nfc.NdefMessage
import android.nfc.NdefRecord
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.nfc.tech.Ndef
import android.nfc.tech.NdefFormatable
import android.os.Build
import com.jeoninhighschool.vstyle.ai.ClothingProfile
import com.jeoninhighschool.vstyle.data.ClothingItem

sealed interface NfcWriteResult {
    data class Success(val item: ClothingItem) : NfcWriteResult
    data class Error(val message: String) : NfcWriteResult
}

/**
 * Android 내장 NFC 어댑터로 옷 태그(`vstyle://item/{id}`)를 읽고 쓴다.
 */
object NfcTagManager {

    enum class Availability { UNSUPPORTED, DISABLED, READY }

    fun availability(context: Context): Availability {
        val adapter = NfcAdapter.getDefaultAdapter(context) ?: return Availability.UNSUPPORTED
        return if (adapter.isEnabled) Availability.READY else Availability.DISABLED
    }

    fun enableForegroundDispatch(activity: Activity) {
        val adapter = NfcAdapter.getDefaultAdapter(activity) ?: return
        if (!adapter.isEnabled) return
        val intent = Intent(activity, activity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
        val pendingIntent = PendingIntent.getActivity(activity, 0, intent, flags)
        runCatching { adapter.enableForegroundDispatch(activity, pendingIntent, null, null) }
    }

    fun disableForegroundDispatch(activity: Activity) {
        val adapter = NfcAdapter.getDefaultAdapter(activity) ?: return
        runCatching { adapter.disableForegroundDispatch(activity) }
    }

    fun extractTag(intent: Intent): Tag? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        intent.getParcelableExtra(NfcAdapter.EXTRA_TAG, Tag::class.java)
    } else {
        @Suppress("DEPRECATION")
        intent.getParcelableExtra(NfcAdapter.EXTRA_TAG)
    }

    fun readItemId(intent: Intent): Long? {
        TagCodec.parseItemId(intent.dataString)?.let { return it }
        val messages = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableArrayExtra(NfcAdapter.EXTRA_NDEF_MESSAGES, NdefMessage::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableArrayExtra(NfcAdapter.EXTRA_NDEF_MESSAGES)?.mapNotNull { it as? NdefMessage }?.toTypedArray()
        }
        messages?.forEach { msg ->
            msg.records.forEach { record ->
                val uri = record.toUri()?.toString()
                TagCodec.parseItemId(uri)?.let { return it }
                val payloadText = runCatching { String(record.payload, Charsets.UTF_8) }.getOrNull()
                TagCodec.parseItemId(payloadText)?.let { return it }
            }
        }
        return null
    }

    fun writeTag(tag: Tag, item: ClothingItem): NfcWriteResult {
        val uriRecord = NdefRecord.createUri(TagCodec.encodeItemUri(item.id))
        val summary = "${item.category}: ${ClothingProfile.shortSpeechName(item)}".take(30)
        val textRecord = NdefRecord.createTextRecord("ko", summary)
        val fullMessage = NdefMessage(arrayOf(uriRecord, textRecord))
        val compactMessage = NdefMessage(arrayOf(uriRecord))

        val ndef = Ndef.get(tag)
        if (ndef != null) {
            return try {
                ndef.connect()
                if (!ndef.isWritable) {
                    return NfcWriteResult.Error("이 NFC 태그는 읽기 전용이라 쓸 수 없습니다.")
                }
                val chosen = when {
                    ndef.maxSize >= fullMessage.toByteArray().size -> fullMessage
                    ndef.maxSize >= compactMessage.toByteArray().size -> compactMessage
                    else -> return NfcWriteResult.Error("태그 저장 용량이 부족합니다.")
                }
                ndef.writeNdefMessage(chosen)
                NfcWriteResult.Success(item)
            } catch (e: Exception) {
                NfcWriteResult.Error("NFC 태그 쓰기에 실패했습니다. 태그를 떼지 말고 다시 대 주세요.")
            } finally {
                runCatching { ndef.close() }
            }
        }

        val formatable = NdefFormatable.get(tag)
        if (formatable != null) {
            return try {
                formatable.connect()
                formatable.format(compactMessage)
                NfcWriteResult.Success(item)
            } catch (e: Exception) {
                NfcWriteResult.Error("빈 NFC 태그 포맷에 실패했습니다. 다시 시도해 주세요.")
            } finally {
                runCatching { formatable.close() }
            }
        }

        return NfcWriteResult.Error("지원하지 않는 NFC 태그 형식입니다. NDEF 태그를 사용해 주세요.")
    }
}
