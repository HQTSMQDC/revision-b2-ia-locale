package fr.revision.b2.donnees

import android.content.Context
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Upsert
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

/** Suivi d'une question (ou d'un sujet M7 QD) pour la répétition espacée (boîtes de Leitner 1 à 5). */
@Entity(tableName = "suivi")
data class Suivi(
    @PrimaryKey val questionId: String,
    val boite: Int,
    /** Jour (nombre de jours depuis 1970) à partir duquel la question est de nouveau « à revoir ». */
    val prochainJour: Long,
    val vues: Int,
    val justes: Int,
    val dernierJour: Long,
    /** Temps total de réponse (en secondes) et nombre de réponses chronométrées (mesurées depuis la version 0.4). */
    @ColumnInfo(defaultValue = "0") val secondes: Int = 0,
    @ColumnInfo(defaultValue = "0") val chronos: Int = 0,
)

/**
 * Bilan d'une journée : réponses, bonnes réponses, temps, et avancement du programme en fin de journée
 * (colonne `maitrise` : part des questions acquises depuis la version 0.5 ; -1 = pas de mesure).
 */
@Entity(tableName = "activite")
data class Activite(
    @PrimaryKey val jour: Long,
    val reponses: Int,
    @ColumnInfo(defaultValue = "0") val justes: Int = 0,
    /** Réponses fausses du jour. Les réponses d'avant la version 0.4 ne sont comptées ni en justes ni en fausses. */
    @ColumnInfo(defaultValue = "0") val fausses: Int = 0,
    @ColumnInfo(defaultValue = "0") val secondes: Int = 0,
    @ColumnInfo(defaultValue = "0") val chronos: Int = 0,
    /** Maîtrise du programme (0 à 1) après la dernière réponse du jour ; -1 si inconnue (jours d'avant la mesure). */
    @ColumnInfo(defaultValue = "-1") val maitrise: Float = -1f,
)

@Entity(tableName = "signalement")
data class Signalement(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val questionId: String,
    val type: String,
    val commentaire: String,
    val horodatage: Long,
)

@Entity(tableName = "examen")
data class ResultatExamen(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val module: String,
    val justes: Int,
    val total: Int,
    val dureeSec: Int,
    val horodatage: Long,
    /** « Partiel 1/3 » pour un examen découpé, vide pour un examen complet. */
    @ColumnInfo(defaultValue = "") val partie: String = "",
)

/** Une série de partiels (examen découpé, pt 1.12), passés l'un après l'autre, éventuellement à des jours différents. */
@Entity(tableName = "serie_partiels")
data class SeriePartiels(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val module: String,
    val nbParties: Int,
    /** Identifiants des questions, partiel par partiel : « id,id|id,id ». */
    val questions: String,
    /** Résultats des partiels déjà passés : « justes/total;justes/total ». */
    val resultats: String,
    val terminee: Boolean,
    val debut: Long,
)

fun SeriePartiels.parties(): List<List<String>> = questions.split("|").map { p -> p.split(",").filter { it.isNotEmpty() } }

fun SeriePartiels.notes(): List<Pair<Int, Int>> =
    resultats.split(";").filter { it.isNotEmpty() }.map { r -> r.split("/").let { it[0].toInt() to it[1].toInt() } }

@Entity(tableName = "tentative_qd")
data class TentativeQD(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sujetId: String,
    val coches: Int,
    val total: Int,
    val erreurImportante: Boolean,
    val dureeSec: Int,
    val horodatage: Long,
)

@Dao
interface DaoB2 {
    @Query("SELECT * FROM suivi")
    fun suivis(): Flow<List<Suivi>>

    @Query("SELECT * FROM suivi WHERE questionId = :id")
    suspend fun suivi(id: String): Suivi?

    @Upsert
    suspend fun enregistrerSuivi(suivi: Suivi)

    @Query("SELECT * FROM activite")
    fun activite(): Flow<List<Activite>>

    @Query("SELECT * FROM activite")
    suspend fun activiteListe(): List<Activite>

    @Query("SELECT * FROM suivi")
    suspend fun tousLesSuivis(): List<Suivi>

    @Query(
        "UPDATE activite SET reponses = reponses + 1, justes = justes + :justes, fausses = fausses + :fausses, " +
            "secondes = secondes + :secondes, chronos = chronos + :chronos WHERE jour = :jour"
    )
    suspend fun majActivite(jour: Long, justes: Int, fausses: Int, secondes: Int, chronos: Int): Int

    @Query("UPDATE activite SET maitrise = :maitrise WHERE jour = :jour")
    suspend fun majMaitrise(jour: Long, maitrise: Float)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insererActivite(activite: Activite)

    @Query("SELECT * FROM signalement ORDER BY horodatage DESC")
    fun signalements(): Flow<List<Signalement>>

    @Insert
    suspend fun ajouterSignalement(signalement: Signalement)

    @Query("DELETE FROM signalement WHERE id = :id")
    suspend fun supprimerSignalement(id: Long)

    @Query("SELECT * FROM examen ORDER BY horodatage DESC")
    fun examens(): Flow<List<ResultatExamen>>

    @Insert
    suspend fun ajouterExamen(resultat: ResultatExamen)

    @Query("SELECT * FROM tentative_qd ORDER BY horodatage DESC")
    fun tentativesQD(): Flow<List<TentativeQD>>

    @Insert
    suspend fun ajouterTentativeQD(tentative: TentativeQD)

    @Query("DELETE FROM suivi")
    suspend fun viderSuivi()

    @Query("DELETE FROM activite")
    suspend fun viderActivite()

    @Query("DELETE FROM examen")
    suspend fun viderExamens()

    @Query("DELETE FROM tentative_qd")
    suspend fun viderTentativesQD()

    @Query("SELECT * FROM serie_partiels WHERE terminee = 0 ORDER BY debut DESC")
    fun seriesEnCours(): Flow<List<SeriePartiels>>

    @Query("SELECT * FROM serie_partiels WHERE module = :module AND terminee = 0 ORDER BY debut DESC LIMIT 1")
    suspend fun serieEnCours(module: String): SeriePartiels?

    @Insert
    suspend fun ajouterSerie(serie: SeriePartiels): Long

    @Query("UPDATE serie_partiels SET resultats = :resultats, terminee = :terminee WHERE id = :id")
    suspend fun majSerie(id: Long, resultats: String, terminee: Boolean)

    @Query("DELETE FROM serie_partiels WHERE module = :module AND terminee = 0")
    suspend fun abandonnerSeries(module: String)

    @Query("DELETE FROM serie_partiels")
    suspend fun viderSeries()
}

/** Version 1 → 2 : examens découpés en partiels (colonne « partie » + table des séries). La progression est conservée. */
private val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `examen` ADD COLUMN `partie` TEXT NOT NULL DEFAULT ''")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `serie_partiels` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `module` TEXT NOT NULL, " +
                "`nbParties` INTEGER NOT NULL, `questions` TEXT NOT NULL, `resultats` TEXT NOT NULL, `terminee` INTEGER NOT NULL, `debut` INTEGER NOT NULL)"
        )
    }
}

/** Version 2 → 3 : statistiques fines (temps de réponse, bonnes réponses et maîtrise par jour). La progression est conservée. */
private val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `suivi` ADD COLUMN `secondes` INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE `suivi` ADD COLUMN `chronos` INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE `activite` ADD COLUMN `justes` INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE `activite` ADD COLUMN `fausses` INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE `activite` ADD COLUMN `secondes` INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE `activite` ADD COLUMN `chronos` INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE `activite` ADD COLUMN `maitrise` REAL NOT NULL DEFAULT -1")
    }
}

@Database(
    entities = [Suivi::class, Activite::class, Signalement::class, ResultatExamen::class, TentativeQD::class, SeriePartiels::class],
    version = 3,
    exportSchema = false,
)
abstract class BaseB2 : RoomDatabase() {
    abstract fun dao(): DaoB2

    companion object {
        fun ouvrir(context: Context): BaseB2 =
            Room.databaseBuilder(context, BaseB2::class.java, "revision_b2.db")
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                .build()
    }
}
