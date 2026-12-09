package com.jeoninhighschool.vstyle.ai

import java.io.File

/** 문자열 설정 저장소. 앱에서는 SharedPreferences로, 테스트에서는 메모리로 구현한다. */
interface KeyValueStore {
    fun getString(key: String): String?

    /**
     * 값이 null이면 그 키를 지운다. 여러 값을 한 번에 저장해서 중간 상태가 남지 않게 한다.
     * 구현체는 이 함수나 [putString]/[remove] 중 하나를 맞춰서 구현하면 된다(서로를 불러 준다).
     */
    fun putStrings(values: Map<String, String?>) {
        values.forEach { (key, value) -> if (value == null) remove(key) else putString(key, value) }
    }

    fun putString(key: String, value: String) = putStrings(mapOf(key to value))

    fun remove(key: String) = putStrings(mapOf(key to null))
}

/**
 * 받아 둔 리소스를 묶음별 버전 폴더(`root/<묶음>/<버전>/`)에 보관한다.
 * 어느 버전을 쓸지는 "현재 폴더" 포인터 하나로 정하므로, 새 버전을 다 받고 검사한 뒤 포인터만 바꾸면
 * 업데이트가 한 번에 적용된다. 받는 중에는 포인터가 그대로라서 중간 상태의 파일이 쓰이지 않는다.
 */
class ResourceStore(val root: File, private val prefs: KeyValueStore) {

    /** 묶음의 현재 폴더. 아직 설치되지 않았으면 null. */
    fun currentDir(group: String): File? =
        prefs.getString("dir_$group")?.let { File(root, "$group/$it") }?.takeIf { it.isDirectory }

    fun file(group: String, name: String): File? =
        currentDir(group)?.let { File(it, name) }?.takeIf { it.isFile && it.length() > 0 }

    fun files(group: String): List<File> =
        currentDir(group)?.listFiles { file -> file.isFile }?.sortedBy { it.name }.orEmpty()

    /** 설치된 파일의 SHA-256. 매니페스트의 값과 비교해 업데이트가 필요한지 정한다. */
    fun installedSha(group: String, name: String): String? = prefs.getString("sha_${group}_$name")

    /** 새 버전을 받는 임시 폴더. 앱이 꺼져도 남아 있어서 다음에 이어받는다. */
    fun stagingDir(group: String): File = File(root, "$group/staging")

    val manifestFile: File get() = File(root, "manifest.json")

    var manifestEtag: String?
        get() = prefs.getString("manifest_etag")
        set(value) = prefs.putStrings(mapOf("manifest_etag" to value))

    /** 묶음을 통째로 지운다(설치된 버전, 받던 임시 파일, 해시 기록). */
    fun remove(group: String) {
        val names = prefs.getString("names_$group")?.split('|').orEmpty().filter { it.isNotEmpty() }
        val updates = mutableMapOf<String, String?>()
        names.forEach { updates["sha_${group}_$it"] = null }
        updates["names_$group"] = null
        updates["dir_$group"] = null
        prefs.putStrings(updates)
        File(root, group).deleteRecursively()
    }

    /** [dirName] 폴더를 현재 버전으로 정하고, 이전 버전 폴더를 지운다. */
    fun commit(group: String, dirName: String, shas: Map<String, String>) {
        val oldNames = prefs.getString("names_$group")?.split('|').orEmpty().filter { it.isNotEmpty() }
        val updates = mutableMapOf<String, String?>()
        oldNames.forEach { updates["sha_${group}_$it"] = null }
        shas.forEach { (name, sha) -> updates["sha_${group}_$name"] = sha }
        updates["names_$group"] = shas.keys.joinToString("|")
        updates["dir_$group"] = dirName
        prefs.putStrings(updates)

        // 포인터를 바꾼 뒤에 지운다. 이전 파일을 열어 둔 채 쓰던 곳은 계속 읽을 수 있다.
        File(root, group).listFiles { file -> file.isDirectory && file.name != dirName && file.name != "staging" }
            ?.forEach { it.deleteRecursively() }
    }
}
