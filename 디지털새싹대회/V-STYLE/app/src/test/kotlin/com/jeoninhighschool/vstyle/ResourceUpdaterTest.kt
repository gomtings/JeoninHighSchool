package com.jeoninhighschool.vstyle

import com.jeoninhighschool.vstyle.ai.KeyValueStore
import com.jeoninhighschool.vstyle.ai.ResourceDownloader
import com.jeoninhighschool.vstyle.ai.ResourceManifest
import com.jeoninhighschool.vstyle.ai.ResourceStatus
import com.jeoninhighschool.vstyle.ai.ResourceStore
import com.jeoninhighschool.vstyle.ai.ResourceUpdater
import com.jeoninhighschool.vstyle.ai.ResourceUpdater.State
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.net.InetSocketAddress
import java.nio.file.Files
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

/** 로컬 HTTP 서버로 매니페스트 확인부터 설치, 교체, 이어받기까지 업데이트 전 과정을 확인한다. */
class ResourceUpdaterTest {

    private class MemoryStore : KeyValueStore {
        private val map = mutableMapOf<String, String>()
        override fun getString(key: String): String? = map[key]
        override fun putStrings(values: Map<String, String?>) {
            values.forEach { (key, value) -> if (value == null) map.remove(key) else map[key] = value }
        }
    }

    private val rulesFile = ResourceManifest.RULES_FILE
    private val contentV1 = ByteArray(300_000) { (it * 7 % 251).toByte() }
    private val contentV2 = ByteArray(310_000) { (it * 13 % 241).toByte() }

    private lateinit var server: HttpServer
    private lateinit var dir: File
    private lateinit var store: ResourceStore
    private lateinit var updater: ResourceUpdater

    private val served = ConcurrentHashMap<String, ByteArray>()        // 경로 -> 내용
    private val requests = CopyOnWriteArrayList<String>()               // "경로 [Range]" 기록
    @Volatile private var manifestText = ""
    private val manifestEtag = "\"manifest-etag\""

    @Before
    fun setUp() {
        dir = Files.createTempDirectory("resource-updater").toFile()
        store = ResourceStore(File(dir, "resources"), MemoryStore())

        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange ->
            val path = exchange.requestURI.path
            val range = exchange.requestHeaders.getFirst("Range")
            requests += "$path ${range ?: ""}".trim()
            when {
                path == "/resources.json" -> {
                    // 매니페스트가 바뀌면 ETag도 달라져야 하므로 내용으로 만든다
                    val etag = "\"${manifestText.hashCode()}\""
                    exchange.responseHeaders.add("ETag", etag)
                    if (exchange.requestHeaders.getFirst("If-None-Match") == etag) {
                        exchange.sendResponseHeaders(304, -1)
                        exchange.close()
                    } else {
                        val bytes = manifestText.toByteArray()
                        exchange.sendResponseHeaders(200, bytes.size.toLong())
                        exchange.responseBody.use { it.write(bytes) }
                    }
                }
                served.containsKey(path) -> {
                    val content = served.getValue(path)
                    if (range != null) {
                        val start = range.removePrefix("bytes=").removeSuffix("-").toInt()
                        exchange.responseHeaders.add("Content-Range", "bytes $start-${content.size - 1}/${content.size}")
                        exchange.sendResponseHeaders(206, (content.size - start).toLong())
                        exchange.responseBody.use { it.write(content, start, content.size - start) }
                    } else {
                        exchange.sendResponseHeaders(200, content.size.toLong())
                        exchange.responseBody.use { it.write(content) }
                    }
                }
                else -> {
                    exchange.sendResponseHeaders(404, -1)
                    exchange.close()
                }
            }
        }
        server.start()

        updater = ResourceUpdater(
            store = store,
            manifestUrl = url("/resources.json"),
            baseUrlFor = { url("/files/") },
            allowHttp = true
        )
    }

    @After
    fun tearDown() {
        server.stop(0)
        dir.deleteRecursively()
    }

    private fun url(path: String) = "http://127.0.0.1:${server.address.port}$path"

    private fun sha256(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    /** 규칙 묶음 한 개짜리 매니페스트를 올리고, 파일 내용도 서버에 둔다. [claimed]는 매니페스트에 적을 내용(기본은 실제 내용). */
    private fun publishRules(version: String, content: ByteArray, claimed: ByteArray = content) {
        served["/files/$rulesFile"] = content
        manifestText = """{"schemaVersion":1,"resources":{"rules":{"version":"$version","format":"fashion-rules-v1","files":[
            {"name":"$rulesFile","size":${claimed.size},"sha256":"${sha256(claimed)}"}]}}}"""
    }

    private fun fetchGroup(): ResourceManifest.ResourceGroup = runBlocking {
        updater.usableGroup(updater.fetchManifest()!!, "rules")!!
    }

    private fun installed(): ByteArray? = store.file("rules", rulesFile)?.readBytes()

    @Test
    fun update_installsTheGroupAndMarksItUpToDate() = runBlocking {
        publishRules("v1", contentV1)
        val group = fetchGroup()
        assertEquals(State.MISSING, updater.state("rules", group))
        assertEquals(contentV1.size.toLong(), updater.remainingBytes("rules", group))

        val outcome = updater.update("rules", group)

        assertTrue(outcome.message, outcome.ok)
        assertEquals(State.UP_TO_DATE, updater.state("rules", group))
        assertEquals(0L, updater.remainingBytes("rules", group))
        assertTrue(contentV1.contentEquals(installed()))
        assertFalse(store.stagingDir("rules").exists())
    }

    @Test
    fun update_replacesWithTheNewVersionAndRemovesTheOldFolder() = runBlocking {
        publishRules("v1", contentV1)
        updater.update("rules", fetchGroup())
        val oldDir = store.currentDir("rules")!!

        publishRules("v2", contentV2)
        val newGroup = fetchGroup()
        assertEquals(State.OUTDATED, updater.state("rules", newGroup))
        val outcome = updater.update("rules", newGroup)

        assertTrue(outcome.message, outcome.ok)
        assertTrue(contentV2.contentEquals(installed()))
        assertEquals(State.UP_TO_DATE, updater.state("rules", newGroup))
        assertFalse(oldDir.exists())
        assertEquals(1, File(store.root, "rules").listFiles()!!.count { it.isDirectory })
    }

    @Test
    fun update_canRollBackToAnEarlierFile() = runBlocking {
        publishRules("v2", contentV2)
        updater.update("rules", fetchGroup())

        // 서버에서 이전 파일로 되돌리면 버전 번호가 아니라 해시가 다르므로 다시 받는다
        publishRules("v1", contentV1)
        val group = fetchGroup()
        assertEquals(State.OUTDATED, updater.state("rules", group))
        updater.update("rules", group)

        assertTrue(contentV1.contentEquals(installed()))
    }

    @Test
    fun update_keepsTheCurrentVersionWhenValidationFails() = runBlocking {
        publishRules("v1", contentV1)
        updater.update("rules", fetchGroup())

        publishRules("v2", contentV2)
        val group = fetchGroup()
        val outcome = updater.update("rules", group, validate = { "내용이 올바르지 않아요" })

        assertFalse(outcome.ok)
        assertTrue(contentV1.contentEquals(installed()))
        assertEquals(State.OUTDATED, updater.state("rules", group))
        assertFalse(store.stagingDir("rules").exists())
    }

    @Test
    fun update_keepsTheCurrentVersionWhenTheServerFileDoesNotMatchTheManifest() = runBlocking {
        publishRules("v1", contentV1)
        updater.update("rules", fetchGroup())

        // 목록에는 V2의 해시를 적었는데 서버에는 다른 내용이 올라간 경우
        publishRules("v2", contentV1.copyOf().also { it[0] = 99 }, claimed = contentV2)
        val outcome = updater.update("rules", fetchGroup())

        assertFalse(outcome.ok)
        assertTrue(outcome.message!!.contains("SHA-256"))
        assertTrue(contentV1.contentEquals(installed()))
    }

    @Test
    fun update_resumesFromTheStagedPartialFile() = runBlocking {
        publishRules("v1", contentV1)
        val group = fetchGroup()
        val stage = store.stagingDir("rules").apply { mkdirs() }
        File(stage, ".target").writeText("$rulesFile:${sha256(contentV1)}")
        ResourceDownloader.partialFile(File(stage, rulesFile)).writeBytes(contentV1.copyOfRange(0, 120_000))
        assertEquals((contentV1.size - 120_000).toLong(), updater.remainingBytes("rules", group))

        val outcome = updater.update("rules", group)

        assertTrue(outcome.message, outcome.ok)
        assertTrue(contentV1.contentEquals(installed()))
        assertTrue(requests.contains("/files/$rulesFile bytes=120000-"))
    }

    @Test
    fun update_discardsAStagedPartialFileOfAnotherVersion() = runBlocking {
        publishRules("v2", contentV2)
        val group = fetchGroup()
        val stage = store.stagingDir("rules").apply { mkdirs() }
        File(stage, ".target").writeText("$rulesFile:${sha256(contentV1)}") // 다른 버전을 받던 흔적
        ResourceDownloader.partialFile(File(stage, rulesFile)).writeBytes(contentV1.copyOfRange(0, 120_000))

        val outcome = updater.update("rules", group)

        assertTrue(outcome.message, outcome.ok)
        assertTrue(contentV2.contentEquals(installed()))
        assertTrue(requests.none { it.contains("bytes=") })
    }

    @Test
    fun fetchManifest_usesTheEtagAndTheSavedCopy() = runBlocking {
        publishRules("v1", contentV1)

        val first = updater.fetchManifest()
        val second = updater.fetchManifest() // 같은 ETag를 보내 304를 받고, 저장해 둔 목록을 쓴다

        assertNotNull(first)
        assertNotNull(second)
        assertEquals("v1", second!!.resources.getValue("rules").version)
        assertEquals(2, requests.count { it == "/resources.json" })
        assertTrue(store.manifestFile.exists())
    }

    @Test
    fun fetchManifest_returnsNullWhenTheServerListIsBroken() = runBlocking {
        manifestText = "이건 목록이 아니에요"

        assertNull(updater.fetchManifest())
        assertTrue(updater.lastError!!.contains("올바르지 않아요"))
    }

    @Test
    fun status_tellsMissingFromInstalledAndOutdated() = runBlocking {
        publishRules("v1", contentV1)
        val group = fetchGroup()
        assertEquals(ResourceStatus.NOT_INSTALLED, updater.status("rules", group))
        assertNull(updater.installedVersion("rules"))

        updater.update("rules", group)
        assertEquals(ResourceStatus.UP_TO_DATE, updater.status("rules", group))
        assertEquals("v1", updater.installedVersion("rules"))
        assertEquals(contentV1.size.toLong(), updater.installedBytes("rules"))
        assertEquals(ResourceStatus.UNVERIFIED, updater.status("rules", null))

        publishRules("v2", contentV2)
        assertEquals(ResourceStatus.UPDATE_AVAILABLE, updater.status("rules", fetchGroup()))
    }

    @Test
    fun adoptLegacy_movesMatchingFilesWithoutDownloading() = runBlocking {
        publishRules("v1", contentV1)
        val group = fetchGroup()
        val legacy = File(dir, "legacy/$rulesFile").apply { parentFile!!.mkdirs(); writeBytes(contentV1) }

        val adopted = updater.adoptLegacy("rules", group, mapOf(rulesFile to legacy))

        assertTrue(adopted)
        assertEquals(State.UP_TO_DATE, updater.state("rules", group))
        assertTrue(contentV1.contentEquals(installed()))
        assertFalse(legacy.exists())
        assertTrue(requests.none { it.startsWith("/files/") })
    }

    @Test
    fun adoptLegacy_ignoresFilesThatDifferFromTheManifest() = runBlocking {
        publishRules("v1", contentV1)
        val group = fetchGroup()
        val legacy = File(dir, "legacy/$rulesFile").apply { parentFile!!.mkdirs(); writeBytes(contentV1.copyOf().also { it[5] = 1 }) }

        assertFalse(updater.adoptLegacy("rules", group, mapOf(rulesFile to legacy)))
        assertEquals(State.MISSING, updater.state("rules", group))
        assertTrue(legacy.exists())
    }
}
