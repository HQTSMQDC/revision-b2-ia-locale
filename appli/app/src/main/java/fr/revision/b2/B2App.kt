package fr.revision.b2

import android.app.Application
import fr.revision.b2.donnees.Depot
import fr.revision.b2.donnees.Reglages
import fr.revision.b2.rappel.Rappel

class B2App : Application() {
    lateinit var depot: Depot
        private set
    lateinit var reglages: Reglages
        private set

    override fun onCreate() {
        super.onCreate()
        reglages = Reglages(this)
        depot = Depot(this)
        Rappel.creerCanal(this)
        // Reprogramme le rappel à chaque démarrage de l'appli (filet de sécurité si une alarme a été perdue).
        Rappel.programmer(this)
    }
}
