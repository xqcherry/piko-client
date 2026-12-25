package dev.piko.lan

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.IOException

internal enum class Problem { ADDRESS, INVITATION, FINGERPRINT, INVALID_CODE, EXPIRED, REVOKED, MISSING, OFFLINE, STORAGE, UNSUPPORTED, IMAGE, CAMERA, PERMISSION }

internal class ServerException(val problem: Problem) : IOException(problem.name)

internal val serverJson = Json { ignoreUnknownKeys = true }

// Accept literal private IPv4 addresses only. An invitation is untrusted, not a generic URL.
internal class ServerAddress private constructor(val host: String, val port: Int) {
    val origin: String get() = "https://$host:$port"

    companion object {
        private val pattern = Regex("""(?:https://)?([0-9.]+)(?::([0-9]{1,5}))?/?""")

        fun parse(input: String): ServerAddress {
            fun invalid(): Nothing = throw ServerException(Problem.ADDRESS)
            val match = pattern.matchEntire(input.trim()) ?: invalid()
            val host = match.groupValues[1]
            val octets = host.split('.').map {
                val n = it.toIntOrNull() ?: invalid()
                if (n !in 0..255 || n.toString() != it) invalid()
                n
            }
            if (octets.size != 4) invalid()
            val (first, second) = octets
            if (host != "127.0.0.1" && first != 10 && !(first == 172 && second in 16..31) &&
                !(first == 192 && second == 168)
            ) invalid()
            val port = match.groupValues[2].toIntOrNull() ?: 9528
            if (port !in 1024..65535) invalid()
            return ServerAddress(host, port)
        }
    }
}

@Serializable
internal data class Invitation(
    val address: String,
    val fingerprint: String,
    val code: String,
    val type: String,
    val expires: Long,
) {
    override fun toString() = "Invitation(redacted)"

    companion object {
        fun parse(raw: String): Invitation {
            if (raw.length > 2048) throw ServerException(Problem.INVITATION)
            val link = try {
                serverJson.decodeFromString<Invitation>(raw)
            } catch (_: IllegalArgumentException) {
                throw ServerException(Problem.INVITATION)
            }
            if (link.type != "piko-server/1" || !link.code.matches(Regex("[0-9]{8}")) ||
                !link.fingerprint.matches(Regex("[0-9a-f]{64}")) || link.expires <= 0
            ) throw ServerException(Problem.INVITATION)
            // Expiration is enforced by the server, not the phone's wall clock.
            return link.copy(address = ServerAddress.parse(link.address).origin)
        }
    }
}

@Serializable
internal data class SavedServer(
    val serverId: String,
    val name: String,
    val address: String,
    val fingerprint: String,
    val deviceId: String,
    val token: String,
) {
    override fun toString() = "SavedServer(redacted)"
}

@Serializable
internal class ServerInfo(
    val serverId: String,
    val name: String,
    val apiVersion: Int,
    val supportsImages: Boolean = false,
    val supportsFolderPreviews: Boolean = false,
    val supportsFolderPath: Boolean = false,
    val deviceId: String = "",
    val token: String = "",
) {
    fun validate() {
        if (apiVersion != 1 || !serverId.matches(Regex("[a-zA-Z0-9_-]{10,64}"))) {
            throw ServerException(Problem.UNSUPPORTED)
        }
    }
}

@Serializable
internal data class Library(
    val id: String,
    val name: String,
    val status: String,
    val videos: Int,
    val images: Int = 0,
    val includeImages: Boolean = false,
    val previews: List<MediaPreview> = emptyList(),
)

@Serializable
internal class LibraryPage(val items: List<Library>)

internal enum class MediaFilter(val wire: String) {
    ALL("all"), VIDEOS("video"), IMAGES("image");

    fun accepts(file: Media): Boolean =
        file.folder || (file.video && this != IMAGES) || (file.image && this != VIDEOS)
}

@Serializable
internal data class MediaPreview(
    val id: String,
    val kind: String,
    val version: String,
    val width: Int = 0,
    val height: Int = 0,
)

@Serializable
internal data class Media(
    val id: String,
    val parentId: String,
    val name: String,
    val kind: String,
    val version: String = "",
    val size: Long = 0,
    val durationMs: Long = 0,
    val width: Int = 0,
    val height: Int = 0,
    val parentName: String = "",
    val previews: List<MediaPreview> = emptyList(),
) {
    val folder: Boolean get() = kind == "folder"
    val video: Boolean get() = kind == "video"
    val image: Boolean get() = kind == "image"
    val cacheKey: String get() = "$id:$version"
    val aspect: Float get() = if (width > 0 && height > 0) (width.toFloat() / height).coerceIn(0.20f, 5f) else 16f / 9
}

@Serializable
internal class MediaPage(val items: List<Media>, val nextCursor: String = "")

@Serializable
internal data class FolderCrumb(val id: String, val name: String)

@Serializable
internal data class FolderPath(val libraryId: String, val crumbs: List<FolderCrumb>)

private val SERVER_ID = Regex("[a-zA-Z0-9_-]{1,64}")
private val MEDIA_VERSION = Regex("[a-zA-Z0-9_-]{1,80}")

internal fun validateFolderPreviews(previews: List<MediaPreview>, mixedApi: Boolean) {
    if (previews.size > 4) throw ServerException(Problem.UNSUPPORTED)
    previews.forEach { preview ->
        if (!preview.id.matches(SERVER_ID) || (preview.kind != "video" && preview.kind != "image") ||
            (preview.kind == "image" && !mixedApi) || !preview.version.matches(MEDIA_VERSION) ||
            preview.width < 0 || preview.height < 0
        ) throw ServerException(Problem.UNSUPPORTED)
    }
}

internal fun validateFolderPath(path: FolderPath, expectedId: String) {
    if (!path.libraryId.matches(SERVER_ID) || path.crumbs.isEmpty() || path.crumbs.size > 256 ||
        path.crumbs.first().id != path.libraryId || path.crumbs.last().id != expectedId
    ) throw ServerException(Problem.UNSUPPORTED)
    path.crumbs.forEach {
        if (!it.id.matches(SERVER_ID) || it.name.isBlank() || it.name.length > 1024) {
            throw ServerException(Problem.UNSUPPORTED)
        }
    }
}
