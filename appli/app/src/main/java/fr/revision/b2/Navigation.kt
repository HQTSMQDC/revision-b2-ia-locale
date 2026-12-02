package fr.revision.b2

import android.net.Uri
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import fr.revision.b2.donnees.Calculs
import fr.revision.b2.donnees.Difficulte
import fr.revision.b2.ecrans.AccueilEcran
import fr.revision.b2.ecrans.DatesEcran
import fr.revision.b2.ecrans.DemanderEcran
import fr.revision.b2.ecrans.DialogueLancement
import fr.revision.b2.ui.LocalLancerSeance
import fr.revision.b2.ecrans.ExamensEcran
import fr.revision.b2.ecrans.GlossaireEcran
import fr.revision.b2.ecrans.ModuleEcran
import fr.revision.b2.ecrans.ParametresEcran
import fr.revision.b2.ecrans.QdEcran
import fr.revision.b2.ecrans.QdListeEcran
import fr.revision.b2.ecrans.QuizEcran
import fr.revision.b2.ecrans.RechercheEcran
import fr.revision.b2.ecrans.SignalementsEcran
import fr.revision.b2.ecrans.StatsEcran

/**
 * Les écrans de l'appli :
 * accueil · ia?question=&correction=&reponse= · module/{cle} · quiz/{mode}/{cle}/{chapitre}?chrono=&nb= · examens · qd · qdsujet/{id} · stats · reglages · signalements
 */
/**
 * Écran de l'IA de révision, avec une question déjà remplie si besoin.
 * Avec `reponse` (même vide), il s'ouvre en mode « Faire corriger ma réponse ».
 */
fun routeIA(question: String = "", reponse: String? = null): String =
    "ia?question=" + Uri.encode(question) + (reponse?.let { "&correction=true&reponse=" + Uri.encode(it) } ?: "")

@Composable
fun NavigationB2() {
    val nav = rememberNavController()
    // Séance d'entraînement demandée : (route, titre). La fenêtre de lancement s'ouvre tant qu'elle n'est pas nulle.
    var demande by remember { mutableStateOf<Pair<String, String>?>(null) }
    CompositionLocalProvider(LocalLancerSeance provides { route, titre -> demande = route to titre }) {
        Hote(nav)
    }
    demande?.let { (route, titre) ->
        // Nombre de questions au choix pour les séances à répétition espacée ; un chapitre ou « Mes erreurs » se fait en entier.
        val avecNombre = route.startsWith("quiz/revision/") || route.startsWith("quiz/module/")
        DialogueLancement(titre, avecNombre, onFermer = { demande = null }) { chrono, nb, difficulte ->
            demande = null
            nav.navigate("$route?chrono=$chrono&nb=$nb&diff=${difficulte?.code.orEmpty()}")
        }
    }
}

@Composable
private fun Hote(nav: NavHostController) {
    NavHost(
        navController = nav,
        startDestination = "accueil",
        enterTransition = { fadeIn(tween(220)) + slideInHorizontally(tween(260)) { it / 12 } },
        exitTransition = { fadeOut(tween(160)) },
        popEnterTransition = { fadeIn(tween(220)) },
        popExitTransition = { fadeOut(tween(160)) + slideOutHorizontally(tween(260)) { it / 12 } },
    ) {
        composable("accueil") { AccueilEcran(nav) }
        composable("module/{cle}") { e -> ModuleEcran(nav, e.arguments?.getString("cle").orEmpty()) }
        composable(
            "quiz/{mode}/{cle}/{chapitre}?chrono={chrono}&nb={nb}&diff={diff}",
            arguments = listOf(
                navArgument("chapitre") { type = NavType.IntType },
                navArgument("chrono") { type = NavType.BoolType; defaultValue = false },
                navArgument("nb") { type = NavType.IntType; defaultValue = Calculs.TAILLE_SEANCE },
                navArgument("diff") { type = NavType.StringType; defaultValue = "" },
            ),
        ) { e ->
            QuizEcran(
                nav,
                mode = e.arguments?.getString("mode").orEmpty(),
                cle = e.arguments?.getString("cle").orEmpty(),
                chapitre = e.arguments?.getInt("chapitre") ?: -1,
                chrono = e.arguments?.getBoolean("chrono") ?: false,
                nb = e.arguments?.getInt("nb") ?: Calculs.TAILLE_SEANCE,
                difficulte = Difficulte.lire(e.arguments?.getString("diff")),
            )
        }
        composable("examens") { ExamensEcran(nav) }
        composable("qd") { QdListeEcran(nav) }
        composable("qdsujet/{id}") { e -> QdEcran(nav, e.arguments?.getString("id").orEmpty()) }
        composable("stats") { StatsEcran(nav) }
        composable("reglages") { ParametresEcran(nav) }
        composable("signalements") { SignalementsEcran(nav) }
        composable("dates") { DatesEcran(nav) }
        composable("recherche") { RechercheEcran(nav) }
        composable("glossaire") { GlossaireEcran(nav) }
        composable(
            "ia?question={question}&correction={correction}&reponse={reponse}",
            arguments = listOf(
                navArgument("question") { type = NavType.StringType; defaultValue = "" },
                navArgument("correction") { type = NavType.BoolType; defaultValue = false },
                navArgument("reponse") { type = NavType.StringType; defaultValue = "" },
            ),
        ) { e ->
            val a = e.arguments
            DemanderEcran(
                nav,
                questionInitiale = a?.getString("question").orEmpty(),
                reponseInitiale = if (a?.getBoolean("correction") == true) a.getString("reponse").orEmpty() else null,
            )
        }
    }
}
