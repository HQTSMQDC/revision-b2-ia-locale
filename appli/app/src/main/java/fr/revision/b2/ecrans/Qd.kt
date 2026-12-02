package fr.revision.b2.ecrans

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.EventRepeat
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.HourglassTop
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RemoveCircle
import androidx.compose.material.icons.rounded.Report
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import fr.revision.b2.routeIA
import fr.revision.b2.donnees.Calculs
import fr.revision.b2.donnees.Depot
import fr.revision.b2.donnees.Programme
import fr.revision.b2.donnees.SujetQD
import fr.revision.b2.ui.*
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Liste des sujets M7 QD et accès à l'examen blanc (2 sujets de 20 min). */
@Composable
fun QdListeEcran(nav: NavController) {
    val c = LocalCouleurs.current
    val depot = LocalDepot.current
    val banque by depot.banque.collectAsStateWithLifecycle()
    val suivis by depot.suivis.collectAsStateWithLifecycle()
    val tentatives by depot.tentativesQD.collectAsStateWithLifecycle()
    val b = banque
    Ecran {
        if (b == null) Chargement() else Column(Modifier.fillMaxSize()) {
            EnTete("M7 QD", "Questions à développement", { nav.popBackStack() }, Icons.AutoMirrored.Rounded.ArrowBack, droite = {
                Text("${b.sujetsQD.size}", style = T.sousTitre.copy(fontSize = 14.sp))
            })
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(top = 8.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Tuile(Modifier.fillMaxWidth().apparition(1)) {
                    Text(
                        "À l’examen : ${Programme.SUJETS_QD_EXAMEN} sujets de ${Programme.MINUTES_PAR_SUJET_QD} min. Un sujet est réussi avec 75 % des points clés et aucune erreur importante.",
                        style = T.corps.copy(fontSize = 14.sp), color = c.texte2,
                    )
                }
                Tuile(
                    Modifier.fillMaxWidth().apparition(2), fond = c.inverse, bord = false,
                    onClick = if (b.sujetsQD.isNotEmpty()) ({ nav.navigate("qdsujet/examen") }) else null,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Examen blanc M7 QD", style = T.sousTitre, color = c.surInverse)
                            Text("${Programme.SUJETS_QD_EXAMEN} sujets tirés au hasard · 2 × ${Programme.MINUTES_PAR_SUJET_QD} min", style = T.petit.copy(fontSize = 12.5.sp, fontWeight = FontWeight.Medium), color = c.surInverse.copy(alpha = 0.6f))
                        }
                        Icon(Icons.Rounded.Timer, contentDescription = null, tint = c.surInverse)
                    }
                }
                Text("Sujets", style = T.sousTitre.copy(fontSize = 15.sp), modifier = Modifier.padding(start = 6.dp, top = 8.dp).apparition(3))
                b.sujetsQD.forEachIndexed { i, s ->
                    val dernier = tentatives.firstOrNull { it.sujetId == s.id }
                    val du = Calculs.estDue(suivis[s.id], Calculs.aujourdhui())
                    Tuile(Modifier.fillMaxWidth().apparition(4 + i), rayon = 18.dp, onClick = { nav.navigate("qdsujet/${s.id}") }) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Statut(s.fictive, s.verifiee, s.test)
                                    PuceDifficulte(s.difficulte)
                                    if (du) Puce("À revoir", couleur = c.bleu, fond = c.bleu.copy(alpha = 0.14f))
                                }
                                Text(s.sujet, style = T.choix.copy(fontSize = 15.sp), maxLines = 3, overflow = TextOverflow.Ellipsis)
                                Text(
                                    dernier?.let { "Dernier essai : ${pct(it.coches.toFloat() / it.total.coerceAtLeast(1))} des points clés" } ?: "Jamais traité",
                                    style = T.petit.copy(fontWeight = FontWeight.Medium), color = c.discret,
                                )
                            }
                            Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = c.discret)
                        }
                    }
                }
            }
        }
    }
}

class QdVM(private val depot: Depot, id: String) : ViewModel() {
    enum class Phase { SUJET, CORRECTION, RESULTAT }

    val examen = id == "examen"
    var pret by mutableStateOf(false); private set
    val sujets = mutableStateListOf<SujetQD>()
    var index by mutableIntStateOf(0); private set
    var phase by mutableStateOf(Phase.SUJET); private set
    var notes by mutableStateOf("")
    var restant by mutableIntStateOf(DUREE); private set
    var enPause by mutableStateOf(false); private set
    var tempsEcoule by mutableStateOf(false); private set
    val coches = mutableStateListOf<Boolean>()
    var erreur by mutableStateOf(false)
    var retourJours by mutableIntStateOf(0); private set
    private var chrono: Job? = null

    init {
        viewModelScope.launch {
            val b = depot.banque.filterNotNull().first()
            sujets.addAll(if (examen) b.sujetsQD.shuffled().take(Programme.SUJETS_QD_EXAMEN) else listOfNotNull(b.sujet(id)))
            preparer()
            pret = true
        }
    }

    val sujet: SujetQD? get() = sujets.getOrNull(index)
    val dureeUtilisee: Int get() = DUREE - restant
    val score: Float get() = if (coches.isEmpty()) 0f else coches.count { it }.toFloat() / coches.size
    val valide: Boolean get() = score >= Programme.SEUIL && !erreur

    private fun preparer() {
        val s = sujet ?: return
        phase = Phase.SUJET
        notes = ""
        restant = DUREE
        enPause = false
        tempsEcoule = false
        erreur = false
        coches.clear()
        coches.addAll(List(s.pointsCles.size) { false })
        chrono?.cancel()
        chrono = viewModelScope.launch {
            while (restant > 0) {
                delay(1000)
                if (!enPause) restant--
            }
            tempsEcoule = true
            if (phase == Phase.SUJET) phase = Phase.CORRECTION
        }
    }

    fun pause() { if (!examen) enPause = !enPause }

    fun voirCorrection() {
        chrono?.cancel()
        phase = Phase.CORRECTION
    }

    fun cocher(i: Int) { coches[i] = !coches[i] }

    fun validerCorrection() {
        val s = sujet ?: return
        retourJours = Calculs.joursAvantRetour(depot.suivis.value[s.id], valide)
        depot.enregistrerQD(s.id, coches.count { it }, coches.size, erreur, dureeUtilisee, valide)
        phase = Phase.RESULTAT
    }

    /** Passe au sujet suivant (examen). Renvoie false s'il n'y en a plus. */
    fun suivant(): Boolean {
        if (index >= sujets.lastIndex) return false
        index++
        preparer()
        return true
    }

    companion object {
        const val DUREE = Programme.MINUTES_PAR_SUJET_QD * 60
    }
}

@Composable
fun QdEcran(nav: NavController, id: String) {
    val depot = LocalDepot.current
    val vm = viewModel { QdVM(depot, id) }
    var signaler by remember { mutableStateOf(false) }
    var quitter by remember { mutableStateOf(false) }
    val enCours = vm.phase != QdVM.Phase.RESULTAT || vm.index < vm.sujets.lastIndex
    fun fermer() {
        if (vm.examen && enCours) quitter = true else nav.popBackStack()
    }
    BackHandler(enabled = vm.examen && enCours) { quitter = true }

    Ecran {
        val s = vm.sujet
        when {
            !vm.pret -> Chargement()
            s == null -> Column {
                EnTete("M7 QD", "Aucun sujet", { nav.popBackStack() })
                Spacer(Modifier.height(8.dp))
                Tuile(Modifier.fillMaxWidth()) { Text("Pas encore de sujet M7 QD.", style = T.sousTitre) }
            }
            vm.phase == QdVM.Phase.SUJET -> SujetVue(vm, s, ::fermer) { signaler = true }
            vm.phase == QdVM.Phase.CORRECTION -> CorrectionQdVue(
                vm, s, ::fermer,
                // Pas en examen blanc (un 2e sujet peut suivre) : seulement à l'entraînement.
                onCorrigerIA = if (vm.examen) null else ({ nav.navigate(routeIA(s.sujet, vm.notes)) }),
            ) { signaler = true }
            else -> ResultatQdVue(vm, s, ::fermer, onSignaler = { signaler = true }) { if (!vm.suivant()) nav.popBackStack() }
        }
    }
    val s = vm.sujet
    if (signaler && s != null) {
        DialogueSignalement(s.sujet, onFermer = { signaler = false }) { type, commentaire ->
            depot.signaler(s.id, type, commentaire)
            signaler = false
        }
    }
    if (quitter) {
        Confirmation(
            "Abandonner l’examen ?", "Le sujet en cours ne sera pas compté.", "Abandonner",
            onConfirmer = { quitter = false; nav.popBackStack() }, onAnnuler = { quitter = false },
        )
    }
}

@Composable
private fun ChronoOrange(texte: String) {
    val c = LocalCouleurs.current
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Icon(Icons.Rounded.Timer, contentDescription = null, tint = c.orange, modifier = Modifier.size(17.dp))
        Text(texte, style = T.sousTitre.copy(fontSize = 14.sp, fontFeatureSettings = "tnum"), color = c.orange)
    }
}

@Composable
private fun SujetVue(vm: QdVM, s: SujetQD, onFermer: () -> Unit, onSignaler: () -> Unit) {
    val c = LocalCouleurs.current
    Column(Modifier.fillMaxSize()) {
        EnTete(if (vm.examen) "M7 QD · Examen blanc" else "M7 QD · Entraînement", "Sujet ${vm.index + 1} sur ${vm.sujets.size}", onFermer, droite = {
            ChronoOrange(duree(QdVM.DUREE))
        })
        key(vm.index) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Tuile(Modifier.fillMaxWidth().apparition(1)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        Anneau(vm.restant.toFloat() / QdVM.DUREE, 76.dp, 8.dp, c.orange) {
                            Icon(Icons.Rounded.HourglassTop, contentDescription = null, tint = c.orange)
                        }
                        Column(Modifier.weight(1f)) {
                            Text(duree(vm.restant), style = T.grand.copy(fontSize = 40.sp, lineHeight = 42.sp, fontFeatureSettings = "tnum"))
                            Text(
                                if (vm.enPause) "En pause" else "restantes sur ${duree(QdVM.DUREE)}",
                                style = T.petit.copy(fontSize = 13.sp, fontWeight = FontWeight.Medium), color = c.discret,
                            )
                        }
                        if (!vm.examen) {
                            Box(
                                Modifier.size(46.dp).clip(RoundedCornerShape(16.dp)).background(c.tuile2).clickable { vm.pause() },
                                contentAlignment = Alignment.Center,
                            ) { Icon(if (vm.enPause) Icons.Rounded.PlayArrow else Icons.Rounded.Pause, contentDescription = if (vm.enPause) "Reprendre" else "Pause") }
                        }
                    }
                }
                Tuile(Modifier.fillMaxWidth().apparition(2)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Sujet", style = T.petit.copy(fontWeight = FontWeight.Bold), color = c.orange, modifier = Modifier.weight(1f))
                        Statut(s.fictive, s.verifiee, s.test)
                        PuceDifficulte(s.difficulte)
                    }
                    Text(s.sujet, style = T.question.copy(fontSize = 21.sp, lineHeight = 26.sp), modifier = Modifier.padding(top = 10.dp))
                }
                Tuile(Modifier.fillMaxWidth().heightIn(min = 230.dp).apparition(3)) {
                    Text("Ta réponse (facultatif : tu peux aussi juste réfléchir)", style = T.petit, color = c.discret)
                    BasicTextField(
                        value = vm.notes,
                        onValueChange = { vm.notes = it },
                        textStyle = T.corps.copy(color = c.texte2),
                        cursorBrush = SolidColor(c.bleu),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 180.dp).padding(top = 8.dp),
                        decorationBox = { champ ->
                            Box {
                                if (vm.notes.isEmpty()) Text("Rédige ici les idées clés de ta réponse…", style = T.corps, color = c.discret)
                                champ()
                            }
                        },
                    )
                }
            }
        }
        BarreBas("Voir la réponse modèle", vm::voirCorrection, onSignaler)
    }
}

@Composable
private fun CorrectionQdVue(vm: QdVM, s: SujetQD, onFermer: () -> Unit, onCorrigerIA: (() -> Unit)?, onSignaler: () -> Unit) {
    val c = LocalCouleurs.current
    var modeleOuvert by remember(vm.index) { mutableStateOf(false) }
    var notesOuvertes by remember(vm.index) { mutableStateOf(false) }
    val k = vm.coches.count { it }
    val atteint = vm.score >= Programme.SEUIL
    Column(Modifier.fillMaxSize()) {
        EnTete("M7 QD · Sujet ${vm.index + 1} sur ${vm.sujets.size}", "Auto-correction", onFermer, droite = { ChronoOrange(duree(vm.dureeUtilisee)) })
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (vm.tempsEcoule) {
                Tuile(Modifier.fillMaxWidth(), fond = c.orange.copy(alpha = 0.12f), bord = false) {
                    Text("Temps écoulé. Compare maintenant ta réponse à la réponse modèle.", style = T.petit.copy(fontSize = 13.sp, fontWeight = FontWeight.Medium))
                }
            }
            Tuile(Modifier.fillMaxWidth().apparition(1), padding = PaddingValues(horizontal = 16.dp, vertical = 14.dp)) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text("$k", style = T.grand.copy(fontSize = 26.sp))
                    Text(" / ${vm.coches.size} points clés", style = T.petit.copy(fontSize = 15.sp), color = c.discret, modifier = Modifier.weight(1f).padding(bottom = 4.dp))
                    Text(pct(vm.score), style = T.grand.copy(fontSize = 26.sp), color = if (atteint) c.ok else c.orange)
                }
                JaugeObjectif(vm.score, if (atteint) c.ok else c.orange)
                Row {
                    Text("Coche les points présents dans ta réponse", style = T.petit.copy(fontWeight = FontWeight.Medium), color = c.discret, modifier = Modifier.weight(1f))
                    Text("Objectif 75 %", style = T.petit.copy(fontWeight = FontWeight.Medium), color = c.discret)
                }
            }
            Repliable("Réponse modèle", s.reponseModele, modeleOuvert, Modifier.apparition(2)) { modeleOuvert = !modeleOuvert }
            Text(
                "Source : ${s.source.complete}",
                style = T.petit.copy(fontSize = 12.5.sp, fontWeight = FontWeight.Medium), color = c.discret,
                modifier = Modifier.padding(horizontal = 6.dp).apparition(2),
            )
            TuilePreuves(s.preuves, Modifier.apparition(2))
            if (vm.notes.isNotBlank()) Repliable("Ta réponse", vm.notes, notesOuvertes, Modifier.apparition(2)) { notesOuvertes = !notesOuvertes }
            if (onCorrigerIA != null) BoutonIA("Corriger ma réponse avec l’IA", Modifier.apparition(2), onCorrigerIA)
            Text("Points clés de la réponse modèle", style = T.petit.copy(fontSize = 13.sp), color = c.discret, modifier = Modifier.padding(start = 6.dp, top = 6.dp).apparition(3))
            s.pointsCles.forEachIndexed { i, p ->
                val coche = vm.coches.getOrElse(i) { false }
                Tuile(Modifier.fillMaxWidth().apparition(4 + i), rayon = 16.dp, padding = PaddingValues(horizontal = 14.dp, vertical = 12.dp), onClick = { vm.cocher(i) }) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        CaseACocher(coche)
                        Text(p.texte, style = T.choix.copy(fontSize = 14.sp, lineHeight = 19.sp), modifier = Modifier.weight(1f))
                        p.page?.let { Text("p. $it", style = T.petit, color = c.discret) }
                    }
                }
            }
            Tuile(Modifier.fillMaxWidth().apparition(10), rayon = 16.dp, padding = PaddingValues(horizontal = 14.dp, vertical = 8.dp), onClick = { vm.erreur = !vm.erreur }) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Icon(Icons.Rounded.Report, contentDescription = null, tint = if (vm.erreur) c.ko else c.discret)
                    Text("Erreur importante sur un point clé ?", style = T.choix.copy(fontSize = 14.sp), modifier = Modifier.weight(1f))
                    Switch(
                        checked = vm.erreur,
                        onCheckedChange = { vm.erreur = it },
                        colors = SwitchDefaults.colors(
                            checkedTrackColor = c.ko, checkedThumbColor = Color.White,
                            uncheckedTrackColor = c.tuile2, uncheckedThumbColor = c.discret, uncheckedBorderColor = c.segment,
                        ),
                    )
                }
            }
            Text(
                "Selon la Part-66 (Appendix II), une erreur importante sur un point clé fait échouer le sujet, même avec 75 % des points.",
                style = T.petit.copy(fontWeight = FontWeight.Medium), color = c.discret, modifier = Modifier.padding(horizontal = 6.dp),
            )
        }
        BarreBas("Valider l’auto-correction", vm::validerCorrection, onSignaler, style = StyleBouton.Inverse)
    }
}

@Composable
private fun JaugeObjectif(score: Float, couleur: Color) {
    val c = LocalCouleurs.current
    BoxWithConstraints(Modifier.fillMaxWidth().padding(vertical = 10.dp).height(16.dp), contentAlignment = Alignment.CenterStart) {
        Barre(score, couleur, Modifier.fillMaxWidth(), hauteur = 8.dp)
        Box(Modifier.offset(x = maxWidth * Programme.SEUIL - 1.dp).width(2.dp).fillMaxHeight().clip(CircleShape).background(c.texte))
    }
}

@Composable
private fun CaseACocher(coche: Boolean) {
    val c = LocalCouleurs.current
    val forme = RoundedCornerShape(9.dp)
    Box(
        Modifier.size(26.dp).clip(forme).background(if (coche) c.bleu else Color.Transparent)
            .border(2.dp, if (coche) c.bleu else c.segment, forme),
        contentAlignment = Alignment.Center,
    ) { if (coche) Icon(Icons.Rounded.Check, contentDescription = "Coché", tint = Color.White, modifier = Modifier.size(19.dp)) }
}

@Composable
private fun Repliable(titre: String, texte: String, ouvert: Boolean, modifier: Modifier, onBascule: () -> Unit) {
    val c = LocalCouleurs.current
    Tuile(modifier.fillMaxWidth(), padding = PaddingValues(horizontal = 16.dp, vertical = 14.dp), onClick = onBascule) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Etiquette(titre, Modifier.weight(1f))
            Text(if (ouvert) "Réduire" else "Tout lire", style = T.petit, color = c.bleu)
            Icon(if (ouvert) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, contentDescription = null, tint = c.bleu)
        }
        Text(
            texte, style = T.corps.copy(fontSize = 14.sp, lineHeight = 20.sp), color = c.texte2,
            maxLines = if (ouvert) Int.MAX_VALUE else 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp),
        )
    }
}

@Composable
private fun ResultatQdVue(vm: QdVM, s: SujetQD, onFermer: () -> Unit, onSignaler: () -> Unit, onSuivant: () -> Unit) {
    val c = LocalCouleurs.current
    val k = vm.coches.count { it }
    val n = vm.coches.size
    val manques = s.pointsCles.filterIndexed { i, _ -> !vm.coches.getOrElse(i) { false } }
    val explication = when {
        vm.valide -> "$k points clés sur $n, sans erreur importante."
        vm.erreur -> "Erreur importante déclarée : le sujet n’est pas validé, même avec ${pct(vm.score)} des points clés."
        else -> "$k points clés sur $n. Il en faut 75 % et aucune erreur importante."
    }
    Column(Modifier.fillMaxSize()) {
        EnTete("M7 QD · Sujet ${vm.index + 1} sur ${vm.sujets.size}", "Résultat", onFermer, droite = {
            Text("${vm.index + 1}/${vm.sujets.size}", style = T.sousTitre.copy(fontSize = 14.sp))
        })
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Tuile(Modifier.fillMaxWidth().apparition(1)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Anneau(vm.score, 92.dp, 9.dp, if (vm.valide) c.ok else c.orange) { Text(pct(vm.score), style = T.sousTitre.copy(fontSize = 20.sp)) }
                    Column {
                        Text(if (vm.valide) "Sujet validé" else "Sujet non validé", style = T.sousTitre.copy(fontSize = 21.sp))
                        Text(explication, style = T.petit.copy(fontSize = 13.5.sp, fontWeight = FontWeight.Medium), color = c.discret)
                    }
                }
            }
            Row(Modifier.fillMaxWidth().apparition(2), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TuileChiffre("Temps", "${(vm.dureeUtilisee + 30) / 60} min", Icons.Rounded.Timer, Modifier.weight(1f), sousTexte = "sur ${Programme.MINUTES_PAR_SUJET_QD} min")
                TuileChiffre("Erreur importante", if (vm.erreur) "Oui" else "Non", Icons.Rounded.Report, Modifier.weight(1f), sousTexte = "déclarée par toi")
            }
            Tuile(Modifier.fillMaxWidth().apparition(3)) {
                if (manques.isEmpty()) {
                    Text("Tous les points clés sont présents.", style = T.choix.copy(fontSize = 14.sp))
                } else {
                    Etiquette("Points manqués", Modifier.padding(bottom = 4.dp))
                    manques.forEach { p ->
                        Row(Modifier.padding(vertical = 7.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Icon(Icons.Rounded.RemoveCircle, contentDescription = null, tint = c.ko, modifier = Modifier.size(19.dp))
                            Text(p.texte, style = T.choix.copy(fontSize = 14.sp, lineHeight = 19.sp), modifier = Modifier.weight(1f))
                            p.page?.let { Text("p. $it", style = T.petit, color = c.discret) }
                        }
                    }
                }
            }
            Tuile(Modifier.fillMaxWidth().apparition(4)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Icon(Icons.Rounded.EventRepeat, contentDescription = null, tint = c.bleu)
                    Text("Ce sujet reviendra ${dansJours(vm.retourJours)}.", style = T.choix.copy(fontSize = 14.sp))
                }
            }
        }
        val dernier = vm.index >= vm.sujets.lastIndex
        BarreBas(
            if (dernier) "Terminer" else "Sujet ${vm.index + 2} sur ${vm.sujets.size}", onSuivant, onSignaler,
            style = StyleBouton.Inverse, icone = if (dernier) null else Icons.AutoMirrored.Rounded.ArrowForward,
        )
    }
}
