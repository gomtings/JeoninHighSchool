package com.jeoninhighschool.vstyle.share

import android.Manifest
import android.app.Activity
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.telephony.SmsManager
import androidx.core.content.ContextCompat

/**
 * 앱이 직접 문자를 보낸다(SEND_SMS 권한). 호출하기 전에 반드시 사용자의 음성 확인을 거쳐야 한다([ShareDialog]).
 * 보낸 기록은 [allowSms]의 한도(하루 10통, 같은 번호 30초 간격)로 점검한다.
 */
class SmsSender(private val context: Context) {

    sealed interface Result {
        data object Sent : Result
        data class Failed(val reason: String) : Result
    }

    fun hasPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.SEND_SMS) == PackageManager.PERMISSION_GRANTED

    /** 기기에 문자를 보낼 수 있는 통신 기능이 있는지(와이파이 전용 태블릿 등은 false). */
    fun isSupported(): Boolean = context.packageManager.hasSystemFeature(PackageManager.FEATURE_TELEPHONY_MESSAGING)

    private val history = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** 한도 안인지 확인하고, 허용되면 지금 시각을 기록한다. 거절되면 false(보내면 안 된다). */
    fun reserveSlot(number: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        val saved = history.getString(KEY_HISTORY, "").orEmpty().lines().mapNotNull { line ->
            val p = line.split(",")
            val t = p.getOrNull(0)?.toLongOrNull()
            val n = p.getOrNull(1)
            if (t == null || n == null) null else t to n
        }
        if (!allowSms(saved, number, nowMs)) return false
        val day = 24L * 60 * 60 * 1000
        val kept = (saved.filter { nowMs - it.first in 0 until day } + (nowMs to number))
        history.edit().putString(KEY_HISTORY, kept.joinToString("\n") { "${it.first},${it.second}" }).apply()
        return true
    }

    /**
     * [number]로 [text]를 보내고 결과를 [onResult]로 알린다(메인 스레드). 길면 여러 조각으로 나눠 보내고, 모든 조각이 성공해야 성공이다.
     * 통신사의 응답이 오지 않으면 [TIMEOUT_MS] 뒤에 실패로 처리한다.
     */
    fun send(number: String, text: String, onResult: (Result) -> Unit) {
        if (!hasPermission()) return onResult(Result.Failed("문자 보내기 권한이 없어요."))
        if (!isSupported()) return onResult(Result.Failed("이 기기에서는 문자를 보낼 수 없어요."))
        val sms = if (Build.VERSION.SDK_INT >= 31) {
            context.getSystemService(SmsManager::class.java)
        } else {
            @Suppress("DEPRECATION") SmsManager.getDefault()
        }
        val parts = try {
            sms.divideMessage(text)
        } catch (e: Exception) {
            return onResult(Result.Failed("문자 내용을 준비하지 못했어요."))
        }
        val action = "$ACTION_PREFIX${System.nanoTime()}"
        val main = Handler(Looper.getMainLooper())
        var remaining = parts.size
        var failure: String? = null
        var finished = false
        lateinit var receiver: BroadcastReceiver

        fun finish(result: Result) {
            if (finished) return
            finished = true
            runCatching { context.unregisterReceiver(receiver) }
            main.removeCallbacksAndMessages(null)
            onResult(result)
        }

        receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, intent: Intent?) {
                if (resultCode != Activity.RESULT_OK && failure == null) failure = describeFailure(resultCode)
                remaining--
                if (remaining <= 0) finish(failure?.let { Result.Failed(it) } ?: Result.Sent)
            }
        }
        ContextCompat.registerReceiver(context, receiver, IntentFilter(action), ContextCompat.RECEIVER_NOT_EXPORTED)
        main.postDelayed({ finish(Result.Failed("문자 전송 결과를 받지 못했어요.")) }, TIMEOUT_MS)

        try {
            val sentIntents = ArrayList<PendingIntent>(parts.size)
            for (i in parts.indices) {
                val intent = Intent(action).setPackage(context.packageName)
                sentIntents.add(PendingIntent.getBroadcast(context, i, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_ONE_SHOT))
            }
            sms.sendMultipartTextMessage(number, null, parts, sentIntents, null)
        } catch (e: SecurityException) {
            finish(Result.Failed("문자 보내기 권한이 거절되었어요."))
        } catch (e: Exception) {
            finish(Result.Failed("문자를 보내지 못했어요."))
        }
    }

    private fun describeFailure(code: Int): String = when (code) {
        SmsManager.RESULT_ERROR_NO_SERVICE -> "통신 서비스가 없어서 보내지 못했어요."
        SmsManager.RESULT_ERROR_RADIO_OFF -> "비행기 모드를 끄고 다시 시도해 주세요."
        else -> "문자를 보내지 못했어요."
    }

    companion object {
        private const val PREFS = "sms_send_history"
        private const val KEY_HISTORY = "history"
        private const val ACTION_PREFIX = "com.jeoninhighschool.vstyle.SMS_SENT_"
        private const val TIMEOUT_MS = 30_000L
    }
}

/** 가족·지인 목록. 이 기기에만 저장하고 서버로 보내지 않는다. */
class ShareRecipientStore(context: Context) {
    private val prefs = context.getSharedPreferences("share_recipients", Context.MODE_PRIVATE)

    fun load(): List<ShareRecipient> = deserializeRecipients(prefs.getString(KEY, "").orEmpty())

    fun save(list: List<ShareRecipient>) {
        prefs.edit().putString(KEY, serializeRecipients(list)).apply()
    }

    /** 번호 형식이 맞으면 추가(같은 번호는 이름만 갱신)하고 true, 아니면 false. */
    fun add(name: String, rawNumber: String): Boolean {
        val number = normalizeKoreanMobile(rawNumber) ?: return false
        val cleanName = name.trim()
        if (cleanName.isEmpty()) return false
        val list = load().filterNot { it.number == number } + ShareRecipient(cleanName, number)
        save(list)
        return true
    }

    fun remove(number: String) = save(load().filterNot { it.number == number })

    private companion object {
        const val KEY = "list"
    }
}
