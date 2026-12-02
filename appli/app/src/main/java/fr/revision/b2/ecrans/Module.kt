package fr.revision.b2.ecrans

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import fr.revision.b2.donnees.Calculs
import fr.revision.b2.donnees.Programme
import fr.revision.b2.ui.*

@Composable
fun ModuleEcran(nav: NavController, cle: String) {
    val c = LocalCouleurs.current
    val lancer = LocalLancerSeance.current
    val depot = LocalDepot.current
    val banque by depot.banque.collectAsStateWithLifecycle()
    val suivis by depot.suivis.collectAsStateWithLifecycle()
    val dates by LocalReglages.current.datesExamen.collectAsStateWithLifecycle()
    val m = Programme.parCle(cle)
    val b = banque
    var formatDemande by remember { mutableStateOf(false) }
    if (formatDemande && m != null) DialogueFormatExamen(m, nav) { formatDemande = false }
    Ecran {
        if (b == null || m == null) Chargement() else {
        val questions = b.duModule(m.code)
        val ids = questions.map { it.id }
        val f = Calculs.avancement(ids, suivis)
        val acquises = Calculs.acquises(ids, suivis)
        val reussite = Calculs.reussite(ids, suivis)
        val vues = ids.count { it in suivis }
        val dues = questions.count { Calculs.estDue(suivis[it.id], Calculs.aujourdhui()) }

        Column(Modifier.fillMaxSize()) {
            EnTete(m.code, m.nom, onFermer = { nav.popBackStack() }, icone = Icons.AutoMirrored.Rounded.ArrowBack, droite = {
                Text("${questions.size}", style = T.sousTitre.copy(fontSize = 14.sp))
            })
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(top = 8.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (questions.isEmpty()) {
                    Tuile(Modifier.fillMaxWidth().apparition(1)) {
                        Text("Pas encore de questions pour ce module.", style = T.sousTitre)
                        Text("Elles arriveront avec tes cours.", style = T.corps, color = c.discret)
                    }
                } else {
                Tuile(Modifier.fillMaxWidth().apparition(1)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        Anneau(f, 88.dp, 9.dp, c.bleu) { Text(pctFin(f), style = T.sousTitre) }
                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text("Avancement du module", style = T.sousTitre)
                            Text(
                                if (acquises > 1) "$acquises questions acquises sur ${questions.size}" else "$acquises question acquise sur ${questions.size}",
                                style = T.petit.copy(fontSize = 13.sp, fontWeight = FontWeight.Medium), color = c.texte2,
                            )
                            Text(if (vues > 1) "$vues questions vues sur ${questions.size}" else "$vues question vue sur ${questions.size}", style = T.petit.copy(fontSize = 13.sp, fontWeight = FontWeight.Medium), color = c.discret)
                            Text("Réussite : ${reussite?.let(::pct) ?: "—"}", style = T.petit.copy(fontSize = 13.sp, fontWeight = FontWeight.Medium), color = c.discret)
                            Text("$dues à revoir aujourd’hui", style = T.petit.copy(fontSize = 13.sp, fontWeight = FontWeight.Medium), color = c.discret)
                        }
                    }
                }
                TuileDateExamen(b, suivis, dates, m, Modifier.apparition(2)) { nav.navigate("dates") }
                Row(Modifier.fillMaxWidth().height(58.dp).apparition(2), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Bouton("Réviser", { lancer("quiz/module/${m.cle}/-1", "Réviser · ${m.nom}") }, Modifier.weight(1f).fillMaxHeight(), StyleBouton.Bleu, Icons.Rounded.PlayArrow)
                    Bouton("Examen blanc", { lancerExamen(m, nav) { formatDemande = true } }, Modifier.weight(1f).fillMaxHeight(), StyleBouton.Inverse, Icons.Rounded.Timer)
                }
                Text(
                    "Examen officiel : ${m.nbQuestionsExamen} questions en ${m.minutesExamen} min, 75 % pour réussir." +
                        if (Programme.nbPartielsMax(m) > 1) " Possible aussi en ${(2..Programme.nbPartielsMax(m)).joinToString(" ou ")} partiels." else "",
                    style = T.petit.copy(fontSize = 12.5.sp, fontWeight = FontWeight.Medium), color = c.discret,
                    modifier = Modifier.padding(horizontal = 6.dp).apparition(3),
                )
                TuileErreurs(Calculs.erreurs(b, suivis, m.code).size, Modifier.apparition(3)) { lancer("quiz/erreurs/${m.cle}/-1", "Mes erreurs · ${m.code}") }
                Text("Chapitres", style = T.sousTitre.copy(fontSize = 15.sp), modifier = Modifier.padding(start = 6.dp, top = 10.dp).apparition(3))
                b.chapitres(m.code).forEachIndexed { i, chapitre ->
                    val idsChap = questions.filter { it.chapitre == chapitre }.map { it.id }
                    val fc = Calculs.avancement(idsChap, suivis)
                    Tuile(Modifier.fillMaxWidth().apparition(4 + i), rayon = 18.dp, onClick = { lancer("quiz/chapitre/${m.cle}/$i", "${m.code} · $chapitre") }) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(chapitre, style = T.choix.copy(fontSize = 15.sp))
                                Text("${idsChap.size} question${if (idsChap.size > 1) "s" else ""}", style = T.petit.copy(fontWeight = FontWeight.Medium), color = c.discret)
                            }
                            Text(pctFin(fc), style = T.petit.copy(fontWeight = FontWeight.Bold))
                            Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = c.discret)
                        }
                        Barre(fc, c.bleu, Modifier.fillMaxWidth().padding(top = 10.dp))
                    }
                }
                }
            }
        }
        }
    }
}
