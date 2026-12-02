package fr.revision.b2.ecrans

import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FormatListNumbered
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlin.math.roundToInt
import fr.revision.b2.donnees.Calculs
import fr.revision.b2.donnees.Difficulte
import fr.revision.b2.donnees.Programme
import fr.revision.b2.ui.*

/**
 * Fenêtre de lancement d'une séance d'entraînement : options de la séance avant de commencer (derniers choix mémorisés).
 * Nombre de questions (20 à 100, si `avecNombre`), difficulté et chrono de 75 s par question.
 */
@Composable
fun DialogueLancement(
    titre: String,
    avecNombre: Boolean,
    onFermer: () -> Unit,
    onCommencer: (chrono: Boolean, nb: Int, difficulte: Difficulte?) -> Unit,
) {
    val c = LocalCouleurs.current
    val reglages = LocalReglages.current
    val memorise by reglages.chronoEntrainement.collectAsStateWithLifecycle()
    var chrono by remember { mutableStateOf(memorise) }
    val nbMemorise by reglages.nbQuestions.collectAsStateWithLifecycle()
    var nb by remember { mutableIntStateOf(nbMemorise) }
    val difficulteMemorisee by reglages.difficulte.collectAsStateWithLifecycle()
    var difficulte by remember { mutableStateOf(difficulteMemorisee) }
    val tailles = Calculs.TAILLES_SEANCE

    AlertDialog(
        onDismissRequest = onFermer,
        containerColor = c.tuile,
        shape = RoundedCornerShape(28.dp),
        title = { Text(titre, style = T.sousTitre.copy(fontSize = 20.sp)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (avecNombre) {
                    Tuile(
                        Modifier.fillMaxWidth(), fond = c.tuile2, bord = false, rayon = 16.dp,
                        padding = PaddingValues(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 10.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Box(
                                Modifier.size(38.dp).clip(RoundedCornerShape(12.dp)).background(c.bleu.copy(alpha = 0.16f)),
                                contentAlignment = Alignment.Center,
                            ) { Icon(Icons.Rounded.FormatListNumbered, contentDescription = null, tint = c.bleu) }
                            Text("Nombre de questions", style = T.choix.copy(fontSize = 15.sp), modifier = Modifier.weight(1f))
                            Text("$nb", style = T.grand.copy(fontSize = 24.sp, lineHeight = 28.sp), color = c.bleu)
                        }
                        Slider(
                            value = nb.toFloat(),
                            onValueChange = { v -> nb = ((v / tailles.step).roundToInt() * tailles.step).coerceIn(tailles.first, tailles.last) },
                            valueRange = tailles.first.toFloat()..tailles.last.toFloat(),
                            steps = (tailles.last - tailles.first) / tailles.step - 1,
                            colors = SliderDefaults.colors(
                                thumbColor = c.bleu, activeTrackColor = c.bleu, inactiveTrackColor = c.tuile,
                                activeTickColor = Color.White.copy(alpha = 0.5f), inactiveTickColor = c.discret.copy(alpha = 0.5f),
                            ),
                            modifier = Modifier.padding(top = 4.dp),
                        )
                        Row(Modifier.fillMaxWidth()) {
                            Text("${tailles.first}", style = T.petit.copy(fontSize = 12.sp, fontWeight = FontWeight.Medium), color = c.discret)
                            Spacer(Modifier.weight(1f))
                            Text("${tailles.last}", style = T.petit.copy(fontSize = 12.sp, fontWeight = FontWeight.Medium), color = c.discret)
                        }
                        Text(
                            "D’abord les questions à revoir, puis les nouvelles, puis celles que tu maîtrises le moins.",
                            style = T.petit.copy(fontSize = 12.5.sp, fontWeight = FontWeight.Medium), color = c.discret,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                    }
                }
                ChoixDifficulte(difficulte) { difficulte = it }
                Tuile(
                    Modifier.fillMaxWidth(), fond = c.tuile2, bord = false, rayon = 16.dp,
                    padding = PaddingValues(start = 14.dp, end = 12.dp, top = 12.dp, bottom = 12.dp), onClick = { chrono = !chrono },
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Box(
                            Modifier.size(38.dp).clip(RoundedCornerShape(12.dp)).background(c.orange.copy(alpha = 0.16f)),
                            contentAlignment = Alignment.Center,
                        ) { Icon(Icons.Rounded.Timer, contentDescription = null, tint = c.orange) }
                        Text("Chrono ${Programme.SECONDES_PAR_QUESTION} s par question", style = T.choix.copy(fontSize = 15.sp), modifier = Modifier.weight(1f))
                        Switch(
                            checked = chrono,
                            onCheckedChange = { chrono = it },
                            colors = SwitchDefaults.colors(
                                checkedTrackColor = c.orange, checkedThumbColor = Color.White,
                                uncheckedTrackColor = c.tuile, uncheckedThumbColor = c.discret, uncheckedBorderColor = c.segment,
                            ),
                        )
                    }
                    Text(
                        "Le rythme de l’examen. À la fin du temps, ta réponse est validée ; sans réponse, la question compte fausse.",
                        style = T.petit.copy(fontSize = 12.5.sp, fontWeight = FontWeight.Medium), color = c.discret,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
            }
        },
        confirmButton = {
            Bouton(
                "Commencer", {
                    reglages.choisirChronoEntrainement(chrono)
                    if (avecNombre) reglages.choisirNbQuestions(nb)
                    reglages.choisirDifficulte(difficulte)
                    onCommencer(chrono, nb, difficulte)
                },
                Modifier.height(48.dp), StyleBouton.Bleu,
            )
        },
        dismissButton = { TextButton(onClick = onFermer) { Text("Annuler", color = c.discret) } },
    )
}

/** Filtre de difficulté : Toutes, Facile, Moyen ou Difficile. */
@Composable
private fun ChoixDifficulte(choix: Difficulte?, onChoix: (Difficulte?) -> Unit) {
    val c = LocalCouleurs.current
    Tuile(Modifier.fillMaxWidth(), fond = c.tuile2, bord = false, rayon = 16.dp, padding = PaddingValues(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 12.dp)) {
        Text("Difficulté", style = T.choix.copy(fontSize = 15.sp))
        Row(
            Modifier.fillMaxWidth().padding(top = 10.dp).clip(RoundedCornerShape(12.dp)).background(c.tuile).padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            (listOf<Difficulte?>(null) + Difficulte.entries).forEach { d ->
                val choisi = d == choix
                Box(
                    Modifier.weight(1f).height(36.dp).clip(RoundedCornerShape(10.dp))
                        .background(if (choisi) c.inverse else Color.Transparent)
                        .clickable { onChoix(d) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(d?.libelle ?: "Toutes", style = T.choix.copy(fontSize = 13.sp), color = if (choisi) c.surInverse else c.texte, maxLines = 1)
                }
            }
        }
    }
}
