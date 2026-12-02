package fr.revision.b2.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

/**
 * Mise en forme simple du Markdown des réponses de l'IA (sans bibliothèque) : titres `#`, listes `-` `*` `1.`,
 * tableaux `| … |`, séparateurs `---`, et dans le texte **gras**, *italique*, `code` et citations `[fichier, p. 12]`
 * (mises en valeur). Un texte en cours d'arrivée s'affiche sans problème : ce qui n'est pas encore fermé reste brut.
 */

private sealed interface Bloc {
    data class Titre(val niveau: Int, val texte: String) : Bloc
    data class Paragraphe(val texte: String) : Bloc
    data class Puce(val marque: String, val texte: String, val retrait: Int) : Bloc
    data class Tableau(val lignes: List<List<String>>) : Bloc
    data object Separateur : Bloc
}

private val TITRE = Regex("""^(#{1,6})\s+(.*)$""")
private val PUCE = Regex("""^([-*•+])\s+(.*)$""")
private val NUMERO = Regex("""^(\d+)[.)]\s+(.*)$""")
private val SEPARATEUR = Regex("""^(-{3,}|\*{3,}|_{3,})$""")
private val LIGNE_ALIGNEMENT = Regex("""^[\s|:\-]+$""")

/** Citation d'une page de cours, ex. « [Cours_exemple.pdf, p. 12] » (format fixé par le serveur). */
val CITATION = Regex("""\[([^\[\]]+?),\s*p\.\s*(\d+)[^\[\]]*\]""")

/** Une page de cours citée dans une réponse. */
data class PageCitee(val fichier: String, val page: Int)

private val CITATION_ET_ESPACE = Regex("""[ \t ]*""" + CITATION.pattern)
private val PARENTHESES_VIDES = Regex("""[ \t]*\(\s*\)""")
private val CROCHET_OUVERT_EN_FIN = Regex("""[ \t]*\[[^\[\]\n]*$""")

/**
 * Retire du texte les citations « [fichier, p. N] » (avec l'espace qui les précède) et renvoie les pages citées,
 * sans doublon, dans l'ordre d'apparition. `enCours` : réponse en train d'arriver, une citation pas encore
 * fermée en fin de texte est masquée aussi (pas de clignotement).
 */
fun separerCitations(texte: String, enCours: Boolean): Pair<String, List<PageCitee>> {
    val pages = CITATION.findAll(texte).map { PageCitee(it.groupValues[1].trim(), it.groupValues[2].toInt()) }.distinct().toList()
    var propre = CITATION_ET_ESPACE.replace(texte, "")
    propre = PARENTHESES_VIDES.replace(propre, "")
    if (enCours) propre = CROCHET_OUVERT_EN_FIN.replace(propre, "")
    return propre to pages
}

/** Une ligne par fichier, pages triées et sans doublon : « Cours_exemple.pdf, p. 12, 13 et 19 ». */
fun texteSources(pages: List<PageCitee>): List<String> =
    pages.groupBy { it.fichier }.map { (fichier, citees) ->
        val n = citees.map { it.page }.distinct().sorted()
        val liste = if (n.size == 1) "${n[0]}" else n.dropLast(1).joinToString(", ") + " et " + n.last()
        "$fichier, p. $liste"
    }

private val EN_LIGNE = Regex(
    """\*\*(.+?)\*\*""" +                                  // 1 : gras
        """|`([^`]+)`""" +                                 // 2 : code
        """|(?<![*\w])\*(?![\s*])(.+?)(?<![\s*])\*(?!\*)""" + // 3 : italique
        """|""" + CITATION.pattern,                        // citation (groupes 4 et 5)
)

private fun decouper(texte: String): List<Bloc> {
    val lignes = texte.replace("\r", "").split("\n")
    val blocs = mutableListOf<Bloc>()
    val paragraphe = mutableListOf<String>()
    fun finirParagraphe() {
        if (paragraphe.isNotEmpty()) blocs += Bloc.Paragraphe(paragraphe.joinToString("\n"))
        paragraphe.clear()
    }
    var i = 0
    while (i < lignes.size) {
        val brute = lignes[i]
        val l = brute.trim()
        val retrait = (brute.length - brute.trimStart().length) / 2
        when {
            l.isEmpty() -> finirParagraphe()
            l.startsWith("|") -> {
                finirParagraphe()
                val rangees = mutableListOf<List<String>>()
                while (i < lignes.size && lignes[i].trim().startsWith("|")) {
                    val r = lignes[i].trim()
                    if (!LIGNE_ALIGNEMENT.matches(r)) rangees += r.removePrefix("|").removeSuffix("|").split("|").map { it.trim() }
                    i++
                }
                if (rangees.isNotEmpty()) blocs += Bloc.Tableau(rangees)
                continue
            }
            SEPARATEUR.matches(l) -> { finirParagraphe(); blocs += Bloc.Separateur }
            TITRE.matches(l) -> {
                finirParagraphe()
                val m = TITRE.find(l)!!
                blocs += Bloc.Titre(m.groupValues[1].length, m.groupValues[2].trim().trimEnd('#').trim())
            }
            PUCE.matches(l) -> { finirParagraphe(); blocs += Bloc.Puce("•", PUCE.find(l)!!.groupValues[2], retrait) }
            NUMERO.matches(l) -> {
                finirParagraphe()
                val m = NUMERO.find(l)!!
                blocs += Bloc.Puce("${m.groupValues[1]}.", m.groupValues[2], retrait)
            }
            else -> paragraphe += l
        }
        i++
    }
    finirParagraphe()
    return blocs
}

private fun AnnotatedString.Builder.ajouterEnLigne(texte: String, c: Couleurs) {
    var pos = 0
    for (m in EN_LIGNE.findAll(texte)) {
        append(texte.substring(pos, m.range.first))
        val g = m.groups
        when {
            g[1] != null -> withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { ajouterEnLigne(g[1]!!.value, c) }
            g[2] != null -> withStyle(SpanStyle(fontFamily = FontFamily.Monospace, background = c.tuile2)) { append(g[2]!!.value) }
            g[3] != null -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { ajouterEnLigne(g[3]!!.value, c) }
            else -> withStyle(SpanStyle(color = c.bleu, background = c.bleu.copy(alpha = 0.14f), fontWeight = FontWeight.SemiBold, fontSize = 0.9.em)) {
                // Espaces insécables autour, pour que le fond déborde un peu du texte.
                append(" " + m.value.removePrefix("[").removeSuffix("]") + " ")
            }
        }
        pos = m.range.last + 1
    }
    append(texte.substring(pos))
}

private fun enLigne(texte: String, c: Couleurs): AnnotatedString = buildAnnotatedString { ajouterEnLigne(texte, c) }

/** Titres des trois parties d'une correction, en couleur : points justes (vert), erreurs (rouge), points manquants (orange). */
private fun couleurTitre(titre: String, c: Couleurs): androidx.compose.ui.graphics.Color? {
    val t = titre.replace("*", "").trim().lowercase()
    return when {
        t.startsWith("points justes") || t.startsWith("point juste") -> c.ok
        t.startsWith("erreurs") || t.startsWith("erreur") -> c.ko
        t.startsWith("points manquants") || t.startsWith("point manquant") -> c.orange
        else -> null
    }
}

@Composable
fun TexteMarkdown(texte: String, modifier: Modifier = Modifier) {
    val c = LocalCouleurs.current
    val blocs = remember(texte) { decouper(texte) }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (b in blocs) {
            when (b) {
                is Bloc.Titre -> Text(
                    enLigne(b.texte, c),
                    style = T.sousTitre.copy(fontSize = if (b.niveau <= 2) 18.sp else 16.sp, lineHeight = 22.sp),
                    color = couleurTitre(b.texte, c) ?: c.texte,
                    modifier = Modifier.padding(top = 6.dp),
                )
                is Bloc.Paragraphe -> Text(enLigne(b.texte, c), style = T.corps)
                is Bloc.Puce -> Row(Modifier.padding(start = (b.retrait * 16).dp)) {
                    Text(b.marque, style = T.corps, color = c.discret, modifier = Modifier.width(if (b.marque == "•") 18.dp else 26.dp))
                    Text(enLigne(b.texte, c), style = T.corps, modifier = Modifier.weight(1f))
                }
                is Bloc.Tableau -> Tableau(b.lignes, c)
                Bloc.Separateur -> Box(Modifier.fillMaxWidth().padding(vertical = 4.dp).height(1.dp).background(c.segment.copy(alpha = 0.5f)))
            }
        }
    }
}

/** Largeur approximative d'un caractère à 13 sp (gras compris), pour estimer la largeur des colonnes. */
private const val DP_PAR_CARACTERE = 7.5f
private const val MARGE_CELLULE = 16f

/**
 * Largeur souhaitée de chaque colonne (en dp) : selon son contenu le plus long (entre 90 et 220 dp),
 * et jamais moins que son mot le plus long, pour ne pas couper un mot en plein milieu.
 */
private fun largeursSouhaitees(lignes: List<List<String>>, nbColonnes: Int): List<Float> = (0 until nbColonnes).map { k ->
    val cellules = lignes.map { it.getOrElse(k) { "" }.replace("**", "").replace("`", "") }
    val contenu = (cellules.maxOf { it.length } * DP_PAR_CARACTERE + MARGE_CELLULE).coerceIn(90f, 220f)
    val motLePlusLong = cellules.flatMap { it.split(' ', ' ') }.maxOfOrNull { it.length } ?: 0
    maxOf(contenu, motLePlusLong * DP_PAR_CARACTERE + MARGE_CELLULE)
}

/**
 * Tableau : la première ligne sert d'en-tête. S'il tient dans la largeur de l'écran, il s'affiche en grille
 * (colonnes au prorata de leur contenu) ; sinon, chaque ligne devient une petite fiche « en-tête : valeur »,
 * plus lisible sur un téléphone qu'un tableau à faire défiler.
 */
@Composable
private fun Tableau(lignes: List<List<String>>, c: Couleurs) {
    val nbColonnes = lignes.maxOf { it.size }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val souhaits = remember(lignes) { largeursSouhaitees(lignes, nbColonnes) }
        val dispo = maxWidth.value - (nbColonnes - 1)
        if (souhaits.sum() <= dispo || lignes.size < 2) {
            Grille(lignes, nbColonnes, souhaits.map { it * dispo / souhaits.sum() }, c)
        } else {
            Fiches(lignes, nbColonnes, c)
        }
    }
}

@Composable
private fun Grille(lignes: List<List<String>>, nbColonnes: Int, largeurs: List<Float>, c: Couleurs) {
    val forme = RoundedCornerShape(12.dp)
    val trait = c.segment.copy(alpha = 0.35f)
    Column(Modifier.fillMaxWidth().clip(forme).border(1.dp, c.segment.copy(alpha = 0.5f), forme)) {
        lignes.forEachIndexed { i, cellules ->
            Row(Modifier.background(if (i == 0) c.tuile2 else c.tuile).height(IntrinsicSize.Min)) {
                for (k in 0 until nbColonnes) {
                    if (k > 0) Box(Modifier.fillMaxHeight().width(1.dp).background(trait))
                    Text(
                        enLigne(cellules.getOrElse(k) { "" }, c),
                        style = T.petit.copy(fontSize = 13.sp, fontWeight = if (i == 0) FontWeight.Bold else FontWeight.Medium),
                        modifier = Modifier.width(largeurs[k].dp).padding(horizontal = 8.dp, vertical = 7.dp),
                    )
                }
            }
            if (i < lignes.lastIndex) Box(Modifier.fillMaxWidth().height(1.dp).background(trait))
        }
    }
}

/** Une fiche par ligne : la 1re cellule en titre, puis « en-tête de colonne : valeur » pour les suivantes. */
@Composable
private fun Fiches(lignes: List<List<String>>, nbColonnes: Int, c: Couleurs) {
    val entete = lignes.first()
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for (cellules in lignes.drop(1)) {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(c.tuile2).padding(horizontal = 12.dp, vertical = 10.dp)) {
                Text(enLigne(cellules.getOrElse(0) { "" }, c), style = T.choix.copy(fontSize = 14.sp))
                for (k in 1 until nbColonnes) {
                    val valeur = cellules.getOrElse(k) { "" }
                    if (valeur.isBlank()) continue
                    Text(
                        buildAnnotatedString {
                            entete.getOrNull(k)?.takeIf { it.isNotBlank() }?.let {
                                withStyle(SpanStyle(color = c.discret, fontWeight = FontWeight.SemiBold)) { ajouterEnLigne(it, c); append(" : ") }
                            }
                            ajouterEnLigne(valeur, c)
                        },
                        style = T.petit.copy(fontSize = 13.5.sp, fontWeight = FontWeight.Medium),
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
        }
    }
}
