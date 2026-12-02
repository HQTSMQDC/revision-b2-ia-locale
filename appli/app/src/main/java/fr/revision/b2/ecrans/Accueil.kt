package fr.revision.b2.ecrans

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Book
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.NorthEast
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import fr.revision.b2.donnees.Banque
import fr.revision.b2.routeIA
import fr.revision.b2.donnees.Calculs
import fr.revision.b2.donnees.ModuleB2
import fr.revision.b2.donnees.Programme
import fr.revision.b2.donnees.Suivi
import fr.revision.b2.ui.*
import kotlin.math.roundToInt

@Composable
fun AccueilEcran(nav: NavController) {
    val c = LocalCouleurs.current
    val lancer = LocalLancerSeance.current
    val depot = LocalDepot.current
    val banque by depot.banque.collectAsStateWithLifecycle()
    val suivis by depot.suivis.collectAsStateWithLifecycle()
    val activite by depot.activite.collectAsStateWithLifecycle()
    val dates by LocalReglages.current.datesExamen.collectAsStateWithLifecycle()
    val b = banque ?: run { Ecran { Chargement() }; return }

    val jour = Calculs.aujourdhui()
    val global = Calculs.avancement(b.questions.map { it.id } + b.sujetsQD.map { it.id }, suivis)
    val dues = Calculs.aRevoir(b, suivis, jour).size
    val serie = Calculs.serie(activite, jour)

    EcranOnglet(actif = 0, nav = nav) {
        TitreOnglet(dateDuJour(), "Révision B2") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(
                    Modifier.size(42.dp).clip(CircleShape).background(c.tuile2).clickable { nav.navigate(routeIA()) },
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Rounded.AutoAwesome, contentDescription = "Demander au cours (IA)", tint = c.bleu) }
                Box(
                    Modifier.size(42.dp).clip(CircleShape).background(c.tuile2).clickable { nav.navigate("glossaire") },
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Rounded.Book, contentDescription = "Glossaire") }
                Box(
                    Modifier.size(42.dp).clip(CircleShape).background(c.tuile2).clickable { nav.navigate("recherche") },
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Rounded.Search, contentDescription = "Rechercher") }
                Box(
                    Modifier.size(42.dp).clip(CircleShape).background(c.tuile2).clickable { nav.navigate("reglages") },
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Rounded.Settings, contentDescription = "Paramètres") }
            }
        }
        BandeauBanque(b, Modifier.apparition(1))
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Tuile(
                Modifier.weight(1.15f).fillMaxHeight().apparition(1),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                Text("Programme", style = T.petit, color = c.discret, modifier = Modifier.fillMaxWidth())
                Anneau(global, 120.dp, 12.dp, c.bleu, Modifier.padding(vertical = 8.dp)) {
                    Text(pctFin(global), style = T.grand.copy(fontSize = 26.sp))
                }
                Text("acquis", style = T.petit.copy(fontSize = 13.sp, fontWeight = FontWeight.Medium), color = c.discret)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                TuileChiffre(
                    "À revoir", "$dues", Icons.Rounded.History, Modifier.apparition(2),
                    fond = c.bleu, encre = Color.White, discret = Color.White.copy(alpha = 0.78f),
                    onClick = { lancer("quiz/revision/-/-1", "Révision du jour") },
                )
                TuileChiffre("Série", "$serie j", Icons.Rounded.LocalFireDepartment, Modifier.apparition(3), iconeCouleur = c.orange)
            }
        }
        Spacer(Modifier.height(10.dp))
        Tuile(
            Modifier.fillMaxWidth().apparition(4), fond = c.inverse, bord = false,
            padding = PaddingValues(start = 18.dp, end = 16.dp, top = 16.dp, bottom = 16.dp),
            onClick = { nav.navigate("examens") },
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Examen blanc", style = T.sousTitre, color = c.surInverse)
                    Text("Tirage aléatoire · chrono officiel", style = T.petit.copy(fontSize = 12.5.sp, fontWeight = FontWeight.Medium), color = c.surInverse.copy(alpha = 0.6f))
                }
                Box(Modifier.size(44.dp).clip(CircleShape).background(c.surInverse), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.NorthEast, contentDescription = null, tint = c.inverse)
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        TuileErreurs(Calculs.erreurs(b, suivis, null).size, Modifier.apparition(5)) { lancer("quiz/erreurs/-/-1", "Mes erreurs") }
        Spacer(Modifier.height(10.dp))
        TuileDateExamen(b, suivis, dates, null, Modifier.apparition(5)) { nav.navigate("dates") }
        Row(Modifier.fillMaxWidth().padding(start = 6.dp, end = 6.dp, top = 18.dp, bottom = 10.dp).apparition(5)) {
            Text("Modules", style = T.sousTitre.copy(fontSize = 15.sp), modifier = Modifier.weight(1f))
            Text("${Programme.modules.size}", style = T.petit.copy(fontSize = 13.sp, fontWeight = FontWeight.Medium), color = c.discret)
        }
        Programme.modules.chunked(3).forEachIndexed { ligne, modules ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                modules.forEachIndexed { col, m ->
                    TuileModule(m, b, suivis, Modifier.weight(1f).apparition(6 + ligne * 3 + col)) {
                        nav.navigate(if (m.estQD) "qd" else "module/${m.cle}")
                    }
                }
                repeat(3 - modules.size) { Spacer(Modifier.weight(1f)) }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
fun TuileChiffre(
    libelle: String,
    valeur: String,
    icone: ImageVector,
    modifier: Modifier = Modifier,
    fond: Color = LocalCouleurs.current.tuile,
    encre: Color = LocalCouleurs.current.texte,
    discret: Color = LocalCouleurs.current.discret,
    iconeCouleur: Color = encre,
    sousTexte: String? = null,
    onClick: (() -> Unit)? = null,
) {
    Tuile(modifier.fillMaxWidth(), fond = fond, bord = fond == LocalCouleurs.current.tuile, onClick = onClick) {
        Row(verticalAlignment = Alignment.Top) {
            Text(libelle, style = T.petit, color = discret, modifier = Modifier.weight(1f))
            Icon(icone, contentDescription = null, tint = iconeCouleur, modifier = Modifier.size(21.dp))
        }
        Text(valeur, style = T.grand, color = encre, modifier = Modifier.padding(top = 6.dp))
        if (sousTexte != null) Text(sousTexte, style = T.petit.copy(fontWeight = FontWeight.Medium, fontSize = 13.sp), color = discret)
    }
}

@Composable
private fun TuileModule(m: ModuleB2, b: Banque, suivis: Map<String, Suivi>, modifier: Modifier, onClick: () -> Unit) {
    val c = LocalCouleurs.current
    val ids = if (m.estQD) b.sujetsQD.map { it.id } else b.duModule(m.code).map { it.id }
    val f = Calculs.avancement(ids, suivis)
    val accent = if (m.estQD) c.orange else c.bleu
    Tuile(
        modifier,
        degrade = if (m.estQD) Brush.linearGradient(listOf(c.orange.copy(alpha = 0.16f), c.tuile), end = androidx.compose.ui.geometry.Offset(260f, 320f)) else null,
        rayon = 18.dp,
        padding = PaddingValues(12.dp),
        onClick = onClick,
    ) {
        Text(m.code, style = T.grand.copy(fontSize = 19.sp, lineHeight = 22.sp), maxLines = 1)
        Text(
            m.court, style = T.petit.copy(fontSize = 11.5.sp, fontWeight = FontWeight.Medium), color = c.discret,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 1.dp, bottom = 10.dp),
        )
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Barre(f, accent, Modifier.weight(1f))
            Text("${(f * 100).roundToInt()}", style = T.petit.copy(fontSize = 11.5.sp, fontWeight = FontWeight.Bold))
        }
    }
}

/** Accès au mode « Mes erreurs » : les questions ratées à la dernière tentative. */
@Composable
fun TuileErreurs(nb: Int, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val c = LocalCouleurs.current
    val actif = nb > 0
    Tuile(
        modifier.fillMaxWidth(), fond = if (actif) c.koFond else c.tuile, bord = !actif,
        padding = PaddingValues(start = 16.dp, end = 12.dp, top = 14.dp, bottom = 14.dp),
        onClick = if (actif) onClick else null,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(
                Modifier.size(40.dp).clip(RoundedCornerShape(13.dp)).background(if (actif) c.ko.copy(alpha = 0.18f) else c.tuile2),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Rounded.Replay, contentDescription = null, tint = if (actif) c.ko else c.discret) }
            Column(Modifier.weight(1f)) {
                Text("Mes erreurs", style = T.sousTitre.copy(fontSize = 16.sp))
                Text(
                    if (actif) "Questions ratées à ta dernière tentative" else "Aucune erreur à revoir",
                    style = T.petit.copy(fontSize = 12.5.sp, fontWeight = FontWeight.Medium), color = c.discret,
                )
            }
            if (actif) {
                Text("$nb", style = T.grand.copy(fontSize = 24.sp, lineHeight = 28.sp))
                Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = c.discret)
            }
        }
    }
}
