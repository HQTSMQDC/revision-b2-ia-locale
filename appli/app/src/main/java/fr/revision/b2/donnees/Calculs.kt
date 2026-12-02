package fr.revision.b2.donnees

import java.time.LocalDate
import kotlin.math.ceil
import kotlin.math.min

/** Répétition espacée (boîtes de Leitner), questions acquises, série de jours et composition des séances. */
object Calculs {
    /** Jours avant de revoir une question, selon sa boîte (indice = numéro de boîte, de 1 à 5). */
    private val INTERVALLES = intArrayOf(0, 0, 1, 3, 7, 21)
    private const val BOITE_MAX = 5
    /** Nombre de questions d'une séance d'entraînement : 20 par défaut, au choix de 20 à 100 par pas de 10. */
    const val TAILLE_SEANCE = 20
    val TAILLES_SEANCE = 20..100 step 10

    fun aujourdhui(): Long = LocalDate.now().toEpochDay()

    private fun nouvelleBoite(avant: Suivi?, juste: Boolean): Int =
        if (juste) min((avant?.boite ?: 1) + 1, BOITE_MAX) else 1

    /** Une bonne réponse fait monter d'une boîte (révision plus espacée), une erreur renvoie en boîte 1. */
    fun apres(avant: Suivi?, id: String, juste: Boolean, jour: Long, secondes: Int? = null): Suivi {
        val boite = nouvelleBoite(avant, juste)
        return Suivi(
            questionId = id,
            boite = boite,
            prochainJour = jour + INTERVALLES[boite],
            vues = (avant?.vues ?: 0) + 1,
            justes = (avant?.justes ?: 0) + if (juste) 1 else 0,
            dernierJour = jour,
            secondes = (avant?.secondes ?: 0) + (secondes ?: 0),
            chronos = (avant?.chronos ?: 0) + if (secondes != null) 1 else 0,
        )
    }

    /** Temps de réponse retenu : de 1 s à 10 min (au-delà, l'appli est sans doute restée ouverte sans y toucher). */
    fun tempsRetenu(secondes: Long): Int = secondes.coerceIn(1, 600).toInt()

    /** Temps moyen par question (en secondes), ou null si rien n'a encore été chronométré. */
    fun tempsMoyen(ids: List<String>, suivis: Map<String, Suivi>): Float? {
        val vus = ids.mapNotNull { suivis[it] }
        val n = vus.sumOf { it.chronos }
        return if (n == 0) null else vus.sumOf { it.secondes }.toFloat() / n
    }

    /** Statistiques d'un chapitre, pour repérer les plus faibles. */
    data class StatChapitre(val module: ModuleB2, val chapitre: String, val index: Int, val reponses: Int, val reussite: Float, val avancement: Float)

    /** Chapitres déjà travaillés, du moins réussi au mieux réussi (filtrer ensuite sur le seuil voulu). */
    fun chapitresFaibles(banque: Banque, suivis: Map<String, Suivi>): List<StatChapitre> =
        Programme.modules.filter { !it.estQD }.flatMap { m ->
            banque.chapitres(m.code).mapIndexedNotNull { i, ch ->
                val ids = banque.duModule(m.code).filter { it.chapitre == ch }.map { it.id }
                val vus = ids.mapNotNull { suivis[it] }
                val reponses = vus.sumOf { it.vues }
                if (reponses == 0) null
                else StatChapitre(m, ch, i, reponses, vus.sumOf { it.justes }.toFloat() / reponses, avancement(ids, suivis))
            }
        }.sortedWith(compareBy<StatChapitre> { it.reussite }.thenBy { it.avancement }.thenByDescending { it.reponses })

    fun joursAvantRetour(avant: Suivi?, juste: Boolean): Int = INTERVALLES[nouvelleBoite(avant, juste)]

    /**
     * Une question (ou un sujet M7 QD) est **acquise** après 5 bonnes réponses au total, même avec des erreurs entre deux,
     * et le reste ensuite (choix de l'utilisateur). Une erreur la renvoie quand même dans « À revoir » et « Mes erreurs ».
     */
    const val JUSTES_POUR_ACQUERIR = 5

    fun estAcquise(suivi: Suivi?): Boolean = suivi != null && suivi.justes >= JUSTES_POUR_ACQUERIR

    fun acquises(ids: List<String>, suivis: Map<String, Suivi>): Int = ids.count { estAcquise(suivis[it]) }

    /**
     * Avancement de 0 à 1, base de toute la progression affichée. Chaque question pèse 1/n et chaque bonne réponse
     * en rapporte un cinquième, jusqu'à 5 : sur 100 questions, une bonne réponse = 0,2 %, une question acquise = 1 %.
     */
    fun avancement(ids: List<String>, suivis: Map<String, Suivi>): Float =
        if (ids.isEmpty()) 0f
        else ids.sumOf { min(suivis[it]?.justes ?: 0, JUSTES_POUR_ACQUERIR) }.toFloat() / (ids.size * JUSTES_POUR_ACQUERIR)

    /** Taux de bonnes réponses, ou null si rien n'a encore été répondu. */
    fun reussite(ids: List<String>, suivis: Map<String, Suivi>): Float? {
        val vus = ids.mapNotNull { suivis[it] }
        val vues = vus.sumOf { it.vues }
        return if (vues == 0) null else vus.sumOf { it.justes }.toFloat() / vues
    }

    fun estDue(suivi: Suivi?, jour: Long): Boolean = suivi != null && suivi.prochainJour <= jour

    fun aRevoir(banque: Banque, suivis: Map<String, Suivi>, jour: Long): List<Question> =
        banque.questions.filter { estDue(suivis[it.id], jour) }

    /**
     * « Mes erreurs » : questions dont la dernière réponse était fausse.
     * Une erreur renvoie en boîte 1 et une bonne réponse fait toujours quitter la boîte 1 :
     * une question déjà vue et en boîte 1 a donc été ratée la dernière fois.
     */
    fun estErreur(suivi: Suivi?): Boolean = suivi != null && suivi.vues > 0 && suivi.boite == 1

    fun erreurs(banque: Banque, suivis: Map<String, Suivi>, module: String?): List<Question> =
        (if (module == null) banque.questions else banque.duModule(module)).filter { estErreur(suivis[it.id]) }

    /** Nombre de jours consécutifs avec au moins une réponse (aujourd'hui ou jusqu'à hier). */
    fun serie(activite: List<Activite>, jour: Long): Int {
        val jours = activite.filter { it.reponses > 0 }.map { it.jour }.toSet()
        var d = if (jour in jours) jour else jour - 1
        var n = 0
        while (d in jours) { n++; d-- }
        return n
    }

    /** Jours restants avant une date d'examen (0 = aujourd'hui, négatif = passée). */
    fun joursAvant(date: LocalDate): Long = date.toEpochDay() - aujourdhui()

    /** Questions (ou sujets M7 QD) d'un module pas encore acquises. */
    fun nonAcquises(banque: Banque, suivis: Map<String, Suivi>, module: ModuleB2): Int =
        (if (module.estQD) banque.sujetsQD.map { it.id } else banque.duModule(module.code).map { it.id }).count { !estAcquise(suivis[it]) }

    /** Objectif quotidien : questions à acquérir chaque jour pour que tout soit acquis avant l'examen. */
    fun objectifJour(nonAcquises: Int, joursRestants: Long): Int =
        if (joursRestants <= 0) nonAcquises else ceil(nonAcquises / joursRestants.toDouble()).toInt()

    /** Séance de révision : les questions à revoir d'abord (les plus fragiles en tête), puis des nouvelles. */
    fun seance(
        banque: Banque, suivis: Map<String, Suivi>, jour: Long, module: String?, taille: Int = TAILLE_SEANCE,
        filtre: (Question) -> Boolean = { true },
    ): List<Question> {
        val pool = (if (module == null) banque.questions else banque.duModule(module)).filter(filtre)
        val dues = pool.filter { estDue(suivis[it.id], jour) }.shuffled().sortedBy { suivis[it.id]?.boite ?: 1 }
        val nouvelles = pool.filter { it.id !in suivis }.shuffled()
        // Pas assez de questions à revoir ni de nouvelles pour le nombre demandé : on complète avec les moins maîtrisées.
        val autres = pool.filter { it.id in suivis && !estDue(suivis[it.id], jour) }.shuffled().sortedBy { suivis[it.id]?.boite ?: 1 }
        return (dues + nouvelles + autres).take(taille)
    }
}
