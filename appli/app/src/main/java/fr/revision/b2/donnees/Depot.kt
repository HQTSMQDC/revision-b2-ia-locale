package fr.revision.b2.donnees

import android.content.Context
import fr.revision.b2.ia.ClientIA
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * Point d'accès unique aux données : banque de questions (lecture seule) et progression (base locale).
 * Les écritures tournent dans la portée de l'appli pour ne pas être perdues si l'on quitte un écran.
 */
class Depot(private val context: Context) {
    private val portee = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val dao = BaseB2.ouvrir(context).dao()

    private val _banque = MutableStateFlow<Banque?>(null)
    val banque: StateFlow<Banque?> = _banque.asStateFlow()

    val suivis: StateFlow<Map<String, Suivi>> = dao.suivis()
        .map { liste -> liste.associateBy { it.questionId } }
        .stateIn(portee, SharingStarted.Eagerly, emptyMap())
    val activite: StateFlow<List<Activite>> = dao.activite().stateIn(portee, SharingStarted.Eagerly, emptyList())
    val signalements: StateFlow<List<Signalement>> = dao.signalements().stateIn(portee, SharingStarted.Eagerly, emptyList())
    val examens: StateFlow<List<ResultatExamen>> = dao.examens().stateIn(portee, SharingStarted.Eagerly, emptyList())
    val tentativesQD: StateFlow<List<TentativeQD>> = dao.tentativesQD().stateIn(portee, SharingStarted.Eagerly, emptyList())
    val seriesEnCours: StateFlow<List<SeriePartiels>> = dao.seriesEnCours().stateIn(portee, SharingStarted.Eagerly, emptyList())

    init {
        portee.launch { _banque.value = Banque.charger(context) }
    }

    /**
     * Enregistre une réponse : répétition espacée, bilan du jour et (si `instantane`) avancement du jour.
     * `secondes` = temps de réponse, null si non chronométré (sujets M7 QD).
     */
    private suspend fun noterReponse(id: String, juste: Boolean, secondes: Int?, instantane: Boolean = true) {
        val jour = Calculs.aujourdhui()
        dao.enregistrerSuivi(Calculs.apres(dao.suivi(id), id, juste, jour, secondes))
        val j = if (juste) 1 else 0
        val s = secondes ?: 0
        val ch = if (secondes != null) 1 else 0
        if (dao.majActivite(jour, j, 1 - j, s, ch) == 0) {
            dao.insererActivite(Activite(jour, reponses = 1, justes = j, fausses = 1 - j, secondes = s, chronos = ch))
        }
        if (instantane) majAvancementDuJour()
    }

    /** Mémorise l'avancement du programme du jour (part des questions acquises, pour la courbe de progression). */
    private suspend fun majAvancementDuJour() {
        val b = banque.value ?: return
        val suivis = dao.tousLesSuivis().associateBy { it.questionId }
        dao.majMaitrise(Calculs.aujourdhui(), Calculs.avancement(b.questions.map { it.id } + b.sujetsQD.map { it.id }, suivis))
    }

    fun repondre(id: String, juste: Boolean, secondes: Int?) {
        portee.launch { noterReponse(id, juste, secondes) }
    }

    /** Temps attribué à chaque question d'un examen : durée utilisée répartie également. */
    private fun tempsParQuestion(dureeSec: Int, n: Int): Int = Calculs.tempsRetenu((dureeSec / n.coerceAtLeast(1)).toLong())

    fun enregistrerExamen(module: String, reponses: List<Pair<String, Boolean>>, dureeSec: Int) {
        portee.launch {
            val t = tempsParQuestion(dureeSec, reponses.size)
            reponses.forEach { (id, juste) -> noterReponse(id, juste, t, instantane = false) }
            majAvancementDuJour()
            dao.ajouterExamen(
                ResultatExamen(
                    module = module,
                    justes = reponses.count { it.second },
                    total = reponses.size,
                    dureeSec = dureeSec,
                    horodatage = System.currentTimeMillis(),
                )
            )
        }
    }

    /** Nouvelle série de partiels (remplace une éventuelle série en cours sur ce module). */
    suspend fun creerSerie(module: String, parties: List<List<String>>): SeriePartiels = withContext(Dispatchers.IO) {
        dao.abandonnerSeries(module)
        val serie = SeriePartiels(
            module = module,
            nbParties = parties.size,
            questions = parties.joinToString("|") { it.joinToString(",") },
            resultats = "",
            terminee = false,
            debut = System.currentTimeMillis(),
        )
        serie.copy(id = dao.ajouterSerie(serie))
    }

    suspend fun serieEnCours(module: String): SeriePartiels? = withContext(Dispatchers.IO) { dao.serieEnCours(module) }

    fun abandonnerSerie(module: String) {
        portee.launch { dao.abandonnerSeries(module) }
    }

    /** Enregistre un partiel passé. Renvoie la tâche d'écriture, pour attendre sa fin avant d'ouvrir le partiel suivant. */
    fun enregistrerPartiel(serie: SeriePartiels, index: Int, reponses: List<Pair<String, Boolean>>, dureeSec: Int): Job =
        portee.launch {
            val t = tempsParQuestion(dureeSec, reponses.size)
            reponses.forEach { (id, juste) -> noterReponse(id, juste, t, instantane = false) }
            majAvancementDuJour()
            val justes = reponses.count { it.second }
            dao.ajouterExamen(
                ResultatExamen(
                    module = serie.module,
                    justes = justes,
                    total = reponses.size,
                    dureeSec = dureeSec,
                    horodatage = System.currentTimeMillis(),
                    partie = "Partiel ${index + 1}/${serie.nbParties}",
                )
            )
            val resultats = (serie.notes().map { "${it.first}/${it.second}" } + "$justes/${reponses.size}").joinToString(";")
            dao.majSerie(serie.id, resultats, terminee = index + 1 >= serie.nbParties)
        }

    fun enregistrerQD(sujetId: String, coches: Int, total: Int, erreur: Boolean, dureeSec: Int, valide: Boolean) {
        portee.launch {
            noterReponse(sujetId, valide, secondes = null)
            dao.ajouterTentativeQD(TentativeQD(0, sujetId, coches, total, erreur, dureeSec, System.currentTimeMillis()))
        }
    }

    fun signaler(questionId: String, type: String, commentaire: String) {
        portee.launch { dao.ajouterSignalement(Signalement(0, questionId, type, commentaire, System.currentTimeMillis())) }
    }

    fun supprimerSignalement(id: Long) {
        portee.launch { dao.supprimerSignalement(id) }
    }

    /** Dernière mise à jour réussie de la banque depuis le portable : date (ms) et nombre de questions reçues. */
    data class DerniereMaj(val horodatage: Long, val nb: Int)

    /** État du bouton « Mettre à jour les questions ». */
    sealed interface EtatMaj {
        data object Repos : EtatMaj
        data object EnCours : EtatMaj
        data class Reussie(val nb: Int, val ignorees: Int) : EtatMaj
        data class Echec(val message: String, val detail: String?) : EtatMaj
    }

    private val prefsBanque = context.getSharedPreferences("banque", Context.MODE_PRIVATE)
    private val _derniereMaj = MutableStateFlow(
        if (prefsBanque.contains("maj_le")) DerniereMaj(prefsBanque.getLong("maj_le", 0), prefsBanque.getInt("maj_nb", 0)) else null
    )
    val derniereMaj: StateFlow<DerniereMaj?> = _derniereMaj.asStateFlow()

    private val _etatMaj = MutableStateFlow<EtatMaj>(EtatMaj.Repos)
    val etatMaj: StateFlow<EtatMaj> = _etatMaj.asStateFlow()

    /**
     * Télécharge la banque du portable et remplace toute la copie du téléphone (questions corrigées mises à jour,
     * questions retirées supprimées ; la progression reste attachée aux `id`). En cas d'échec, l'ancienne copie est gardée.
     * Tourne dans la portée de l'appli : quitter l'écran ne l'interrompt pas.
     */
    fun mettreAJourBanque(adresse: String) {
        if (_etatMaj.value == EtatMaj.EnCours) return
        _etatMaj.value = EtatMaj.EnCours
        portee.launch {
            _etatMaj.value = when (val r = ClientIA.banque(adresse)) {
                is ClientIA.Resultat.Echec -> EtatMaj.Echec(r.message, r.detail)
                is ClientIA.Resultat.Reussi -> {
                    // 1) tout vérifier, 2) seulement ensuite remplacer la copie du téléphone.
                    val lue = runCatching { Banque.lirePortable(r.valeur) }
                    val p = lue.getOrNull()
                    when {
                        p == null -> EtatMaj.Echec("Banque reçue illisible : tes questions actuelles sont gardées.", lue.exceptionOrNull()?.message)
                        else -> runCatching {
                            Banque.enregistrerPortable(context, r.valeur)
                            _banque.value = Banque.charger(context)
                            val maj = DerniereMaj(System.currentTimeMillis(), p.nb)
                            prefsBanque.edit().putLong("maj_le", maj.horodatage).putInt("maj_nb", maj.nb).apply()
                            _derniereMaj.value = maj
                            EtatMaj.Reussie(p.nb, p.ignorees)
                        }.getOrElse { EtatMaj.Echec("Impossible d’enregistrer les questions sur le téléphone.", it.message) }
                    }
                }
            }
        }
    }

    /** Pour le rappel quotidien, lu directement en base : questions à revoir, série en cours, révision déjà faite aujourd'hui. */
    data class BilanRappel(val aRevoir: Int, val serie: Int, val dejaRevise: Boolean)

    suspend fun bilanPourRappel(): BilanRappel = withContext(Dispatchers.IO) {
        val b = withTimeoutOrNull(5_000) { banque.filterNotNull().first() }
        val ids = b?.questions?.map { it.id }?.toSet()
        val jour = Calculs.aujourdhui()
        val dues = dao.tousLesSuivis().count { Calculs.estDue(it, jour) && (ids == null || it.questionId in ids) }
        val activite = dao.activiteListe()
        BilanRappel(dues, Calculs.serie(activite, jour), activite.any { it.jour == jour && it.reponses > 0 })
    }

    /** Efface réponses, série, examens et essais M7 QD. Les signalements sont conservés. */
    fun reinitialiser() {
        portee.launch {
            dao.viderSuivi()
            dao.viderActivite()
            dao.viderExamens()
            dao.viderTentativesQD()
            dao.viderSeries()
        }
    }

    /** Liste des signalements au format JSON, à transmettre pour corriger la banque. */
    fun exportSignalements(): String {
        val banque = banque.value
        val liste = JSONArray()
        signalements.value.forEach { s ->
            val q = banque?.question(s.questionId)
            val sujet = banque?.sujet(s.questionId)
            val terme = banque?.terme(s.questionId)
            val source = (q?.source ?: sujet?.source ?: terme?.source)?.complete
            liste.put(
                JSONObject()
                    .put("question_id", s.questionId)
                    .put("nature", when { q != null -> "QCM"; sujet != null -> "M7 QD"; terme != null -> "glossaire"; else -> "" })
                    .put("module", q?.module ?: terme?.module ?: if (sujet != null) "M7 QD" else "")
                    .put("chapitre", q?.chapitre ?: sujet?.chapitre ?: "")
                    .put("enonce", q?.enonce ?: sujet?.sujet ?: terme?.let { "${it.sigle} : ${it.developpe} — ${it.definition}" } ?: "")
                    .put("source", source ?: "")
                    .put("type", s.type)
                    .put("commentaire", s.commentaire)
                    .put("date", Instant.ofEpochMilli(s.horodatage).atZone(ZoneId.systemDefault()).toLocalDateTime().withNano(0).toString())
            )
        }
        return JSONObject()
            .put("application", "Révision B2")
            .put("exporte_le", LocalDateTime.now().withNano(0).toString())
            .put("signalements", liste)
            .toString(2)
    }
}
