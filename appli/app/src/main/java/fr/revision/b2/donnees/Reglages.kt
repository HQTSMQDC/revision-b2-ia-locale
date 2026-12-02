package fr.revision.b2.donnees

import android.content.Context
import androidx.core.content.edit
import fr.revision.b2.ia.ClientIA
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.LocalDate

/** Préférences de l'utilisateur. Par défaut : thème sombre et police Inter Tight (celle des maquettes). */
class Reglages(context: Context) {
    private val prefs = context.getSharedPreferences("reglages", Context.MODE_PRIVATE)

    private val _sombre = MutableStateFlow(prefs.getString(CLE_THEME, SOMBRE) != CLAIR)
    val sombre: StateFlow<Boolean> = _sombre.asStateFlow()

    private val _interTight = MutableStateFlow(prefs.getString(CLE_POLICE, INTER_TIGHT) != SYSTEME)
    val interTight: StateFlow<Boolean> = _interTight.asStateFlow()

    /** Dernier choix du chrono de 75 s dans la fenêtre de lancement d'une séance (désactivé par défaut). */
    private val _chronoEntrainement = MutableStateFlow(prefs.getBoolean(CLE_CHRONO, false))
    val chronoEntrainement: StateFlow<Boolean> = _chronoEntrainement.asStateFlow()

    fun choisirChronoEntrainement(actif: Boolean) {
        prefs.edit { putBoolean(CLE_CHRONO, actif) }
        _chronoEntrainement.value = actif
    }

    /** Dernier nombre de questions choisi dans la fenêtre de lancement (20 par défaut). */
    private val _nbQuestions = MutableStateFlow(prefs.getInt(CLE_NB_QUESTIONS, Calculs.TAILLE_SEANCE).coerceIn(Calculs.TAILLES_SEANCE.first, Calculs.TAILLES_SEANCE.last))
    val nbQuestions: StateFlow<Int> = _nbQuestions.asStateFlow()

    fun choisirNbQuestions(nb: Int) {
        prefs.edit { putInt(CLE_NB_QUESTIONS, nb) }
        _nbQuestions.value = nb
    }

    /** Rappel quotidien : activé par défaut, à 18 h (heure stockée en minutes depuis minuit). */
    private val _rappelActif = MutableStateFlow(prefs.getBoolean(CLE_RAPPEL, true))
    val rappelActif: StateFlow<Boolean> = _rappelActif.asStateFlow()
    private val _heureRappel = MutableStateFlow(prefs.getInt(CLE_HEURE_RAPPEL, 18 * 60))
    val heureRappel: StateFlow<Int> = _heureRappel.asStateFlow()

    fun choisirRappel(actif: Boolean) {
        prefs.edit { putBoolean(CLE_RAPPEL, actif) }
        _rappelActif.value = actif
    }

    fun choisirHeureRappel(minutes: Int) {
        prefs.edit { putInt(CLE_HEURE_RAPPEL, minutes) }
        _heureRappel.value = minutes
    }

    /** Dernier filtre de difficulté choisi au lancement d'une séance (null = toutes). */
    private val _difficulte = MutableStateFlow(Difficulte.lire(prefs.getString(CLE_DIFFICULTE, null)))
    val difficulte: StateFlow<Difficulte?> = _difficulte.asStateFlow()

    fun choisirDifficulte(d: Difficulte?) {
        prefs.edit { if (d == null) remove(CLE_DIFFICULTE) else putString(CLE_DIFFICULTE, d.code) }
        _difficulte.value = d
    }

    /** Adresse de l'IA de révision (le portable, joint par Tailscale). Modifiable dans les Paramètres. */
    private val _adresseIA = MutableStateFlow(prefs.getString(CLE_ADRESSE_IA, null) ?: ClientIA.ADRESSE_DEFAUT)
    val adresseIA: StateFlow<String> = _adresseIA.asStateFlow()

    fun choisirAdresseIA(adresse: String) {
        prefs.edit { putString(CLE_ADRESSE_IA, adresse) }
        _adresseIA.value = adresse
    }

    /** L'autorisation d'afficher des notifications a-t-elle déjà été demandée (pour ne la demander qu'une fois) ? */
    var permissionNotifDemandee: Boolean
        get() = prefs.getBoolean(CLE_PERMISSION_NOTIF, false)
        set(v) = prefs.edit { putBoolean(CLE_PERMISSION_NOTIF, v) }

    /** Dates d'examen saisies, par code de module (« M3 », « M7 QD »…). */
    private val _datesExamen = MutableStateFlow(lireDates())
    val datesExamen: StateFlow<Map<String, LocalDate>> = _datesExamen.asStateFlow()

    fun choisirDateExamen(code: String, date: LocalDate?) {
        val cle = CLE_DATE + code.replace(" ", "")
        prefs.edit { if (date == null) remove(cle) else putLong(cle, date.toEpochDay()) }
        _datesExamen.value = lireDates()
    }

    private fun lireDates(): Map<String, LocalDate> = Programme.modules.mapNotNull { m ->
        val cle = CLE_DATE + m.cle
        if (prefs.contains(cle)) m.code to LocalDate.ofEpochDay(prefs.getLong(cle, 0)) else null
    }.toMap()

    fun choisirSombre(sombre: Boolean) {
        prefs.edit { putString(CLE_THEME, if (sombre) SOMBRE else CLAIR) }
        _sombre.value = sombre
    }

    fun choisirInterTight(interTight: Boolean) {
        prefs.edit { putString(CLE_POLICE, if (interTight) INTER_TIGHT else SYSTEME) }
        _interTight.value = interTight
    }

    private companion object {
        const val CLE_THEME = "theme"
        const val SOMBRE = "sombre"
        const val CLAIR = "clair"
        const val CLE_POLICE = "police"
        const val INTER_TIGHT = "inter_tight"
        const val SYSTEME = "systeme"
        const val CLE_DATE = "date_examen_"
        const val CLE_CHRONO = "chrono_entrainement"
        const val CLE_NB_QUESTIONS = "nb_questions_seance"
        const val CLE_ADRESSE_IA = "adresse_ia"
        const val CLE_DIFFICULTE = "difficulte_seance"
        const val CLE_RAPPEL = "rappel_actif"
        const val CLE_HEURE_RAPPEL = "rappel_heure"
        const val CLE_PERMISSION_NOTIF = "permission_notif_demandee"
    }
}
