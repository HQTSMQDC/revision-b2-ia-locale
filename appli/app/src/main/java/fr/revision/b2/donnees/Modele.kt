package fr.revision.b2.donnees

/** D'où vient une question dans le cours : le PDF (nom sans dossier) et ses pages (aucune, une ou plusieurs). */
data class Source(val fichier: String, val pages: List<Int> = emptyList()) {
    /** « 12 », « 12 et 15 », « 12, 15 et 16 », ou null sans page. */
    val pagesTexte: String?
        get() = when (pages.size) {
            0 -> null
            1 -> "${pages[0]}"
            else -> pages.dropLast(1).joinToString(", ") + " et " + pages.last()
        }

    /** « Cours_exemple.pdf, p. 12, 15 et 16 ». */
    val complete: String get() = fichier + (pagesTexte?.let { ", p. $it" } ?: "")
}

/** Difficulté donnée par le portable (sert de filtre au lancement d'une séance). */
enum class Difficulte(val code: String, val libelle: String) {
    FACILE("facile", "Facile"),
    MOYEN("moyen", "Moyen"),
    DIFFICILE("difficile", "Difficile");

    companion object {
        fun lire(code: String?): Difficulte? = entries.firstOrNull { it.code == code?.trim()?.lowercase() }
    }
}

/** Une question de QCM : 3 propositions, une seule bonne (Part-66, Appendix II). */
data class Question(
    val id: String,
    val module: String,
    val chapitre: String,
    val enonce: String,
    val choix: List<String>,
    val bonne: Int,
    val explication: String,
    val source: Source,
    val verifiee: Boolean,
    val fictive: Boolean,
    val difficulte: Difficulte? = null,
    /** Phrases exactes du cours qui justifient la réponse (« Voir dans le cours »). */
    val preuves: List<String> = emptyList(),
    /** Question d'un cours de test (cours de démonstration), en attendant les cours Part-66. */
    val test: Boolean = false,
)

data class PointCle(val texte: String, val page: Int?)

/** Un sujet de question à développement du M7, avec sa réponse modèle découpée en points clés. */
data class SujetQD(
    val id: String,
    val chapitre: String,
    val sujet: String,
    val reponseModele: String,
    val pointsCles: List<PointCle>,
    val source: Source,
    val verifiee: Boolean,
    val fictive: Boolean,
    val difficulte: Difficulte? = null,
    val preuves: List<String> = emptyList(),
    val test: Boolean = false,
)

/** Une entrée du glossaire des abréviations, tirée des cours. */
data class Terme(
    val id: String,
    val sigle: String,
    val developpe: String,
    val definition: String,
    val module: String,
    val source: Source,
    val verifiee: Boolean,
    val fictive: Boolean,
)

/**
 * Un module du programme B2, avec les conditions de l'examen officiel
 * (Part-66 Appendix II, modifié par le règlement (UE) 2023/989).
 */
data class ModuleB2(
    val code: String,
    val nom: String,
    val court: String,
    val nbQuestionsExamen: Int,
    val minutesExamen: Int,
    val estQD: Boolean = false,
) {
    /** Identifiant sans espace, utilisé dans la navigation (« M7 QD » devient « M7QD »). */
    val cle: String get() = code.replace(" ", "")
}

object Programme {
    const val SEUIL = 0.75f
    const val SECONDES_PAR_QUESTION = 75
    const val MINUTES_PAR_SUJET_QD = 20
    const val SUJETS_QD_EXAMEN = 2

    val modules = listOf(
        ModuleB2("M3", "Électricité", "Électricité", 52, 65),
        ModuleB2("M4", "Électronique", "Électronique", 40, 50),
        ModuleB2("M5", "Techniques numériques", "Numérique", 72, 90),
        ModuleB2("M6", "Matériaux et matériel", "Matériaux", 60, 75),
        ModuleB2("M7", "Pratiques de maintenance", "Maintenance", 60, 75),
        ModuleB2("M7 QD", "Questions à développement", "Rédaction", SUJETS_QD_EXAMEN, SUJETS_QD_EXAMEN * MINUTES_PAR_SUJET_QD, estQD = true),
        ModuleB2("M8", "Aérodynamique", "Aérodyn.", 24, 30),
        ModuleB2("M9", "Facteurs humains", "Fact. hum.", 28, 35),
        ModuleB2("M10", "Législation", "Législation", 44, 55),
        ModuleB2("M13", "Structures et systèmes", "Systèmes", 188, 235),
        ModuleB2("M14", "Propulsion", "Propulsion", 32, 40),
    )

    /** Part-66 App. II pt 1.12 : au-delà de 90 min, 2 partiels possibles ; au-delà de 180 min, jusqu'à 3. */
    fun nbPartielsMax(m: ModuleB2): Int = when {
        m.estQD -> 1
        m.minutesExamen > 180 -> 3
        m.minutesExamen > 90 -> 2
        else -> 1
    }

    /**
     * Nombre de questions de chaque partiel : des multiples de 4 aussi égaux que possible (pt 1.12 d),
     * ex. 188 → 96 + 92 ou 64 + 64 + 60. Banque trop petite : répartition simplement égale.
     */
    fun taillesPartiels(total: Int, nbParties: Int): List<Int> {
        fun repartir(x: Int) = List(nbParties) { i -> x / nbParties + if (i < x % nbParties) 1 else 0 }
        return if (total % 4 == 0 && total / 4 >= nbParties) repartir(total / 4).map { it * 4 } else repartir(total)
    }

    fun parCle(cle: String): ModuleB2? = modules.firstOrNull { it.cle == cle }
    fun parCode(code: String): ModuleB2? = modules.firstOrNull { it.code == code }
}
