package fr.revision.b2.ecrans

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Event
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import fr.revision.b2.BuildConfig
import fr.revision.b2.ui.*

@Composable
fun ParametresEcran(nav: NavController) {
    val c = LocalCouleurs.current
    val depot = LocalDepot.current
    val reglages = LocalReglages.current
    val sombre by reglages.sombre.collectAsStateWithLifecycle()
    val interTight by reglages.interTight.collectAsStateWithLifecycle()
    val dates by reglages.datesExamen.collectAsStateWithLifecycle()
    val signalements by depot.signalements.collectAsStateWithLifecycle()
    var confirmer by remember { mutableStateOf(false) }

    Ecran {
        Column(Modifier.fillMaxSize()) {
            EnTete("", "Paramètres", { nav.popBackStack() }, Icons.AutoMirrored.Rounded.ArrowBack)
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(top = 8.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Titre("Apparence", 1)
                Tuile(Modifier.fillMaxWidth().apparition(1)) {
                    Text("Thème", style = T.choix.copy(fontSize = 15.sp))
                    Row(Modifier.fillMaxWidth().padding(top = 10.dp).height(52.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Option("Sombre", sombre, Modifier.weight(1f), icone = Icons.Rounded.DarkMode) { reglages.choisirSombre(true) }
                        Option("Clair", !sombre, Modifier.weight(1f), icone = Icons.Rounded.LightMode) { reglages.choisirSombre(false) }
                    }
                    Text("Par défaut : sombre.", style = T.petit.copy(fontWeight = FontWeight.Medium), color = c.discret, modifier = Modifier.padding(top = 8.dp))
                }
                Tuile(Modifier.fillMaxWidth().apparition(1)) {
                    Text("Police", style = T.choix.copy(fontSize = 15.sp))
                    Row(Modifier.fillMaxWidth().padding(top = 10.dp).height(52.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Option("Inter Tight", interTight, Modifier.weight(1f), police = InterTight) { reglages.choisirInterTight(true) }
                        Option("Du téléphone", !interTight, Modifier.weight(1f), police = FontFamily.Default) { reglages.choisirInterTight(false) }
                    }
                    Text(
                        "Par défaut : Inter Tight, la police des maquettes. Chaque bouton est écrit dans sa police.",
                        style = T.petit.copy(fontWeight = FontWeight.Medium), color = c.discret, modifier = Modifier.padding(top = 8.dp),
                    )
                }

                Titre("Dates d’examen", 2)
                Tuile(Modifier.fillMaxWidth().apparition(2), onClick = { nav.navigate("dates") }) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Icon(Icons.Rounded.Event, contentDescription = null, tint = c.orange)
                        Column(Modifier.weight(1f)) {
                            Text("Mes dates d’examen", style = T.choix.copy(fontSize = 15.sp))
                            Text(
                                if (dates.isEmpty()) "Aucune date pour l’instant" else "${dates.size} date${if (dates.size > 1) "s" else ""} renseignée${if (dates.size > 1) "s" else ""}",
                                style = T.petit.copy(fontWeight = FontWeight.Medium), color = c.discret,
                            )
                        }
                        Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = c.discret)
                    }
                }

                Titre("Rappel quotidien", 2)
                TuileRappel(Modifier.apparition(2))

                Titre("Écran d’accueil du téléphone", 2)
                TuileWidget(Modifier.apparition(2))

                Titre("IA de révision", 2)
                TuileIA(Modifier.apparition(2))

                Titre("Signalements", 2)
                Tuile(Modifier.fillMaxWidth().apparition(2), onClick = { nav.navigate("signalements") }) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Icon(Icons.Outlined.Flag, contentDescription = null, tint = c.orange)
                        Column(Modifier.weight(1f)) {
                            Text("Erreurs signalées", style = T.choix.copy(fontSize = 15.sp))
                            Text(
                                "${signalements.size} signalement${if (signalements.size > 1) "s" else ""} · liste exportable",
                                style = T.petit.copy(fontWeight = FontWeight.Medium), color = c.discret,
                            )
                        }
                        Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = c.discret)
                    }
                }

                Titre("Banque de questions", 3)
                TuileBanque(Modifier.apparition(3))

                Titre("Progression", 4)
                Tuile(Modifier.fillMaxWidth().apparition(4), onClick = { confirmer = true }) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Icon(Icons.Rounded.RestartAlt, contentDescription = null, tint = c.ko)
                        Column(Modifier.weight(1f)) {
                            Text("Réinitialiser ma progression", style = T.choix.copy(fontSize = 15.sp), color = c.ko)
                            Text("Efface tes réponses, ta série et tes examens. Les signalements sont gardés.", style = T.petit.copy(fontWeight = FontWeight.Medium), color = c.discret)
                        }
                    }
                }

                Titre("Confidentialité", 5)
                Tuile(Modifier.fillMaxWidth().apparition(5)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Icon(Icons.Rounded.Lock, contentDescription = null, tint = c.ok)
                        Text(
                            "Hors ligne, sauf l’IA de révision : l’appli ne contacte que l’adresse de ton portable réglée ci-dessus (via Tailscale), " +
                                "et seulement quand tu l’utilises. Pas de compte, aucune donnée collectée ni envoyée ailleurs : ta progression reste sur ce téléphone. " +
                                "Autorisations : Internet (pour joindre ton portable), afficher le rappel quotidien, et le reprogrammer au redémarrage du téléphone.",
                            style = T.petit.copy(fontSize = 13.sp, fontWeight = FontWeight.Medium), modifier = Modifier.weight(1f),
                        )
                    }
                }
                Text(
                    "Révision B2 · version ${BuildConfig.VERSION_NAME}\nPolice Inter Tight : licence SIL Open Font License 1.1",
                    style = T.petit.copy(fontWeight = FontWeight.Medium), color = c.discret,
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
            }
        }
    }
    if (confirmer) {
        Confirmation(
            "Réinitialiser ta progression ?",
            "Tes réponses, ta série, tes examens blancs et tes essais M7 QD seront effacés. C’est définitif.",
            "Réinitialiser",
            onConfirmer = { depot.reinitialiser(); confirmer = false },
            onAnnuler = { confirmer = false },
        )
    }
}

@Composable
private fun Titre(texte: String, index: Int) {
    Etiquette(texte, Modifier.padding(start = 6.dp, top = 10.dp).apparition(index))
}

/** Un choix parmi deux (thème, police). Avec `police`, le libellé est écrit dans cette police pour la prévisualiser. */
@Composable
private fun Option(
    libelle: String,
    choisi: Boolean,
    modifier: Modifier,
    icone: ImageVector? = null,
    police: FontFamily? = null,
    onClick: () -> Unit,
) {
    val c = LocalCouleurs.current
    val encre = if (choisi) c.surInverse else c.texte
    Tuile(
        modifier.fillMaxHeight(), fond = if (choisi) c.inverse else c.tuile2, bord = false, rayon = 16.dp,
        padding = PaddingValues(horizontal = 12.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally,
        onClick = onClick,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (icone != null) Icon(icone, contentDescription = null, tint = encre)
            val style = T.choix.copy(fontSize = 15.sp)
            Text(libelle, style = if (police != null) style.copy(fontFamily = police) else style, color = encre, maxLines = 1)
        }
    }
}
