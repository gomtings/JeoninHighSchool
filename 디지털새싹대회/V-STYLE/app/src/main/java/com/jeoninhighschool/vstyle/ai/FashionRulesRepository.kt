package com.jeoninhighschool.vstyle.ai

import android.content.Context
import android.util.Log
import com.jeoninhighschool.vstyle.ai.ResourceManifest.Companion.RULES
import com.jeoninhighschool.vstyle.ai.ResourceManifest.Companion.RULES_FILE
import java.io.File

/**
 * 코디 규칙 표를 가져온다. 서버에서 받아 [ResourceStore]에 설치해 둔 최신본이 있으면 그것을, 없거나 쓸 수 없으면
 * 앱에 내장된 기본본(assets/fashion_rules.json)을 쓴다. 그래서 오프라인이거나 서버가 안 돼도 추천은 항상 동작한다.
 * 받는 것은 ResourceUpdater가 하고, 설치 전에 [FashionRules.check]로 검사하므로 잘못된 파일은 설치되지 않는다.
 */
class FashionRulesRepository(private val context: Context, private val store: ResourceStore) {

    private companion object {
        const val TAG = "FashionRules"
        const val BUNDLED_ASSET = "fashion_rules.json"
    }

    private val lock = Any()
    private var cached: FashionRules? = null

    init {
        // 규칙 표를 따로 받던 예전 방식이 남긴 파일과 설정 (이제 리소스 목록이 관리한다)
        File(context.filesDir, "fashion_rules.json").delete()
        File(context.filesDir, "fashion_rules.json.tmp").delete()
        context.getSharedPreferences("fashion_rules", Context.MODE_PRIVATE).edit().clear().apply()
    }

    /** 지금 쓸 규칙. */
    fun current(): FashionRules = synchronized(lock) {
        cached ?: load().also { cached = it }
    }

    /** 서버에서 새 규칙을 설치한 뒤 다음 [current]부터 그것을 쓰게 한다. */
    fun reload() = synchronized(lock) { cached = null }

    private fun load(): FashionRules {
        store.file(RULES, RULES_FILE)?.let { file ->
            val checked = FashionRules.check(file.readText())
            if (checked.rules != null) return checked.rules
            Log.w(TAG, "받아 둔 규칙 표를 쓸 수 없어 내장 기본본을 씁니다: ${checked.problems}")
        }
        val bundled = context.assets.open(BUNDLED_ASSET).bufferedReader().use { it.readText() }
        val checked = FashionRules.check(bundled)
        return checked.rules ?: error("내장 규칙 표가 올바르지 않습니다: ${checked.problems}")
    }
}
