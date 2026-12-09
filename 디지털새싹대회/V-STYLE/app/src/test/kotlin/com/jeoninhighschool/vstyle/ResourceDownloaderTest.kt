package com.jeoninhighschool.vstyle

import com.jeoninhighschool.vstyle.ai.ResourceDownloader
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.net.InetSocketAddress
import java.nio.file.Files
import java.security.MessageDigest

/** 로컬 HTTP 서버로 이어받기와 SHA-256 검사를 확인한다. */
class ResourceDownloaderTest {

    private val content = ByteArray(700_000) { (it * 31 % 251).toByte() }
    private val contentSha256 = MessageDigest.getInstance("SHA-256").digest(content).joinToString("") { "%02x".format(it) }

    private lateinit var server: HttpServer
    private lateinit var dir: File
    private val requestedRanges = mutableListOf<String?>()

    @Before
    fun setUp() {
        dir = Files.createTempDirectory("resource-downloader").toFile()
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/file") { exchange ->
            val range = exchange.requestHeaders.getFirst("Range")
            requestedRanges += range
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
        server.createContext("/missing") { exchange ->
            exchange.sendResponseHeaders(404, -1)
            exchange.close()
        }
        server.start()
    }

    @After
    fun tearDown() {
        server.stop(0)
        dir.deleteRecursively()
    }

    private fun url(path: String) = "http://127.0.0.1:${server.address.port}$path"

    @Test
    fun download_savesFileAndVerifiesSha256() = runBlocking {
        val target = File(dir, "model.bin")

        val outcome = ResourceDownloader.download(url("/file"), target, contentSha256)

        assertTrue(outcome.message, outcome.ok)
        assertArrayEquals(content, target.readBytes())
        assertFalse(ResourceDownloader.partialFile(target).exists())
        assertEquals(listOf<String?>(null), requestedRanges)
    }

    @Test
    fun download_resumesFromPartialFile() = runBlocking {
        val target = File(dir, "model.bin")
        ResourceDownloader.partialFile(target).writeBytes(content.copyOfRange(0, 250_000))

        val outcome = ResourceDownloader.download(url("/file"), target, contentSha256)

        assertTrue(outcome.message, outcome.ok)
        assertArrayEquals(content, target.readBytes())
        assertEquals(listOf<String?>("bytes=250000-"), requestedRanges)
    }

    @Test
    fun download_reportsProgressUpToTheTotal() = runBlocking {
        val target = File(dir, "model.bin")
        val reports = mutableListOf<Pair<Long, Long>>()

        ResourceDownloader.download(url("/file"), target) { done, total -> reports += done to total }

        assertEquals(content.size.toLong() to content.size.toLong(), reports.last())
        assertTrue(reports.map { it.first }.zipWithNext().all { (a, b) -> a <= b })
    }

    @Test
    fun download_rejectsAndDeletesFileWithWrongSha256() = runBlocking {
        val target = File(dir, "model.bin")

        val outcome = ResourceDownloader.download(url("/file"), target, "0".repeat(64))

        assertFalse(outcome.ok)
        assertTrue(outcome.message!!.contains("SHA-256"))
        assertFalse(target.exists())
        assertFalse(ResourceDownloader.partialFile(target).exists())
    }

    @Test
    fun download_failsOnHttpError() = runBlocking {
        val target = File(dir, "model.bin")

        val outcome = ResourceDownloader.download(url("/missing"), target)

        assertFalse(outcome.ok)
        assertTrue(outcome.message!!.contains("404"))
        assertFalse(target.exists())
    }
}
