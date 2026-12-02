package fr.revision.b2

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.revision.b2.rappel.Rappel
import fr.revision.b2.ui.LocalDepot
import fr.revision.b2.ui.LocalReglages
import fr.revision.b2.ui.ThemeB2
import fr.revision.b2.widget.Widget

class MainActivity : ComponentActivity() {
    private val demandeNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        Rappel.programmer(this)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as B2App
        // Android 13 et plus : demande une seule fois l'autorisation d'afficher le rappel quotidien.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && app.reglages.rappelActif.value &&
            !app.reglages.permissionNotifDemandee && !Rappel.notificationsAutorisees(this)
        ) {
            app.reglages.permissionNotifDemandee = true
            demandeNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        setContent {
            val sombre by app.reglages.sombre.collectAsStateWithLifecycle()
            val interTight by app.reglages.interTight.collectAsStateWithLifecycle()
            // Icônes de la barre d'état claires sur fond sombre, et inversement.
            DisposableEffect(sombre) {
                val transparent = android.graphics.Color.TRANSPARENT
                val style = if (sombre) SystemBarStyle.dark(transparent) else SystemBarStyle.light(transparent, transparent)
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
                onDispose {}
            }
            ThemeB2(sombre, interTight) {
                CompositionLocalProvider(LocalDepot provides app.depot, LocalReglages provides app.reglages) {
                    NavigationB2()
                }
            }
        }
    }

    /** En quittant l'appli : le widget de l'écran d'accueil reprend les derniers chiffres. */
    override fun onStop() {
        super.onStop()
        Widget.actualiser(this)
    }
}
