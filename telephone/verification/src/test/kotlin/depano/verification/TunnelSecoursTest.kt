package depano.verification

import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.decodeHex

class TunnelSecoursTest {
    /** Le serveur renvoie les paquets à l'envoyeur. */
    private class Echo : WebSocketListener() {
        val recus = LinkedBlockingQueue<ByteString>()
        val liaisons = LinkedBlockingQueue<WebSocket>()
        override fun onOpen(webSocket: WebSocket, response: okhttp3.Response) {
            liaisons.add(webSocket)
        }
        override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
            recus.add(bytes)
            webSocket.send(bytes)
        }
    }

    private fun DatagramSocket.envoyer(texte: String, port: Int) =
        send(DatagramPacket(texte.toByteArray(), texte.length, InetAddress.getByName("127.0.0.1"), port))

    private fun DatagramSocket.lire(): String = DatagramPacket(ByteArray(100), 100).also(::receive).let { String(it.data, 0, it.length) }

    @Test
    fun paquets_regroupes_puis_separes() {
        val echo = Echo()
        MockWebServer().use { serveur ->
            repeat(2) { serveur.enqueue(MockResponse.Builder().webSocketUpgrade(echo).build()) }
            serveur.start()
            TunnelSecours(Secours(serveur.url("/secours/aidant/123456").toString(), "abc")).use { tunnel ->
                runBlocking { withTimeout(10_000) { tunnel.pret.await() } }
                val port = tunnel.candidat.split(" ")[5].toInt()
                DatagramSocket().use { webRtc ->
                    webRtc.soTimeout = 5_000
                    webRtc.envoyer("a", port)
                    webRtc.envoyer("bcd", port)
                    assertEquals(listOf("a", "bcd"), listOf(webRtc.lire(), webRtc.lire()))
                    val transmis = generateSequence { echo.recus.poll() }.map(ByteString::hex).joinToString("")
                    assertEquals("0001610003626364", transmis)
                    val demande = serveur.takeRequest()
                    assertEquals("abc", demande.headers["Depano-Billet"])
                    assertEquals("/secours/aidant/123456", demande.target)

                    // Une réponse abîmée est ignorée.
                    val liaison = echo.liaisons.poll(5, TimeUnit.SECONDS)!!
                    liaison.send("00ff61".decodeHex())
                    liaison.send("000165".decodeHex())
                    assertEquals("e", webRtc.lire())

                    // Le serveur coupe : le tunnel se rouvre seul.
                    liaison.close(1001, null)
                    echo.liaisons.poll(5, TimeUnit.SECONDS)!!.send("000166".decodeHex())
                    assertEquals("f", webRtc.lire())
                }
            }
            assertEquals(2, serveur.requestCount)
        }
    }

    @Test
    fun ferme_avant_d_etre_relie() {
        val tunnel = TunnelSecours(Secours("http://127.0.0.1:9/", "abc"))
        tunnel.close()
        assertTrue(!tunnel.pret.isCompleted)
    }
}
