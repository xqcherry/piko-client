package dev.piko.lan

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Proxy
import java.security.MessageDigest
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLException
import javax.net.ssl.SSLPeerUnverifiedException
import javax.net.ssl.SSLSocket
import javax.net.ssl.X509TrustManager
import kotlin.coroutines.resumeWithException

// A reset during TLS negotiation is common when the computer goes offline.
// Only an actual identity check failure should prompt the user to pair again.
internal fun IOException.connectionProblem(): Problem =
    if (generateSequence<Throwable>(this) { it.cause }.take(10).any {
        it is CertificateException || it is SSLPeerUnverifiedException
    }) Problem.FINGERPRINT else Problem.OFFLINE

private class PinnedIdentity(private val expected: String?) : X509TrustManager {
    var observed: String? = null
        private set

    override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {
        val leaf = chain.firstOrNull() ?: throw CertificateException()
        leaf.checkValidity()
        val actual = MessageDigest.getInstance("SHA-256").digest(leaf.encoded).toHexString()
        observed = actual
        // Discovery deliberately stops the handshake. Only a confirmed pin authorizes HTTP.
        if (expected == null || actual != expected) throw CertificateException("Unconfirmed server identity")
    }

    override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String): Unit =
        throw CertificateException()

    override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
    fun context(): SSLContext = SSLContext.getInstance("TLS").apply {
        init(null, arrayOf(this@PinnedIdentity), null)
    }
}

internal suspend fun discoverFingerprint(address: ServerAddress): String = withContext(Dispatchers.IO) {
    val trust = PinnedIdentity(null)
    val socket = trust.context().socketFactory.createSocket() as SSLSocket
    socket.use {
        it.soTimeout = 5000
        it.connect(InetSocketAddress(address.host, address.port), 5000)
        try {
            it.startHandshake()
        } catch (e: SSLException) {
            if (trust.observed == null) throw ServerException(e.connectionProblem())
            // No credentials or HTTP bytes are transmitted during manual verification.
        }
    }
    trust.observed ?: throw ServerException(Problem.FINGERPRINT)
}

internal class ServerApi private constructor(
    private val address: ServerAddress,
    fingerprint: String,
    private val token: String?,
) : AutoCloseable {
    constructor(server: SavedServer) : this(ServerAddress.parse(server.address), server.fingerprint, server.token)

    val revoked = MutableStateFlow(false)
    private val closed = AtomicBoolean()
    private val trust = PinnedIdentity(fingerprint)
    private val http = OkHttpClient.Builder()
        .proxy(Proxy.NO_PROXY)
        .sslSocketFactory(trust.context().socketFactory, trust)
        // The private certificate identifies the server, not its DHCP address.
        .hostnameVerifier { host, _ -> host == address.host }
        .followRedirects(false)
        .followSslRedirects(false)
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .callTimeout(20, TimeUnit.SECONDS)
        .build()

    companion object {
        suspend fun pair(address: ServerAddress, fingerprint: String, code: String, device: String): SavedServer {
            if (!code.matches(Regex("[0-9]{8}"))) throw ServerException(Problem.INVALID_CODE)
            return ServerApi(address, fingerprint, null).use { api ->
                val body = buildJsonObject { put("code", code); put("deviceName", device.take(64)) }
                val req = api.request("pair").post(body.toString().toRequestBody("application/json".toMediaType()))
                val info = api.json<ServerInfo>(req)
                info.validate()
                if (!info.token.matches(Regex("[a-zA-Z0-9_-]{20,256}")) || info.deviceId.isBlank() ||
                    info.name.isBlank() || info.name.length > 256
                ) throw ServerException(Problem.UNSUPPORTED)
                SavedServer(info.serverId, info.name, address.origin, fingerprint, info.deviceId, info.token)
            }
        }
    }

    private fun request(route: String): Request.Builder = Request.Builder()
        .url("${address.origin}/api/v1/$route")
        .apply { if (token != null) header("Authorization", "Bearer $token") }

    private fun safeId(value: String): String {
        if (!value.matches(Regex("[a-zA-Z0-9_-]{1,64}"))) throw ServerException(Problem.UNSUPPORTED)
        return value
    }

    suspend fun check(serverId: String) {
        val info = json<ServerInfo>(request("info"))
        info.validate()
        if (info.serverId != serverId) throw ServerException(Problem.FINGERPRINT)
    }

    suspend fun libraries(): List<Library> {
        val items = json<LibraryPage>(request("libraries")).items
        if (items.distinctBy { it.id }.size != items.size) throw ServerException(Problem.UNSUPPORTED)
        items.forEach { safeId(it.id) }
        return items
    }

    suspend fun page(folderId: String, recursive: Boolean, cursor: String = ""): MediaPage {
        val route = if (recursive) "videos" else "files"
        val next = if (cursor.isBlank()) "" else "&cursor=${safeId(cursor)}"
        val result = json<MediaPage>(request("$route?folderId=${safeId(folderId)}&limit=150$next"))
        if (result.nextCursor.isNotEmpty()) safeId(result.nextCursor)
        if (result.items.size > 150 || (result.items.isEmpty() && result.nextCursor.isNotEmpty())) {
            throw ServerException(Problem.UNSUPPORTED)
        }
        for (file in result.items) {
            safeId(file.id)
            if (file.folder && recursive || !file.folder && file.kind != "video" ||
                file.size < 0 || file.durationMs < 0 || file.name.length > 1024 ||
                (!file.folder && !file.version.matches(Regex("[a-zA-Z0-9_-]{1,80}")))
            ) throw ServerException(Problem.UNSUPPORTED)
        }
        return result
    }

    suspend fun thumbnail(item: Media): ByteArray =
        fetch(request("thumbnail/${safeId(item.id)}").header("If-Match", "\"${item.version}\""), 1024 * 1024)

    suspend fun range(item: Media, start: Long, length: Int): ByteArray {
        require(start >= 0 && length in 1..BLOCK_BYTES && start <= item.size - length)
        val end = start + length - 1
        val req = request("stream/${safeId(item.id)}")
            .header("Range", "bytes=$start-$end")
            .header("Accept-Encoding", "identity")
            .header("If-Match", "\"${item.version}\"")
        return fetch(req, length, "bytes $start-$end/${item.size}")
    }

    private suspend inline fun <reified T> json(req: Request.Builder): T {
        val data = fetch(req, 2 * 1024 * 1024)
        return withContext(Dispatchers.Default) {
            try {
                serverJson.decodeFromString<T>(data.decodeToString())
            } catch (_: IllegalArgumentException) {
                throw ServerException(Problem.UNSUPPORTED)
            }
        }
    }

    // Always read bounded responses on OkHttp's dispatcher. Cancellation owns the call, not
    // the response stream: the callback is the sole reader and closes it on every path.
    private suspend fun fetch(builder: Request.Builder, limit: Int, range: String? = null): ByteArray =
        suspendCancellableCoroutine { continuation ->
            if (closed.get()) throw IOException("Closed")
            val call = http.newCall(builder.build())
            continuation.invokeOnCancellation {
                http.dispatcher.executorService.execute { call.cancel() }
            }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    continuation.resumeWithException(ServerException(e.connectionProblem()))
                }

                override fun onResponse(call: Call, response: Response) {
                    val result = runCatching {
                        response.use { res ->
                            when (res.code) {
                                401 -> {
                                    if (token == null) throw ServerException(Problem.INVALID_CODE)
                                    revoked.value = true
                                    throw ServerException(Problem.REVOKED)
                                }
                                404, 412, 416 -> throw ServerException(Problem.MISSING)
                                410 -> throw ServerException(Problem.EXPIRED)
                            }
                            if (!res.isSuccessful) throw ServerException(Problem.OFFLINE)
                            if (range != null && (res.code != 206 || res.header("Content-Range") != range)) {
                                throw ServerException(Problem.UNSUPPORTED)
                            }
                            val source = res.body.source()
                            if (source.request(limit + 1L)) throw ServerException(Problem.UNSUPPORTED)
                            source.readByteArray().also {
                                if (range != null && it.size != limit) throw IOException("Truncated media block")
                            }
                        }
                    }
                    continuation.resumeWith(result)
                }
            })
        }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        // Closing a Conscrypt TLS socket can write close_notify. Never do this on the UI thread.
        http.dispatcher.executorService.execute {
            http.dispatcher.cancelAll()
            http.connectionPool.evictAll()
        }
    }
}

internal const val BLOCK_BYTES = 512 * 1024
