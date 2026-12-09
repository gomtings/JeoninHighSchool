package com.jeoninhighschool.vstyle.ai

import android.content.SharedPreferences

/** [ResourceStore]가 쓰는 설정 저장소를 SharedPreferences로 구현한 것. */
class SharedPrefsKeyValueStore(private val prefs: SharedPreferences) : KeyValueStore {

    override fun getString(key: String): String? = prefs.getString(key, null)

    override fun putStrings(values: Map<String, String?>) {
        val editor = prefs.edit()
        values.forEach { (key, value) -> if (value == null) editor.remove(key) else editor.putString(key, value) }
        editor.apply()
    }
}
