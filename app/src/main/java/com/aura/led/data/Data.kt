package com.aura.led.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Upsert
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

object SenderKind {
    const val CONTACT = "CONTACT"
    const val GROUP = "GROUP"
}

object SettingsKeys {
    const val LED_TIMEOUT_MS = "ledTimeoutMs"
    const val LED_BRIGHTNESS_PERCENT = "ledBrightnessPercent"
    const val LED_FADE_ENABLED = "ledFadeEnabled"
    const val SCREEN_OFF_ONLY = "screenOffOnly"
    const val SYSTEM_LED_DISABLED = "systemLedDisabled"

    // Persistent reminder loop (PRD docs/PRD-persistent-reminder.md, Phase 1).
    const val REMINDER_ENABLED = "reminderEnabled"
    const val REMINDER_INTERVAL_MS = "reminderIntervalMs"
    const val REMINDER_DURATION_MS = "reminderDurationMs"
    const val REMINDER_QUIET_START = "reminderQuietStart"
    const val REMINDER_QUIET_END = "reminderQuietEnd"
    const val REMINDER_QUIET_ALL_LIGHTS = "reminderQuietAllLights"
    const val REMINDER_UNLOCK_COUNTS_AS_SEEN = "reminderUnlockCountsAsSeen"
}

@Entity(tableName = "app_rules")
data class AppRule(
    @PrimaryKey val packageName: String,
    val displayName: String,
    val enabled: Boolean = false,
    val defaultColorHex: String = "#0aff10",
    /** Animation for this app's own light, before any sender rule is considered. */
    val defaultAnimationId: String? = null,
    val senderParsingEnabled: Boolean = false,
)

@Entity(tableName = "sender_rules")
data class SenderRule(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val kind: String,
    val appPackage: String,
    val matchKey: String,
    val colorHex: String,
    val animationId: String? = null,
)

@Entity(tableName = "settings")
data class Setting(
    @PrimaryKey val key: String,
    val value: String,
)

@Dao
interface RuleDao {
    @Query("SELECT * FROM app_rules")
    fun observeAppRules(): Flow<List<AppRule>>

    @Query("SELECT * FROM app_rules")
    suspend fun getAppRules(): List<AppRule>

    @Query("SELECT * FROM app_rules WHERE packageName = :pkg")
    suspend fun getAppRule(pkg: String): AppRule?

    @Upsert
    suspend fun upsertAppRule(rule: AppRule)

    @Query("DELETE FROM app_rules WHERE packageName = :pkg")
    suspend fun deleteAppRule(pkg: String)

    @Query("SELECT * FROM sender_rules ORDER BY appPackage, kind, matchKey")
    fun observeSenderRules(): Flow<List<SenderRule>>

    @Query("SELECT * FROM sender_rules WHERE appPackage = :pkg AND kind = :kind AND matchKey = :matchKey LIMIT 1")
    suspend fun findSenderRule(pkg: String, kind: String, matchKey: String): SenderRule?

    @Query("SELECT * FROM sender_rules WHERE appPackage = :pkg AND kind = :kind")
    suspend fun findSenderRules(pkg: String, kind: String): List<SenderRule>

    @Upsert
    suspend fun upsertSenderRule(rule: SenderRule)

    @Query("DELETE FROM sender_rules WHERE id = :id")
    suspend fun deleteSenderRule(id: Long)

    @Query("SELECT value FROM settings WHERE key = :key")
    suspend fun getSetting(key: String): String?

    @Upsert
    suspend fun upsertSetting(setting: Setting)
}

@Database(
    entities = [AppRule::class, SenderRule::class, Setting::class],
    version = 2,
    exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun ruleDao(): RuleDao

    companion object {
        @Volatile
        private var instance: AppDatabase? = null

        fun get(context: Context): AppDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "aura.db",
                )
                    .addMigrations(MIGRATION_1_2)
                    .fallbackToDestructiveMigration()
                    .build()
                    .also { instance = it }
            }

        /** v0.8.0 databases keep their app rules and gain the per-app animation column. */
        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE app_rules ADD COLUMN defaultAnimationId TEXT")
            }
        }
    }
}
