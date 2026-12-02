package fr.revision.b2.ecrans

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import fr.revision.b2.donnees.ModuleB2
import fr.revision.b2.donnees.Programme
import fr.revision.b2.donnees.notes
import fr.revision.b2.donnees.parties
import fr.revision.b2.ui.*

/** Choix du module pour un examen blanc aux conditions officielles. */
@Composable
fun ExamensEcran(nav: NavController) {
    val c = LocalCouleurs.current
    val depot = LocalDepot.current
    val banque by depot.banque.collectAsStateWithLifecycle()
    val examens by depot.examens.collectAsStateWithLifecycle()
    val series by depot.seriesEnCours.collectAsStateWithLifecycle()
    var formatPour by remember { mutableStateOf<ModuleB2?>(null) }
    val b = banque ?: run { Ecran { Chargement() }; return }

    EcranOnglet(actif = 2, nav = nav) {
        TitreOnglet("Conditions officielles Part-66", "Examen blanc")
        Tuile(Modifier.fillMaxWidth().apparition(1)) {
            Text(
                "Tirage aléatoire, 75 s par question en moyenne, 75 % pour réussir. La correction s’affiche à la fin, comme le jour de l’examen.",
                style = T.corps.copy(fontSize = 14.sp), color = c.texte2,
            )
        }
        Spacer(Modifier.height(8.dp))
        Programme.modules.forEachIndexed { i, m ->
            val dispo = if (m.estQD) b.sujetsQD.size else b.duModule(m.code).size
            val dernier = if (m.estQD) null else examens.firstOrNull { it.module == m.code }
            val serie = series.firstOrNull { it.module == m.code }
            Tuile(
                Modifier.fillMaxWidth().apparition(2 + i), rayon = 18.dp,
                onClick = if (dispo > 0) ({ lancerExamen(m, nav) { formatPour = m } }) else null,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(m.code, style = T.sousTitre, modifier = Modifier.width(62.dp), color = if (m.estQD) c.orange else c.texte)
                    Column(Modifier.weight(1f)) {
                        Text(m.nom, style = T.choix.copy(fontSize = 15.sp))
                        Text(
                            when {
                                m.estQD -> "${Programme.SUJETS_QD_EXAMEN} sujets · 2 × ${Programme.MINUTES_PAR_SUJET_QD} min"
                                Programme.nbPartielsMax(m) > 1 -> "${m.nbQuestionsExamen} questions · ${m.minutesExamen} min · ou en partiels"
                                else -> "${m.nbQuestionsExamen} questions · ${m.minutesExamen} min"
                            },
                            style = T.petit.copy(fontWeight = FontWeight.Medium), color = c.discret,
                        )
                        Text(
                            when {
                                serie != null -> "Partiel ${serie.notes().size + 1} sur ${serie.nbParties} à passer"
                                dispo == 0 -> "Pas encore de questions"
                                else -> "$dispo disponible${if (dispo > 1) "s" else ""}"
                            },
                            style = T.petit.copy(fontWeight = FontWeight.Medium),
                            color = when {
                                serie != null -> c.orange
                                dispo == 0 -> c.discret
                                else -> c.bleu
                            },
                        )
                    }
                    dernier?.let {
                        val f = it.justes.toFloat() / it.total.coerceAtLeast(1)
                        Puce(pct(f), couleur = if (f >= Programme.SEUIL) c.ok else c.orange, fond = (if (f >= Programme.SEUIL) c.ok else c.orange).copy(alpha = 0.14f))
                    }
                    if (dispo > 0) Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = c.discret)
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
    formatPour?.let { m -> DialogueFormatExamen(m, nav) { formatPour = null } }
}

/** Lance l'examen blanc d'un module ; pour un module découpable en partiels (M13), demande d'abord le format. */
fun lancerExamen(m: ModuleB2, nav: NavController, demanderFormat: () -> Unit) {
    when {
        m.estQD -> nav.navigate("qdsujet/examen")
        Programme.nbPartielsMax(m) > 1 -> demanderFormat()
        else -> nav.navigate("quiz/examen/${m.cle}/-1")
    }
}

/**
 * Format de l'examen blanc d'un module long (Part-66 App. II pt 1.12) : complet, en 2 ou en 3 partiels.
 * Si une série de partiels est en cours, propose de la continuer ou de l'abandonner.
 */
@Composable
fun DialogueFormatExamen(m: ModuleB2, nav: NavController, onFermer: () -> Unit) {
    val c = LocalCouleurs.current
    val depot = LocalDepot.current
    val banque by depot.banque.collectAsStateWithLifecycle()
    val series by depot.seriesEnCours.collectAsStateWithLifecycle()
    val serie = series.firstOrNull { it.module == m.code }
    val dispo = banque?.duModule(m.code)?.size ?: 0
    val total = minOf(dispo, m.nbQuestionsExamen)
    val parQuestion = Programme.SECONDES_PAR_QUESTION
    fun lancer(route: String) {
        onFermer()
        nav.navigate(route)
    }

    AlertDialog(
        onDismissRequest = onFermer,
        containerColor = c.tuile,
        shape = RoundedCornerShape(28.dp),
        title = { Text("Examen blanc ${m.code}", style = T.sousTitre.copy(fontSize = 20.sp)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (serie != null) {
                    val tailles = serie.parties().map { it.size }
                    val prochain = serie.notes().size
                    SeriePartielsTuile(serie.nbParties, serie.notes(), tailles = tailles)
                    OptionFormat(
                        "Continuer : partiel ${prochain + 1} sur ${serie.nbParties}",
                        tailles.getOrNull(prochain)?.let { "$it questions · ${dureeLongue(it * parQuestion)}" } ?: "",
                        accent = true,
                    ) { lancer("quiz/partiel/${m.cle}/0") }
                    TextButton(onClick = { depot.abandonnerSerie(m.code) }) {
                        Text("Abandonner cette série", color = c.ko, style = T.choix.copy(fontSize = 14.sp))
                    }
                } else {
                    OptionFormat("Examen complet", "$total questions · ${dureeLongue(total * parQuestion)}") {
                        lancer("quiz/examen/${m.cle}/-1")
                    }
                    for (k in 2..Programme.nbPartielsMax(m)) {
                        if (total < k) continue
                        val tailles = Programme.taillesPartiels(total, k)
                        OptionFormat(
                            "En $k partiels",
                            tailles.joinToString(" + ") + " questions\n" + tailles.joinToString(" + ") { dureeLongue(it * parQuestion) },
                        ) { lancer("quiz/partiel/${m.cle}/$k") }
                    }
                    Text(
                        "Part-66 (Appendix II, pt 1.12) : chaque partiel se réussit avec 75 %, sans moyenne entre partiels. " +
                            "Ensemble, ils couvrent tout le module, chapitre par chapitre. Tu peux les passer à des jours différents.",
                        style = T.petit.copy(fontSize = 12.5.sp, fontWeight = FontWeight.Medium), color = c.discret,
                    )
                    if (total < m.nbQuestionsExamen) {
                        Text(
                            "Banque incomplète : $dispo question${if (dispo > 1) "s" else ""} disponible${if (dispo > 1) "s" else ""} sur ${m.nbQuestionsExamen} à l’examen officiel.",
                            style = T.petit.copy(fontSize = 12.5.sp, fontWeight = FontWeight.Medium), color = c.orange,
                        )
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onFermer) { Text("Annuler", color = c.discret) } },
    )
}

@Composable
private fun OptionFormat(titre: String, detail: String, accent: Boolean = false, onClick: () -> Unit) {
    val c = LocalCouleurs.current
    Tuile(
        Modifier.fillMaxWidth(), fond = if (accent) c.inverse else c.tuile2, bord = false, rayon = 16.dp,
        padding = PaddingValues(horizontal = 16.dp, vertical = 12.dp), onClick = onClick,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(titre, style = T.choix.copy(fontSize = 16.sp), color = if (accent) c.surInverse else c.texte)
                if (detail.isNotEmpty()) {
                    Text(
                        detail, style = T.petit.copy(fontSize = 12.5.sp, fontWeight = FontWeight.Medium),
                        color = if (accent) c.surInverse.copy(alpha = 0.65f) else c.discret,
                    )
                }
            }
            Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = if (accent) c.surInverse else c.discret)
        }
    }
}
