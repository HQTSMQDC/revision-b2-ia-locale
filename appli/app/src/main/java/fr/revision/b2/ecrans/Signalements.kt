package fr.revision.b2.ecrans

import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import fr.revision.b2.ui.*
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Liste des erreurs signalées, exportable en fichier pour corriger la banque de questions. */
@Composable
fun SignalementsEcran(nav: NavController) {
    val c = LocalCouleurs.current
    val depot = LocalDepot.current
    val contexte = LocalContext.current
    val liste by depot.signalements.collectAsStateWithLifecycle()
    val banque by depot.banque.collectAsStateWithLifecycle()
    val format = DateTimeFormatter.ofPattern("d MMM yyyy · HH:mm", Locale.FRENCH)

    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) {
            contexte.contentResolver.openOutputStream(uri)?.use { it.write(depot.exportSignalements().toByteArray(Charsets.UTF_8)) }
            Toast.makeText(contexte, "Fichier enregistré", Toast.LENGTH_SHORT).show()
        }
    }

    Ecran {
        Column(Modifier.fillMaxSize()) {
            EnTete("À transmettre pour correction", "Signalements", { nav.popBackStack() }, Icons.AutoMirrored.Rounded.ArrowBack, droite = {
                Text("${liste.size}", style = T.sousTitre.copy(fontSize = 14.sp))
            })
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (liste.isEmpty()) {
                    Tuile(Modifier.fillMaxWidth().apparition(1)) {
                        Text("Aucun signalement", style = T.sousTitre)
                        Text("Touche le drapeau sur une question pour signaler une erreur.", style = T.corps, color = c.discret)
                    }
                }
                liste.forEachIndexed { i, s ->
                    val enonce = banque?.question(s.questionId)?.enonce ?: banque?.sujet(s.questionId)?.sujet ?: ""
                    Tuile(Modifier.fillMaxWidth().apparition(1 + i), rayon = 18.dp, padding = PaddingValues(start = 16.dp, end = 8.dp, top = 14.dp, bottom = 14.dp)) {
                        Row(verticalAlignment = Alignment.Top) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(s.type, style = T.choix.copy(fontSize = 15.sp))
                                if (enonce.isNotEmpty()) Text(enonce, style = T.petit.copy(fontSize = 13.sp, fontWeight = FontWeight.Medium), color = c.discret, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                if (s.commentaire.isNotEmpty()) Text("« ${s.commentaire} »", style = T.corps.copy(fontSize = 13.5.sp), color = c.texte2)
                                Text(
                                    "${s.questionId} · ${Instant.ofEpochMilli(s.horodatage).atZone(ZoneId.systemDefault()).format(format)}",
                                    style = T.petit.copy(fontWeight = FontWeight.Medium), color = c.discret,
                                )
                            }
                            Box(
                                Modifier.size(40.dp).clip(CircleShape).clickable { depot.supprimerSignalement(s.id) },
                                contentAlignment = Alignment.Center,
                            ) { Icon(Icons.Rounded.Delete, contentDescription = "Supprimer", tint = c.discret) }
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 12.dp).height(62.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Bouton(
                    "Partager", {
                        val envoi = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_SUBJECT, "Signalements Révision B2")
                            putExtra(Intent.EXTRA_TEXT, depot.exportSignalements())
                        }
                        contexte.startActivity(Intent.createChooser(envoi, "Partager les signalements"))
                    },
                    Modifier.weight(1f).fillMaxHeight(), StyleBouton.Tuile, Icons.Rounded.Share, actif = liste.isNotEmpty(),
                )
                Bouton(
                    "Exporter", { exporter.launch("signalements_b2_${LocalDate.now()}.json") },
                    Modifier.weight(1f).fillMaxHeight(), StyleBouton.Bleu, Icons.Rounded.Save, actif = liste.isNotEmpty(),
                )
            }
        }
    }
}
