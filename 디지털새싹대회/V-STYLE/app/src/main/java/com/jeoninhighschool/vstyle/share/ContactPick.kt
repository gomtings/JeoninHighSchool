package com.jeoninhighschool.vstyle.share

import android.content.ContentResolver
import android.content.Intent
import android.net.Uri
import android.provider.ContactsContract

/**
 * 연락처에서 사람 한 명을 골라 받는 사람으로 추가한다.
 *
 * 시스템 연락처 선택 창을 쓰기 때문에 **연락처 읽기 권한이 필요 없다**. 사용자가 고른 그 한 건에 대해서만 앱이 잠깐 읽기 권한을 받고,
 * 나머지 연락처는 볼 수 없다. 받은 이름과 번호는 이 기기의 받는 사람 목록에만 저장한다(서버로 보내지 않는다).
 */
object ContactPick {
    /** 전화번호가 있는 연락처를 고르는 시스템 선택 창을 여는 Intent. */
    fun pickIntent(): Intent = Intent(Intent.ACTION_PICK, ContactsContract.CommonDataKinds.Phone.CONTENT_URI)

    /** 선택 결과([uri])에서 (이름, 번호)를 읽는다. 읽지 못하면 null. */
    fun read(resolver: ContentResolver, uri: Uri): Pair<String, String>? {
        val columns = arrayOf(
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
            ContactsContract.CommonDataKinds.Phone.NUMBER
        )
        return runCatching {
            resolver.query(uri, columns, null, null, null)?.use { cursor ->
                if (!cursor.moveToFirst()) return@use null
                val name = cursor.getString(0)?.trim().orEmpty()
                val number = cursor.getString(1)?.trim().orEmpty()
                if (name.isEmpty() || number.isEmpty()) null else name to number
            }
        }.getOrNull()
    }
}
