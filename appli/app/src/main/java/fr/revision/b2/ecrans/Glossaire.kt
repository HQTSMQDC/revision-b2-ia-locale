package fr.revision.b2.ecrans

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import fr.revision.b2.donnees.Programme
import fr.revision.b2.donnees.Terme
import fr.revision.b2.ui.*

/** Le texte normalisé d'un terme, pour la recherche (sigle, forme développée, définition, module). */
fun texteTerme(t: Terme): String = normaliser("${t.sigle} \n ${t.developpe} \n ${t.definition} \n ${t.module}")

/** Glossaire des abréviations : liste alphabétique, recherche et filtre par module. */
@Composable
fun GlossaireEcran(nav: NavController) {
    val c = LocalCouleurs.current
    val depot = LocalDepot.current
    val banque by depot.banque.collectAsStateWithLifecycle()
    var requete by rememberSaveable { mutableStateOf("") }
    var filtre by rememberSaveable { mutableStateOf<String?>(null) }
    var aSignaler by remember { mutableStateOf<Terme?>(null) }
    val termes = banque?.glossaire.orEmpty()
    val textes = remember(termes) { termes.associate { it.id to texteTerme(it) } }
    val mots = remember(requete) { normaliser(requete).split(Regex("\\s+")).filter { it.isNotEmpty() } }
    val visibles = termes.filter { t -> (filtre == null || t.module == filtre) && mots.all { textes[t.id].orEmpty().contains(it) } }
    // Modules présents dans le glossaire, dans l'ordre du programme.
    val modules = Programme.modules.map { it.code }.filter { code -> termes.any { it.module == code } }

    Ecran {
        Column(Modifier.fillMaxSize()) {
            EnTete("Abréviations des cours", "Glossaire", { nav.popBackStack() }, Icons.AutoMirrored.Rounded.ArrowBack, droite = {
                Text("${termes.size}", style = T.sousTitre.copy(fontSize = 14.sp))
            })
            Tuile(Modifier.fillMaxWidth().padding(top = 8.dp).apparition(1), rayon = 18.dp, padding = PaddingValues(start = 14.dp, end = 6.dp)) {
                Row(Modifier.height(54.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(Icons.Rounded.Search, contentDescription = null, tint = c.discret)
                    BasicTextField(
                        value = requete,
                        onValueChange = { requete = it },
                        singleLine = true,
                        textStyle = T.choix.copy(fontSize = 16.sp, color = c.texte),
                        cursorBrush = SolidColor(c.bleu),
                        modifier = Modifier.weight(1f),
                        decorationBox = { champ ->
                            Box(contentAlignment = Alignment.CenterStart) {
                                if (requete.isEmpty()) Text("Sigle ou mot : EGT, température…", style = T.choix.copy(fontSize = 16.sp, fontWeight = FontWeight.Medium), color = c.discret)
                                champ()
                            }
                        },
                    )
                    if (requete.isNotEmpty()) {
                        Box(Modifier.size(40.dp).clip(CircleShape).clickable { requete = "" }, contentAlignment = Alignment.Center) {
                            Icon(Icons.Rounded.Cancel, contentDescription = "Effacer", tint = c.discret)
                        }
                    }
                }
            }
            if (modules.size > 1) {
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 10.dp).apparition(2),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    PuceModule("Tous", filtre == null) { filtre = null }
                    modules.forEach { code -> PuceModule(code, filtre == code) { filtre = if (filtre == code) null else code } }
                }
            }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(top = 10.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                when {
                    banque == null -> Chargement()
                    termes.isEmpty() -> Text("Le glossaire arrivera avec tes cours.", style = T.corps, color = c.discret, modifier = Modifier.padding(horizontal = 6.dp))
                    visibles.isEmpty() -> Text("Aucune abréviation ne correspond.", style = T.corps, color = c.discret, modifier = Modifier.padding(horizontal = 6.dp))
                    else -> visibles.groupBy { normaliser(it.sigle.take(1)).uppercase() }.forEach { (lettre, groupe) ->
                        Text(lettre, style = T.sousTitre.copy(fontSize = 15.sp), color = c.bleu, modifier = Modifier.padding(start = 6.dp, top = 6.dp))
                        groupe.forEach { t -> FicheTerme(t, mots) { aSignaler = t } }
                    }
                }
            }
        }
    }
    aSignaler?.let { t ->
        DialogueSignalement("${t.sigle} : ${t.developpe}", onFermer = { aSignaler = null }) { type, commentaire ->
            depot.signaler(t.id, type, commentaire)
            aSignaler = null
        }
    }
}

@Composable
private fun PuceModule(libelle: String, choisi: Boolean, onClick: () -> Unit) {
    val c = LocalCouleurs.current
    Text(
        libelle,
        style = T.petit.copy(fontSize = 13.sp, fontWeight = FontWeight.Bold),
        color = if (choisi) c.surInverse else c.texte,
        modifier = Modifier.clip(CircleShape).background(if (choisi) c.inverse else c.tuile2).clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
    )
}

/** Fiche d'une abréviation (utilisée dans le glossaire et dans la recherche). */
@Composable
fun FicheTerme(t: Terme, mots: List<String>, onSignaler: () -> Unit) {
    val c = LocalCouleurs.current
    val marque = SpanStyle(color = c.bleu, fontWeight = FontWeight.ExtraBold, background = c.bleu.copy(alpha = 0.14f))
    Tuile(Modifier.fillMaxWidth(), rayon = 18.dp, padding = PaddingValues(start = 16.dp, end = 6.dp, top = 14.dp, bottom = 14.dp)) {
        Row(verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(surligner(t.sigle, mots, marque), style = T.sousTitre.copy(fontSize = 19.sp))
                    if (t.module.isNotEmpty()) Puce(t.module, couleur = c.bleu, fond = c.bleu.copy(alpha = 0.14f))
                    Statut(t.fictive, t.verifiee)
                }
                Text(surligner(t.developpe, mots, marque), style = T.choix.copy(fontSize = 14.5.sp, lineHeight = 19.sp), color = c.texte2)
                Text(surligner(t.definition, mots, marque), style = T.corps.copy(fontSize = 14.sp, lineHeight = 20.sp), color = c.texte2)
                Text(
                    t.source.complete,
                    style = T.petit.copy(fontWeight = FontWeight.Medium), color = c.discret, modifier = Modifier.padding(top = 2.dp),
                )
            }
            Box(Modifier.size(40.dp).clip(CircleShape).clickable(onClick = onSignaler), contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.Flag, contentDescription = "Signaler une erreur", tint = c.discret, modifier = Modifier.size(20.dp))
            }
        }
    }
}
