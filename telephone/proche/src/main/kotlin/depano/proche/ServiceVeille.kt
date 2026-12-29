package depano.proche

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import depano.commun.R as Commun

/**
 * Garde l'écran allumé pendant que le proche règle son téléphone dans les Paramètres.
 * Sans service visible, Android met l'application en pause dès qu'elle quitte l'écran.
 */
class ServiceVeille : Service() {
    private val ecran by lazy { EcranAllume(this) }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, options: Int, numero: Int): Int {
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(CANAL, "Réglage en cours", NotificationManager.IMPORTANCE_LOW))
        val ouvrir = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val avis = Notification.Builder(this, CANAL).setSmallIcon(Commun.drawable.icone_avant)
            .setContentTitle("Réglage en cours").setContentText("Appuyez ici pour revenir à Dépano C.")
            .setContentIntent(ouvrir).setOngoing(true).build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) startForeground(2, avis, ServiceInfo.FOREGROUND_SERVICE_TYPE_SHORT_SERVICE)
        else startForeground(2, avis)
        ecran.garder()
        return START_NOT_STICKY
    }

    /** Android limite ce service à trois minutes. */
    override fun onTimeout(numero: Int) = stopSelf()

    override fun onDestroy() = ecran.laisser()

    private companion object {
        const val CANAL = "reglage"
    }
}
