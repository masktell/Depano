package depano.verification

import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener

/** Messages texte échangés avec le serveur. */
interface Liaison {
    /** Motif donné par le serveur à la fermeture. */
    val motifFermeture: Int?

    /** Lève IOException si la liaison est perdue. */
    suspend fun envoyer(message: String)

    /** Renvoie null quand la liaison est fermée. */
    suspend fun recevoir(): String?
    fun fermer()

    /** Abandonne une liaison sans doute morte, sans attendre que le réseau le confirme. */
    fun couper()
}

sealed interface Ouverture {
    data class Ouverte(val liaison: Liaison) : Ouverture
    data class Refusee(val statut: Int) : Ouverture
}

class LiaisonOkHttp private constructor(private val battementMs: Long) : WebSocketListener(), Liaison {
    private val recus = Channel<String>(Channel.UNLIMITED)
    private val ouverture = CompletableDeferred<Ouverture>()
    private val signesDeVie = CoroutineScope(Dispatchers.Default)
    private lateinit var socket: WebSocket

    @Volatile
    override var motifFermeture: Int? = null
        private set

    override suspend fun envoyer(message: String) {
        if (!socket.send(message)) throw IOException("Liaison perdue")
    }

    override suspend fun recevoir(): String? = recus.receiveCatching().getOrNull()

    override fun fermer() {
        signesDeVie.cancel()
        recus.close()
        socket.close(1000, null)
    }

    override fun couper() {
        signesDeVie.cancel()
        recus.close()
        socket.cancel()
    }

    override fun onOpen(webSocket: WebSocket, response: Response) {
        ouverture.complete(Ouverture.Ouverte(this))
        // Le serveur donne la place à un autre téléphone après 30 secondes de silence.
        signesDeVie.launch {
            while (webSocket.send("ping")) delay(battementMs)
        }
    }

    override fun onMessage(webSocket: WebSocket, text: String) {
        if (text != "pong") recus.trySend(text)
    }

    override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
        signesDeVie.cancel()
        motifFermeture = code
        recus.close()
        webSocket.close(1000, null)
    }

    override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
        signesDeVie.cancel()
        if (response != null) ouverture.complete(Ouverture.Refusee(response.code))
        else ouverture.completeExceptionally(t as? IOException ?: IOException(t))
        recus.close()
    }

    companion object {
        private val client = OkHttpClient.Builder().pingInterval(10, TimeUnit.SECONDS).build()

        /** Lève IOException si le serveur ne répond pas. */
        suspend fun ouvrir(adresse: String): Ouverture = ouvrir(adresse, battementMs = 10_000)

        /** Revient dans une salle après une coupure. Lève IOException si le serveur ne répond pas. */
        suspend fun rejoindre(adresse: String, billet: String): Ouverture = ouvrir(adresse, battementMs = 10_000, billet)

        internal suspend fun ouvrir(adresse: String, battementMs: Long, billet: String? = null): Ouverture {
            val liaison = LiaisonOkHttp(battementMs)
            liaison.socket = client.newWebSocket(
                Request.Builder().url(adresse).apply { billet?.let { header("Depano-Billet", it) } }.build(), liaison,
            )
            try {
                return liaison.ouverture.await()
            } catch (e: Throwable) {
                liaison.socket.cancel()
                throw e
            }
        }
    }
}
