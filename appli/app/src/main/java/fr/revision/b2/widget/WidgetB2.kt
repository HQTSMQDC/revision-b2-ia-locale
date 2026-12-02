package fr.revision.b2.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import fr.revision.b2.B2App
import fr.revision.b2.MainActivity
import fr.revision.b2.R
import fr.revision.b2.donnees.Calculs
import fr.revision.b2.ui.jMoins
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId

/**
 * Widget de l'écran d'accueil : questions à revoir, série et prochain examen. Un appui ouvre l'appli.
 * Mis à jour quand on quitte l'appli, juste après minuit (le J-n et les questions à revoir changent), au redémarrage
 * du téléphone et, par sécurité, toutes les 3 heures.
 */
class WidgetB2 : AppWidgetProvider() {

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == ACTION_MINUIT) Widget.actualiser(context)
    }

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val fin = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                Widget.dessiner(context, manager, ids)
                Widget.programmerMinuit(context)
            } finally {
                fin.finish()
            }
        }
    }

    /** Dernier widget retiré de l'écran d'accueil : plus besoin de la mise à jour de minuit. */
    override fun onDisabled(context: Context) {
        context.getSystemService(AlarmManager::class.java).cancel(Widget.intentionMinuit(context))
    }

    companion object {
        const val ACTION_MINUIT = "fr.revision.b2.WIDGET_MINUIT"
    }
}

object Widget {
    private data class Teintes(val fond: Int, val texte: Int, val discret: Int, val bleu: Int, val orange: Int, val ok: Int)

    // Mêmes couleurs que l'appli (ui/Theme.kt).
    private val SOMBRE = Teintes(R.drawable.widget_fond_sombre, 0xFFF3F3F6.toInt(), 0xFF8D8D99.toInt(), 0xFF5B86FF.toInt(), 0xFFFF9548.toInt(), 0xFF4FD18B.toInt())
    private val CLAIR = Teintes(R.drawable.widget_fond_clair, 0xFF0F0F12.toInt(), 0xFF7C7C87.toInt(), 0xFF3D6EF5.toInt(), 0xFFE8731F.toInt(), 0xFF1F8A57.toInt())

    private fun ids(context: Context): IntArray =
        AppWidgetManager.getInstance(context).getAppWidgetIds(ComponentName(context, WidgetB2::class.java))

    /** Redessine tous les widgets posés (sans effet s'il n'y en a aucun). */
    fun actualiser(context: Context) {
        val ids = ids(context)
        if (ids.isEmpty()) return
        context.sendBroadcast(
            Intent(context, WidgetB2::class.java)
                .setAction(AppWidgetManager.ACTION_APPWIDGET_UPDATE)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, ids)
        )
    }

    suspend fun dessiner(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val app = context.applicationContext as B2App
        val bilan = app.depot.bilanPourRappel()
        val t = if (app.reglages.sombre.value) SOMBRE else CLAIR
        val examen = app.reglages.datesExamen.value
            .filter { Calculs.joursAvant(it.value) >= 0 }
            .minByOrNull { it.value }

        val vues = RemoteViews(context.packageName, R.layout.widget_b2).apply {
            setInt(android.R.id.background, "setBackgroundResource", t.fond)
            setTextColor(R.id.w_titre, t.discret)

            setTextViewText(R.id.w_nombre, bilan.aRevoir.toString())
            setTextColor(R.id.w_nombre, t.bleu)
            setTextViewText(R.id.w_libelle, "à revoir")
            setTextColor(R.id.w_libelle, t.texte)

            val serie = when (bilan.serie) {
                0 -> "Pas encore de série"
                1 -> "Série : 1 jour"
                else -> "Série : ${bilan.serie} jours"
            }
            // Coche verte : la révision du jour est faite.
            setTextViewText(R.id.w_serie, if (bilan.dejaRevise) "$serie ✓" else serie)
            setTextColor(R.id.w_serie, if (bilan.dejaRevise) t.ok else t.discret)

            if (examen == null) {
                setTextViewText(R.id.w_examen, "Aucune date d’examen")
                setTextColor(R.id.w_examen, t.discret)
            } else {
                setTextViewText(R.id.w_examen, "${examen.key} · ${jMoins(Calculs.joursAvant(examen.value))}")
                setTextColor(R.id.w_examen, t.orange)
            }

            val ouvrir = PendingIntent.getActivity(
                context, 0,
                Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            setOnClickPendingIntent(android.R.id.background, ouvrir)
        }
        manager.updateAppWidget(ids, vues)
    }

    fun intentionMinuit(context: Context): PendingIntent =
        PendingIntent.getBroadcast(
            context, 1, Intent(context, WidgetB2::class.java).setAction(WidgetB2.ACTION_MINUIT),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    /**
     * Mise à jour juste après minuit. Alarme « douce » : elle ne réveille pas le téléphone, elle passe dès qu'on
     * rallume l'écran (c'est-à-dire au moment où l'on peut voir le widget).
     */
    fun programmerMinuit(context: Context) {
        val minuit = LocalDate.now().plusDays(1).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        context.getSystemService(AlarmManager::class.java)
            .setWindow(AlarmManager.RTC, minuit + 5_000, 10 * 60_000L, intentionMinuit(context))
    }
}
