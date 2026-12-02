package fr.revision.b2.ecrans

import android.Manifest
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TimePickerDefaults
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.revision.b2.rappel.Rappel
import fr.revision.b2.ui.*

private fun heureTexte(minutes: Int): String = "${(minutes / 60).toString().padStart(2, '0')}:${(minutes % 60).toString().padStart(2, '0')}"

/** Réglage du rappel quotidien : activé ou non, heure, et état de l'autorisation des notifications. */
@Composable
fun TuileRappel(modifier: Modifier = Modifier) {
    val c = LocalCouleurs.current
    val contexte = LocalContext.current
    val reglages = LocalReglages.current
    val actif by reglages.rappelActif.collectAsStateWithLifecycle()
    val heure by reglages.heureRappel.collectAsStateWithLifecycle()
    var autorisees by remember { mutableStateOf(Rappel.notificationsAutorisees(contexte)) }
    var choixHeure by remember { mutableStateOf(false) }
    // Revérifie l'autorisation au retour dans l'appli (l'utilisateur a pu la changer dans les réglages du téléphone).
    LifecycleResumeEffect(Unit) {
        autorisees = Rappel.notificationsAutorisees(contexte)
        onPauseOrDispose {}
    }
    val demande = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        autorisees = ok
        Rappel.programmer(contexte)
    }
    fun activer(oui: Boolean) {
        reglages.choisirRappel(oui)
        Rappel.programmer(contexte)
        if (oui && !autorisees && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) demande.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    Tuile(modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(Icons.Rounded.Notifications, contentDescription = null, tint = c.orange)
            Column(Modifier.weight(1f)) {
                Text("Rappel de révision", style = T.choix.copy(fontSize = 15.sp))
                Text(
                    if (actif) "Chaque jour à ${heureTexte(heure)}" else "Désactivé",
                    style = T.petit.copy(fontWeight = FontWeight.Medium), color = c.discret,
                )
            }
            Switch(
                checked = actif,
                onCheckedChange = { activer(it) },
                colors = SwitchDefaults.colors(
                    checkedTrackColor = c.bleu, checkedThumbColor = Color.White,
                    uncheckedTrackColor = c.tuile2, uncheckedThumbColor = c.discret, uncheckedBorderColor = c.segment,
                ),
            )
        }
        if (actif) {
            Row(
                Modifier.fillMaxWidth().padding(top = 12.dp)
                    .then(Modifier.clickable { choixHeure = true })
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(Icons.Rounded.Schedule, contentDescription = null, tint = c.discret)
                Text("Heure du rappel", style = T.choix.copy(fontSize = 15.sp), modifier = Modifier.weight(1f))
                Text(heureTexte(heure), style = T.sousTitre.copy(fontSize = 16.sp), color = c.bleu)
                Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = c.discret)
            }
            if (!autorisees) {
                Text(
                    "Les notifications sont bloquées pour l’appli : le rappel ne peut pas s’afficher.",
                    style = T.petit.copy(fontSize = 13.sp, fontWeight = FontWeight.Medium), color = c.ko, modifier = Modifier.padding(top = 10.dp),
                )
                TextButton(onClick = {
                    contexte.startActivity(
                        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, contexte.packageName)
                    )
                }, contentPadding = PaddingValues(0.dp)) {
                    Text("Ouvrir les réglages des notifications", color = c.bleu, style = T.choix.copy(fontSize = 14.sp))
                }
            }
        }
        Text(
            "Pas de rappel les jours où tu as déjà révisé. Fonctionne sans Internet.",
            style = T.petit.copy(fontWeight = FontWeight.Medium), color = c.discret, modifier = Modifier.padding(top = 8.dp),
        )
    }
    if (choixHeure) {
        ChoixHeure(heure, onFermer = { choixHeure = false }) { minutes ->
            reglages.choisirHeureRappel(minutes)
            Rappel.programmer(contexte)
            choixHeure = false
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChoixHeure(minutes: Int, onFermer: () -> Unit, onChoisir: (Int) -> Unit) {
    val c = LocalCouleurs.current
    val etat = rememberTimePickerState(initialHour = minutes / 60, initialMinute = minutes % 60, is24Hour = true)
    AlertDialog(
        onDismissRequest = onFermer,
        containerColor = c.tuile,
        shape = RoundedCornerShape(28.dp),
        title = { Text("Heure du rappel", style = T.sousTitre.copy(fontSize = 20.sp)) },
        text = {
            TimePicker(
                state = etat,
                colors = TimePickerDefaults.colors(
                    clockDialColor = c.tuile2,
                    selectorColor = c.bleu,
                    clockDialSelectedContentColor = Color.White,
                    clockDialUnselectedContentColor = c.texte,
                    timeSelectorSelectedContainerColor = c.bleu,
                    timeSelectorSelectedContentColor = Color.White,
                    timeSelectorUnselectedContainerColor = c.tuile2,
                    timeSelectorUnselectedContentColor = c.texte,
                ),
            )
        },
        confirmButton = {
            TextButton(onClick = { onChoisir(etat.hour * 60 + etat.minute) }) {
                Text("Valider", color = c.bleu, style = T.sousTitre.copy(fontSize = 15.sp))
            }
        },
        dismissButton = { TextButton(onClick = onFermer) { Text("Annuler", color = c.discret) } },
    )
}
