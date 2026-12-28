package depano.verification

import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.WebSocket
import okhttp3.WebSocketListener

class LiaisonOkHttpTest {
    @Test
    fun signes_de_vie_envoyes_et_reponses_ignorees() {
        val recus = LinkedBlockingQueue<String>()
        val ecouteur = object : WebSocketListener() {
            override fun onMessage(webSocket: WebSocket, text: String) {
                recus.add(text)
                webSocket.send("pong")
                if (recus.size == 2) {
                    webSocket.send("bonjour")
                    webSocket.close(4004, null)
                }
            }
        }
        MockWebServer().use { serveur ->
            serveur.enqueue(MockResponse.Builder().webSocketUpgrade(ecouteur).build())
            serveur.start()
            runBlocking {
                withTimeout(10_000) {
                    val ouverture = LiaisonOkHttp.ouvrir(serveur.url("/").toString(), battementMs = 50)
                    val liaison = assertIs<Ouverture.Ouverte>(ouverture).liaison
                    assertEquals("bonjour", liaison.recevoir())
                    assertNull(liaison.recevoir())
                    assertEquals(4004, liaison.motifFermeture)
                }
            }
            assertEquals("ping", recus.poll(1, TimeUnit.SECONDS))
        }
    }

    @Test
    fun entree_refusee() {
        MockWebServer().use { serveur ->
            serveur.enqueue(MockResponse(code = 409))
            serveur.start()
            val ouverture = runBlocking { LiaisonOkHttp.ouvrir(serveur.url("/").toString()) }
            assertEquals(Ouverture.Refusee(409), ouverture)
        }
    }
}
