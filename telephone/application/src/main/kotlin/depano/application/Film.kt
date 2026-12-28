package depano.application

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.view.Surface
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/** Lit une fois, à sa vitesse, un film joint à l'application. Chaque image est envoyée à [surface] avec son instant. */
class Film(contexte: Context, chemin: String, surface: Surface, private val fini: () -> Unit) {
    private val arret = AtomicBoolean(false)

    private val fil = thread(name = "Film") {
        try {
            lire(contexte, chemin, surface)
        } finally {
            if (!arret.get()) fini()
        }
    }

    /** Après cet appel, plus rien n'est envoyé à la surface. */
    fun arreter() {
        arret.set(true)
        fil.join()
    }

    private fun lire(contexte: Context, chemin: String, surface: Surface) {
        val source = MediaExtractor()
        contexte.assets.openFd(chemin).use { source.setDataSource(it.fileDescriptor, it.startOffset, it.length) }
        val format = source.getTrackFormat(0)
        source.selectTrack(0)
        val decodeur = MediaCodec.createDecoderByType(checkNotNull(format.getString(MediaFormat.KEY_MIME)))
        try {
            decodeur.configure(format, surface, null, 0)
            decodeur.start()
            val infos = MediaCodec.BufferInfo()
            var toutLu = false
            var depart = 0L
            while (!arret.get()) {
                if (!toutLu) {
                    val i = decodeur.dequeueInputBuffer(0)
                    if (i >= 0) {
                        val taille = source.readSampleData(checkNotNull(decodeur.getInputBuffer(i)), 0)
                        toutLu = taille < 0
                        if (toutLu) decodeur.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        else decodeur.queueInputBuffer(i, 0, taille, source.sampleTime, 0)
                        source.advance()
                    }
                }
                val o = decodeur.dequeueOutputBuffer(infos, ATTENTE_US)
                if (o < 0) continue
                val dernier = infos.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                val maintenant = System.nanoTime()
                if (depart == 0L) depart = maintenant - infos.presentationTimeUs * 1000
                val attente = depart + infos.presentationTimeUs * 1000 - maintenant
                if (attente > 0) Thread.sleep(attente / 1_000_000, (attente % 1_000_000).toInt())
                decodeur.releaseOutputBuffer(o, infos.size > 0)
                if (dernier) return
            }
        } finally {
            decodeur.release()
            source.release()
        }
    }

    private companion object {
        const val ATTENTE_US = 5_000L
    }
}
