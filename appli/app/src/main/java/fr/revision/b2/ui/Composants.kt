package fr.revision.b2.ui

import fr.revision.b2.donnees.Difficulte
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import kotlinx.coroutines.delay
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

val LETTRES = listOf("A", "B", "C")

fun pct(f: Float): String = "${(f * 100).roundToInt()} %"

/** Pourcentage d'avancement au dixième (« 0,2 % », « 12,4 % », « 40 % ») ; jamais « 100 % » tant que tout n'est pas acquis. */
fun pctFin(f: Float): String {
    var dixiemes = (f * 1000).roundToInt()
    if (dixiemes >= 1000 && f < 1f) dixiemes = 999
    return if (dixiemes % 10 == 0) "${dixiemes / 10} %" else "${dixiemes / 10},${dixiemes % 10} %"
}

/** « 1:05 » ou « 1:05:00 » au-delà d'une heure. */
fun duree(secondes: Int): String {
    val s = secondes.coerceAtLeast(0)
    val h = s / 3600
    val m = (s % 3600) / 60
    val sec = (s % 60).toString().padStart(2, '0')
    return if (h > 0) "$h:${m.toString().padStart(2, '0')}:$sec" else "$m:$sec"
}

/** Durée arrondie à la minute : « 55 min » ou « 1 h 20 ». */
fun dureeLongue(secondes: Int): String {
    val min = (secondes + 30) / 60
    return if (min >= 60) "${min / 60} h ${(min % 60).toString().padStart(2, '0')}" else "$min min"
}

fun dansJours(jours: Int): String = when (jours) {
    0 -> "plus tard aujourd’hui"
    1 -> "demain"
    else -> "dans $jours jours"
}

/** « mardi 6 novembre 2026 ». */
fun dateLongue(date: LocalDate): String = date.format(DateTimeFormatter.ofPattern("EEEE d MMMM yyyy", Locale.FRENCH))

/** « J-23 », « Jour J » ou « Passé ». */
fun jMoins(jours: Long): String = when {
    jours < 0 -> "Passé"
    jours == 0L -> "Jour J"
    else -> "J-$jours"
}

/** « dans 23 jours », « demain », « aujourd’hui » ou « passé ». */
fun compteARebours(jours: Long): String = when {
    jours < 0 -> "passé"
    jours == 0L -> "aujourd’hui"
    jours == 1L -> "demain"
    else -> "dans $jours jours"
}

fun dateDuJour(): String =
    LocalDate.now().format(DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.FRENCH)).replaceFirstChar { it.titlecase(Locale.FRENCH) }

/** Petite apparition (fondu + glissement) décalée selon la position de l'élément. */
@Composable
fun Modifier.apparition(index: Int): Modifier {
    val a = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        delay(40L + index * 45L)
        a.animateTo(1f, tween(420, easing = FastOutSlowInEasing))
    }
    return graphicsLayer {
        alpha = a.value
        translationY = (1f - a.value) * 14.dp.toPx()
    }
}

/** Secousse horizontale, pour signaler une mauvaise réponse. */
@Composable
fun Modifier.secousse(active: Boolean): Modifier {
    val x = remember { Animatable(0f) }
    LaunchedEffect(active) {
        if (active) {
            delay(350)
            for (v in listOf(-9f, 7f, -4f, 2f, 0f)) x.animateTo(v, tween(60))
        }
    }
    return graphicsLayer { translationX = x.value * density }
}

/** La tuile arrondie, brique de base du design Bento. */
@Composable
fun Tuile(
    modifier: Modifier = Modifier,
    fond: Color = LocalCouleurs.current.tuile,
    degrade: Brush? = null,
    bord: Boolean = true,
    rayon: Dp = 24.dp,
    padding: PaddingValues = PaddingValues(16.dp),
    verticalArrangement: Arrangement.Vertical = Arrangement.Top,
    horizontalAlignment: Alignment.Horizontal = Alignment.Start,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val c = LocalCouleurs.current
    val forme = RoundedCornerShape(rayon)
    Column(
        modifier
            .clip(forme)
            .background(degrade ?: SolidColor(fond))
            .then(if (bord) Modifier.border(1.dp, c.bord, forme) else Modifier)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(padding),
        verticalArrangement = verticalArrangement,
        horizontalAlignment = horizontalAlignment,
        content = content,
    )
}

/** Fond d'écran commun aux écrans de travail (marges, barres système). */
@Composable
fun Ecran(content: @Composable BoxScope.() -> Unit) {
    Box(
        Modifier
            .fillMaxSize()
            .background(LocalCouleurs.current.fond)
            .systemBarsPadding()
            .imePadding()
            .padding(horizontal = 14.dp)
            .padding(top = 8.dp),
        content = content,
    )
}

@Composable
fun Chargement() {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(color = LocalCouleurs.current.bleu)
    }
}

@Composable
fun Anneau(
    fraction: Float,
    taille: Dp,
    epaisseur: Dp,
    couleur: Color,
    modifier: Modifier = Modifier,
    piste: Color = LocalCouleurs.current.tuile2,
    contenu: @Composable BoxScope.() -> Unit = {},
) {
    val anim = remember { Animatable(0f) }
    LaunchedEffect(fraction) { anim.animateTo(fraction.coerceIn(0f, 1f), tween(1100, easing = FastOutSlowInEasing)) }
    Box(modifier.size(taille), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val e = epaisseur.toPx()
            val coin = Offset(e / 2, e / 2)
            val dim = Size(size.width - e, size.height - e)
            drawArc(piste, 0f, 360f, false, topLeft = coin, size = dim, style = Stroke(e))
            if (anim.value > 0f) drawArc(couleur, -90f, 360f * anim.value, false, topLeft = coin, size = dim, style = Stroke(e, cap = StrokeCap.Round))
        }
        contenu()
    }
}

@Composable
fun Barre(fraction: Float, couleur: Color, modifier: Modifier = Modifier, hauteur: Dp = 5.dp, piste: Color = LocalCouleurs.current.tuile2) {
    val anim = remember { Animatable(0f) }
    LaunchedEffect(fraction) { anim.animateTo(fraction.coerceIn(0f, 1f), tween(900, easing = FastOutSlowInEasing)) }
    Box(modifier.height(hauteur).clip(CircleShape).background(piste)) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(anim.value).clip(CircleShape).background(couleur))
    }
}

/** Progression d'une séance : un segment par question (ou une barre au-delà de 30 questions). */
@Composable
fun Segments(total: Int, courant: Int) {
    val c = LocalCouleurs.current
    if (total in 1..30) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            repeat(total) { i ->
                val couleur = when {
                    i < courant -> c.segment
                    i == courant -> c.bleu
                    else -> c.tuile2
                }
                Box(Modifier.weight(1f).height(4.dp).clip(CircleShape).background(couleur))
            }
        }
    } else {
        Barre((courant + 1f) / total.coerceAtLeast(1), c.bleu, Modifier.fillMaxWidth(), hauteur = 4.dp)
    }
}

@Composable
fun Puce(texte: String, couleur: Color = LocalCouleurs.current.discret, fond: Color = LocalCouleurs.current.tuile2) {
    Text(
        texte,
        style = T.petit.copy(fontSize = 11.sp),
        color = couleur,
        maxLines = 1,
        modifier = Modifier.clip(CircleShape).background(fond).padding(horizontal = 8.dp, vertical = 3.dp),
    )
}

/** Indique si une question est un exemple fictif, vient d'un cours de test, ou reste « à vérifier ». */
@Composable
fun Statut(fictive: Boolean, verifiee: Boolean, test: Boolean = false) {
    val c = LocalCouleurs.current
    when {
        fictive -> Puce("Exemple fictif", couleur = c.orange, fond = c.orange.copy(alpha = 0.14f))
        test -> Puce("Cours de test")
        !verifiee -> Puce("À vérifier")
    }
}

/** Pastille de difficulté : facile (vert), moyen (orange), difficile (rouge). Rien si la question n'en a pas. */
@Composable
fun PuceDifficulte(d: Difficulte?) {
    if (d == null) return
    val c = LocalCouleurs.current
    val couleur = when (d) {
        Difficulte.FACILE -> c.ok
        Difficulte.MOYEN -> c.orange
        Difficulte.DIFFICILE -> c.ko
    }
    Puce(d.libelle, couleur = couleur, fond = couleur.copy(alpha = 0.14f))
}

/** Libellé de section (« MODULES », « EXPLICATION »…). */
@Composable
fun Etiquette(texte: String, modifier: Modifier = Modifier, couleur: Color = LocalCouleurs.current.discret) {
    Text(texte.uppercase(Locale.FRENCH), style = T.etiquette, color = couleur, modifier = modifier)
}

/** En-tête des écrans de travail : bouton fermer, titre, et une case à droite. */
@Composable
fun EnTete(
    petit: String,
    titre: String,
    onFermer: () -> Unit,
    icone: ImageVector = Icons.Rounded.Close,
    droite: (@Composable () -> Unit)? = null,
) {
    val c = LocalCouleurs.current
    Row(Modifier.fillMaxWidth().height(54.dp).apparition(0), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Tuile(
            Modifier.size(54.dp), rayon = 18.dp, padding = PaddingValues(0.dp),
            verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally, onClick = onFermer,
        ) { Icon(icone, contentDescription = if (icone == Icons.Rounded.Close) "Fermer" else "Retour") }
        Tuile(
            Modifier.weight(1f).fillMaxHeight(), rayon = 18.dp, padding = PaddingValues(horizontal = 16.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            if (petit.isNotEmpty()) {
                Text(petit, style = T.petit.copy(fontWeight = FontWeight.Medium, fontSize = 11.5.sp), color = c.discret, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(titre, style = T.sousTitre.copy(fontSize = 14.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (droite != null) {
            Tuile(
                Modifier.widthIn(min = 74.dp).fillMaxHeight(), rayon = 18.dp, padding = PaddingValues(horizontal = 12.dp),
                verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally,
            ) { droite() }
        }
    }
}

/** En-tête des écrans principaux (onglets) : petit texte + grand titre. */
@Composable
fun TitreOnglet(petit: String, titre: String, droite: (@Composable () -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp).padding(bottom = 14.dp).apparition(0), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(petit, style = T.petit.copy(fontSize = 13.sp, fontWeight = FontWeight.Medium), color = LocalCouleurs.current.discret)
            Text(titre, style = T.titre)
        }
        droite?.invoke()
    }
}

enum class StyleBouton { Bleu, Inverse, Tuile }

@Composable
fun Bouton(
    texte: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    style: StyleBouton = StyleBouton.Bleu,
    icone: ImageVector? = null,
    actif: Boolean = true,
) {
    val c = LocalCouleurs.current
    val (fondActif, encreActive) = when (style) {
        StyleBouton.Bleu -> c.bleu to Color.White
        StyleBouton.Inverse -> c.inverse to c.surInverse
        StyleBouton.Tuile -> c.tuile2 to c.texte
    }
    val fond by animateColorAsState(if (actif) fondActif else c.tuile2, label = "fondBouton")
    val encre = if (actif) encreActive else c.discret
    Box(
        modifier.clip(RoundedCornerShape(20.dp)).background(fond).clickable(enabled = actif, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(horizontal = 16.dp)) {
            Text(texte, style = T.sousTitre, color = encre, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (icone != null) Icon(icone, contentDescription = null, tint = encre)
        }
    }
}

/** Barre du bas des écrans de travail : drapeau « Signaler une erreur » + bouton principal. */
@Composable
fun BarreBas(
    texte: String,
    onClick: () -> Unit,
    onSignaler: (() -> Unit)? = null,
    style: StyleBouton = StyleBouton.Bleu,
    icone: ImageVector? = null,
    actif: Boolean = true,
    avant: (@Composable () -> Unit)? = null,
) {
    Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 12.dp).height(62.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (onSignaler != null) {
            Tuile(
                Modifier.size(62.dp), rayon = 20.dp, padding = PaddingValues(0.dp),
                verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally, onClick = onSignaler,
            ) { Icon(Icons.Outlined.Flag, contentDescription = "Signaler une erreur") }
        }
        avant?.invoke()
        Bouton(texte, onClick, Modifier.weight(1f).fillMaxHeight(), style, icone, actif)
    }
}

/** Barre de navigation flottante des écrans principaux. */
@Composable
fun NavFlottante(actif: Int, nav: NavController, modifier: Modifier = Modifier) {
    val c = LocalCouleurs.current
    val lancer = LocalLancerSeance.current
    val forme = RoundedCornerShape(30.dp)
    val entrees = listOf(
        Icons.Rounded.Home to "Accueil",
        Icons.Rounded.School to "Réviser",
        Icons.Rounded.Timer to "Examen blanc",
        Icons.Rounded.Insights to "Statistiques",
    )
    Row(
        modifier
            .navigationBarsPadding()
            .padding(bottom = 14.dp)
            .height(60.dp)
            .clip(forme)
            .background(c.tuile2)
            .border(1.dp, c.bord, forme)
            .padding(6.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        entrees.forEachIndexed { i, (icone, libelle) ->
            val choisi = i == actif
            Box(
                Modifier
                    .width(56.dp)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(24.dp))
                    .background(if (choisi) c.inverse else Color.Transparent)
                    .clickable {
                        when (i) {
                            0 -> if (!choisi) nav.popBackStack("accueil", inclusive = false)
                            1 -> lancer("quiz/revision/-/-1", "Révision du jour")
                            2 -> if (!choisi) nav.navigate("examens") { popUpTo("accueil"); launchSingleTop = true }
                            3 -> if (!choisi) nav.navigate("stats") { popUpTo("accueil"); launchSingleTop = true }
                        }
                    },
                contentAlignment = Alignment.Center,
            ) { Icon(icone, contentDescription = libelle, tint = if (choisi) c.surInverse else c.discret) }
        }
    }
}

/** Enveloppe des écrans principaux : contenu défilant + barre de navigation flottante. */
@Composable
fun EcranOnglet(actif: Int, nav: NavController, content: @Composable ColumnScope.() -> Unit) {
    val c = LocalCouleurs.current
    Box(Modifier.fillMaxSize().background(c.fond)) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 14.dp)
                .padding(top = 10.dp, bottom = 96.dp),
            content = content,
        )
        NavFlottante(actif, nav, Modifier.align(Alignment.BottomCenter))
    }
}
