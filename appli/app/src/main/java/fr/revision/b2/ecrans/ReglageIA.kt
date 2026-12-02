package fr.revision.b2.ecrans

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.NetworkCheck
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.revision.b2.ia.ClientIA
import fr.revision.b2.ui.*
import kotlinx.coroutines.launch

private sealed interface EtatTest {
    data object Aucun : EtatTest
    data object EnCours : EtatTest
    data class Fini(val resultat: ClientIA.Resultat<ClientIA.Sante>) : EtatTest
}

/** Réglage de l'IA de révision : adresse du portable (via Tailscale) et test de la connexion (`/sante`). */
@Composable
fun TuileIA(modifier: Modifier = Modifier) {
    val c = LocalCouleurs.current
    val reglages = LocalReglages.current
    val adresse by reglages.adresseIA.collectAsStateWithLifecycle()
    var saisie by remember { mutableStateOf(adresse) }
    var test by remember { mutableStateOf<EtatTest>(EtatTest.Aucun) }
    // Portée liée à l'écran : quitter les Paramètres annule un test en cours.
    val portee = rememberCoroutineScope()

    fun changer(texte: String) {
        saisie = texte
        reglages.choisirAdresseIA(texte.trim())
        test = EtatTest.Aucun
    }

    Tuile(modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = c.bleu)
            Column(Modifier.weight(1f)) {
                Text("Portable IA", style = T.choix.copy(fontSize = 15.sp))
                Text(
                    "L’IA de ton portable, qui répond à partir de tes cours. Joignable seulement si Tailscale est connecté sur ce téléphone.",
                    style = T.petit.copy(fontWeight = FontWeight.Medium), color = c.discret,
                )
            }
        }
        Text("Adresse", style = T.petit.copy(fontWeight = FontWeight.Bold), color = c.discret, modifier = Modifier.padding(top = 12.dp, bottom = 6.dp))
        BasicTextField(
            value = saisie,
            onValueChange = ::changer,
            singleLine = true,
            textStyle = T.choix.copy(fontSize = 14.sp, color = c.texte),
            cursorBrush = SolidColor(c.bleu),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
            modifier = Modifier.fillMaxWidth(),
            decorationBox = { champ ->
                Box(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(c.tuile2).padding(horizontal = 14.dp, vertical = 13.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (saisie.isEmpty()) Text(ClientIA.ADRESSE_DEFAUT, style = T.choix.copy(fontSize = 14.sp, fontWeight = FontWeight.Medium), color = c.discret)
                    champ()
                }
            },
        )
        if (saisie.trim().trimEnd('/') != ClientIA.ADRESSE_DEFAUT) {
            TextButton(onClick = { changer(ClientIA.ADRESSE_DEFAUT) }, contentPadding = PaddingValues(0.dp)) {
                Text("Rétablir l’adresse par défaut", color = c.bleu, style = T.choix.copy(fontSize = 14.sp))
            }
        }
        val enCours = test is EtatTest.EnCours
        Bouton(
            if (enCours) "Test en cours…" else "Tester la connexion",
            onClick = {
                test = EtatTest.EnCours
                portee.launch { test = EtatTest.Fini(ClientIA.sante(saisie)) }
            },
            modifier = Modifier.fillMaxWidth().padding(top = 12.dp).height(52.dp),
            style = StyleBouton.Tuile,
            icone = Icons.Rounded.NetworkCheck,
            actif = !enCours,
        )
        (test as? EtatTest.Fini)?.let { ResultatTest(it.resultat) }
    }
}

@Composable
private fun ResultatTest(r: ClientIA.Resultat<ClientIA.Sante>) {
    val c = LocalCouleurs.current
    when (r) {
        is ClientIA.Resultat.Reussi -> {
            val s = r.valeur
            if (s.ok) {
                LigneResultat(
                    Icons.Rounded.CheckCircle, c.ok, "Connecté : l’IA est prête.",
                    listOfNotNull(s.modele?.let { "Modèle : $it" }, s.sources.takeIf { it.isNotEmpty() }?.let { "Cours : ${it.joinToString(", ")}" }).joinToString("\n"),
                )
            } else {
                LigneResultat(
                    Icons.Rounded.Warning, c.orange, "Le portable répond, mais le modèle ne répond pas.",
                    "Ollama est arrêté ou bloqué sur le portable." + (s.modele?.let { "\nModèle attendu : $it" } ?: ""),
                )
            }
        }
        is ClientIA.Resultat.Echec -> LigneResultat(Icons.Rounded.CloudOff, c.ko, r.message, r.detail)
    }
}

@Composable
private fun LigneResultat(icone: ImageVector, couleur: Color, titre: String, detail: String?) {
    val c = LocalCouleurs.current
    Row(
        Modifier.fillMaxWidth().padding(top = 12.dp).clip(RoundedCornerShape(14.dp)).background(couleur.copy(alpha = 0.12f)).padding(12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(icone, contentDescription = null, tint = couleur, modifier = Modifier.size(20.dp))
        Column(Modifier.weight(1f)) {
            Text(titre, style = T.choix.copy(fontSize = 14.sp), color = c.texte)
            if (!detail.isNullOrBlank()) {
                Text(detail, style = T.petit.copy(fontSize = 12.5.sp, fontWeight = FontWeight.Medium), color = c.discret, modifier = Modifier.padding(top = 2.dp))
            }
        }
    }
}
