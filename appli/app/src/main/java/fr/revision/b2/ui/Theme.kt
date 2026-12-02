package fr.revision.b2.ui

import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import fr.revision.b2.R
import fr.revision.b2.donnees.Depot
import fr.revision.b2.donnees.Reglages

/** Couleurs du design « Bento » (maquette designs/08-bento-sombre.html et designs/08-bento.html). */
@Immutable
data class Couleurs(
    val sombre: Boolean,
    val fond: Color,
    val tuile: Color,
    val tuile2: Color,
    val bord: Color,
    val texte: Color,
    val texte2: Color,
    val discret: Color,
    val segment: Color,
    val bleu: Color,
    val orange: Color,
    val ok: Color,
    val okFond: Color,
    val ko: Color,
    val koFond: Color,
    val inverse: Color,
    val surInverse: Color,
    /** Deuxième couleur des graphiques (avec le bleu), validée pour les daltoniens sur la surface des tuiles. */
    val graphe2: Color,
)

val CouleursSombres = Couleurs(
    sombre = true,
    fond = Color(0xFF0B0B0E),
    tuile = Color(0xFF17171C),
    tuile2 = Color(0xFF212128),
    bord = Color(0x0FFFFFFF),
    texte = Color(0xFFF3F3F6),
    texte2 = Color(0xFFDCDCE2),
    discret = Color(0xFF8D8D99),
    segment = Color(0xFF4A4A55),
    bleu = Color(0xFF5B86FF),
    orange = Color(0xFFFF9548),
    ok = Color(0xFF4FD18B),
    okFond = Color(0x214FD18B),
    ko = Color(0xFFFF6B6B),
    koFond = Color(0x21FF6B6B),
    inverse = Color(0xFFF3F3F6),
    surInverse = Color(0xFF0B0B0E),
    graphe2 = Color(0xFFD9701F),
)

val CouleursClaires = Couleurs(
    sombre = false,
    fond = Color(0xFFEFEFF3),
    tuile = Color(0xFFFFFFFF),
    tuile2 = Color(0xFFF1F1F5),
    bord = Color(0x0A000000),
    texte = Color(0xFF0F0F12),
    texte2 = Color(0xFF2A2A30),
    discret = Color(0xFF7C7C87),
    segment = Color(0xFF0F0F12),
    bleu = Color(0xFF3D6EF5),
    orange = Color(0xFFE8731F),
    ok = Color(0xFF1F8A57),
    okFond = Color(0xFFE7F6EE),
    ko = Color(0xFFD4433A),
    koFond = Color(0xFFFDECEB),
    inverse = Color(0xFF141418),
    surInverse = Color(0xFFFFFFFF),
    graphe2 = Color(0xFFE8731F),
)

/** Inter Tight, la police des maquettes (fichier variable res/font/inter_tight.ttf, licence SIL OFL 1.1). */
@OptIn(ExperimentalTextApi::class)
val InterTight = FontFamily(
    listOf(400, 500, 600, 700, 800).map { poids ->
        Font(R.font.inter_tight, FontWeight(poids), variationSettings = FontVariation.Settings(FontVariation.weight(poids)))
    }
)

/** Police choisie dans les Paramètres (null = police du téléphone). */
val LocalPolice = staticCompositionLocalOf<FontFamily?> { null }

/** Styles de texte (chasse resserrée comme sur la maquette), dans la police choisie. */
object T {
    private val baseTitre = TextStyle(fontSize = 26.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.03).em)
    private val baseGrand = TextStyle(fontSize = 30.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.04).em, lineHeight = 34.sp)
    private val baseQuestion = TextStyle(fontSize = 23.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.02).em, lineHeight = 29.sp)
    private val baseSousTitre = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.01).em)
    private val baseChoix = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.SemiBold, lineHeight = 22.sp)
    val baseCorps = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.Medium, lineHeight = 22.sp)
    private val basePetit = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.SemiBold, lineHeight = 16.sp)
    private val baseEtiquette = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.06.em)

    val titre: TextStyle @Composable @ReadOnlyComposable get() = baseTitre.copy(fontFamily = LocalPolice.current)
    val grand: TextStyle @Composable @ReadOnlyComposable get() = baseGrand.copy(fontFamily = LocalPolice.current)
    val question: TextStyle @Composable @ReadOnlyComposable get() = baseQuestion.copy(fontFamily = LocalPolice.current)
    val sousTitre: TextStyle @Composable @ReadOnlyComposable get() = baseSousTitre.copy(fontFamily = LocalPolice.current)
    val choix: TextStyle @Composable @ReadOnlyComposable get() = baseChoix.copy(fontFamily = LocalPolice.current)
    val corps: TextStyle @Composable @ReadOnlyComposable get() = baseCorps.copy(fontFamily = LocalPolice.current)
    val petit: TextStyle @Composable @ReadOnlyComposable get() = basePetit.copy(fontFamily = LocalPolice.current)
    val etiquette: TextStyle @Composable @ReadOnlyComposable get() = baseEtiquette.copy(fontFamily = LocalPolice.current)
}

/** Applique la police choisie aussi aux composants Material (fenêtres, champs de saisie…). */
private fun Typography.avecPolice(f: FontFamily?): Typography = if (f == null) this else Typography(
    displayLarge = displayLarge.copy(fontFamily = f), displayMedium = displayMedium.copy(fontFamily = f), displaySmall = displaySmall.copy(fontFamily = f),
    headlineLarge = headlineLarge.copy(fontFamily = f), headlineMedium = headlineMedium.copy(fontFamily = f), headlineSmall = headlineSmall.copy(fontFamily = f),
    titleLarge = titleLarge.copy(fontFamily = f), titleMedium = titleMedium.copy(fontFamily = f), titleSmall = titleSmall.copy(fontFamily = f),
    bodyLarge = bodyLarge.copy(fontFamily = f), bodyMedium = bodyMedium.copy(fontFamily = f), bodySmall = bodySmall.copy(fontFamily = f),
    labelLarge = labelLarge.copy(fontFamily = f), labelMedium = labelMedium.copy(fontFamily = f), labelSmall = labelSmall.copy(fontFamily = f),
)

val LocalCouleurs = staticCompositionLocalOf { CouleursSombres }
val LocalDepot = staticCompositionLocalOf<Depot> { error("Dépôt non fourni") }
val LocalReglages = staticCompositionLocalOf<Reglages> { error("Réglages non fournis") }

/** Ouvre la fenêtre de lancement d'une séance d'entraînement : (route de la séance, titre affiché). */
val LocalLancerSeance = staticCompositionLocalOf<(String, String) -> Unit> { { _, _ -> } }

@Composable
fun ThemeB2(sombre: Boolean, interTight: Boolean, content: @Composable () -> Unit) {
    val police = if (interTight) InterTight else null
    val c = if (sombre) CouleursSombres else CouleursClaires
    val schema = if (sombre) {
        darkColorScheme(
            primary = c.bleu, onPrimary = Color.White, background = c.fond, onBackground = c.texte,
            // Pas de violet Material par défaut : les « conteneurs » d'accent reprennent le bleu de l'appli.
            primaryContainer = Color(0xFF1F2B57), onPrimaryContainer = c.texte,
            tertiary = c.orange, tertiaryContainer = Color(0xFF3D2A1C), onTertiaryContainer = c.texte,
            surface = c.tuile, onSurface = c.texte, onSurfaceVariant = c.discret, surfaceVariant = c.tuile2,
            surfaceContainer = c.tuile, surfaceContainerHigh = c.tuile, surfaceContainerHighest = c.tuile2,
            secondaryContainer = c.tuile2, onSecondaryContainer = c.texte, outline = c.segment, error = c.ko,
        )
    } else {
        lightColorScheme(
            primary = c.bleu, onPrimary = Color.White, background = c.fond, onBackground = c.texte,
            primaryContainer = Color(0xFFDCE4FF), onPrimaryContainer = Color(0xFF0E1A44),
            tertiary = c.orange, tertiaryContainer = Color(0xFFFFE3D0), onTertiaryContainer = Color(0xFF3A1A04),
            surface = c.tuile, onSurface = c.texte, onSurfaceVariant = c.discret, surfaceVariant = c.tuile2,
            surfaceContainer = c.tuile, surfaceContainerHigh = c.tuile, surfaceContainerHighest = c.tuile2,
            secondaryContainer = c.tuile2, onSecondaryContainer = c.texte, outline = Color(0xFFC9C9D2), error = c.ko,
        )
    }
    MaterialTheme(colorScheme = schema, typography = Typography().avecPolice(police)) {
        CompositionLocalProvider(
            LocalCouleurs provides c,
            LocalPolice provides police,
            LocalContentColor provides c.texte,
            LocalTextStyle provides T.baseCorps.copy(fontFamily = police),
            content = content,
        )
    }
}
