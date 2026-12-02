package fr.revision.b2.ecrans

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.revision.b2.donnees.Banque
import fr.revision.b2.donnees.Depot
import fr.revision.b2.ui.*
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** « jeudi 24 novembre à 14:05 ». */
private fun dateMaj(horodatage: Long): String =
    Instant.ofEpochMilli(horodatage).atZone(ZoneId.systemDefault())
        .format(DateTimeFormatter.ofPattern("EEEE d MMMM 'à' HH:mm", Locale.FRENCH))

private fun questions(n: Int) = "$n question${if (n > 1) "s" else ""}"

/** Paramètres → Banque de questions : contenu, dernière mise à jour depuis le portable, et bouton de mise à jour. */
@Composable
fun TuileBanque(modifier: Modifier = Modifier) {
    val c = LocalCouleurs.current
    val depot = LocalDepot.current
    val banque by depot.banque.collectAsStateWithLifecycle()
    val derniere by depot.derniereMaj.collectAsStateWithLifecycle()
    Tuile(modifier.fillMaxWidth()) {
        val b = banque
        val petit = T.petit.copy(fontSize = 13.sp, fontWeight = FontWeight.Medium)
        if (b == null) {
            Text("Chargement…", style = T.corps, color = c.discret)
        } else {
            Text("${b.questions.size} questions QCM · ${b.sujetsQD.size} sujets M7 QD", style = T.choix.copy(fontSize = 15.sp))
            Text("${b.glossaire.size} abréviation${if (b.glossaire.size > 1) "s" else ""} au glossaire", style = petit, color = c.discret)
            if (b.nbTest > 0) Text("Dont ${questions(b.nbTest)} de cours de test (démonstration), en attendant tes cours Part-66.", style = petit, color = c.orange)
            val glossaireFictif = b.glossaire.count { it.fictive }
            if (glossaireFictif > 0) Text("Glossaire : $glossaireFictif abréviations d’exemple (fictives).", style = petit, color = c.orange)
        }
        Text(
            derniere?.let { "Dernière mise à jour : ${dateMaj(it.horodatage)} · ${questions(it.nb)} reçue${if (it.nb > 1) "s" else ""}" }
                ?: "Jamais mise à jour depuis le portable.",
            style = petit, color = c.discret, modifier = Modifier.padding(top = 8.dp),
        )
        MiseAJourBanque(depot, Modifier.padding(top = 12.dp))
    }
}

/** Bouton « Mettre à jour les questions » et résultat de la dernière tentative (réussite ou message d'erreur). */
@Composable
private fun MiseAJourBanque(depot: Depot, modifier: Modifier = Modifier) {
    val c = LocalCouleurs.current
    val reglages = LocalReglages.current
    val etat by depot.etatMaj.collectAsStateWithLifecycle()
    val enCours = etat == Depot.EtatMaj.EnCours
    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Bouton(
            if (enCours) "Mise à jour…" else "Mettre à jour les questions",
            onClick = { depot.mettreAJourBanque(reglages.adresseIA.value) },
            modifier = Modifier.fillMaxWidth().height(52.dp),
            style = StyleBouton.Bleu,
            icone = Icons.Rounded.CloudDownload,
            actif = !enCours,
        )
        when (val e = etat) {
            is Depot.EtatMaj.Reussie -> Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(c.ok.copy(alpha = 0.12f)).padding(12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = c.ok, modifier = Modifier.size(20.dp))
                Column(Modifier.weight(1f)) {
                    Text("À jour : ${questions(e.nb)} reçue${if (e.nb > 1) "s" else ""}.", style = T.choix.copy(fontSize = 14.sp))
                    if (e.ignorees > 0) {
                        Text(
                            "${questions(e.ignorees)} ignorée${if (e.ignorees > 1) "s" else ""} (format invalide).",
                            style = T.petit.copy(fontSize = 12.5.sp, fontWeight = FontWeight.Medium), color = c.discret,
                        )
                    }
                }
            }
            is Depot.EtatMaj.Echec -> TuileErreurIA(e.message, e.detail)
            else -> Unit
        }
    }
}

/**
 * Bandeau de l'accueil : banque vide (avec le bouton de mise à jour), ou questions venant des cours de test.
 * Rien quand la banque contient les vrais cours.
 */
@Composable
fun BandeauBanque(b: Banque, modifier: Modifier = Modifier) {
    val c = LocalCouleurs.current
    val vide = b.questions.isEmpty() && b.sujetsQD.isEmpty()
    if (!vide && b.nbTest == 0) return
    Tuile(modifier.fillMaxWidth(), fond = c.orange.copy(alpha = 0.12f), bord = false, rayon = 18.dp, padding = PaddingValues(horizontal = 14.dp, vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(Icons.Rounded.Info, contentDescription = null, tint = c.orange)
            Text(
                if (vide) "Aucune question pour l’instant : récupère celles de ton portable."
                else "Questions de test (cours de démonstration), en attendant tes cours Part-66.",
                style = T.petit.copy(fontSize = 13.sp, fontWeight = FontWeight.Medium),
            )
        }
        if (vide) MiseAJourBanque(LocalDepot.current, Modifier.padding(top = 12.dp))
    }
    Spacer(Modifier.height(10.dp))
}
