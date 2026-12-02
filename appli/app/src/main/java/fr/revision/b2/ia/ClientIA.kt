package fr.revision.b2.ia

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.IOException
import java.io.InputStream
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import javax.net.ssl.SSLException

/**
 * Client de l'IA de révision installée sur le portable de l'utilisateur (joint par son réseau privé Tailscale).
 * Aucune bibliothèque : le client HTTP d'Android (HttpURLConnection) et le lecteur JSON d'Android (org.json).
 * Les appels tournent en arrière-plan et s'annulent avec la coroutine qui les lance (la connexion est alors coupée).
 */
object ClientIA {
    const val ADRESSE_DEFAUT = "https://mon-pc.exemple.ts.net"
    private const val DELAI_CONNEXION_MS = 15_000
    private const val DELAI_LECTURE_SANTE_MS = 15_000

    const val MESSAGE_INJOIGNABLE = "Portable IA injoignable — vérifie que Tailscale est connecté et que le portable est allumé."

    /** État du service (`GET /sante`). `ok` = faux si le modèle (Ollama) ne répond pas sur le portable. */
    data class Sante(val ok: Boolean, val ollama: Boolean, val modele: String?, val sources: List<String>)

    sealed interface Resultat<out T> {
        data class Reussi<T>(val valeur: T) : Resultat<T>
        /** `detail` : la cause technique, affichée en petit sous le message. */
        data class Echec(val message: String, val detail: String? = null) : Resultat<Nothing>
    }

    /** Adresse nettoyée (espaces, « / » final), ou un message si elle ne peut pas fonctionner. */
    fun verifierAdresse(adresse: String): Resultat<String> {
        val a = adresse.trim().trimEnd('/')
        return when {
            a.isEmpty() -> Resultat.Echec("Indique l’adresse du portable IA dans les Paramètres.")
            !a.startsWith("https://") -> Resultat.Echec("L’adresse doit commencer par https://")
            else -> Resultat.Reussi(a)
        }
    }

    suspend fun sante(adresse: String): Resultat<Sante> {
        val base = when (val v = verifierAdresse(adresse)) {
            is Resultat.Echec -> return v
            is Resultat.Reussi -> v.valeur
        }
        return appel(URL("$base/sante"), DELAI_LECTURE_SANTE_MS) { conn ->
            conn.requestMethod = "GET"
            val code = conn.responseCode
            if (code != HttpURLConnection.HTTP_OK) {
                Resultat.Echec(messageErreurHttp(code, conn.errorStream))
            } else {
                val json = JSONObject(conn.inputStream.lireTexte())
                val sources = json.optJSONArray("sources")
                Resultat.Reussi(
                    Sante(
                        ok = json.optBoolean("ok"),
                        ollama = json.optBoolean("ollama"),
                        modele = json.optString("modele").takeIf { it.isNotBlank() },
                        sources = (0 until (sources?.length() ?: 0)).map { sources!!.optString(it) },
                    )
                )
            }
        }
    }

    /** Délai de lecture de la banque : petite réponse (quelques centaines de questions au plus). */
    private const val DELAI_LECTURE_BANQUE_MS = 30_000

    /**
     * Télécharge la banque de questions validées (`GET /banque`) et renvoie le texte JSON brut, lu en UTF-8.
     * Le contrôle du contenu se fait ensuite (Banque.lirePortable), avant de remplacer la copie du téléphone.
     */
    suspend fun banque(adresse: String): Resultat<String> {
        val base = when (val v = verifierAdresse(adresse)) {
            is Resultat.Echec -> return v
            is Resultat.Reussi -> v.valeur
        }
        return appel(URL("$base/banque"), DELAI_LECTURE_BANQUE_MS) { conn ->
            conn.requestMethod = "GET"
            conn.setRequestProperty("Accept", "application/json")
            val code = conn.responseCode
            if (code != HttpURLConnection.HTTP_OK) Resultat.Echec(messageErreurHttp(code, conn.errorStream))
            else Resultat.Reussi(conn.inputStream.lireTexte())
        }
    }

    /** Passage du cours utilisé pour répondre (affiché en « Sources »). */
    data class Extrait(val fichier: String, val page: Int?, val rubrique: String?)

    /** Ce qui arrive pendant une question, dans l'ordre : extraits, morceaux de texte, puis fin (ou échec). */
    sealed interface Evenement {
        data class Extraits(val liste: List<Extrait>) : Evenement
        /** Morceau de texte à ajouter à la suite de ce qui est déjà affiché. */
        data class Texte(val morceau: String) : Evenement
        /** Texte complet et définitif (remplace l'affichage) ; durée totale en secondes si le serveur la donne. */
        data class Fin(val reponse: String, val dureeS: Double?) : Evenement
        data class Echec(val message: String, val detail: String? = null) : Evenement
    }

    /** Taille maximale de la question et de la réponse à corriger (limite du serveur). */
    const val MAX_CARACTERES = 4000

    /** Délai entre deux arrivées de données pendant une réponse : large, le modèle peut mettre 40 s à se réveiller. */
    private const val DELAI_LECTURE_FLUX_MS = 180_000

    /**
     * Pose une question (`POST /question`, réponse en flux : un objet JSON par ligne, lu au fur et à mesure).
     * Avec `reponseEleve`, l'IA corrige ce texte au lieu de répondre. La question est envoyée telle quelle (aucune consigne ajoutée).
     * Arrêter la collecte (Annuler, écran quitté) coupe la connexion.
     */
    fun question(adresse: String, question: String, reponseEleve: String? = null): Flow<Evenement> = callbackFlow {
        val verif = verifierAdresse(adresse)
        if (verif is Resultat.Echec) {
            trySend(Evenement.Echec(verif.message))
            close()
            awaitClose()
            return@callbackFlow
        }
        val base = (verif as Resultat.Reussi).valeur
        val conn = URL("$base/question").openConnection() as HttpURLConnection
        val lecture = launch(Dispatchers.IO) {
            var commence = false
            try {
                val corps = JSONObject().put("question", question)
                if (reponseEleve != null) corps.put("reponse_eleve", reponseEleve)
                val octets = corps.toString().toByteArray(Charsets.UTF_8)
                conn.connectTimeout = DELAI_CONNEXION_MS
                conn.readTimeout = DELAI_LECTURE_FLUX_MS
                conn.useCaches = false
                conn.requestMethod = "POST"
                conn.doOutput = true
                conn.setFixedLengthStreamingMode(octets.size)
                conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                conn.setRequestProperty("Accept", "application/x-ndjson")
                conn.outputStream.use { it.write(octets) }
                val code = conn.responseCode
                if (code != HttpURLConnection.HTTP_OK) {
                    send(Evenement.Echec(messageErreurHttp(code, conn.errorStream)))
                    return@launch
                }
                commence = true
                var termine = false
                conn.inputStream.bufferedReader(Charsets.UTF_8).use { lecteur ->
                    while (!termine) {
                        val ligne = lecteur.readLine() ?: break
                        val evt = lireEvenement(ligne) ?: continue
                        send(evt)
                        termine = evt is Evenement.Fin || evt is Evenement.Echec
                    }
                }
                if (!termine) send(Evenement.Echec("La réponse s’est interrompue avant la fin.", "flux terminé sans « fin »"))
            } catch (e: IOException) {
                // Connexion coupée volontairement (Annuler, écran quitté) : rien à signaler.
                if (isActive) {
                    send(
                        if (commence) Evenement.Echec("La connexion avec le portable a été coupée pendant la réponse.", e.message)
                        else echecReseau(e).let { Evenement.Echec(it.message, it.detail) }
                    )
                }
            } finally {
                conn.disconnect()
                close()
            }
        }
        awaitClose {
            conn.disconnect()
            lecture.cancel()
        }
    }

    /** Une ligne du flux, ou null si elle est vide, illisible ou d'un type inconnu (ignorée). */
    private fun lireEvenement(ligne: String): Evenement? {
        if (ligne.isBlank()) return null
        val json = try { JSONObject(ligne) } catch (_: org.json.JSONException) { return null }
        return when (json.optString("type")) {
            "extraits" -> {
                val tab = json.optJSONArray("extraits")
                Evenement.Extraits(
                    (0 until (tab?.length() ?: 0)).mapNotNull { i ->
                        val e = tab!!.optJSONObject(i) ?: return@mapNotNull null
                        Extrait(
                            fichier = e.optString("fichier").ifBlank { e.optString("chemin") }.ifBlank { "Cours" },
                            page = if (e.has("page") && !e.isNull("page")) e.optInt("page") else null,
                            rubrique = e.optString("rubrique").takeIf { it.isNotBlank() },
                        )
                    }
                )
            }
            "texte" -> Evenement.Texte(json.optString("texte"))
            "fin" -> Evenement.Fin(
                json.optString("reponse"),
                json.optJSONObject("mesures")?.optDouble("duree_totale_s")?.takeIf { !it.isNaN() },
            )
            "erreur" -> Evenement.Echec(json.optString("message").ifBlank { "Le portable IA a signalé une erreur." })
            else -> null
        }
    }

    /**
     * Ouvre une connexion et exécute `bloc` en arrière-plan. Si la coroutine est annulée (bouton Annuler, écran quitté),
     * la connexion est coupée, ce qui interrompt aussitôt une lecture en cours.
     */
    private suspend fun <T> appel(url: URL, delaiLectureMs: Int, bloc: (HttpURLConnection) -> Resultat<T>): Resultat<T> = coroutineScope {
        val conn = url.openConnection() as HttpURLConnection
        conn.connectTimeout = DELAI_CONNEXION_MS
        conn.readTimeout = delaiLectureMs
        conn.useCaches = false
        val travail = async(Dispatchers.IO) {
            try {
                bloc(conn)
            } catch (e: IOException) {
                echecReseau(e)
            } catch (e: org.json.JSONException) {
                Resultat.Echec("Réponse du portable illisible.", e.message)
            } finally {
                conn.disconnect()
            }
        }
        try {
            travail.await()
        } catch (e: CancellationException) {
            conn.disconnect()
            throw e
        }
    }

    /**
     * Pas de réponse exploitable : portable éteint ou en veille, service arrêté, ou Tailscale déconnecté sur le téléphone
     * (nom introuvable, connexion refusée, délai dépassé…). La cause technique reste visible en détail.
     */
    private fun echecReseau(e: IOException): Resultat.Echec {
        val cause = when (e) {
            is UnknownHostException -> "nom introuvable"
            is ConnectException, is NoRouteToHostException -> "connexion refusée"
            is SocketTimeoutException -> "délai dépassé"
            is SSLException -> "connexion sécurisée impossible"
            else -> e.javaClass.simpleName
        }
        return Resultat.Echec(MESSAGE_INJOIGNABLE, cause + (e.message?.let { " ($it)" } ?: ""))
    }

    /** Message d'une réponse d'erreur (`{"erreur": "…"}`), ou à défaut le code HTTP. */
    private fun messageErreurHttp(code: Int, flux: InputStream?): String {
        val texte = try { flux?.lireTexte() } catch (_: IOException) { null }
        val message = texte?.let { runCatching { JSONObject(it).optString("erreur") }.getOrNull() }?.takeIf { it.isNotBlank() }
        return message ?: "Le portable IA a répondu par une erreur (code $code)."
    }

    private fun InputStream.lireTexte(): String = bufferedReader(Charsets.UTF_8).use { it.readText() }
}
