package fr.revision.b2.ecrans

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.FormatQuote
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.RemoveCircle
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import fr.revision.b2.routeIA
import fr.revision.b2.donnees.Banque
import fr.revision.b2.donnees.Calculs
import fr.revision.b2.donnees.Depot
import fr.revision.b2.donnees.Difficulte
import fr.revision.b2.donnees.ModuleB2
import fr.revision.b2.donnees.Programme
import fr.revision.b2.donnees.Question
import fr.revision.b2.donnees.SeriePartiels
import fr.revision.b2.donnees.notes
import fr.revision.b2.donnees.parties
import fr.revision.b2.ui.*
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Une séance de questions. Modes : « revision » (tout le programme), « module », « chapitre », « examen ».
 * En examen : pas de correction avant la fin, chrono officiel (75 s par question).
 */
class QuizVM(
    private val depot: Depot,
    private val mode: String,
    private val cle: String,
    private val chapitre: Int,
    chronoDemande: Boolean = false,
    private val nbDemande: Int = Calculs.TAILLE_SEANCE,
    /** Filtre de difficulté choisi au lancement (null = toutes). Sans effet en examen blanc. */
    val difficulte: Difficulte? = null,
) : ViewModel() {
    private fun garder(q: Question) = difficulte == null || q.difficulte == difficulte

    val modeErreurs = mode == "erreurs"

    /** Une question et l'ordre (mélangé) dans lequel ses 3 propositions sont affichées. */
    class Item(val q: Question, val ordre: List<Int>) {
        val bonnePos: Int get() = ordre.indexOf(q.bonne)
    }

    /** Partiel d'un examen découpé (pt 1.12) : se déroule comme un examen. */
    val partiel = mode == "partiel"
    val examen = mode == "examen" || partiel
    var module: ModuleB2? = null; private set
    var serie: SeriePartiels? = null; private set
    var partieIndex by mutableIntStateOf(0); private set

    /** Résultats de la série, partiel en cours compris, une fois celui-ci terminé. */
    val notesSerie = mutableStateListOf<Pair<Int, Int>>()

    /** Écriture du résultat du partiel (à attendre avant d'ouvrir le partiel suivant). */
    var sauvegarde: Job? = null; private set
    var titre by mutableStateOf(""); private set
    var pret by mutableStateOf(false); private set
    val items = mutableStateListOf<Item>()
    var index by mutableIntStateOf(0); private set
    var choix by mutableStateOf<Int?>(null); private set
    var valide by mutableStateOf(false); private set
    var termine by mutableStateOf(false); private set

    /** Résultat du premier essai de chaque question (pour le bilan de séance). */
    val premiers = mutableStateMapOf<String, Boolean>()
    var retourJours by mutableIntStateOf(0); private set

    /** Bonnes réponses au total à la question qui vient d'être validée (5 = acquise), et si elle vient de devenir acquise. */
    var justesTotal by mutableIntStateOf(0); private set
    var vientDetreAcquise by mutableStateOf(false); private set

    /** Questions devenues acquises pendant la séance (pour le bilan). */
    val acquisesSeance = mutableStateListOf<String>()
    var remiseEnFin by mutableStateOf(false); private set
    private val remises = mutableSetOf<String>()

    /** Moment où la question en cours s'est affichée (pour mesurer le temps de réponse). */
    private var debutQuestion = System.currentTimeMillis()

    /** Entraînement avec chrono de 75 s par question (choisi dans la fenêtre de lancement). */
    val chrono = chronoDemande && !examen
    var restantQuestion by mutableIntStateOf(Programme.SECONDES_PAR_QUESTION); private set

    /** Vrai si la question en cours a été validée par la fin du chrono. */
    var horsTemps by mutableStateOf(false); private set
    var nbHorsTemps by mutableIntStateOf(0); private set
    private var minuterie: Job? = null

    private fun lancerChronoQuestion() {
        if (!chrono) return
        minuterie?.cancel()
        restantQuestion = Programme.SECONDES_PAR_QUESTION
        minuterie = viewModelScope.launch {
            while (restantQuestion > 0) { delay(1000); restantQuestion-- }
            if (!valide && !termine) {
                // Temps écoulé : la réponse sélectionnée est validée, sinon la question compte fausse.
                horsTemps = true
                nbHorsTemps++
                enregistrer(choix)
            }
        }
    }

    /** Examen : position choisie pour chaque question. */
    val reponses = mutableStateMapOf<Int, Int>()
    var restant by mutableIntStateOf(0); private set
    var dureeTotale by mutableIntStateOf(0); private set
    var justesExamen by mutableIntStateOf(0); private set

    init {
        viewModelScope.launch {
            val b = depot.banque.filterNotNull().first()
            val suivis = depot.suivis.value
            val jour = Calculs.aujourdhui()
            module = Programme.parCle(cle)
            val code = module?.code
            val liste = when (mode) {
                "module" -> Calculs.seance(b, suivis, jour, code, nbDemande, ::garder)
                "chapitre" -> {
                    val ch = code?.let { b.chapitres(it).getOrNull(chapitre) }
                    b.questions.filter { it.module == code && it.chapitre == ch && garder(it) }.shuffled()
                }
                "examen" -> b.duModule(code.orEmpty()).shuffled().take(module?.nbQuestionsExamen ?: 0)
                "erreurs" -> Calculs.erreurs(b, suivis, code).filter(::garder).shuffled()
                "partiel" -> questionsDuPartiel(b)
                else -> Calculs.seance(b, suivis, jour, null, nbDemande, ::garder)
            }
            titre = when (mode) {
                "erreurs" -> "Mes erreurs" + (module?.let { " · ${it.code}" } ?: "")
                "partiel" -> "Examen blanc · ${module?.code.orEmpty()} · Partiel ${partieIndex + 1} sur ${serie?.nbParties ?: 0}"
                "module" -> "Révision · ${module?.nom.orEmpty()}"
                "chapitre" -> code?.let { b.chapitres(it).getOrNull(chapitre) }.orEmpty()
                "examen" -> "Examen blanc · ${module?.code.orEmpty()}"
                else -> "Révision du jour"
            }
            items.addAll(liste.map { Item(it, listOf(0, 1, 2).shuffled()) })
            if (examen && items.isNotEmpty()) {
                dureeTotale = items.size * Programme.SECONDES_PAR_QUESTION
                restant = dureeTotale
                viewModelScope.launch {
                    while (restant > 0 && !termine) { delay(1000); restant-- }
                    terminer()
                }
            }
            debutQuestion = System.currentTimeMillis()
            pret = true
            if (items.isNotEmpty()) lancerChronoQuestion()
        }
    }

    /**
     * Paramètre `chapitre` en mode partiel : 2 ou 3 = nouvelle série de 2 ou 3 partiels ; 0 = partiel suivant de la série en cours.
     * Nouvelle série : tirage du nombre officiel de questions, rangées par chapitre puis découpées en blocs,
     * pour que les partiels soient complémentaires (ensemble, ils couvrent tout le module).
     */
    private suspend fun questionsDuPartiel(b: Banque): List<Question> {
        val m = module ?: return emptyList()
        val s = if (chapitre > 0) {
            val pool = b.duModule(m.code)
            val total = minOf(pool.size, m.nbQuestionsExamen)
            if (total < chapitre) return emptyList()
            val ordreChapitres = b.chapitres(m.code)
            val tirage = pool.shuffled().take(total).sortedBy { ordreChapitres.indexOf(it.chapitre) }
            var debut = 0
            val parties = Programme.taillesPartiels(total, chapitre).map { t ->
                tirage.subList(debut, debut + t).map { it.id }.also { debut += t }
            }
            depot.creerSerie(m.code, parties)
        } else {
            depot.serieEnCours(m.code)
        } ?: return emptyList()
        serie = s
        partieIndex = s.notes().size
        return s.parties().getOrNull(partieIndex).orEmpty().mapNotNull { b.question(it) }.shuffled()
    }

    val courant: Item? get() = items.getOrNull(index)

    fun selectionner(pos: Int) {
        if (valide || termine) return
        choix = pos
        if (examen) reponses[index] = pos
    }

    fun valider() {
        val pos = choix ?: return
        enregistrer(pos)
    }

    /** Valide la question en cours avec la position choisie, ou sans réponse (`pos` nul : fin du chrono). */
    private fun enregistrer(pos: Int?) {
        val item = courant ?: return
        if (valide) return
        minuterie?.cancel()
        val juste = pos != null && pos == item.bonnePos
        val avant = depot.suivis.value[item.q.id]
        retourJours = Calculs.joursAvantRetour(avant, juste)
        justesTotal = (avant?.justes ?: 0) + if (juste) 1 else 0
        vientDetreAcquise = juste && !Calculs.estAcquise(avant) && justesTotal >= Calculs.JUSTES_POUR_ACQUERIR
        if (vientDetreAcquise) acquisesSeance += item.q.id
        if (item.q.id !in premiers) premiers[item.q.id] = juste
        // Une question ratée revient une fois en fin de séance.
        remiseEnFin = !juste && item.q.id !in remises
        if (remiseEnFin) {
            remises += item.q.id
            items.add(Item(item.q, listOf(0, 1, 2).shuffled()))
        }
        val secondes = Calculs.tempsRetenu((System.currentTimeMillis() - debutQuestion) / 1000)
        depot.repondre(item.q.id, juste, secondes)
        valide = true
    }

    fun suivante() {
        if (index >= items.lastIndex) { terminer(); return }
        index++
        valide = false
        horsTemps = false
        choix = if (examen) reponses[index] else null
        debutQuestion = System.currentTimeMillis()
        lancerChronoQuestion()
    }

    fun precedente() {
        if (examen && index > 0) { index--; choix = reponses[index] }
    }

    fun terminer() {
        if (termine) return
        termine = true
        minuterie?.cancel()
        val m = module
        if (examen && m != null) {
            val resultats = items.mapIndexed { i, it -> it.q.id to (reponses[i] == it.bonnePos) }
            justesExamen = resultats.count { it.second }
            val s = serie
            if (partiel && s != null) {
                notesSerie.clear()
                notesSerie.addAll(s.notes() + (justesExamen to items.size))
                sauvegarde = depot.enregistrerPartiel(s, partieIndex, resultats, dureeTotale - restant)
            } else {
                depot.enregistrerExamen(m.code, resultats, dureeTotale - restant)
            }
        }
    }
}

@Composable
fun QuizEcran(
    nav: NavController, mode: String, cle: String, chapitre: Int, chrono: Boolean = false, nb: Int = Calculs.TAILLE_SEANCE,
    difficulte: Difficulte? = null,
) {
    val depot = LocalDepot.current
    val vm = viewModel { QuizVM(depot, mode, cle, chapitre, chrono, nb, difficulte) }
    var aSignaler by remember { mutableStateOf<Question?>(null) }
    var quitter by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    fun fermer() {
        if (vm.examen && !vm.termine) quitter = true else nav.popBackStack()
    }
    BackHandler(enabled = vm.examen && !vm.termine) { quitter = true }

    Ecran {
        val item = vm.courant
        when {
            !vm.pret -> Chargement()
            vm.items.isEmpty() -> SeanceVide(vm) { nav.popBackStack() }
            vm.termine && vm.examen -> ResultatExamenVue(
                vm, onSignaler = { aSignaler = it }, onFin = { nav.popBackStack() },
                onPartielSuivant = {
                    scope.launch {
                        vm.sauvegarde?.join()
                        nav.popBackStack()
                        nav.navigate("quiz/partiel/$cle/0")
                    }
                },
            )
            vm.termine -> BilanVue(vm) { nav.popBackStack() }
            item != null && vm.valide -> CorrectionVue(
                vm, item, ::fermer,
                // Jamais en examen blanc : l'IA ne sert qu'à l'entraînement, après avoir répondu.
                onDemanderIA = if (vm.examen) null else ({ nav.navigate(routeIA("${item.q.enonce}\nBonne réponse : ${item.q.choix[item.q.bonne]}")) }),
            ) { aSignaler = item.q }
            item != null -> QuestionVue(vm, item, ::fermer) { aSignaler = item.q }
        }
    }
    aSignaler?.let { q ->
        DialogueSignalement(q.enonce, onFermer = { aSignaler = null }) { type, commentaire ->
            depot.signaler(q.id, type, commentaire)
            aSignaler = null
        }
    }
    if (quitter) {
        Confirmation(
            "Abandonner l’examen ?", "Tes réponses ne seront pas comptées.", "Abandonner",
            onConfirmer = { quitter = false; nav.popBackStack() }, onAnnuler = { quitter = false },
        )
    }
}

@Composable
private fun SeanceVide(vm: QuizVM, onRetour: () -> Unit) {
    val c = LocalCouleurs.current
    Column(Modifier.fillMaxSize()) {
        EnTete("", vm.titre.ifEmpty { "Séance" }, onRetour)
        Spacer(Modifier.height(8.dp))
        Tuile(Modifier.fillMaxWidth().apparition(1)) {
            if (vm.difficulte != null && !vm.examen) {
                Text("Aucune question « ${vm.difficulte.libelle} » ici", style = T.sousTitre)
                Text("Choisis « Toutes » dans la fenêtre de lancement, ou une autre difficulté.", style = T.corps, color = c.discret)
            } else if (vm.modeErreurs) {
                Text("Aucune erreur à revoir", style = T.sousTitre)
                Text("Ta dernière réponse était juste pour toutes les questions déjà vues.", style = T.corps, color = c.discret)
            } else {
                Text("Aucune question disponible", style = T.sousTitre)
                Text("Les questions de ce module arriveront avec tes cours.", style = T.corps, color = c.discret)
            }
        }
    }
}

@Composable
private fun QuestionVue(vm: QuizVM, item: QuizVM.Item, onFermer: () -> Unit, onSignaler: () -> Unit) {
    val c = LocalCouleurs.current
    val q = item.q
    Column(Modifier.fillMaxSize()) {
        when {
            vm.examen -> EnTete(vm.titre, "Question ${vm.index + 1} sur ${vm.items.size}", onFermer, droite = { Chrono(vm.restant) })
            // Chrono d'entraînement : le compte à rebours prend la case de droite, la position passe dans le petit texte.
            vm.chrono -> EnTete("${q.module} · ${vm.index + 1}/${vm.items.size}", q.chapitre, onFermer, droite = { Chrono(vm.restantQuestion, alerte = vm.restantQuestion <= 10) })
            else -> EnTete(q.module, q.chapitre, onFermer, droite = { Text("${vm.index + 1}/${vm.items.size}", style = T.sousTitre.copy(fontSize = 14.sp)) })
        }
        key(vm.index) {
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(top = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Tuile(
                    Modifier.fillMaxWidth().heightIn(min = 200.dp).apparition(1),
                    padding = PaddingValues(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column {
                        Segments(vm.items.size, vm.index)
                        Row(Modifier.padding(top = 18.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Question ${vm.index + 1}", style = T.petit.copy(fontWeight = FontWeight.Bold), color = c.bleu)
                            Statut(q.fictive, q.verifiee, q.test)
                            PuceDifficulte(q.difficulte)
                        }
                    }
                    Text(q.enonce, style = T.question, modifier = Modifier.padding(top = 14.dp))
                }
                item.ordre.forEachIndexed { pos, origine ->
                    Choix(LETTRES[pos], q.choix[origine], vm.choix == pos, Modifier.apparition(2 + pos)) { vm.selectionner(pos) }
                }
            }
        }
        if (vm.examen) {
            val dernier = vm.index >= vm.items.lastIndex
            BarreBas(
                texte = if (dernier) "Terminer" else "Suivante",
                onClick = vm::suivante,
                onSignaler = onSignaler,
                style = if (dernier) StyleBouton.Inverse else StyleBouton.Bleu,
                icone = if (dernier) null else Icons.AutoMirrored.Rounded.ArrowForward,
                avant = if (vm.index > 0) {
                    {
                        Tuile(
                            Modifier.size(62.dp), rayon = 20.dp, padding = PaddingValues(0.dp),
                            verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally, onClick = vm::precedente,
                        ) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Question précédente") }
                    }
                } else null,
            )
        } else {
            BarreBas("Valider", vm::valider, onSignaler, actif = vm.choix != null)
        }
    }
}

@Composable
private fun Chrono(secondes: Int, alerte: Boolean = false) {
    val c = LocalCouleurs.current
    val couleur = if (alerte) c.ko else c.orange
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Icon(Icons.Rounded.Timer, contentDescription = "Temps restant", tint = couleur, modifier = Modifier.size(17.dp))
        Text(duree(secondes), style = T.sousTitre.copy(fontSize = 14.sp, fontFeatureSettings = "tnum"), color = couleur)
    }
}

@Composable
private fun Choix(lettre: String, texte: String, selection: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val c = LocalCouleurs.current
    val fond by animateColorAsState(if (selection) c.inverse else c.tuile, label = "fondChoix")
    val encre = if (selection) c.surInverse else c.texte
    Tuile(modifier.fillMaxWidth(), fond = fond, bord = !selection, rayon = 20.dp, padding = PaddingValues(horizontal = 16.dp, vertical = 14.dp), onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Box(
                Modifier.size(34.dp).clip(RoundedCornerShape(12.dp)).background(if (selection) c.surInverse.copy(alpha = 0.08f) else c.tuile2),
                contentAlignment = Alignment.Center,
            ) { Text(lettre, style = T.petit.copy(fontSize = 14.sp, fontWeight = FontWeight.ExtraBold), color = encre) }
            Text(texte, style = T.choix, color = encre)
        }
    }
}

@Composable
private fun CorrectionVue(vm: QuizVM, item: QuizVM.Item, onFermer: () -> Unit, onDemanderIA: (() -> Unit)?, onSignaler: () -> Unit) {
    val c = LocalCouleurs.current
    val q = item.q
    val choisi = vm.choix  // nul si le chrono s'est terminé sans réponse
    val juste = choisi != null && choisi == item.bonnePos
    val retour = when {
        juste -> "Elle reviendra ${dansJours(vm.retourJours)}."
        vm.remiseEnFin -> "Elle reviendra à la fin de cette séance, puis demain."
        else -> "Elle reviendra ${dansJours(vm.retourJours)} dans ta révision."
    }
    val titreVerdict = when {
        choisi == null -> "Temps écoulé"
        vm.vientDetreAcquise -> "Question acquise !"
        juste -> "Bonne réponse"
        else -> "Mauvaise réponse"
    }
    // Progression vers « acquise » (5 bonnes réponses au total), tant qu'elle ne l'est pas.
    val acquisition = when {
        vm.vientDetreAcquise -> "${Calculs.JUSTES_POUR_ACQUERIR} bonnes réponses : elle compte dans ton avancement. "
        juste && vm.justesTotal < Calculs.JUSTES_POUR_ACQUERIR -> "${vm.justesTotal} bonne${if (vm.justesTotal > 1) "s" else ""} réponse${if (vm.justesTotal > 1) "s" else ""} sur ${Calculs.JUSTES_POUR_ACQUERIR} pour l’acquérir. "
        else -> ""
    }
    val sousVerdict = when {
        choisi == null -> "Pas de réponse en ${Programme.SECONDES_PAR_QUESTION} s : comptée fausse. $retour"
        vm.horsTemps -> "Validée à la fin des ${Programme.SECONDES_PAR_QUESTION} s. $acquisition$retour"
        else -> "$acquisition$retour"
    }
    Column(Modifier.fillMaxSize()) {
        EnTete(q.module, q.chapitre, onFermer, droite = { Text("${vm.index + 1}/${vm.items.size}", style = T.sousTitre.copy(fontSize = 14.sp)) })
        key(vm.index) {
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(top = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Verdict(juste, titreVerdict, sousVerdict, Modifier.apparition(1))
                if (juste) {
                    TuileReponse(true, "Bonne réponse", LETTRES[item.bonnePos], q.choix[q.bonne], Modifier.fillMaxWidth().apparition(2))
                } else {
                    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TuileReponse(
                            false, "Ta réponse", choisi?.let { LETTRES[it] } ?: "—", choisi?.let { q.choix[item.ordre[it]] } ?: "Aucune réponse",
                            Modifier.weight(1f).fillMaxHeight().apparition(2).secousse(true),
                        )
                        TuileReponse(true, "Bonne réponse", LETTRES[item.bonnePos], q.choix[q.bonne], Modifier.weight(1f).fillMaxHeight().apparition(3))
                    }
                }
                Tuile(Modifier.fillMaxWidth().apparition(4)) {
                    Etiquette("Explication")
                    Text(q.explication, style = T.corps.copy(fontSize = 14.5.sp), color = c.texte2, modifier = Modifier.padding(top = 6.dp))
                }
                SourceTuiles(q, Modifier.apparition(5))
                TuilePreuves(q.preuves, Modifier.apparition(5))
                if (onDemanderIA != null) BoutonIA("Demander à l’IA", Modifier.apparition(6), onDemanderIA)
            }
        }
        BarreBas(
            if (vm.index >= vm.items.lastIndex) "Terminer" else "Suivante", vm::suivante, onSignaler,
            style = StyleBouton.Inverse, icone = Icons.AutoMirrored.Rounded.ArrowForward,
        )
    }
}

@Composable
fun Verdict(juste: Boolean, titre: String, sousTitre: String, modifier: Modifier = Modifier) {
    val c = LocalCouleurs.current
    val couleur = if (juste) c.ok else c.ko
    Tuile(modifier.fillMaxWidth(), fond = if (juste) c.okFond else c.koFond, bord = false) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Box(
                Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(couleur.copy(alpha = 0.18f)),
                contentAlignment = Alignment.Center,
            ) { Icon(if (juste) Icons.Rounded.Check else Icons.Rounded.Close, contentDescription = null, tint = couleur) }
            Column {
                Text(titre, style = T.sousTitre.copy(fontSize = 18.sp))
                Text(sousTitre, style = T.petit.copy(fontSize = 13.sp, fontWeight = FontWeight.Medium), color = c.discret)
            }
        }
    }
}

@Composable
private fun TuileReponse(juste: Boolean, libelle: String, lettre: String, texte: String, modifier: Modifier) {
    val c = LocalCouleurs.current
    val couleur = if (juste) c.ok else c.ko
    Tuile(modifier, fond = if (juste) c.okFond else c.koFond, bord = false) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            Icon(if (juste) Icons.Rounded.CheckCircle else Icons.Rounded.Cancel, contentDescription = null, tint = couleur, modifier = Modifier.size(16.dp))
            Text(libelle, style = T.petit.copy(fontWeight = FontWeight.Bold), color = couleur)
        }
        Text(lettre, style = T.grand.copy(fontSize = 28.sp), modifier = Modifier.padding(top = 8.dp))
        Text(texte, style = T.petit.copy(fontSize = 13.sp, fontWeight = FontWeight.Medium), color = c.texte2)
    }
}

/** Source (fichier PDF) et page du cours, pour vérifier la réponse. */
@Composable
fun SourceTuiles(q: Question, modifier: Modifier = Modifier) {
    val c = LocalCouleurs.current
    Row(modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Tuile(Modifier.weight(1.4f).fillMaxHeight()) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                Icon(Icons.Rounded.Description, contentDescription = null, tint = c.discret, modifier = Modifier.size(16.dp))
                Text("Source", style = T.petit.copy(fontWeight = FontWeight.Bold), color = c.discret)
            }
            Text(q.source.fichier, style = T.choix.copy(fontSize = 14.sp, lineHeight = 18.sp), modifier = Modifier.padding(top = 8.dp))
        }
        Tuile(Modifier.weight(1f).fillMaxHeight()) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                Icon(Icons.Rounded.Bookmark, contentDescription = null, tint = c.discret, modifier = Modifier.size(16.dp))
                Text("Page", style = T.petit.copy(fontWeight = FontWeight.Bold), color = c.discret)
            }
            val plusieurs = q.source.pages.size > 1
            Text(
                q.source.pagesTexte?.let { "p. $it" } ?: "—",
                style = T.grand.copy(fontSize = if (plusieurs) 17.sp else 22.sp, lineHeight = if (plusieurs) 21.sp else 26.sp),
                modifier = Modifier.padding(top = 6.dp),
            )
        }
    }
}

/**
 * « Voir dans le cours » : les phrases exactes du cours qui justifient la réponse, repliées par défaut.
 * Une preuve qui commence par « Schéma » décrit un schéma : elle n'est pas présentée comme une citation.
 */
@Composable
fun TuilePreuves(preuves: List<String>, modifier: Modifier = Modifier) {
    if (preuves.isEmpty()) return
    val c = LocalCouleurs.current
    var ouvert by remember(preuves) { mutableStateOf(false) }
    Tuile(modifier.fillMaxWidth(), onClick = { ouvert = !ouvert }) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(Icons.Rounded.FormatQuote, contentDescription = null, tint = c.bleu)
            Text("Voir dans le cours", style = T.choix.copy(fontSize = 15.sp), modifier = Modifier.weight(1f))
            Icon(if (ouvert) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, contentDescription = null, tint = c.discret)
        }
        if (ouvert) {
            Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                preuves.forEach { p ->
                    val schema = p.trimStart().startsWith("Schéma", ignoreCase = true)
                    Row(Modifier.height(IntrinsicSize.Min)) {
                        Box(Modifier.width(3.dp).fillMaxHeight().clip(RoundedCornerShape(2.dp)).background(if (schema) c.orange else c.bleu))
                        Column(Modifier.padding(start = 10.dp)) {
                            if (schema) Text("Description d’un schéma", style = T.petit.copy(fontSize = 12.sp, fontWeight = FontWeight.Bold), color = c.orange)
                            Text(
                                if (schema) p else "« $p »",
                                style = T.corps.copy(fontSize = 14.5.sp, fontStyle = if (schema) FontStyle.Normal else FontStyle.Italic),
                                color = c.texte2,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BilanVue(vm: QuizVM, onFin: () -> Unit) {
    val c = LocalCouleurs.current
    val total = vm.premiers.size
    val bons = vm.premiers.values.count { it }
    val f = if (total == 0) 0f else bons.toFloat() / total
    val ratees = vm.items.map { it.q }.distinctBy { it.id }.filter { vm.premiers[it.id] == false }
    Column(Modifier.fillMaxSize()) {
        EnTete("Séance terminée", vm.titre, onFin)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Tuile(Modifier.fillMaxWidth().apparition(1), horizontalAlignment = Alignment.CenterHorizontally) {
                Anneau(f, 140.dp, 14.dp, if (f >= Programme.SEUIL) c.ok else c.orange, Modifier.padding(vertical = 8.dp)) {
                    Text(pct(f), style = T.grand)
                }
                Text("$bons sur $total du premier coup", style = T.sousTitre, modifier = Modifier.padding(top = 8.dp))
                Text(
                    if (vm.modeErreurs) "Les questions réussies sortent de « Mes erreurs »." else "Les questions ratées reviendront plus souvent.",
                    style = T.petit.copy(fontSize = 13.sp, fontWeight = FontWeight.Medium), color = c.discret,
                )
                if (vm.acquisesSeance.isNotEmpty()) {
                    val n = vm.acquisesSeance.size
                    Text(
                        "$n question${if (n > 1) "s" else ""} acquise${if (n > 1) "s" else ""} pendant cette séance.",
                        style = T.petit.copy(fontSize = 13.sp, fontWeight = FontWeight.Medium), color = c.ok, modifier = Modifier.padding(top = 4.dp),
                    )
                }
                if (vm.chrono) {
                    Text(
                        if (vm.nbHorsTemps == 0) "Chrono 75 s : aucune question hors temps."
                        else "Chrono 75 s : ${vm.nbHorsTemps} question${if (vm.nbHorsTemps > 1) "s" else ""} hors temps.",
                        style = T.petit.copy(fontSize = 13.sp, fontWeight = FontWeight.Medium),
                        color = if (vm.nbHorsTemps == 0) c.ok else c.orange, modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
            if (ratees.isNotEmpty()) {
                Tuile(Modifier.fillMaxWidth().apparition(2)) {
                    Etiquette("À retravailler", Modifier.padding(bottom = 6.dp))
                    ratees.forEach { q ->
                        Row(Modifier.padding(vertical = 7.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Icon(Icons.Rounded.RemoveCircle, contentDescription = null, tint = c.ko, modifier = Modifier.size(19.dp))
                            Text(q.enonce, style = T.petit.copy(fontSize = 14.sp), maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            Text(q.module, style = T.petit, color = c.discret)
                        }
                    }
                }
            }
        }
        BarreBas("Terminer", onFin, style = StyleBouton.Inverse)
    }
}

@Composable
private fun ResultatExamenVue(vm: QuizVM, onSignaler: (Question) -> Unit, onFin: () -> Unit, onPartielSuivant: () -> Unit) {
    val c = LocalCouleurs.current
    val m = vm.module
    val n = vm.items.size
    val f = vm.justesExamen.toFloat() / n.coerceAtLeast(1)
    val reussi = f >= Programme.SEUIL
    val serie = vm.serie
    // Nombre de questions prévu pour ce partiel (ou pour l'examen complet) à l'examen officiel.
    val prevu = when {
        m == null -> n
        vm.partiel && serie != null -> Programme.taillesPartiels(m.nbQuestionsExamen, serie.nbParties).getOrElse(vm.partieIndex) { n }
        else -> m.nbQuestionsExamen
    }
    val resteDesPartiels = vm.partiel && serie != null && vm.notesSerie.size < serie.nbParties
    Column(Modifier.fillMaxSize()) {
        EnTete(vm.titre, "Résultat", onFin)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Tuile(Modifier.fillMaxWidth().apparition(1)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Anneau(f, 92.dp, 9.dp, if (reussi) c.ok else c.orange) { Text(pct(f), style = T.sousTitre.copy(fontSize = 20.sp)) }
                    Column {
                        Text(
                            when {
                                vm.partiel && reussi -> "Partiel réussi"
                                vm.partiel -> "Partiel non réussi"
                                reussi -> "Examen réussi"
                                else -> "Examen non réussi"
                            },
                            style = T.sousTitre.copy(fontSize = 21.sp),
                        )
                        Text(
                            "${vm.justesExamen} bonne${if (vm.justesExamen > 1) "s" else ""} réponse${if (vm.justesExamen > 1) "s" else ""} sur $n. Il faut 75 % pour réussir.",
                            style = T.petit.copy(fontSize = 13.5.sp, fontWeight = FontWeight.Medium), color = c.discret,
                        )
                    }
                }
            }
            Row(Modifier.fillMaxWidth().apparition(2), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TuileChiffre("Temps utilisé", duree(vm.dureeTotale - vm.restant), Icons.Rounded.Timer, Modifier.weight(1f), sousTexte = "sur ${duree(vm.dureeTotale)}")
                TuileChiffre("Questions", "$n", Icons.Rounded.Description, Modifier.weight(1f), sousTexte = "${Programme.SECONDES_PAR_QUESTION} s chacune")
            }
            if (vm.partiel && serie != null) SeriePartielsTuile(serie.nbParties, vm.notesSerie, Modifier.apparition(3))
            if (n < prevu) {
                Tuile(Modifier.fillMaxWidth().apparition(3), fond = c.orange.copy(alpha = 0.12f), bord = false) {
                    Text(
                        "Banque incomplète : $n question${if (n > 1) "s" else ""} au lieu de $prevu à l’examen officiel. Le temps a été réduit en proportion.",
                        style = T.petit.copy(fontSize = 13.sp, fontWeight = FontWeight.Medium),
                    )
                }
            }
            Text("Corrigé", style = T.sousTitre.copy(fontSize = 15.sp), modifier = Modifier.padding(start = 6.dp, top = 8.dp))
            vm.items.forEachIndexed { i, item -> LigneCorrige(i, item, vm.reponses[i], onSignaler) }
        }
        if (resteDesPartiels && serie != null) {
            Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 12.dp).height(62.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Bouton("Plus tard", onFin, Modifier.weight(1f).fillMaxHeight(), StyleBouton.Tuile)
                Bouton(
                    "Partiel ${vm.notesSerie.size + 1} sur ${serie.nbParties}", onPartielSuivant, Modifier.weight(1.4f).fillMaxHeight(),
                    StyleBouton.Bleu, Icons.AutoMirrored.Rounded.ArrowForward,
                )
            }
        } else {
            BarreBas("Terminer", onFin, style = StyleBouton.Inverse)
        }
    }
}

/** Récapitulatif d'une série de partiels : chaque partiel doit atteindre 75 %, sans moyenne (pt 1.12). */
@Composable
fun SeriePartielsTuile(nbParties: Int, notes: List<Pair<Int, Int>>, modifier: Modifier = Modifier, tailles: List<Int>? = null) {
    val c = LocalCouleurs.current
    val complete = notes.size >= nbParties
    val tousReussis = notes.all { (j, t) -> t > 0 && j.toFloat() / t >= Programme.SEUIL }
    Tuile(modifier.fillMaxWidth()) {
        Etiquette("Série de $nbParties partiels", Modifier.padding(bottom = 4.dp))
        repeat(nbParties) { i ->
            val note = notes.getOrNull(i)
            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                when {
                    note == null -> Icon(Icons.Rounded.Schedule, contentDescription = null, tint = c.discret, modifier = Modifier.size(19.dp))
                    note.first.toFloat() / note.second.coerceAtLeast(1) >= Programme.SEUIL -> Icon(Icons.Rounded.CheckCircle, contentDescription = "Réussi", tint = c.ok, modifier = Modifier.size(19.dp))
                    else -> Icon(Icons.Rounded.Cancel, contentDescription = "Non réussi", tint = c.ko, modifier = Modifier.size(19.dp))
                }
                Text("Partiel ${i + 1}", style = T.choix.copy(fontSize = 14.sp), modifier = Modifier.weight(1f))
                Text(
                    note?.let { "${it.first}/${it.second} · ${pct(it.first.toFloat() / it.second.coerceAtLeast(1))}" }
                        ?: tailles?.getOrNull(i)?.let { "$it questions · à passer" } ?: "à passer",
                    style = T.petit.copy(fontSize = 13.sp), color = if (note == null) c.discret else c.texte,
                )
            }
        }
        Text(
            when {
                complete && tousReussis -> "Module réussi : chaque partiel atteint 75 %."
                complete -> "Module non réussi : chaque partiel doit atteindre 75 %, sans moyenne entre partiels."
                else -> "Chaque partiel doit atteindre 75 %, sans moyenne entre partiels (Part-66, pt 1.12)."
            },
            style = T.petit.copy(fontSize = 12.5.sp, fontWeight = FontWeight.Medium),
            color = if (complete) (if (tousReussis) c.ok else c.ko) else c.discret,
            modifier = Modifier.padding(top = 6.dp),
        )
    }
}

@Composable
private fun LigneCorrige(i: Int, item: QuizVM.Item, reponse: Int?, onSignaler: (Question) -> Unit) {
    val c = LocalCouleurs.current
    val q = item.q
    val juste = reponse == item.bonnePos
    var ouvert by remember { mutableStateOf(false) }
    Tuile(Modifier.fillMaxWidth(), rayon = 18.dp, padding = PaddingValues(14.dp), onClick = { ouvert = !ouvert }) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(if (juste) Icons.Rounded.CheckCircle else Icons.Rounded.Cancel, contentDescription = if (juste) "Juste" else "Faux", tint = if (juste) c.ok else c.ko)
            Text("${i + 1}. ${q.enonce}", style = T.petit.copy(fontSize = 14.sp), maxLines = if (ouvert) 10 else 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Icon(if (ouvert) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, contentDescription = null, tint = c.discret)
        }
        if (ouvert) {
            Column(Modifier.padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    "Ta réponse : " + (reponse?.let { "${LETTRES[it]} · ${q.choix[item.ordre[it]]}" } ?: "aucune"),
                    style = T.petit.copy(fontSize = 13.5.sp), color = if (juste) c.ok else c.ko,
                )
                Text("Bonne réponse : ${LETTRES[item.bonnePos]} · ${q.choix[q.bonne]}", style = T.petit.copy(fontSize = 13.5.sp), color = c.ok)
                Text(q.explication, style = T.corps.copy(fontSize = 14.sp), color = c.texte2)
                Text(
                    q.source.complete,
                    style = T.petit.copy(fontWeight = FontWeight.Medium), color = c.discret,
                )
                TextButton(onClick = { onSignaler(q) }, contentPadding = PaddingValues(0.dp)) {
                    Text("Signaler une erreur", color = c.orange, style = T.petit.copy(fontSize = 13.sp))
                }
            }
        }
    }
}
