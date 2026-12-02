package fr.revision.b2.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle as StyleDate
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.roundToInt

private val FORMAT_JOUR = DateTimeFormatter.ofPattern("EEE d MMM", Locale.FRENCH)
private fun jourCourt(d: LocalDate): String = d.format(FORMAT_JOUR)

/** Ligne de détail au-dessus d'un graphique : la valeur touchée, ou une invitation à toucher. */
@Composable
private fun LigneDetail(texte: String?, invitation: String) {
    val c = LocalCouleurs.current
    Text(
        texte ?: invitation,
        style = T.petit.copy(fontSize = 12.5.sp, fontWeight = if (texte != null) FontWeight.Bold else FontWeight.Medium),
        color = if (texte != null) c.texte else c.discret,
        modifier = Modifier.padding(bottom = 8.dp),
    )
}

/** Index du jour sous le doigt, selon la position horizontale. */
private fun indexSous(x: Float, gauche: Float, largeur: Float, n: Int): Int =
    (((x - gauche) / largeur) * n).toInt().coerceIn(0, n - 1)

/**
 * Courbe de l'avancement du programme (part des questions acquises, 0 à 100 %), un point par jour.
 * Les jours sans révision reprennent la dernière valeur connue ; avant la première mesure, pas de courbe.
 */
@Composable
fun CourbeAvancement(valeurs: List<Float?>, jours: List<LocalDate>, modifier: Modifier = Modifier) {
    val c = LocalCouleurs.current
    val mesure = rememberTextMeasurer()
    val styleAxe = TextStyle(fontSize = 10.sp, color = c.discret, fontFamily = LocalPolice.current)
    val styleValeur = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Bold, color = c.texte, fontFamily = LocalPolice.current)
    var choisi by remember { mutableStateOf<Int?>(null) }
    val apparition = remember { Animatable(0f) }
    LaunchedEffect(valeurs) { apparition.animateTo(1f, tween(1000, easing = FastOutSlowInEasing)) }

    // Report de la dernière valeur connue sur les jours sans révision.
    val suivies = remember(valeurs) {
        var derniere: Float? = null
        valeurs.map { v -> (v ?: derniere).also { derniere = it } }
    }
    val n = suivies.size
    val gaucheDp = 36.dp
    val basDp = 18.dp
    val i = choisi
    Column(modifier.semantics { contentDescription = "Courbe des questions acquises : ${suivies.lastOrNull()?.let(::pctFin) ?: "pas encore de mesure"} aujourd’hui" }) {
        LigneDetail(i?.let { idx -> suivies[idx]?.let { "${jourCourt(jours[idx])} · ${pctFin(it)}" } }, "Touche la courbe pour voir un jour")
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(150.dp)
                .pointerInput(n) {
                    val g = gaucheDp.toPx()
                    detectTapGestures { o -> choisi = indexSous(o.x, g, size.width - g, n) }
                }
                .pointerInput(n) {
                    val g = gaucheDp.toPx()
                    detectHorizontalDragGestures { change, _ -> choisi = indexSous(change.position.x, g, size.width - g, n) }
                },
        ) {
            val gauche = gaucheDp.toPx()
            val h = size.height - basDp.toPx()
            val w = size.width - gauche
            val pas = w / n
            fun x(k: Int) = gauche + pas * (k + 0.5f)
            fun y(v: Float) = h * (1f - v)

            // Grille : trait fin, couleur à un cran de la surface.
            for (v in listOf(0f, 0.5f, 1f)) {
                drawLine(c.tuile2, Offset(gauche, y(v)), Offset(size.width, y(v)), 1.dp.toPx())
                drawText(mesure, "${(v * 100).toInt()} %", topLeft = Offset(0f, y(v) - 7.dp.toPx()), style = styleAxe)
            }
            drawText(mesure, jourCourt(jours.first()), topLeft = Offset(gauche, h + 4.dp.toPx()), style = styleAxe)
            val fin = mesure.measure("aujourd’hui", styleAxe)
            drawText(fin, topLeft = Offset(size.width - fin.size.width, h + 4.dp.toPx()))

            val points = suivies.mapIndexedNotNull { k, v -> v?.let { Offset(x(k), y(it)) } }
            if (points.isEmpty()) return@Canvas
            clipRect(right = gauche + w * apparition.value) {
                if (points.size > 1) {
                    val trace = Path().apply { points.forEachIndexed { k, p -> if (k == 0) moveTo(p.x, p.y) else lineTo(p.x, p.y) } }
                    val aire = Path().apply {
                        addPath(trace)
                        lineTo(points.last().x, h)
                        lineTo(points.first().x, h)
                        close()
                    }
                    drawPath(aire, c.bleu.copy(alpha = 0.10f))
                    drawPath(trace, c.bleu, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                }
            }
            // Point final avec anneau de la couleur de la surface, et sa valeur.
            val dernier = points.last()
            point(dernier, c.bleu, c.tuile)
            val etiquette = mesure.measure(pctFin(suivies.last() ?: 0f), styleValeur)
            drawText(
                etiquette,
                topLeft = Offset(
                    (dernier.x - etiquette.size.width).coerceAtLeast(gauche),
                    (dernier.y - etiquette.size.height - 8.dp.toPx()).coerceAtLeast(0f),
                ),
            )
            // Jour touché : repère vertical et point.
            i?.let { idx ->
                suivies[idx]?.let { v ->
                    drawLine(c.discret.copy(alpha = 0.6f), Offset(x(idx), 0f), Offset(x(idx), h), 1.dp.toPx())
                    point(Offset(x(idx), y(v)), c.bleu, c.tuile)
                }
            }
        }
    }
}

private fun DrawScope.point(centre: Offset, couleur: Color, surface: Color) {
    drawCircle(surface, radius = 6.5.dp.toPx(), center = centre)
    drawCircle(couleur, radius = 4.5.dp.toPx(), center = centre)
}

/** Une journée pour le graphique en barres. `autres` = réponses d'avant la version 0.4, sans détail juste/fausse. */
data class JourReponses(val jour: LocalDate, val justes: Int, val fausses: Int, val autres: Int) {
    val total: Int get() = justes + fausses + autres
}

/** Réponses par jour, empilées : justes (bleu) en bas, fausses (orange) au-dessus. */
@Composable
fun BarresReponses(jours: List<JourReponses>, modifier: Modifier = Modifier) {
    val c = LocalCouleurs.current
    val mesure = rememberTextMeasurer()
    val styleAxe = TextStyle(fontSize = 10.sp, color = c.discret, fontFamily = LocalPolice.current)
    val styleAujourdhui = styleAxe.copy(color = c.texte, fontWeight = FontWeight.Bold)
    var choisi by remember { mutableStateOf<Int?>(null) }
    val apparition = remember { Animatable(0f) }
    LaunchedEffect(jours) { apparition.animateTo(1f, tween(900, easing = FastOutSlowInEasing)) }

    val n = jours.size
    val maxi = jours.maxOfOrNull { it.total } ?: 0
    val echelle = arrondiHaut(maxi)
    val gaucheDp = 28.dp
    val basDp = 18.dp
    val nonDetailles = jours.any { it.autres > 0 }
    val i = choisi

    Column(modifier.semantics { contentDescription = "Réponses par jour sur ${jours.size} jours : ${jours.sumOf { it.total }} au total" }) {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), modifier = Modifier.padding(bottom = 6.dp)) {
            Legende(c.bleu, "Justes")
            Legende(c.graphe2, "Fausses")
            if (nonDetailles) Legende(c.segment, "Non détaillé")
        }
        LigneDetail(
            i?.let { idx ->
                val j = jours[idx]
                val detail = j.justes + j.fausses
                buildString {
                    append(jourCourt(j.jour)).append(" · ")
                    when {
                        j.total == 0 -> append("aucune réponse")
                        detail == 0 -> append("${j.autres} réponse${if (j.autres > 1) "s" else ""} non détaillée${if (j.autres > 1) "s" else ""}")
                        else -> {
                            append("${j.justes} juste${if (j.justes > 1) "s" else ""}, ${j.fausses} fausse${if (j.fausses > 1) "s" else ""}")
                            append(" (${pct(j.justes.toFloat() / detail)})")
                            if (j.autres > 0) append(" + ${j.autres} non détaillée${if (j.autres > 1) "s" else ""}")
                        }
                    }
                }
            },
            "Touche une barre pour voir un jour",
        )
        if (maxi == 0) {
            Text("Pas encore de réponses sur cette période.", style = T.petit.copy(fontSize = 13.sp), color = c.discret, modifier = Modifier.padding(vertical = 24.dp))
        } else Canvas(
            Modifier
                .fillMaxWidth()
                .height(130.dp)
                .pointerInput(n) {
                    val g = gaucheDp.toPx()
                    detectTapGestures { o -> choisi = indexSous(o.x, g, size.width - g, n) }
                },
        ) {
            val gauche = gaucheDp.toPx()
            val h = size.height - basDp.toPx()
            val w = size.width - gauche
            val pas = w / n
            val largeur = minOf(pas * 0.62f, 24.dp.toPx())
            val rayon = 4.dp.toPx()
            val ecart = 2.dp.toPx()
            fun y(v: Int) = h * (1f - v.toFloat() / echelle * apparition.value)

            for (v in listOf(0, echelle / 2, echelle)) {
                val yy = h * (1f - v.toFloat() / echelle)
                drawLine(c.tuile2, Offset(gauche, yy), Offset(size.width, yy), 1.dp.toPx())
                if (v > 0) drawText(mesure, "$v", topLeft = Offset(0f, yy - 7.dp.toPx()), style = styleAxe)
            }
            jours.forEachIndexed { k, j ->
                val cx = gauche + pas * (k + 0.5f)
                val gaucheBarre = cx - largeur / 2
                val attenue = i != null && i != k
                val a = if (attenue) 0.4f else 1f
                // Empilement depuis la ligne de base : justes, fausses, puis non détaillées.
                // Un écart de 2 dp (couleur de la surface) sépare les segments ; seul le segment du haut est arrondi.
                val segments = listOf(j.justes to c.bleu, j.fausses to c.graphe2, j.autres to c.segment).filter { it.first > 0 }
                var bas = h
                segments.forEachIndexed { s, (valeur, couleur) ->
                    val hauteur = h - y(valeur)
                    barre(gaucheBarre, largeur, bas, bas - hauteur, couleur.copy(alpha = a), rayon, arrondie = s == segments.lastIndex)
                    bas -= hauteur + ecart
                }
                val lettre = j.jour.dayOfWeek.getDisplayName(StyleDate.NARROW, Locale.FRENCH).uppercase(Locale.FRENCH)
                val texte = mesure.measure(lettre, if (k == n - 1) styleAujourdhui else styleAxe)
                drawText(texte, topLeft = Offset(cx - texte.size.width / 2f, h + 4.dp.toPx()))
            }
        }
    }
}

/** Barre de `bas` (ligne de base) à `haut`, arrondie de 4 dp en haut seulement, carrée à la base. */
private fun DrawScope.barre(x: Float, largeur: Float, bas: Float, haut: Float, couleur: Color, rayon: Float, arrondie: Boolean) {
    if (bas - haut <= 0.5f) return
    val r = if (arrondie) minOf(rayon, (bas - haut) / 2, largeur / 2) else 0f
    val forme = RoundRect(
        left = x, top = haut, right = x + largeur, bottom = bas,
        topLeftCornerRadius = CornerRadius(r), topRightCornerRadius = CornerRadius(r),
        bottomLeftCornerRadius = CornerRadius.Zero, bottomRightCornerRadius = CornerRadius.Zero,
    )
    drawPath(Path().apply { addRoundRect(forme) }, couleur)
}

/** Haut d'échelle « rond » : 5, 10, 20, 50, 100… */
private fun arrondiHaut(v: Int): Int {
    if (v <= 5) return 5
    val paliers = listOf(10, 20, 30, 50, 100, 150, 200, 300, 500, 1000)
    return paliers.firstOrNull { it >= v } ?: (ceil(v / 500.0).roundToInt() * 500)
}

@Composable
private fun Legende(couleur: Color, libelle: String) {
    val c = LocalCouleurs.current
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.size(9.dp).clip(CircleShape).background(couleur))
        Text(libelle, style = T.petit.copy(fontSize = 12.sp, fontWeight = FontWeight.Medium), color = c.texte2)
    }
}
