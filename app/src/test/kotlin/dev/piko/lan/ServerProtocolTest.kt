package dev.piko.lan

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.security.MessageDigest
import java.security.cert.CertificateException
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLPeerUnverifiedException

class ServerProtocolTest {
    @Test
    fun interruptedTlsIsNotACertificateMismatch() {
        assertEquals(Problem.OFFLINE, SSLHandshakeException("EOF").connectionProblem())
        val incorrect = SSLHandshakeException("certificate")
        incorrect.initCause(CertificateException("untrusted"))
        assertEquals(Problem.FINGERPRINT, incorrect.connectionProblem())
        assertEquals(Problem.FINGERPRINT, SSLPeerUnverifiedException("identity").connectionProblem())
    }

    @Test
    fun acceptsOnlyExplicitPrivateAddresses() {
        val addresses = mapOf(
            " 10.2.3.4 " to "https://10.2.3.4:9528",
            "https://192.168.0.252:30211/" to "https://192.168.0.252:30211",
            "172.16.0.1" to "https://172.16.0.1:9528",
            "172.31.255.254:65535" to "https://172.31.255.254:65535",
            "127.0.0.1:1024" to "https://127.0.0.1:1024",
        )
        addresses.forEach { (input, expected) -> assertEquals(expected, ServerAddress.parse(input).origin) }
        listOf(
            "http://10.1.2.3", "https://example.org", "192.168.0.1:80", "10.0.0.1:65536",
            "172.32.0.1", "172.15.0.1", "8.8.8.8", "127.0.0.20", "10.0.0.1/internal",
            "192.168.00.1", "010.0.0.1", "169.254.169.254", "[::1]", "10.0.0.1@1.1.1.1",
            "localhost", "10.0.0.1:3456?token=test", "10.0.0.1:1234#frag", "",
        ).forEach {
            val error = assertThrows(ServerException::class.java) { ServerAddress.parse(it) }
            assertEquals(Problem.ADDRESS, error.problem)
        }
    }

    @Test
    fun invitationsAreBoundedTypedAndRedacted() {
        val invite = Invitation("10.0.0.1", "d".repeat(64), "00003456", "piko-server/1", 123)
        val raw = serverJson.encodeToString(invite)
        val parsed = Invitation.parse(raw)
        assertEquals("00003456", parsed.code)
        assertEquals("https://10.0.0.1:9528", parsed.address)
        assertFalse(parsed.toString().contains(invite.code))
        listOf(
            raw.replace("piko-server/1", "piko-server/2"), raw.replace("00003456", "abcdefgh"),
            raw.replace("00003456", "1234567"), raw.replace("dd", "ff11"),
            raw.replace("10.0.0.1", "192.167.1.1"), "", "{}", raw + " ".repeat(2048),
        ).forEach { input -> assertThrows(ServerException::class.java) { Invitation.parse(input) } }
        val saved = SavedServer("test", "home", parsed.address, parsed.fingerprint, "phone", "private-token")
        assertFalse(saved.toString().contains(saved.token))
    }


    @Test
    fun oldServersRemainCompatibleWithFolderExtras() {
        val info = serverJson.decodeFromString<ServerInfo>(
            """{"serverId":"0123456789","name":"home","apiVersion":1}""",
        )
        assertFalse(info.supportsFolderPreviews)
        assertFalse(info.supportsFolderPath)
        val library = serverJson.decodeFromString<Library>(
            """{"id":"library-id","name":"home","status":"ready","videos":2}""",
        )
        assertTrue(library.previews.isEmpty())
        val folder = serverJson.decodeFromString<Media>(
            """{"id":"folder-id","parentId":"library-id","name":"folder","kind":"folder"}""",
        )
        assertTrue(folder.previews.isEmpty())
    }

    @Test
    fun folderPreviewAndPathPayloadsAreValidated() {
        val folder = serverJson.decodeFromString<Media>(
            """{"id":"folder-id","parentId":"library-id","name":"folder","kind":"folder","previews":[{"id":"media-id","kind":"video","version":"v1","width":1280,"height":720}]}""",
        )
        assertEquals(1, folder.previews.size)
        validateFolderPreviews(folder.previews, mixedApi = false)
        validateFolderPreviews(listOf(MediaPreview("media-id", "image", "v1", 10, 10)), mixedApi = true)
        assertThrows(ServerException::class.java) {
            validateFolderPreviews(listOf(MediaPreview("media-id", "image", "v1", 10, 10)), mixedApi = false)
        }
        assertThrows(ServerException::class.java) {
            validateFolderPreviews(List(5) { MediaPreview("media-$it", "video", "v1", 10, 10) }, mixedApi = true)
        }
        assertThrows(ServerException::class.java) {
            validateFolderPreviews(listOf(MediaPreview("media-id", "video", "bad version", 10, 10)), mixedApi = true)
        }
        assertThrows(ServerException::class.java) {
            validateFolderPreviews(listOf(MediaPreview("media-id", "folder", "v1", 10, 10)), mixedApi = true)
        }
        assertThrows(ServerException::class.java) {
            validateFolderPreviews(listOf(MediaPreview("media-id", "video", "v1", -1, 10)), mixedApi = true)
        }
        val path = FolderPath("library-id", listOf(FolderCrumb("library-id", "home"), FolderCrumb("folder-id", "folder")))
        validateFolderPath(path, "folder-id")
        assertThrows(ServerException::class.java) { validateFolderPath(path, "other-id") }
        assertThrows(ServerException::class.java) {
            validateFolderPath(FolderPath("library-id", listOf(FolderCrumb("library-id", "home"), FolderCrumb("folder-id", ""))), "folder-id")
        }
        assertThrows(ServerException::class.java) {
            validateFolderPath(FolderPath("library-id", listOf(FolderCrumb("other-id", "home"), FolderCrumb("folder-id", "folder"))), "folder-id")
        }
    }

    @Test
    fun mediaPresentationAndVersionsStayIndependent() {
        val portrait = Media("f", "a", "片.mp4", "video", "v1", width = 1080, height = 1920)
        assertEquals(9f / 16, portrait.aspect, 0.001f)
        assertEquals(16f / 9, portrait.copy(height = 0).aspect, 0.001f)
        assertFalse(portrait.cacheKey == portrait.copy(version = "v2").cacheKey)
        assertTrue(portrait.copy(kind = "folder").folder)
    }

    /** Opt-in, localhost only. The isolated server fixture creates synthetic media and a single-use invitation. */
    @Test
    fun verifyLocalServerContract() {
        val path = System.getenv("PIKO_TEST_INVITATION")
        assumeTrue(!path.isNullOrBlank())
        val link = Invitation.parse(File(requireNotNull(path)).readText())
        val address = ServerAddress.parse(link.address)
        require(address.host == "127.0.0.1")
        runBlocking {
            assertEquals(link.fingerprint, discoverFingerprint(address))
            val wrong = if (link.fingerprint[0] == 'f') "0" else "f"
            val untrusted = runCatching {
                ServerApi.pair(address, wrong + link.fingerprint.drop(1), link.code, "Untrusted")
            }.exceptionOrNull()
            assertEquals(Problem.FINGERPRINT, (untrusted as ServerException).problem)
            val server = ServerApi.pair(address, link.fingerprint, link.code, "Android JVM")
            val replay = runCatching {
                ServerApi.pair(address, link.fingerprint, link.code, "Replay")
            }.exceptionOrNull()
            assertEquals(Problem.EXPIRED, (replay as ServerException).problem)
            ServerApi(server).use { api ->
                api.check(server.serverId)
                val libraries = api.libraries()
                val lib = libraries.first()
                val folder = api.page(lib.id, false)
                val files = api.page(lib.id, true)
                assertTrue(folder.items.any { it.folder })
                assertTrue(files.items.none { it.folder })
                assertEquals(lib.videos, files.items.size)
                if (api.supportsFolderPreviews) {
                    val previewed = folder.items.firstOrNull { it.folder && it.previews.isNotEmpty() }
                    if (previewed != null) {
                        val preview = previewed.previews.first()
                        val cover = api.thumbnail(preview.id, preview.version)
                        assertTrue(cover[0] == 0xff.toByte() && cover[1] == 0xd8.toByte())
                        val stalePreview = runCatching {
                            api.thumbnail(preview.id, "previous")
                        }.exceptionOrNull()
                        assertEquals(Problem.MISSING, (stalePreview as ServerException).problem)
                    }
                }
                if (api.supportsFolderPath) {
                    val rootPath = api.folderPath(lib.id)
                    assertEquals(lib.id, rootPath.libraryId)
                    assertEquals(listOf(lib.id), rootPath.crumbs.map { it.id })
                    val previewed = folder.items.firstOrNull { it.folder && it.previews.isNotEmpty() }
                    if (previewed != null) {
                        val nested = api.folderPath(previewed.id)
                        assertEquals(lib.id, nested.libraryId)
                        assertEquals(lib.id, nested.crumbs.first().id)
                        assertEquals(previewed.id, nested.crumbs.last().id)
                    }
                }
                val item = files.items.first { it.size > BLOCK_BYTES }
                val cover = api.thumbnail(item)
                assertTrue(cover[0] == 0xff.toByte() && cover[1] == 0xd8.toByte())
                val start = api.range(item, 0L, BLOCK_BYTES)
                val second = api.range(item, 100L, 500)
                assertTrue(MessageDigest.isEqual(start.copyOfRange(100, 600), second))
                assertEquals(21, api.range(item, item.size - 21, 21).size)
                val stale = runCatching { api.range(item.copy(version = "old"), 0L, 128) }.exceptionOrNull()
                assertEquals(Problem.MISSING, (stale as ServerException).problem)
                if (System.getenv("PIKO_TEST_IMAGES") == "1") {
                    assertTrue(api.supportsImages)
                    verifyImages(api, libraries.first { it.includeImages && it.videos > 0 })
                } else if (!api.supportsImages) {
                    assertEquals(files.items, api.page(lib.id, true, filter = MediaFilter.ALL).items)
                }
            }
        }
    }

    private suspend fun verifyImages(api: ServerApi, lib: Library) {
        val all = api.page(lib.id, true, filter = MediaFilter.ALL)
        assertEquals(lib.videos + lib.images, all.items.size)
        val movies = api.page(lib.id, true)
        assertEquals(all.items.filter { it.video }, movies.items)
        val photos = api.page(lib.id, true, filter = MediaFilter.IMAGES)
        assertEquals(all.items.filter { it.image }, photos.items)
        assertTrue(photos.items.all { it.width > 0 && it.height > 0 })
        val picture = photos.items.first()
        val cacheDir = Files.createTempDirectory("piko-lan-viewer").toFile()
        try {
            val cover = api.thumbnail(picture)
            assertTrue(cover[0] == 0xff.toByte() && cover[1] == 0xd8.toByte())
            for (photo in photos.items) {
                api.withOriginal(photo, cacheDir) { f ->
                    assertEquals(photo.size, f.length())
                    assertFalse(f.name.contains(photo.id))
                    assertTrue(f.isFile)
                }
                assertTrue(File(cacheDir, "lan-viewer").listFiles()!!.isEmpty())
            }
            val stale = runCatching {
                api.withOriginal(picture.copy(version = "previous"), cacheDir) { error("wrong version") }
            }.exceptionOrNull()
            assertEquals(Problem.MISSING, (stale as ServerException).problem)
            assertTrue(File(cacheDir, "lan-viewer").listFiles()!!.isEmpty())
            val misuse = runCatching { api.range(picture, 0L, 1) }.exceptionOrNull()
            assertTrue(misuse is IllegalArgumentException)
        } finally {
            cacheDir.deleteRecursively()
        }
    }
}
