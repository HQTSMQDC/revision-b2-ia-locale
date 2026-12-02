package fr.revision.b2.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

val TYPES_SIGNALEMENT = listOf(
    "Bonne réponse incorrecte",
    "Explication à revoir",
    "Source ou page fausse",
    "Énoncé ambigu",
    "Autre",
)

/** Fenêtre « Signaler une erreur » : type d'erreur + commentaire libre, enregistrés sur le téléphone. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DialogueSignalement(enonce: String, onFermer: () -> Unit, onEnregistrer: (type: String, commentaire: String) -> Unit) {
    val c = LocalCouleurs.current
    var type by remember { mutableStateOf(TYPES_SIGNALEMENT.first()) }
    var commentaire by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onFermer,
        containerColor = c.tuile,
        shape = RoundedCornerShape(28.dp),
        icon = { Icon(Icons.Outlined.Flag, contentDescription = null, tint = c.orange) },
        title = { Text("Signaler une erreur", style = T.sousTitre.copy(fontSize = 20.sp)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(enonce, style = T.petit.copy(fontWeight = FontWeight.Medium, fontSize = 13.sp), color = c.discret, maxLines = 3, overflow = TextOverflow.Ellipsis)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    TYPES_SIGNALEMENT.forEach { t ->
                        FilterChip(
                            selected = type == t,
                            onClick = { type = t },
                            label = { Text(t) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = c.inverse,
                                selectedLabelColor = c.surInverse,
                                labelColor = c.texte,
                            ),
                        )
                    }
                }
                OutlinedTextField(
                    value = commentaire,
                    onValueChange = { commentaire = it },
                    label = { Text("Commentaire (facultatif)") },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = { TextButton(onClick = { onEnregistrer(type, commentaire.trim()) }) { Text("Enregistrer", color = c.bleu, style = T.sousTitre.copy(fontSize = 15.sp)) } },
        dismissButton = { TextButton(onClick = onFermer) { Text("Annuler", color = c.discret) } },
    )
}

@Composable
fun Confirmation(titre: String, texte: String, bouton: String, onConfirmer: () -> Unit, onAnnuler: () -> Unit) {
    val c = LocalCouleurs.current
    AlertDialog(
        onDismissRequest = onAnnuler,
        containerColor = c.tuile,
        shape = RoundedCornerShape(28.dp),
        title = { Text(titre, style = T.sousTitre.copy(fontSize = 20.sp)) },
        text = { Text(texte, style = T.corps, color = c.texte2) },
        confirmButton = { TextButton(onClick = onConfirmer) { Text(bouton, color = c.ko, style = T.sousTitre.copy(fontSize = 15.sp)) } },
        dismissButton = { TextButton(onClick = onAnnuler) { Text("Annuler", color = c.discret) } },
    )
}
