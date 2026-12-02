package fr.revision.b2.ecrans

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import fr.revision.b2.ia.ClientIA
import fr.revision.b2.ia.ClientIA.Evenement
import fr.revision.b2.ui.*
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** Au-delà de ce délai sans le moindre mot, le modèle est sans doute en train de se recharger sur le portable. */
private const val SECONDES_AVANT_REVEIL = 10

/**
 * Une question à l'IA de révision, ou (mode `correction`) une réponse rédigée à faire corriger :
 * envoi, réponse au fil de l'eau, sources, annulation.
 * Quitter l'écran détruit ce ViewModel, ce qui annule la question en cours (connexion coupée).
 */
class IaVM(
    private val adresse: () -> String,
    questionInitiale: String,
    reponseInitiale: String?,
) : ViewModel() {
    enum class Phase { Pret, EnCours, Fini, Annule, Erreur }

    var question by mutableStateOf(questionInitiale.take(ClientIA.MAX_CARACTERES))

    /** Mode « Faire corriger ma réponse » : la réponse rédigée est envoyée avec la question. */
    var correction by mutableStateOf(reponseInitiale != null)
    var reponseEleve by mutableStateOf(reponseInitiale.orEmpty().take(ClientIA.MAX_CARACTERES))

    /** Ce qui a été envoyé (pour titrer le résultat même si l'on change de mode ensuite). */
    var resultatCorrection by mutableStateOf(false); private set
    var phase by mutableStateOf(Phase.Pret); private set
    var secondes by mutableIntStateOf(0); private set
    var texte by mutableStateOf(""); private set
    val extraits = mutableStateListOf<ClientIA.Extrait>()
    var erreur by mutableStateOf<Evenement.Echec?>(null); private set
    var duree by mutableStateOf<Double?>(null); private set
    private var tache: Job? = null

    val enCours: Boolean get() = phase == Phase.EnCours

    val pretAEnvoyer: Boolean get() = question.isNotBlank() && (!correction || reponseEleve.isNotBlank())

    fun envoyer() {
        if (!pretAEnvoyer || enCours) return
        val q = question.trim()
        val r = if (correction) reponseEleve.trim() else null
        resultatCorrection = correction
        texte = ""
        extraits.clear()
        erreur = null
        duree = null
        secondes = 0
        phase = Phase.EnCours
        tache = viewModelScope.launch {
            val chrono = launch { while (true) { delay(1000); secondes++ } }
            try {
                ClientIA.question(adresse(), q, r).collect { e ->
                    when (e) {
                        is Evenement.Extraits -> e.liste.forEach { x -> if (extraits.none { it.fichier == x.fichier && it.page == x.page }) extraits += x }
                        is Evenement.Texte -> texte += e.morceau
                        is Evenement.Fin -> {
                            if (e.reponse.isNotBlank()) texte = e.reponse
                            duree = e.dureeS
                            phase = Phase.Fini
                        }
                        is Evenement.Echec -> {
                            erreur = e
                            phase = Phase.Erreur
                        }
                    }
                }
                if (phase == Phase.EnCours) phase = Phase.Fini
            } finally {
                chrono.cancel()
            }
        }
    }

    fun annuler() {
        if (!enCours) return
        tache?.cancel()
        tache = null
        phase = Phase.Annule
    }
}

@Composable
fun DemanderEcran(nav: NavController, questionInitiale: String, reponseInitiale: String?) {
    val c = LocalCouleurs.current
    val reglages = LocalReglages.current
    val vm = viewModel { IaVM({ reglages.adresseIA.value }, questionInitiale, reponseInitiale) }
    val clavier = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current

    Ecran {
        Column(Modifier.fillMaxSize()) {
            EnTete(
                "IA de révision", if (vm.correction) "Faire corriger ma réponse" else "Demander au cours",
                { nav.popBackStack() }, Icons.AutoMirrored.Rounded.ArrowBack,
            )
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(top = 8.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ChoixMode(vm.correction, actif = !vm.enCours) { vm.correction = it }
                Tuile(Modifier.fillMaxWidth()) {
                    Etiquette(if (vm.correction) "La question ou le sujet" else "Ta question", Modifier.padding(bottom = 8.dp))
                    ChampTexte(
                        vm.question,
                        if (vm.correction) "Ex. : Décris la structure d’un mot ARINC 429." else "Ex. : Quels sont les champs d’un mot ARINC 429 ?",
                        actif = !vm.enCours, lignesMin = if (vm.correction) 2 else 3,
                    ) { vm.question = it }
                    if (vm.correction) {
                        Etiquette("Ta réponse rédigée", Modifier.padding(top = 14.dp, bottom = 8.dp))
                        ChampTexte(vm.reponseEleve, "Écris ta réponse comme à l’examen…", actif = !vm.enCours, lignesMin = 6) { vm.reponseEleve = it }
                    }
                }
                if (vm.phase == IaVM.Phase.Pret) {
                    Text(
                        if (vm.correction) {
                            "L’IA compare ta réponse à tes cours : points justes, erreurs, points manquants, puis un bilan. " +
                                "Une longue correction peut prendre 1 à 2 minutes."
                        } else {
                            "L’IA de ton portable répond uniquement à partir de tes cours, en citant le fichier et la page. Si l’info n’y est pas, elle te le dit."
                        },
                        style = T.petit.copy(fontSize = 13.sp, fontWeight = FontWeight.Medium), color = c.discret, modifier = Modifier.padding(horizontal = 6.dp),
                    )
                }
                if (vm.enCours) Attente(vm)
                if (vm.phase == IaVM.Phase.Annule) {
                    Text(if (vm.resultatCorrection) "Correction annulée." else "Question annulée.", style = T.petit.copy(fontSize = 13.sp, fontWeight = FontWeight.Medium), color = c.discret, modifier = Modifier.padding(horizontal = 6.dp))
                }
                vm.erreur?.let { TuileErreurIA(it.message, it.detail) }
                // Citations retirées du texte (l'IA cite chaque phrase) : regroupées une seule fois sous la réponse.
                val (texteAffiche, pages) = remember(vm.texte, vm.enCours) { separerCitations(vm.texte, vm.enCours) }
                if (texteAffiche.isNotBlank()) {
                    Tuile(Modifier.fillMaxWidth()) {
                        Etiquette(if (vm.resultatCorrection) "Correction" else "Réponse", Modifier.padding(bottom = 8.dp))
                        SelectionContainer { TexteMarkdown(texteAffiche) }
                        if (!vm.enCours && pages.isNotEmpty()) PagesCitees(pages)
                        vm.duree?.let {
                            Text((if (vm.resultatCorrection) "Correction en " else "Réponse en ") + "${it.roundToInt()} s", style = T.petit.copy(fontSize = 12.sp, fontWeight = FontWeight.Medium), color = c.discret, modifier = Modifier.padding(top = 10.dp))
                        }
                    }
                }
            }
            BarreBas(
                if (vm.enCours) "Annuler" else "Envoyer",
                onClick = {
                    if (vm.enCours) {
                        vm.annuler()
                    } else {
                        clavier?.hide()
                        focus.clearFocus()
                        vm.envoyer()
                    }
                },
                style = if (vm.enCours) StyleBouton.Tuile else StyleBouton.Bleu,
                icone = if (vm.enCours) Icons.Rounded.Close else Icons.AutoMirrored.Rounded.Send,
                actif = vm.enCours || vm.pretAEnvoyer,
            )
        }
    }
}

/** Bouton d'accès à l'IA de révision depuis un autre écran (question ou correction déjà remplie). */
@Composable
fun BoutonIA(texte: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Bouton(texte, onClick, modifier.fillMaxWidth().height(52.dp), StyleBouton.Tuile, Icons.Rounded.AutoAwesome)
}

/** Choix entre poser une question et faire corriger une réponse rédigée. */
@Composable
private fun ChoixMode(correction: Boolean, actif: Boolean, onChoix: (Boolean) -> Unit) {
    val c = LocalCouleurs.current
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(c.tuile).padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        listOf(false to "Poser une question", true to "Corriger ma réponse").forEach { (mode, libelle) ->
            val choisi = mode == correction
            Box(
                Modifier.weight(1f).height(42.dp).clip(RoundedCornerShape(12.dp))
                    .background(if (choisi) c.inverse else Color.Transparent)
                    .clickable(enabled = actif && !choisi) { onChoix(mode) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    libelle, style = T.choix.copy(fontSize = 14.sp), maxLines = 1,
                    color = when {
                        choisi -> c.surInverse
                        actif -> c.texte
                        else -> c.discret
                    },
                )
            }
        }
    }
}

/** Champ de saisie sur plusieurs lignes, limité à la taille acceptée par le serveur (compteur affiché près de la limite). */
@Composable
fun ChampTexte(valeur: String, indication: String, actif: Boolean = true, lignesMin: Int = 3, onChange: (String) -> Unit) {
    val c = LocalCouleurs.current
    BasicTextField(
        value = valeur,
        onValueChange = { onChange(it.take(ClientIA.MAX_CARACTERES)) },
        enabled = actif,
        minLines = lignesMin,
        textStyle = T.corps.copy(color = if (actif) c.texte else c.discret),
        cursorBrush = SolidColor(c.bleu),
        modifier = Modifier.fillMaxWidth(),
        decorationBox = { champ ->
            Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(c.tuile2).padding(horizontal = 14.dp, vertical = 12.dp)) {
                if (valeur.isEmpty()) Text(indication, style = T.corps, color = c.discret)
                champ()
            }
        },
    )
    if (valeur.length > ClientIA.MAX_CARACTERES - 500) {
        Text(
            "${valeur.length} / ${ClientIA.MAX_CARACTERES} caractères",
            style = T.petit.copy(fontSize = 12.sp, fontWeight = FontWeight.Medium),
            color = if (valeur.length >= ClientIA.MAX_CARACTERES) c.orange else c.discret,
            modifier = Modifier.padding(top = 6.dp),
        )
    }
}

/** Message d'attente : recherche dans les cours, puis réveil du modèle si rien n'arrive, puis rédaction. */
@Composable
private fun Attente(vm: IaVM) {
    val c = LocalCouleurs.current
    val message = when {
        vm.texte.isNotEmpty() && vm.resultatCorrection -> "L’IA corrige ta réponse…"
        vm.texte.isNotEmpty() -> "L’IA rédige la réponse…"
        vm.secondes >= SECONDES_AVANT_REVEIL -> "Le modèle se réveille… (jusqu’à 40 s)"
        vm.extraits.isNotEmpty() -> "Extraits trouvés, rédaction de la réponse…"
        else -> "Recherche dans les cours…"
    }
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(c.bleu.copy(alpha = 0.10f)).padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        CircularProgressIndicator(Modifier.size(18.dp), color = c.bleu, strokeWidth = 2.dp)
        Text(message, style = T.choix.copy(fontSize = 14.sp), modifier = Modifier.weight(1f))
        Text("${vm.secondes} s", style = T.petit.copy(fontSize = 13.sp, fontWeight = FontWeight.Medium), color = c.discret)
    }
}

@Composable
fun TuileErreurIA(message: String, detail: String?) {
    val c = LocalCouleurs.current
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(c.ko.copy(alpha = 0.12f)).padding(12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(Icons.Rounded.CloudOff, contentDescription = null, tint = c.ko, modifier = Modifier.size(20.dp))
        Column(Modifier.weight(1f)) {
            Text(message, style = T.choix.copy(fontSize = 14.sp), color = c.texte)
            if (!detail.isNullOrBlank()) {
                Text(detail, style = T.petit.copy(fontSize = 12.5.sp, fontWeight = FontWeight.Medium), color = c.discret, modifier = Modifier.padding(top = 2.dp))
            }
        }
    }
}

/** Pages réellement citées dans la réponse, une ligne par fichier (« Cours_exemple.pdf, p. 12, 13 et 19 »). */
@Composable
private fun PagesCitees(pages: List<PageCitee>) {
    val c = LocalCouleurs.current
    val lignes = texteSources(pages)
    Row(
        Modifier.fillMaxWidth().padding(top = 12.dp).clip(RoundedCornerShape(12.dp)).background(c.bleu.copy(alpha = 0.10f)).padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(Icons.Rounded.Description, contentDescription = null, tint = c.bleu, modifier = Modifier.size(18.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(if (lignes.size > 1) "Sources" else "Source", style = T.petit.copy(fontSize = 12.sp, fontWeight = FontWeight.Bold), color = c.bleu)
            lignes.forEach { Text(it, style = T.petit.copy(fontSize = 13.sp, fontWeight = FontWeight.Medium), color = c.texte2) }
        }
    }
}
