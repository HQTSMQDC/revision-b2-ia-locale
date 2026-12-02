package fr.revision.b2.ecrans

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Event
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDefaults
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import fr.revision.b2.donnees.Banque
import fr.revision.b2.donnees.Calculs
import fr.revision.b2.donnees.ModuleB2
import fr.revision.b2.donnees.Programme
import fr.revision.b2.donnees.Suivi
import fr.revision.b2.ui.*
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/** Saisie des dates d'examen, module par module, quand elles sont connues. */
@Composable
fun DatesEcran(nav: NavController) {
    val c = LocalCouleurs.current
    val reglages = LocalReglages.current
    val depot = LocalDepot.current
    val dates by reglages.datesExamen.collectAsStateWithLifecycle()
    val banque by depot.banque.collectAsStateWithLifecycle()
    val suivis by depot.suivis.collectAsStateWithLifecycle()
    var pour by remember { mutableStateOf<ModuleB2?>(null) }

    Ecran {
        Column(Modifier.fillMaxSize()) {
            EnTete("Quand tu les connais", "Dates d’examen", { nav.popBackStack() }, Icons.AutoMirrored.Rounded.ArrowBack, droite = {
                Text("${dates.size}", style = T.sousTitre.copy(fontSize = 14.sp))
            })
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(top = 8.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Tuile(Modifier.fillMaxWidth().apparition(1)) {
                    Text(
                        "Touche un module pour choisir sa date. L’appli affiche alors le compte à rebours et un objectif de nouvelles questions par jour, pour avoir tout vu avant l’examen.",
                        style = T.corps.copy(fontSize = 14.sp), color = c.texte2,
                    )
                }
                Programme.modules.forEachIndexed { i, m ->
                    val date = dates[m.code]
                    val jours = date?.let { Calculs.joursAvant(it) }
                    Tuile(Modifier.fillMaxWidth().apparition(2 + i), rayon = 18.dp, padding = PaddingValues(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 12.dp), onClick = { pour = m }) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(m.code, style = T.sousTitre, modifier = Modifier.width(62.dp), color = if (m.estQD) c.orange else c.texte)
                            Column(Modifier.weight(1f)) {
                                Text(m.nom, style = T.choix.copy(fontSize = 15.sp))
                                if (date == null) {
                                    Text("Pas encore de date", style = T.petit.copy(fontWeight = FontWeight.Medium), color = c.discret)
                                } else {
                                    Text(dateLongue(date).replaceFirstChar { it.uppercase() }, style = T.petit.copy(fontSize = 13.sp, fontWeight = FontWeight.Medium), color = c.bleu)
                                    val b = banque
                                    if (b != null && jours != null && jours >= 0) {
                                        Text(objectifTexte(b, suivis, m, jours), style = T.petit.copy(fontWeight = FontWeight.Medium), color = c.discret)
                                    }
                                }
                            }
                            if (date != null && jours != null) {
                                Puce(jMoins(jours), couleur = if (jours < 0) c.discret else c.orange, fond = (if (jours < 0) c.discret else c.orange).copy(alpha = 0.14f))
                                Box(
                                    Modifier.size(40.dp).clip(CircleShape).clickable { reglages.choisirDateExamen(m.code, null) },
                                    contentAlignment = Alignment.Center,
                                ) { Icon(Icons.Rounded.Close, contentDescription = "Effacer la date", tint = c.discret) }
                            } else {
                                Icon(Icons.Rounded.Event, contentDescription = null, tint = c.discret, modifier = Modifier.padding(end = 8.dp))
                            }
                        }
                    }
                }
            }
        }
    }
    pour?.let { m ->
        ChoixDate(dates[m.code], onFermer = { pour = null }) { date ->
            reglages.choisirDateExamen(m.code, date)
            pour = null
        }
    }
}

/**
 * Tuile de date d'examen. Sur l'accueil (`module` = null) : le prochain examen à venir, tous modules confondus.
 * Sur l'écran d'un module : la date de ce module. Sans date : invitation à l'ajouter.
 */
@Composable
fun TuileDateExamen(
    b: Banque,
    suivis: Map<String, Suivi>,
    dates: Map<String, LocalDate>,
    module: ModuleB2?,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val c = LocalCouleurs.current
    val cible = if (module != null) {
        dates[module.code]?.let { module to it }
    } else {
        dates.filter { Calculs.joursAvant(it.value) >= 0 }.minByOrNull { it.value }
            ?.let { (code, date) -> Programme.parCode(code)?.let { it to date } }
    }
    Tuile(modifier.fillMaxWidth(), padding = PaddingValues(start = 16.dp, end = 14.dp, top = 14.dp, bottom = 14.dp), onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(
                Modifier.size(40.dp).clip(RoundedCornerShape(13.dp)).background(c.orange.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Rounded.Event, contentDescription = null, tint = c.orange) }
            Column(Modifier.weight(1f)) {
                if (cible == null) {
                    Text(if (module == null) "Dates d’examen" else "Date d’examen", style = T.sousTitre.copy(fontSize = 16.sp))
                    Text(if (module == null) "À ajouter quand tu les connais" else "À ajouter quand tu la connais", style = T.petit.copy(fontSize = 12.5.sp, fontWeight = FontWeight.Medium), color = c.discret)
                } else {
                    val (m, date) = cible
                    val jours = Calculs.joursAvant(date)
                    Text(if (module == null) "Prochain examen : ${m.code}" else "Examen", style = T.sousTitre.copy(fontSize = 16.sp))
                    Text(
                        dateLongue(date).replaceFirstChar { it.uppercase() } + " · " + compteARebours(jours),
                        style = T.petit.copy(fontSize = 12.5.sp, fontWeight = FontWeight.Medium), color = c.discret,
                    )
                    if (jours >= 0) Text(objectifTexte(b, suivis, m, jours), style = T.petit.copy(fontSize = 12.5.sp, fontWeight = FontWeight.Medium), color = c.orange)
                }
            }
            if (cible != null) {
                Text(jMoins(Calculs.joursAvant(cible.second)), style = T.grand.copy(fontSize = 22.sp, lineHeight = 26.sp), color = c.orange)
            } else {
                Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = c.discret)
            }
        }
    }
}

/** « Objectif : 12 questions à acquérir par jour », ou tout est déjà acquis. */
fun objectifTexte(b: Banque, suivis: Map<String, Suivi>, m: ModuleB2, jours: Long): String {
    val restantes = Calculs.nonAcquises(b, suivis, m)
    if (restantes == 0) return "Tout est acquis : place aux révisions"
    val n = Calculs.objectifJour(restantes, jours)
    val quoi = when {
        m.estQD && n > 1 -> "sujets"
        m.estQD -> "sujet"
        n > 1 -> "questions"
        else -> "question"
    }
    return "Objectif : $n $quoi à acquérir par jour"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChoixDate(initiale: LocalDate?, onFermer: () -> Unit, onChoisir: (LocalDate) -> Unit) {
    val c = LocalCouleurs.current
    val aujourdhui = LocalDate.now()
    val minimum = aujourdhui.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    val etat = rememberDatePickerState(
        initialSelectedDateMillis = initiale?.atStartOfDay(ZoneOffset.UTC)?.toInstant()?.toEpochMilli(),
        selectableDates = object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long): Boolean = utcTimeMillis >= minimum
            override fun isSelectableYear(year: Int): Boolean = year >= aujourdhui.year
        },
    )
    val couleurs = DatePickerDefaults.colors(containerColor = c.tuile)
    DatePickerDialog(
        onDismissRequest = onFermer,
        confirmButton = {
            TextButton(
                enabled = etat.selectedDateMillis != null,
                onClick = { etat.selectedDateMillis?.let { onChoisir(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()) } },
            ) { Text("Valider", color = c.bleu, style = T.sousTitre.copy(fontSize = 15.sp)) }
        },
        dismissButton = { TextButton(onClick = onFermer) { Text("Annuler", color = c.discret) } },
        colors = couleurs,
    ) {
        DatePicker(state = etat, colors = couleurs)
    }
}
