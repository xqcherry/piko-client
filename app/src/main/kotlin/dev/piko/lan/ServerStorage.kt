package dev.piko.lan

import android.content.Context
import dev.piko.data.auth.CredentialCipher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Device-local only: no PikPak account, cloud settings or sync keys. */
internal class ServerStorage(context: Context) {
    private val app = context.applicationContext
    private val store = app.getSharedPreferences("lan_servers_v1", Context.MODE_PRIVATE)

    suspend fun servers(): List<SavedServer> = withContext(Dispatchers.IO) {
        store.all.values.mapNotNull { value ->
            val encrypted = value as? String ?: return@mapNotNull null
            if (!CredentialCipher.isEncrypted(encrypted)) return@mapNotNull null
            val raw = CredentialCipher.decrypt(encrypted) ?: return@mapNotNull null
            try {
                serverJson.decodeFromString<SavedServer>(raw)
            } catch (_: IllegalArgumentException) {
                null
            }
        }.sortedBy { it.name }
    }

    suspend fun save(server: SavedServer) = withContext(Dispatchers.IO) {
        val sealed = CredentialCipher.encrypt(serverJson.encodeToString(server))
        if (!store.edit().putString(server.serverId, sealed).commit()) throw ServerException(Problem.STORAGE)
    }

    suspend fun remove(server: SavedServer) = withContext(Dispatchers.IO) {
        if (!store.edit().remove(server.serverId).commit()) throw ServerException(Problem.STORAGE)
        app.deleteSharedPreferences("lan_history_${server.serverId}")
        app.deleteSharedPreferences("lan_favorites_${server.serverId}")
        Unit
    }

    fun history(server: SavedServer) =
        app.getSharedPreferences("lan_history_${server.serverId}", Context.MODE_PRIVATE)

    fun favorites(server: SavedServer) =
        ServerFavoritesStore(app.getSharedPreferences("lan_favorites_${server.serverId}", Context.MODE_PRIVATE))
}
