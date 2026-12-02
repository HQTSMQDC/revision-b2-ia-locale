package fr.revision.b2.rappel

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import fr.revision.b2.B2App
import fr.revision.b2.MainActivity
import fr.revision.b2.R
import fr.revision.b2.widget.Widget
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/**
 * Rappel quotidien de révision, produit par le téléphone lui-même (aucun accès à Internet).
 * Une alarme Android déclenche [RappelRecepteur] à l'heure choisie, qui affiche la notification puis programme le lendemain.
 */
object Rappel {
    private const val CANAL = "rappel_quotidien"
    private const val ID_NOTIFICATION = 1

    fun creerCanal(context: Context) {
        val canal = NotificationChannel(CANAL, "Rappel de révision", NotificationManager.IMPORTANCE_DEFAULT).apply {
            description = "Le rappel quotidien de révision (heure réglable dans l’appli)"
        }
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(canal)
    }

    private fun intention(context: Context): PendingIntent =
        PendingIntent.getBroadcast(
            context, 0, Intent(context, RappelRecepteur::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    /** Prochain déclenchement : aujourd'hui à l'heure choisie si elle n'est pas passée, sinon demain. */
    fun prochainDeclenchement(minutes: Int, maintenant: LocalDateTime = LocalDateTime.now()): LocalDateTime {
        val aujourdhui = LocalDate.now().atTime(LocalTime.of(minutes / 60, minutes % 60))
        return if (aujourdhui.isAfter(maintenant.plusSeconds(30))) aujourdhui else aujourdhui.plusDays(1)
    }

    /** (Re)programme l'alarme selon les réglages, ou l'annule si le rappel est désactivé. */
    fun programmer(context: Context) {
        val app = context.applicationContext as B2App
        val alarmes = context.getSystemService(AlarmManager::class.java)
        val pi = intention(context)
        alarmes.cancel(pi)
        if (!app.reglages.rappelActif.value) return
        val quand = prochainDeclenchement(app.reglages.heureRappel.value).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        // Alarme exacte si le téléphone l'autorise, sinon alarme « à quelques minutes près » (sans autorisation spéciale).
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarmes.canScheduleExactAlarms()) {
            alarmes.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, quand, pi)
        } else {
            alarmes.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, quand, pi)
        }
    }

    fun notificationsAutorisees(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    /** Affiche le rappel (si l'utilisateur n'a pas encore révisé aujourd'hui). */
    suspend fun notifier(context: Context) {
        val app = context.applicationContext as B2App
        if (!app.reglages.rappelActif.value || !notificationsAutorisees(context)) return
        val bilan = app.depot.bilanPourRappel()
        if (bilan.dejaRevise) return
        val texte = buildString {
            if (bilan.aRevoir > 0) append("${bilan.aRevoir} question${if (bilan.aRevoir > 1) "s" else ""} à revoir aujourd’hui.")
            else append("Un petit tour pour garder le rythme ?")
            if (bilan.serie > 0) append(" Ta série de ${bilan.serie} jour${if (bilan.serie > 1) "s" else ""} t’attend.")
        }
        val ouvrir = PendingIntent.getActivity(
            context, 0,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, CANAL)
            .setSmallIcon(R.drawable.ic_notif)
            .setContentTitle("C’est l’heure de réviser")
            .setContentText(texte)
            .setStyle(NotificationCompat.BigTextStyle().bigText(texte))
            .setContentIntent(ouvrir)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(ID_NOTIFICATION, notification)
        } catch (_: SecurityException) {
            // Autorisation retirée entre-temps : pas de notification.
        }
    }
}

/** Déclenché par l'alarme : affiche le rappel puis programme celui du lendemain. */
class RappelRecepteur : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val fin = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                Rappel.notifier(context)
            } finally {
                Rappel.programmer(context)
                fin.finish()
            }
        }
    }
}

/** Après un redémarrage, une mise à jour de l'appli ou un changement d'heure : reprogramme le rappel et redessine le widget. */
class DemarrageRecepteur : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        Rappel.programmer(context)
        Widget.actualiser(context)
    }
}
