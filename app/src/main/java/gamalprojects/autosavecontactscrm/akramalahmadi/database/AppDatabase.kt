package gamalsolutions.gamalprojects.autosavecontactscrm.database

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        Contact::class,
        LogEntry::class,
        PhoneEvent::class,
        SettingEntity::class,
        SubscriptionCodeEntity::class,
        UserDeviceProfileEntity::class,
        UserNetworkEventEntity::class,
        SubscriptionAuditLogEntity::class
    ],
    version = 5,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {

    abstract fun contactDao(): ContactDao
    abstract fun logEntryDao(): LogEntryDao
    abstract fun phoneEventDao(): PhoneEventDao
    abstract fun settingDao(): SettingDao
    abstract fun subscriptionCodeDao(): SubscriptionCodeDao
    abstract fun userDeviceProfileDao(): UserDeviceProfileDao
    abstract fun userNetworkEventDao(): UserNetworkEventDao
    abstract fun subscriptionAuditLogDao(): SubscriptionAuditLogDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        internal val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `subscription_codes_table` (
                        `code` TEXT NOT NULL,
                        `label` TEXT NOT NULL,
                        `durationMinutes` INTEGER NOT NULL,
                        `isLifetime` INTEGER NOT NULL,
                        `isActive` INTEGER NOT NULL,
                        `enforceIpLock` INTEGER NOT NULL,
                        `preventDuplicatePerDevice` INTEGER NOT NULL,
                        `boundUserId` TEXT,
                        `boundAndroidId` TEXT,
                        `boundIpAddress` TEXT,
                        `boundDeviceModel` TEXT,
                        `activatedAt` INTEGER,
                        `expiresAt` INTEGER,
                        `createdAt` INTEGER NOT NULL,
                        `sourceType` TEXT NOT NULL,
                        PRIMARY KEY(`code`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `user_device_profiles_table` (
                        `userId` TEXT NOT NULL,
                        `androidId` TEXT NOT NULL,
                        `installUuid` TEXT NOT NULL,
                        `publicIp` TEXT NOT NULL,
                        `localIp` TEXT NOT NULL,
                        `locationInfo` TEXT NOT NULL,
                        `deviceModel` TEXT NOT NULL,
                        `osVersion` TEXT NOT NULL,
                        `networkType` TEXT NOT NULL,
                        `activeCode` TEXT,
                        `redeemedCodesHistory` TEXT NOT NULL,
                        `firstSeenAt` INTEGER NOT NULL,
                        `lastSeenAt` INTEGER NOT NULL,
                        PRIMARY KEY(`userId`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `subscription_audit_logs_table` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `codeEntered` TEXT NOT NULL,
                        `userId` TEXT NOT NULL,
                        `ipAddress` TEXT NOT NULL,
                        `deviceModel` TEXT NOT NULL,
                        `status` TEXT NOT NULL,
                        `message` TEXT NOT NULL,
                        `timestamp` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        internal val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `subscription_codes_table` ADD COLUMN `isSubscribed` INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE `subscription_codes_table` ADD COLUMN `isTrial` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `subscription_codes_table` ADD COLUMN `maxContacts` INTEGER")
                db.execSQL("ALTER TABLE `subscription_codes_table` ADD COLUMN `usedContacts` INTEGER NOT NULL DEFAULT 0")
            }
        }

        internal val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // 1. Create dedicated network events table with indices matching Room entity schema
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `user_network_events` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `userId` TEXT NOT NULL,
                        `publicIp` TEXT NOT NULL,
                        `localIp` TEXT NOT NULL,
                        `locationInfo` TEXT NOT NULL,
                        `networkType` TEXT NOT NULL,
                        `recordedAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_user_network_events_userId_recordedAt` ON `user_network_events` (`userId`, `recordedAt`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_user_network_events_userId` ON `user_network_events` (`userId`)"
                )

                // 2. Migrate the latest IP/network snapshot for each existing device profile as its initial event
                db.execSQL(
                    """
                    INSERT INTO `user_network_events` (`userId`, `publicIp`, `localIp`, `locationInfo`, `networkType`, `recordedAt`)
                    SELECT `userId`, `publicIp`, `localIp`, `locationInfo`, `networkType`, `lastSeenAt`
                    FROM `user_device_profiles_table`
                    WHERE `publicIp` != '' OR `localIp` != '' OR `networkType` != ''
                    """.trimIndent()
                )

                // 3. Rebuild user_device_profiles_table without volatile network columns, preserving all device records
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `user_device_profiles_table_new` (
                        `userId` TEXT NOT NULL,
                        `androidId` TEXT NOT NULL,
                        `installUuid` TEXT NOT NULL,
                        `deviceModel` TEXT NOT NULL,
                        `osVersion` TEXT NOT NULL,
                        `activeCode` TEXT,
                        `redeemedCodesHistory` TEXT NOT NULL,
                        `firstSeenAt` INTEGER NOT NULL,
                        `lastSeenAt` INTEGER NOT NULL,
                        PRIMARY KEY(`userId`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    INSERT INTO `user_device_profiles_table_new` (
                        `userId`, `androidId`, `installUuid`, `deviceModel`, `osVersion`,
                        `activeCode`, `redeemedCodesHistory`, `firstSeenAt`, `lastSeenAt`
                    )
                    SELECT
                        `userId`, `androidId`, `installUuid`, `deviceModel`, `osVersion`,
                        `activeCode`, `redeemedCodesHistory`, `firstSeenAt`, `lastSeenAt`
                    FROM `user_device_profiles_table`
                    """.trimIndent()
                )
                db.execSQL("DROP TABLE `user_device_profiles_table`")
                db.execSQL("ALTER TABLE `user_device_profiles_table_new` RENAME TO `user_device_profiles_table`")
            }
        }

        internal val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // 1. Add account-binding and recovery columns to user_device_profiles_table
                db.execSQL("ALTER TABLE `user_device_profiles_table` ADD COLUMN `accountId` TEXT")
                db.execSQL("ALTER TABLE `user_device_profiles_table` ADD COLUMN `accountType` TEXT NOT NULL DEFAULT 'pending'")
                db.execSQL("ALTER TABLE `user_device_profiles_table` ADD COLUMN `recoverySecretHash` TEXT")
                db.execSQL("ALTER TABLE `user_device_profiles_table` ADD COLUMN `accountStatus` TEXT NOT NULL DEFAULT 'active'")
                db.execSQL("ALTER TABLE `user_device_profiles_table` ADD COLUMN `currentUserId` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `user_device_profiles_table` ADD COLUMN `subscriptionStartedAt` INTEGER")
                db.execSQL("ALTER TABLE `user_device_profiles_table` ADD COLUMN `subscriptionExpiresAt` INTEGER")
                db.execSQL("ALTER TABLE `user_device_profiles_table` ADD COLUMN `remainingMinutes` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `user_device_profiles_table` ADD COLUMN `restoreCount` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `user_device_profiles_table` ADD COLUMN `lastRestoredAt` INTEGER")
                db.execSQL("ALTER TABLE `user_device_profiles_table` ADD COLUMN `suspendedAt` INTEGER")
                db.execSQL("ALTER TABLE `user_device_profiles_table` ADD COLUMN `restoreRequestedAt` INTEGER")

                // 2. Add account & event columns to subscription_audit_logs_table
                db.execSQL("ALTER TABLE `subscription_audit_logs_table` ADD COLUMN `accountId` TEXT")
                db.execSQL("ALTER TABLE `subscription_audit_logs_table` ADD COLUMN `eventType` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `subscription_audit_logs_table` ADD COLUMN `metadataJson` TEXT")

                // 3. Add account & recovery hash columns to subscription_codes_table
                db.execSQL("ALTER TABLE `subscription_codes_table` ADD COLUMN `boundAccountId` TEXT")
                db.execSQL("ALTER TABLE `subscription_codes_table` ADD COLUMN `recoverySecretHash` TEXT")

                // 4. Backfill existing profiles seamlessly without data loss
                db.execSQL("UPDATE `user_device_profiles_table` SET `currentUserId` = `userId`")
                db.execSQL("UPDATE `user_device_profiles_table` SET `accountId` = `userId`, `accountType` = 'pending'")
                db.execSQL(
                    """
                    UPDATE `user_device_profiles_table`
                    SET `subscriptionStartedAt` = (
                            SELECT `activatedAt` FROM `subscription_codes_table`
                            WHERE `subscription_codes_table`.`code` = `user_device_profiles_table`.`activeCode`
                            LIMIT 1
                        ),
                        `subscriptionExpiresAt` = (
                            SELECT `expiresAt` FROM `subscription_codes_table`
                            WHERE `subscription_codes_table`.`code` = `user_device_profiles_table`.`activeCode`
                            LIMIT 1
                        ),
                        `remainingMinutes` = COALESCE(
                            (
                                SELECT CASE
                                    WHEN `expiresAt` IS NOT NULL THEN MAX(0, (`expiresAt` - (CAST(strftime('%s', 'now') AS INTEGER) * 1000)) / 60000)
                                    ELSE MAX(0, `durationMinutes`)
                                END
                                FROM `subscription_codes_table`
                                WHERE `subscription_codes_table`.`code` = `user_device_profiles_table`.`activeCode`
                                LIMIT 1
                            ),
                            0
                        )
                    WHERE `activeCode` IS NOT NULL AND `activeCode` != ''
                    """.trimIndent()
                )

                // Backfill boundAccountId on pre-existing activated codes
                db.execSQL(
                    """
                    UPDATE `subscription_codes_table`
                    SET `boundAccountId` = `boundUserId`
                    WHERE `boundAccountId` IS NULL AND `boundUserId` IS NOT NULL AND `boundUserId` != ''
                    """.trimIndent()
                )

                // Backfill accountId/eventType on pre-existing audit logs
                db.execSQL(
                    """
                    UPDATE `subscription_audit_logs_table`
                    SET `accountId` = `userId`,
                        `eventType` = CASE WHEN `eventType` = '' THEN `status` ELSE `eventType` END
                    WHERE `accountId` IS NULL
                    """.trimIndent()
                )

                // 5. Copy activated subscription codes into subscription_audit_logs_table as initial CODE_ACTIVATED events
                db.execSQL(
                    """
                    INSERT INTO `subscription_audit_logs_table` (
                        `codeEntered`, `userId`, `ipAddress`, `deviceModel`, `status`, `message`, `timestamp`,
                        `accountId`, `eventType`, `metadataJson`
                    )
                    SELECT
                        c.`code`,
                        COALESCE(NULLIF(c.`boundUserId`, ''), 'LEGACY'),
                        COALESCE(c.`boundIpAddress`, ''),
                        COALESCE(c.`boundDeviceModel`, ''),
                        'CODE_ACTIVATED',
                        'ترحيل اشتراك مفعل سابقاً إلى سجل الأحداث',
                        COALESCE(c.`activatedAt`, c.`createdAt`),
                        COALESCE(NULLIF(c.`boundAccountId`, ''), NULLIF(c.`boundUserId`, ''), 'LEGACY'),
                        'CODE_ACTIVATED',
                        NULL
                    FROM `subscription_codes_table` c
                    WHERE c.`isSubscribed` = 1 AND c.`activatedAt` IS NOT NULL
                      AND NOT EXISTS (
                          SELECT 1 FROM `subscription_audit_logs_table` l
                          WHERE l.`codeEntered` = c.`code` AND l.`eventType` = 'CODE_ACTIVATED'
                      )
                    """.trimIndent()
                )

                // 6. Create required indices matching Entity annotations
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_user_device_profiles_table_accountId` ON `user_device_profiles_table` (`accountId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_user_device_profiles_table_currentUserId` ON `user_device_profiles_table` (`currentUserId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_user_device_profiles_table_recoverySecretHash` ON `user_device_profiles_table` (`recoverySecretHash`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_subscription_audit_logs_table_accountId` ON `subscription_audit_logs_table` (`accountId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_subscription_audit_logs_table_eventType` ON `subscription_audit_logs_table` (`eventType`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_subscription_codes_table_boundAccountId` ON `subscription_codes_table` (`boundAccountId`)")
            }
        }

        fun getDatabase(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                DatabaseBackupHelper.backupPreUpgradeIfNeeded(context.applicationContext)
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    DatabaseBackupHelper.DB_NAME
                )
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5)
                .build()
                INSTANCE = instance
                instance
            }
        }
    }
}
