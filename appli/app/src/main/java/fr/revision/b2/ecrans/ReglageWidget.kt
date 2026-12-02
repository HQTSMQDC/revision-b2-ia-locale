package fr.revision.b2.ecrans

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Widgets
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.revision.b2.ui.*
import fr.revision.b2.widget.WidgetB2

/** Widget de l'écran d'accueil : explication, et bouton pour le poser directement quand le téléphone le permet. */
@Composable
fun TuileWidget(modifier: Modifier = Modifier) {
    val c = LocalCouleurs.current
    val contexte = LocalContext.current
    val manager = AppWidgetManager.getInstance(contexte)
    val possible = manager.isRequestPinAppWidgetSupported

    Tuile(modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(Icons.Rounded.Widgets, contentDescription = null, tint = c.bleu)
            Column(Modifier.weight(1f)) {
                Text("Widget Révision B2", style = T.choix.copy(fontSize = 15.sp))
                Text(
                    "Questions à revoir, série et prochain examen, sur l’écran d’accueil. Un appui ouvre l’appli.",
                    style = T.petit.copy(fontWeight = FontWeight.Medium), color = c.discret,
                )
            }
        }
        if (possible) {
            Bouton(
                "Ajouter à l’écran d’accueil",
                onClick = { manager.requestPinAppWidget(ComponentName(contexte, WidgetB2::class.java), null, null) },
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp).height(52.dp),
                style = StyleBouton.Tuile,
                icone = Icons.Rounded.Add,
            )
        }
        Text(
            "Autre méthode : appui long sur l’écran d’accueil, puis « Widgets » et « Révision B2 ».",
            style = T.petit.copy(fontWeight = FontWeight.Medium), color = c.discret, modifier = Modifier.padding(top = 8.dp),
        )
    }
}
