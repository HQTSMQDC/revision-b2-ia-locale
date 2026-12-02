package fr.revision.b2.ecrans

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import fr.revision.b2.donnees.Calculs
import fr.revision.b2.donnees.Programme
import fr.revision.b2.ui.*
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

private val FORMAT_DATE = DateTimeFormatter.ofPattern("d MMM · HH:mm", Locale.FRENCH)
private fun dateCourte(horodatage: Long): String = Instant.ofEpochMilli(horodatage).atZone(ZoneId.systemDefault()).format(FORMAT_DATE)
private fun secondes(t: Float): String = "${t.roundToInt()} s"

@Composable
fun StatsEcran(nav: NavController) {
    val c = LocalCouleurs.current
    val lancer = LocalLancerSeance.current
    val depot = LocalDepot.current
    val banque by depot.banque.collectAsStateWithLifecycle()
    val suivis by depot.suivis.collectAsStateWithLifecycle()
    val activite by depot.activite.collectAsStateWithLifecycle()
    val examens by depot.examens.collectAsStateWithLifecycle()
    val tentatives by depot.tentativesQD.collectAsStateWithLifecycle()
    val b = banque ?: run { Ecran { Chargement() }; return }

    val tous = b.questions.map { it.id } + b.sujetsQD.map { it.id }
    val global = Calculs.avancement(tous, suivis)
    val acquises = Calculs.acquises(tous, suivis)
    val reponses = suivis.values.sumOf { it.vues }
    val reussite = Calculs.reussite(tous, suivis)
    val temps = Calculs.tempsMoyen(b.questions.map { it.id }, suivis)
    val aujourdhui = Calculs.aujourdhui()
    val serie = Calculs.serie(activite, aujourdhui)
    val parJour = activite.associateBy { it.jour }
    // Chapitres sous le seuil de l'examen (75 % de réussite), les plus faibles d'abord.
    val faibles = Calculs.chapitresFaibles(b, suivis).filter { it.reussite < Programme.SEUIL }.take(5)

    EcranOnglet(actif = 3, nav = nav) {
        TitreOnglet("Ta progression", "Statistiques")
        Tuile(Modifier.fillMaxWidth().apparition(1)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Anneau(global, 92.dp, 9.dp, c.bleu) { Text(pctFin(global), style = T.sousTitre.copy(fontSize = 19.sp)) }
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text("Avancement du programme", style = T.sousTitre)
                    Ligne("$acquises acquise${if (acquises > 1) "s" else ""} sur ${tous.size} (${Calculs.JUSTES_POUR_ACQUERIR} bonnes réponses)")
                    Ligne("$reponses réponse${if (reponses > 1) "s" else ""} · réussite ${reussite?.let(::pct) ?: "—"}")
                    Ligne("Série : $serie jour${if (serie > 1) "s" else ""}")
                    Ligne("Temps moyen : ${temps?.let { "${secondes(it)} par question" } ?: "—"} (examen : ${Programme.SECONDES_PAR_QUESTION} s)")
                }
            }
        }

        Section("Progression", 2)
        Tuile(Modifier.fillMaxWidth().apparition(2)) {
            Text("Questions acquises · 30 jours", style = T.choix.copy(fontSize = 15.sp), modifier = Modifier.padding(bottom = 4.dp))
            val jours30 = (29 downTo 0).map { LocalDate.ofEpochDay(aujourdhui - it) }
            CourbeAvancement(jours30.map { d -> parJour[d.toEpochDay()]?.maitrise?.takeIf { it >= 0f } }, jours30)
        }
        Spacer(Modifier.height(8.dp))
        Tuile(Modifier.fillMaxWidth().apparition(3)) {
            Text("Réponses par jour · 14 jours", style = T.choix.copy(fontSize = 15.sp), modifier = Modifier.padding(bottom = 8.dp))
            BarresReponses(
                (13 downTo 0).map { k ->
                    val d = LocalDate.ofEpochDay(aujourdhui - k)
                    val a = parJour[d.toEpochDay()]
                    if (a == null) JourReponses(d, 0, 0, 0)
                    // Réponses d'avant la version 0.4 : ni justes ni fausses connues, comptées à part.
                    else JourReponses(d, a.justes, a.fausses, (a.reponses - a.justes - a.fausses).coerceAtLeast(0))
                },
            )
        }

        Section("Chapitres à travailler", 4)
        if (faibles.isEmpty()) {
            Tuile(Modifier.fillMaxWidth()) {
                Text(
                    if (suivis.isEmpty()) "Réponds à quelques questions pour voir apparaître tes chapitres les plus fragiles."
                    else "Aucun chapitre sous 75 % de réussite pour l’instant.",
                    style = T.corps, color = c.discret,
                )
            }
        } else {
            faibles.forEachIndexed { i, s ->
                Tuile(
                    Modifier.fillMaxWidth().apparition(5 + i), rayon = 18.dp, padding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                    onClick = { lancer("quiz/chapitre/${s.module.cle}/${s.index}", "${s.module.code} · ${s.chapitre}") },
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Column(Modifier.weight(1f)) {
                            Text("${s.module.code} · ${s.chapitre}", style = T.choix.copy(fontSize = 14.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                "${s.reponses} réponse${if (s.reponses > 1) "s" else ""} · ${pctFin(s.avancement)} acquis",
                                style = T.petit.copy(fontWeight = FontWeight.Medium), color = c.discret,
                            )
                        }
                        val ok = s.reussite >= Programme.SEUIL
                        Puce("Réussite ${pct(s.reussite)}", couleur = if (ok) c.ok else c.orange, fond = (if (ok) c.ok else c.orange).copy(alpha = 0.14f))
                        Icon(Icons.Rounded.ChevronRight, contentDescription = "Réviser ce chapitre", tint = c.discret)
                    }
                }
                Spacer(Modifier.height(6.dp))
            }
        }

        Section("Par module", 10)
        Programme.modules.forEachIndexed { i, m ->
            val ids = if (m.estQD) b.sujetsQD.map { it.id } else b.duModule(m.code).map { it.id }
            val f = Calculs.avancement(ids, suivis)
            val vues = ids.count { it in suivis }
            val r = Calculs.reussite(ids, suivis)
            val t = if (m.estQD) null else Calculs.tempsMoyen(ids, suivis)
            Tuile(Modifier.fillMaxWidth().apparition(11 + i), rayon = 18.dp, padding = PaddingValues(horizontal = 14.dp, vertical = 12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(m.code, style = T.sousTitre.copy(fontSize = 15.sp), color = if (m.estQD) c.orange else c.texte, modifier = Modifier.width(56.dp))
                    Column(Modifier.weight(1f)) {
                        Barre(f, if (m.estQD) c.orange else c.bleu, Modifier.fillMaxWidth(), hauteur = 6.dp)
                        Text(
                            if (ids.isEmpty()) "Pas encore de questions"
                            else "$vues/${ids.size} vues · réussite ${r?.let(::pct) ?: "—"}" + (t?.let { " · ${secondes(it)}" } ?: ""),
                            style = T.petit.copy(fontWeight = FontWeight.Medium), color = c.discret, modifier = Modifier.padding(top = 6.dp),
                        )
                    }
                    Text(pctFin(f), style = T.petit.copy(fontSize = 13.sp, fontWeight = FontWeight.Bold))
                }
            }
            Spacer(Modifier.height(6.dp))
        }

        Section("Examens blancs", 22)
        if (examens.isEmpty()) {
            Tuile(Modifier.fillMaxWidth()) { Text("Aucun examen blanc pour l’instant.", style = T.corps, color = c.discret) }
        } else {
            examens.take(10).forEach { e ->
                val f = e.justes.toFloat() / e.total.coerceAtLeast(1)
                LigneResultat(
                    e.module + if (e.partie.isNotEmpty()) " · ${e.partie}" else "",
                    "${dateCourte(e.horodatage)} · ${e.justes}/${e.total} · ${duree(e.dureeSec)}", f,
                )
            }
        }
        Section("M7 QD", 23)
        if (tentatives.isEmpty()) {
            Tuile(Modifier.fillMaxWidth()) { Text("Aucun sujet traité pour l’instant.", style = T.corps, color = c.discret) }
        } else {
            tentatives.take(10).forEach { t ->
                val sujet = b.sujet(t.sujetId)?.sujet ?: t.sujetId
                val f = t.coches.toFloat() / t.total.coerceAtLeast(1)
                LigneResultat(sujet, "${dateCourte(t.horodatage)}${if (t.erreurImportante) " · erreur importante" else ""}", f, valide = f >= Programme.SEUIL && !t.erreurImportante)
            }
        }
    }
}

@Composable
private fun Ligne(texte: String) {
    Text(texte, style = T.petit.copy(fontSize = 13.sp, fontWeight = FontWeight.Medium), color = LocalCouleurs.current.discret)
}

@Composable
private fun Section(titre: String, index: Int) {
    Text(titre, style = T.sousTitre.copy(fontSize = 15.sp), modifier = Modifier.padding(start = 6.dp, top = 18.dp, bottom = 8.dp).apparition(index))
}

@Composable
private fun LigneResultat(titre: String, detail: String, f: Float, valide: Boolean = f >= Programme.SEUIL) {
    val c = LocalCouleurs.current
    Tuile(Modifier.fillMaxWidth(), rayon = 18.dp, padding = PaddingValues(horizontal = 14.dp, vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(Modifier.weight(1f)) {
                Text(titre, style = T.choix.copy(fontSize = 14.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(detail, style = T.petit.copy(fontWeight = FontWeight.Medium), color = c.discret)
            }
            Puce(pct(f), couleur = if (valide) c.ok else c.orange, fond = (if (valide) c.ok else c.orange).copy(alpha = 0.14f))
        }
    }
    Spacer(Modifier.height(6.dp))
}
