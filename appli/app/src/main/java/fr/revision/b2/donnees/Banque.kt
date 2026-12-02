package fr.revision.b2.donnees

import android.content.Context
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * La banque de questions (et le glossaire). Deux origines, fusionnées :
 * - les fichiers JSON intégrés à l'appli (dossier assets/banque : ici des exemples fictifs) ;
 * - la copie de la banque du portable (format `banque-questions-b2/1`), téléchargée par « Mettre à jour les questions »
 *   et gardée sur le téléphone pour réviser hors ligne.
 */
class Banque(val questions: List<Question>, val sujetsQD: List<SujetQD>, val glossaire: List<Terme> = emptyList()) {
    private val parId = questions.associateBy { it.id }
    private val sujetsParId = sujetsQD.associateBy { it.id }
    private val termesParId = glossaire.associateBy { it.id }

    fun question(id: String): Question? = parId[id]
    fun sujet(id: String): SujetQD? = sujetsParId[id]
    fun terme(id: String): Terme? = termesParId[id]
    fun duModule(code: String): List<Question> = questions.filter { it.module == code }
    fun chapitres(code: String): List<String> = duModule(code).map { it.chapitre }.distinct()

    val nbFictives: Int get() = questions.count { it.fictive } + sujetsQD.count { it.fictive } + glossaire.count { it.fictive }

    /** Questions et sujets venant des cours de test (cours de démonstration). */
    val nbTest: Int get() = questions.count { it.test } + sujetsQD.count { it.test }

    /** Contenu lu dans une réponse du portable : questions gardées, et combien ont été écartées (format invalide). */
    class Portable(val questions: List<Question>, val sujets: List<SujetQD>, val ignorees: Int) {
        val nb: Int get() = questions.size + sujets.size
    }

    companion object {
        private const val DOSSIER = "banque"
        const val FORMAT_PORTABLE = "banque-questions-b2/1"
        private const val FICHIER_PORTABLE = "banque_portable.json"

        private fun fichierPortable(context: Context) = File(context.filesDir, FICHIER_PORTABLE)

        fun charger(context: Context): Banque {
            val questions = mutableListOf<Question>()
            val sujets = mutableListOf<SujetQD>()
            val termes = mutableListOf<Terme>()
            val fichiers = context.assets.list(DOSSIER).orEmpty().filter { it.endsWith(".json") }.sorted()
            for (fichier in fichiers) {
                val texte = context.assets.open("$DOSSIER/$fichier").bufferedReader(Charsets.UTF_8).use { it.readText() }
                val racine = JSONObject(texte)
                racine.optJSONArray("questions")?.let { liste ->
                    for (i in 0 until liste.length()) lireQuestion(liste.getJSONObject(i), fichier)?.let(questions::add)
                }
                racine.optJSONArray("sujets_qd")?.let { liste ->
                    for (i in 0 until liste.length()) lireSujet(liste.getJSONObject(i), fichier)?.let(sujets::add)
                }
                racine.optJSONArray("glossaire")?.let { liste ->
                    for (i in 0 until liste.length()) lireTerme(liste.getJSONObject(i), fichier)?.let(termes::add)
                }
            }
            // Copie de la banque du portable : une copie abîmée est ignorée (la prochaine mise à jour la remplacera).
            val copie = fichierPortable(context)
            if (copie.exists()) {
                runCatching { lirePortable(copie.readText(Charsets.UTF_8)) }
                    .onSuccess { p ->
                        val dejaVues = (questions.map { it.id } + sujets.map { it.id }).toMutableSet()
                        p.questions.filter { dejaVues.add(it.id) }.let(questions::addAll)
                        p.sujets.filter { dejaVues.add(it.id) }.let(sujets::addAll)
                    }
                    .onFailure { Log.w("Banque", "Copie de la banque du portable illisible : ${it.message}") }
            }
            // Un même sigle peut apparaître dans plusieurs cours : on garde chaque définition, triées par sigle.
            return Banque(questions, sujets, termes.sortedWith(compareBy({ it.sigle.lowercase() }, { it.module })))
        }

        /**
         * Remplace la copie de la banque du portable, d'un seul coup (fichier temporaire puis renommage) :
         * une coupure en pleine écriture ne laisse jamais une copie à moitié écrite.
         */
        fun enregistrerPortable(context: Context, texte: String) {
            val cible = fichierPortable(context)
            val temporaire = File(context.filesDir, "$FICHIER_PORTABLE.tmp")
            temporaire.writeText(texte, Charsets.UTF_8)
            if (!temporaire.renameTo(cible)) {
                cible.delete()
                check(temporaire.renameTo(cible)) { "impossible d'enregistrer la banque" }
            }
        }

        /**
         * Lit une réponse du portable (`GET /banque`, format `banque-questions-b2/1`).
         * Lève une exception si l'ensemble est illisible (la copie précédente est alors gardée) ;
         * une question isolée mal formée est seulement écartée et comptée.
         */
        fun lirePortable(texte: String): Portable {
            val racine = JSONObject(texte)
            require(racine.optString("format") == FORMAT_PORTABLE) { "format inconnu : « ${racine.optString("format")} »" }
            val cours = racine.optJSONArray("cours") ?: throw IllegalArgumentException("liste « cours » absente")
            val questions = mutableListOf<Question>()
            val sujets = mutableListOf<SujetQD>()
            val ids = mutableSetOf<String>()
            var ignorees = 0
            for (i in 0 until cours.length()) {
                val c = cours.getJSONObject(i)
                val module = c.optString("module")
                val nomCours = c.optString("cours")
                val fichier = c.optString("nom_fichier").ifBlank { c.optString("fichier").substringAfterLast('/') }
                val test = c.optString("source") == "demo"
                val liste = c.optJSONArray("questions") ?: continue
                for (k in 0 until liste.length()) {
                    val o = liste.optJSONObject(k)
                    val lue = runCatching { lireQuestionPortable(o!!, module, nomCours, fichier, test) }
                        .onFailure { Log.w("Banque", "Question du portable ignorée (${o?.optString("id")}) dans « $nomCours » : ${it.message}") }
                        .getOrNull()
                    if (lue === STATUT_NON_VALIDE) continue
                    val id = when (lue) {
                        is Question -> lue.id
                        is SujetQD -> lue.id
                        else -> { ignorees++; continue }
                    }
                    // Un même id deux fois : on garde la première.
                    if (!ids.add(id)) { ignorees++; continue }
                    when (lue) {
                        is Question -> questions += lue
                        is SujetQD -> sujets += lue
                    }
                }
            }
            return Portable(questions, sujets, ignorees)
        }

        /** Marqueur : question non validée (le serveur ne devrait pas en envoyer) ; ignorée sans être comptée en erreur. */
        private val STATUT_NON_VALIDE = Any()

        /** `qcm` → QCM du module ; `redaction` → sujet de la liste M7 QD. */
        private fun lireQuestionPortable(o: JSONObject, module: String, nomCours: String, fichier: String, test: Boolean): Any {
            if (o.has("statut") && o.optString("statut") != "validee") return STATUT_NON_VALIDE
            val id = o.getString("id")
            val chapitre = o.optString("chapitre").ifBlank { nomCours }
            val source = Source(fichier, o.optJSONArray("pages").entiers())
            val difficulte = Difficulte.lire(o.optString("difficulte"))
            val preuves = o.optJSONArray("preuves").textes()
            return when (o.getString("type")) {
                "qcm" -> {
                    require(Programme.parCode(module)?.estQD == false) { "module inconnu : $module" }
                    val choix = o.getJSONArray("choix").textes()
                    val bonne = o.getInt("bonne_reponse")
                    require(choix.size == 3 && bonne in 0..2) { "format QCM invalide" }
                    Question(
                        id = id, module = module, chapitre = chapitre, enonce = o.getString("question"),
                        choix = choix, bonne = bonne, explication = o.optString("explication"),
                        source = source, verifiee = true, fictive = false,
                        difficulte = difficulte, preuves = preuves, test = test,
                    )
                }
                "redaction" -> {
                    val points = o.optJSONArray("points_cles")
                    SujetQD(
                        id = id, chapitre = chapitre, sujet = o.getString("question"),
                        reponseModele = o.getString("reponse_attendue"),
                        // Textes simples (format du portable) ; un objet {texte, page} est aussi accepté.
                        pointsCles = (0 until (points?.length() ?: 0)).mapNotNull { i ->
                            when (val p = points!!.get(i)) {
                                is String -> PointCle(p, null)
                                is JSONObject -> PointCle(p.getString("texte"), p.entierOuNull("page"))
                                else -> null
                            }
                        },
                        source = source, verifiee = true, fictive = false,
                        difficulte = difficulte, preuves = preuves, test = test,
                    )
                }
                else -> throw IllegalArgumentException("type inconnu")
            }
        }

        private fun JSONArray?.textes(): List<String> =
            if (this == null) emptyList() else (0 until length()).map { getString(it) }

        private fun JSONArray?.entiers(): List<Int> =
            if (this == null) emptyList() else (0 until length()).mapNotNull { i -> optInt(i, -1).takeIf { it >= 0 } }.distinct().sorted()

        private fun lireTerme(o: JSONObject, fichier: String): Terme? = runCatching {
            val source = o.getJSONObject("source")
            val sigle = o.getString("sigle")
            Terme(
                id = o.optString("id").ifEmpty { "GL-$sigle-${o.optString("module")}" },
                sigle = sigle,
                developpe = o.getString("developpe"),
                definition = o.getString("definition"),
                module = o.optString("module"),
                source = Source(source.getString("fichier"), listOfNotNull(source.entierOuNull("page"))),
                verifiee = o.optString("statut") == "verifiee",
                fictive = o.optBoolean("fictive", false),
            )
        }.onFailure { Log.w("Banque", "Terme ignoré dans $fichier : ${it.message}") }.getOrNull()

        private fun JSONObject.entierOuNull(cle: String): Int? = if (has(cle) && !isNull(cle)) getInt(cle) else null

        private fun lireQuestion(o: JSONObject, fichier: String): Question? = runCatching {
            val source = o.getJSONObject("source")
            val choix = o.getJSONArray("choix")
            val q = Question(
                id = o.getString("id"),
                module = o.getString("module"),
                chapitre = o.getString("chapitre"),
                enonce = o.getString("enonce"),
                choix = List(choix.length()) { choix.getString(it) },
                bonne = o.getInt("bonne"),
                explication = o.getString("explication"),
                source = Source(source.getString("fichier"), listOfNotNull(source.entierOuNull("page"))),
                verifiee = o.optString("statut") == "verifiee",
                fictive = o.optBoolean("fictive", false),
            )
            require(q.choix.size == 3 && q.bonne in 0..2) { "format QCM invalide" }
            q
        }.onFailure { Log.w("Banque", "Question ignorée dans $fichier : ${it.message}") }.getOrNull()

        private fun lireSujet(o: JSONObject, fichier: String): SujetQD? = runCatching {
            val points = o.getJSONArray("points_cles")
            SujetQD(
                id = o.getString("id"),
                chapitre = o.getString("chapitre"),
                sujet = o.getString("sujet"),
                reponseModele = o.getString("reponse_modele"),
                pointsCles = List(points.length()) { i ->
                    val p = points.getJSONObject(i)
                    PointCle(p.getString("texte"), p.entierOuNull("page"))
                },
                source = Source(o.getJSONObject("source").getString("fichier")),
                verifiee = o.optString("statut") == "verifiee",
                fictive = o.optBoolean("fictive", false),
            )
        }.onFailure { Log.w("Banque", "Sujet ignoré dans $fichier : ${it.message}") }.getOrNull()
    }
}
