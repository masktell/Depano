package depano.verification

import java.io.Closeable
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.SocketAddress
import java.net.SocketTimeoutException
import java.nio.ByteBuffer
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlinx.coroutines.CompletableDeferred
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.toByteString

/**
 * Fait passer les paquets de WebRTC par le serveur quand les deux appareils ne se joignent pas directement, par
 * exemple à travers un VPN. WebRTC lui parle comme à une adresse de ce téléphone et chiffre tout ce qui y passe.
 * Le tunnel se rouvre seul après une coupure, jusqu'à sa fermeture.
 */
class TunnelSecours(private val secours: Secours) : Closeable {
    private val ici = InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1))
    private val prise = DatagramSocket(0, ici).apply {
        receiveBufferSize = TAMPON
        sendBufferSize = TAMPON
    }
    private val ferme = CountDownLatch(1)
    private var socket: WebSocket? = null

    @Volatile
    private var relie: WebSocket? = null

    @Volatile
    private var webRtc: SocketAddress? = null

    /** Terminé quand le serveur a accepté la liaison. */
    val pret = CompletableDeferred<Unit>()

    /** L'autre appareil, vu de WebRTC. Sa priorité est la plus basse. */
    val candidat = "candidate:1 1 udp 1 127.0.0.1 ${prise.localPort} typ relay raddr 0.0.0.0 rport 0"

    init {
        relier()
        thread(name = "secours", isDaemon = true, block = ::regrouper)
    }

    private fun relier(): Unit = synchronized(ferme) {
        if (ferme.count == 0L) return
        val demande = Request.Builder().url(secours.adresse).header("Depano-Billet", secours.jeton).build()
        socket = client.newWebSocket(demande, Ecoute())
    }

    private inner class Ecoute : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) {
            relie = webSocket
            pret.complete(Unit)
        }

        override fun onMessage(webSocket: WebSocket, bytes: ByteString) = distribuer(bytes.asByteBuffer())

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            webSocket.close(1000, null)
        }

        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) = perdue()

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) = perdue()

        private fun perdue() {
            relie = null
            thread(name = "secours-retour", isDaemon = true) {
                if (!ferme.await(PAUSE_MS, TimeUnit.MILLISECONDS)) relier()
            }
        }
    }

    /** Regroupés, les paquets consomment beaucoup moins l'offre gratuite du serveur. Chacun est précédé de sa taille. */
    private fun regrouper() {
        val envoi = ByteBuffer.allocate(TAILLE_ENVOI)
        val paquet = DatagramPacket(ByteArray(TAILLE_PAQUET), TAILLE_PAQUET)
        try {
            while (true) {
                envoi.clear()
                var debut = 0L
                while (envoi.remaining() >= 2 + TAILLE_PAQUET) {
                    val reste = if (envoi.position() == 0) 0 else REGROUPEMENT_MS - (System.nanoTime() - debut) / 1_000_000
                    if (envoi.position() > 0 && reste <= 0) break
                    prise.soTimeout = reste.toInt()
                    paquet.length = TAILLE_PAQUET
                    try {
                        prise.receive(paquet)
                    } catch (_: SocketTimeoutException) {
                        break
                    }
                    if (envoi.position() == 0) debut = System.nanoTime()
                    webRtc = paquet.socketAddress
                    envoi.putShort(paquet.length.toShort()).put(paquet.data, 0, paquet.length)
                }
                envoi.flip()
                // Un réseau qui ne suit plus perd des paquets, comme sur une liaison directe.
                relie?.takeIf { it.queueSize() < ATTENTE_MAXIMUM }?.send(envoi.toByteString())
            }
        } catch (_: IOException) {
            // Le tunnel est fermé.
        }
    }

    private fun distribuer(recus: ByteBuffer) {
        val destinataire = webRtc ?: return
        try {
            while (recus.remaining() >= 2) {
                val taille = recus.getShort().toInt() and 0xFFFF
                if (taille == 0 || taille > recus.remaining()) return
                val paquet = ByteArray(taille).also(recus::get)
                prise.send(DatagramPacket(paquet, taille, destinataire))
            }
        } catch (_: IOException) {
            // Le tunnel est fermé, ou WebRTC a changé de prise : le prochain envoi la redonne.
        }
    }

    override fun close() {
        synchronized(ferme) {
            ferme.countDown()
            socket?.cancel()
        }
        prise.close()
    }

    private companion object {
        const val TAILLE_PAQUET = 2048
        /** Sous la limite de 64 Kio du serveur. */
        const val TAILLE_ENVOI = 48 * 1024
        const val ATTENTE_MAXIMUM = 256 * 1024
        const val TAMPON = 1024 * 1024
        const val REGROUPEMENT_MS = 15L
        const val PAUSE_MS = 1_000L

        val client: OkHttpClient by lazy {
            OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS).pingInterval(3, TimeUnit.SECONDS).build()
        }
    }
}
