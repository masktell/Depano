package depano.proche

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.projection.MediaProjectionManager
import android.os.IBinder
import depano.commun.R as Commun
import kotlinx.coroutines.CompletableDeferred

/** Android n'autorise le partage de l'écran que pendant qu'un service visible est en marche. */
class ServicePartage : Service() {
    /** [fin] est appelée si Android arrête le partage, par exemple quand le téléphone est verrouillé. */
    class Demande(val partage: Intent, val reponse: CompletableDeferred<PartageVideo>, val fin: () -> Unit)

    private var video: PartageVideo? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, options: Int, numero: Int): Int {
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(CANAL, "Aide en cours", NotificationManager.IMPORTANCE_LOW))
        val ouvrir = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        startForeground(
            1,
            Notification.Builder(this, CANAL).setSmallIcon(Commun.drawable.icone_avant)
                .setContentTitle("Aide en cours").setContentText("Votre aidant voit ce téléphone. Appuyez ici pour l'arrêter.")
                .setContentIntent(ouvrir).setOngoing(true).build(),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION,
        )
        val demande = attendu
        attendu = null
        if (demande == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        try {
            val projection = getSystemService(MediaProjectionManager::class.java).getMediaProjection(Activity.RESULT_OK, demande.partage)
                ?: throw PartageImpossibleException()
            video = PartageVideo(this, projection, demande.fin).also(demande.reponse::complete)
        } catch (_: SecurityException) {
            // L'autorisation d'Android ne sert qu'une fois.
            demande.reponse.completeExceptionally(PartageImpossibleException())
        } catch (e: PartageImpossibleException) {
            demande.reponse.completeExceptionally(e)
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        video?.fermer()
        video = null
    }

    companion object {
        private const val CANAL = "aide"

        /** Prochain partage à ouvrir. */
        var attendu: Demande? = null
    }
}
