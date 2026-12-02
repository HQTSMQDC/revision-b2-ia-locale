package fr.revision.b2.ecrans

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import fr.revision.b2.routeIA
import fr.revision.b2.donnees.Banque
import fr.revision.b2.donnees.Calculs
import fr.revision.b2.donnees.Programme
import fr.revision.b2.donnees.Question
import fr.revision.b2.donnees.SujetQD
import fr.revision.b2.ui.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.Normalizer

private const val MAX_RESULTATS = 100

/**
 * Minuscules et sans accents, en gardant la longueur du texte (un caractère pour un caractère),
 * pour pouvoir surligner les mots trouvés au bon endroit dans le texte d'origine.
 */
fun normaliser(texte: String): String = buildString(texte.length) {
    for (ch in texte) {
        if (ch.code < 128) {
            append(ch.lowercaseChar())
        } else {
            val decompose = Normalizer.normalize(ch.toString(), Normalizer.Form.NFD)
            val base = decompose.firstOrNull { Character.getType(it) != Character.NON_SPACING_MARK.toInt() } ?: ch
            append(base.lowercaseChar())
        }
    }
}

/** Un élément cherchable : une question ou un sujet M7 QD, avec tout son texte normalisé. */
private class Entree(val question: Question?, val sujet: SujetQD?, val module: String, val chapitre: String, val titre: String, val texte: String) {
    val id: String get() = question?.id ?: sujet!!.id
}

private fun indexer(b: Banque): List<Entree> =
    b.questions.map { q ->
        Entree(
            q, null, q.module, q.chapitre, q.enonce,
            normaliser(listOf(q.enonce, q.chapitre, q.explication, q.source.fichier, q.id).plus(q.choix).joinToString(" \n ")),
        )
    } + b.sujetsQD.map { s ->
        Entree(
            null, s, "M7 QD", s.chapitre, s.sujet,
            normaliser((listOf(s.sujet, s.chapitre, s.reponseModele, s.source.fichier, s.id) + s.pointsCles.map { it.texte }).joinToString(" \n ")),
        )
    }

/** Le texte avec les mots cherchés surlignés. */
fun surligner(texte: String, mots: List<String>, style: SpanStyle): AnnotatedString {
    val norm = normaliser(texte)
    val marques = BooleanArray(texte.length)
    for (mot in mots) {
        var i = norm.indexOf(mot)
        while (i >= 0) {
            for (k in i until minOf(i + mot.length, texte.length)) marques[k] = true
            i = norm.indexOf(mot, i + 1)
        }
    }
    return buildAnnotatedString {
        var k = 0
        while (k < texte.length) {
            val debut = k
            val marque = marques[k]
            while (k < texte.length && marques[k] == marque) k++
            if (marque) withStyle(style) { append(texte.substring(debut, k)) } else append(texte.substring(debut, k))
        }
    }
}

@Composable
fun RechercheEcran(nav: NavController) {
    val c = LocalCouleurs.current
    val depot = LocalDepot.current
    val banque by depot.banque.collectAsStateWithLifecycle()
    val suivis by depot.suivis.collectAsStateWithLifecycle()
    var requete by rememberSaveable { mutableStateOf("") }
    var filtre by rememberSaveable { mutableStateOf<String?>(null) }
    var ouvert by rememberSaveable { mutableStateOf<String?>(null) }
    var aSignaler by remember { mutableStateOf<Pair<String, String>?>(null) }
    val focus = remember { FocusRequester() }

    // Index construit une fois, en arrière-plan.
    val index by produceState<List<Entree>?>(null, banque) {
        val b = banque ?: return@produceState
        value = withContext(Dispatchers.Default) { indexer(b) }
    }
    val mots = remember(requete) { normaliser(requete).split(Regex("\\s+")).filter { it.isNotEmpty() } }
    val active = mots.sumOf { it.length } >= 2
    val resultats = remember(index, mots, filtre) {
        if (!active) emptyList() else index.orEmpty().filter { e -> (filtre == null || e.module == filtre) && mots.all { e.texte.contains(it) } }
    }
    val termesTrouves = remember(banque, mots, filtre) {
        if (!active) emptyList()
        else banque?.glossaire.orEmpty().filter { t -> (filtre == null || t.module == filtre) && mots.all { texteTerme(t).contains(it) } }
    }
    LaunchedEffect(Unit) { focus.requestFocus() }

    Ecran {
        Column(Modifier.fillMaxSize()) {
            EnTete("Questions et sujets M7 QD", "Recherche", { nav.popBackStack() }, Icons.AutoMirrored.Rounded.ArrowBack)
            // Champ de recherche
            Tuile(Modifier.fillMaxWidth().padding(top = 8.dp).apparition(1), rayon = 18.dp, padding = PaddingValues(start = 14.dp, end = 6.dp)) {
                Row(Modifier.height(54.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(Icons.Rounded.Search, contentDescription = null, tint = c.discret)
                    BasicTextField(
                        value = requete,
                        onValueChange = { requete = it; ouvert = null },
                        singleLine = true,
                        textStyle = T.choix.copy(fontSize = 16.sp, color = c.texte),
                        cursorBrush = SolidColor(c.bleu),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        modifier = Modifier.weight(1f).focusRequester(focus),
                        decorationBox = { champ ->
                            Box(contentAlignment = Alignment.CenterStart) {
                                if (requete.isEmpty()) Text("Mot-clé : ARINC, Zener, couple…", style = T.choix.copy(fontSize = 16.sp, fontWeight = FontWeight.Medium), color = c.discret)
                                champ()
                            }
                        },
                    )
                    if (requete.isNotEmpty()) {
                        Box(
                            Modifier.size(40.dp).clip(CircleShape).clickable { requete = ""; ouvert = null },
                            contentAlignment = Alignment.Center,
                        ) { Icon(Icons.Rounded.Cancel, contentDescription = "Effacer", tint = c.discret) }
                    }
                }
            }
            // Filtre par module
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 10.dp).apparition(2),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                PuceFiltre("Tous", filtre == null) { filtre = null }
                Programme.modules.forEach { m -> PuceFiltre(m.code, filtre == m.code) { filtre = if (filtre == m.code) null else m.code } }
            }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                when {
                    index == null -> Chargement()
                    !active -> Text(
                        "Tape au moins 2 lettres. Accents et majuscules ne comptent pas ; avec plusieurs mots, tous doivent apparaître.",
                        style = T.corps.copy(fontSize = 14.sp), color = c.discret, modifier = Modifier.padding(horizontal = 6.dp),
                    )
                    resultats.isEmpty() && termesTrouves.isEmpty() -> Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            "Aucun résultat dans les questions de l’appli. L’IA peut chercher dans tous tes cours :",
                            style = T.corps, color = c.discret, modifier = Modifier.padding(horizontal = 6.dp),
                        )
                        BoutonIA("Demander au cours") { nav.navigate(routeIA(requete.trim())) }
                    }
                    else -> {
                        if (termesTrouves.isNotEmpty()) {
                            Etiquette("Abréviations", Modifier.padding(horizontal = 6.dp))
                            termesTrouves.take(5).forEach { t -> FicheTerme(t, mots) { aSignaler = t.id to "${t.sigle} : ${t.developpe}" } }
                            if (resultats.isNotEmpty()) Etiquette("Questions", Modifier.padding(start = 6.dp, top = 8.dp))
                        }
                        if (resultats.isNotEmpty()) Text(
                            "${resultats.size} résultat${if (resultats.size > 1) "s" else ""}" + if (resultats.size > MAX_RESULTATS) " · les $MAX_RESULTATS premiers" else "",
                            style = T.petit.copy(fontSize = 13.sp), color = c.discret, modifier = Modifier.padding(horizontal = 6.dp),
                        )
                        resultats.take(MAX_RESULTATS).forEach { e ->
                            Resultat(
                                e, mots, suivis[e.id], ouvert = ouvert == e.id,
                                onBascule = { ouvert = if (ouvert == e.id) null else e.id },
                                onSignaler = { aSignaler = e.id to e.titre },
                                nav = nav,
                                banque = banque,
                            )
                        }
                    }
                }
            }
        }
    }
    aSignaler?.let { (id, enonce) ->
        DialogueSignalement(enonce, onFermer = { aSignaler = null }) { type, commentaire ->
            depot.signaler(id, type, commentaire)
            aSignaler = null
        }
    }
}

@Composable
private fun PuceFiltre(libelle: String, choisi: Boolean, onClick: () -> Unit) {
    val c = LocalCouleurs.current
    Text(
        libelle,
        style = T.petit.copy(fontSize = 13.sp, fontWeight = FontWeight.Bold),
        color = if (choisi) c.surInverse else c.texte,
        modifier = Modifier.clip(CircleShape).background(if (choisi) c.inverse else c.tuile2).clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
    )
}

@Composable
private fun Resultat(
    e: Entree,
    mots: List<String>,
    suivi: fr.revision.b2.donnees.Suivi?,
    ouvert: Boolean,
    onBascule: () -> Unit,
    onSignaler: () -> Unit,
    nav: NavController,
    banque: Banque?,
) {
    val c = LocalCouleurs.current
    val lancer = LocalLancerSeance.current
    val marque = SpanStyle(color = c.bleu, fontWeight = FontWeight.ExtraBold, background = c.bleu.copy(alpha = 0.14f))
    val q = e.question
    val s = e.sujet
    Tuile(Modifier.fillMaxWidth().animateContentSize(), rayon = 18.dp, padding = PaddingValues(14.dp), onClick = onBascule) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Puce(e.module, couleur = if (s != null) c.orange else c.bleu, fond = (if (s != null) c.orange else c.bleu).copy(alpha = 0.14f))
            Text(
                surligner(e.chapitre, mots, marque), style = T.petit.copy(fontWeight = FontWeight.Medium), color = c.discret,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
            )
            Statut(q?.fictive ?: s!!.fictive, q?.verifiee ?: s!!.verifiee, q?.test ?: s!!.test)
        }
        Text(surligner(e.titre, mots, marque), style = T.choix.copy(fontSize = 15.sp, lineHeight = 20.sp), modifier = Modifier.padding(top = 8.dp))
        Text(
            when {
                suivi == null -> "Jamais vue"
                Calculs.estErreur(suivi) -> "${suivi.justes}/${suivi.vues} juste${if (suivi.justes > 1) "s" else ""} · ratée la dernière fois"
                else -> "${suivi.justes}/${suivi.vues} juste${if (suivi.justes > 1) "s" else ""}"
            },
            style = T.petit.copy(fontWeight = FontWeight.Medium),
            color = if (suivi != null && Calculs.estErreur(suivi)) c.ko else c.discret,
            modifier = Modifier.padding(top = 4.dp),
        )
        if (ouvert) Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (q != null) {
                q.choix.forEachIndexed { k, texte ->
                    val bonne = k == q.bonne
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(
                            if (bonne) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked, contentDescription = if (bonne) "Bonne réponse" else null,
                            tint = if (bonne) c.ok else c.segment, modifier = Modifier.size(19.dp),
                        )
                        Text(
                            surligner("${LETTRES[k]}. $texte", mots, marque),
                            style = T.corps.copy(fontSize = 14.5.sp, fontWeight = if (bonne) FontWeight.Bold else FontWeight.Medium),
                            color = if (bonne) c.texte else c.texte2,
                        )
                    }
                }
                Etiquette("Explication", Modifier.padding(top = 4.dp))
                Text(surligner(q.explication, mots, marque), style = T.corps.copy(fontSize = 14.sp), color = c.texte2)
                Text(q.source.complete, style = T.petit.copy(fontWeight = FontWeight.Medium), color = c.discret)
            } else if (s != null) {
                Etiquette("Réponse modèle")
                Text(surligner(s.reponseModele, mots, marque), style = T.corps.copy(fontSize = 14.sp), color = c.texte2)
                Etiquette("Points clés", Modifier.padding(top = 4.dp))
                s.pointsCles.forEach { p ->
                    Text(surligner("• " + p.texte + (p.page?.let { "  (p. $it)" } ?: ""), mots, marque), style = T.corps.copy(fontSize = 14.sp), color = c.texte2)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = onSignaler) {
                    Icon(Icons.Outlined.Flag, contentDescription = null, tint = c.orange, modifier = Modifier.size(18.dp))
                    Text(" Signaler", color = c.orange, style = T.choix.copy(fontSize = 14.sp))
                }
                if (q != null) {
                    val m = Programme.parCode(q.module)
                    val iChap = banque?.chapitres(q.module)?.indexOf(q.chapitre) ?: -1
                    if (m != null && iChap >= 0) {
                        TextButton(onClick = { lancer("quiz/chapitre/${m.cle}/$iChap", "${m.code} · ${q.chapitre}") }) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = c.bleu, modifier = Modifier.size(18.dp))
                            Text(" Réviser ce chapitre", color = c.bleu, style = T.choix.copy(fontSize = 14.sp))
                        }
                    }
                } else if (s != null) {
                    TextButton(onClick = { nav.navigate("qdsujet/${s.id}") }) {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = c.bleu, modifier = Modifier.size(18.dp))
                        Text(" Traiter ce sujet", color = c.bleu, style = T.choix.copy(fontSize = 14.sp))
                    }
                }
            }
        }
    }
}
