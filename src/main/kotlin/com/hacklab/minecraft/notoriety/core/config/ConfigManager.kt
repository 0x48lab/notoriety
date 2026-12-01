package com.hacklab.minecraft.notoriety.core.config

import com.hacklab.minecraft.notoriety.core.database.MySQLConfig
import com.hacklab.minecraft.notoriety.core.module.ModuleConfig
import org.bukkit.configuration.file.FileConfiguration
import org.bukkit.plugin.java.JavaPlugin

class ConfigManager(private val plugin: JavaPlugin) {
    private val config: FileConfiguration
        get() = plugin.config

    // === Server Settings ===

    val serverId: String
        get() {
            val id = config.getString("server.id", "default") ?: "default"
            return if (id.isNotBlank() && id.matches(Regex("^[a-zA-Z0-9_-]{1,32}$"))) id else "default"
        }

    // === Module Settings ===

    val moduleConfig: ModuleConfig
        get() = ModuleConfig(
            notorietyEnabled = config.getBoolean("modules.notoriety", true),
            territoryEnabled = config.getBoolean("modules.territory", true)
        )

    val locale: String
        get() = config.getString("locale", "ja") ?: "ja"

    val databaseType: String
        get() = config.getString("database.type", "sqlite") ?: "sqlite"

    val sqliteFileName: String
        get() = config.getString("database.sqlite.file", "data.db") ?: "data.db"

    val migrateFromSqlite: Boolean
        get() = config.getBoolean("database.migrate-from-sqlite", false)

    /**
     * Number of days before ownership expires when owner hasn't logged in.
     * Set to 0 to disable expiration.
     */
    val ownershipExpirationDays: Int
        get() = config.getInt("ownership.expiration-days", 30)

    // === Guild Settings ===

    /**
     * Cost to create a guild.
     * Default: 5000.0
     */
    val guildCreationCost: Double
        get() = config.getDouble("guild.creation-cost", 5000.0)

    // === Territory Settings ===

    /**
     * Maximum number of chunks a guild can own.
     * Default: 10
     */
    val territoryMaxChunks: Int
        get() = config.getInt("territory.max-chunks", 10)

    /**
     * Number of members required per chunk.
     * Default: 10 (10 members = 1 chunk, 20 members = 2 chunks, etc.)
     */
    val territoryMembersPerChunk: Int
        get() = config.getInt("territory.members-per-chunk", 10)

    /**
     * Cooldown between sigil teleports in seconds.
     * Default: 30 seconds
     */
    val sigilTeleportCooldown: Int
        get() = config.getInt("territory.sigil-teleport-cooldown", 30)

    /**
     * Whether to show territory entry/exit notifications.
     * Default: true
     */
    val territoryNotificationsEnabled: Boolean
        get() = config.getBoolean("territory.notifications-enabled", true)

    // === Theft Settings ===

    /**
     * Base penalty for theft (per container session).
     * Default: 5
     */
    val theftBasePenalty: Int
        get() = config.getInt("theft.base-penalty", 5)

    /**
     * Escalation penalties for repeated theft against the same victim.
     * Applied in order: 1st theft = base, 2nd = escalation[0], 3rd = escalation[1], etc.
     * Default: [10, 20, 50]
     */
    val theftEscalationPenalties: List<Int>
        get() = config.getIntegerList("theft.escalation-penalties").ifEmpty { listOf(10, 20, 50) }

    /**
     * Time in seconds before theft escalation resets for a given victim.
     * Default: 3600 (1 hour)
     */
    val theftEscalationResetSeconds: Long
        get() = config.getLong("theft.escalation-reset-seconds", 3600)

    // === Indirect PK Settings ===

    /**
     * Whether indirect PK detection is enabled.
     * Default: true
     */
    fun isIndirectPkEnabled(): Boolean =
        config.getBoolean("indirect-pk.enabled", true)

    /**
     * Tracking duration in seconds for hazard placements.
     * Default: 10
     */
    fun getIndirectPkTrackingDurationSeconds(): Long =
        config.getLong("indirect-pk.tracking-duration-seconds", 10)

    /**
     * Maximum distance in blocks between hazard and death location.
     * Default: 32
     */
    fun getIndirectPkMaxDistanceBlocks(): Int =
        config.getInt("indirect-pk.max-distance-blocks", 32)

    /**
     * Whether to track lava placements.
     * Default: true
     */
    fun isLavaTrackingEnabled(): Boolean =
        config.getBoolean("indirect-pk.tracking.lava", true)

    /**
     * Whether to track TNT ignitions.
     * Default: true
     */
    fun isTntTrackingEnabled(): Boolean =
        config.getBoolean("indirect-pk.tracking.tnt", true)

    /**
     * Whether to track fall damage from combat.
     * Default: true
     */
    fun isFallTrackingEnabled(): Boolean =
        config.getBoolean("indirect-pk.tracking.fall", true)

    /**
     * Whether to track piston push deaths.
     * Default: false (P3: Future implementation)
     */
    fun isPistonTrackingEnabled(): Boolean =
        config.getBoolean("indirect-pk.tracking.piston", false)

    /**
     * Whether to track water flow deaths.
     * Default: false (P3: Future implementation)
     */
    fun isWaterTrackingEnabled(): Boolean =
        config.getBoolean("indirect-pk.tracking.water", false)

    // === Self-Defense Settings ===

    /**
     * Whether self-defense exemption is enabled.
     * When enabled, a player attacked first may hit back / kill the aggressor without crime / PK.
     * Default: true
     */
    fun isSelfDefenseEnabled(): Boolean =
        config.getBoolean("self-defense.enabled", true)

    /**
     * How long (seconds) after the aggressor's last attack the defender stays exempt.
     * Default: 60
     */
    fun getSelfDefenseDurationSeconds(): Long =
        config.getLong("self-defense.duration-seconds", 120)

    // === Criminal Flag Settings ===

    /**
     * 窃盗・のぞき見・他人の所有物破壊をしたとき、灰に固定する時間（分、オンライン中のみ減少）
     * 0 で無効。Default: 30
     */
    fun getCriminalFlagMinutes(): Int =
        config.getInt("criminal-flag.duration-minutes", 30).coerceAtLeast(0)

    // === Crime Prevention (toggle) Settings ===

    /**
     * 犯罪防止トグルを有効にするか。有効な場合、犯罪モードOFFのプレイヤーの犯罪行為は取り消される
     * Default: true
     */
    fun isCrimePreventionEnabled(): Boolean =
        config.getBoolean("crime-prevention.enabled", true)

    // === Alignment Recovery Settings ===

    /** 灰・青の Alignment が 1分ごとに 0 へ近づく量。Default: 1 */
    fun getAlignmentRecoveryPerMinute(): Int =
        config.getInt("alignment-recovery.per-minute", 1).coerceAtLeast(1)

    /** 赤の Alignment が 1分ごとに回復する量。Default: 9（-1000 → 0 で約111分） */
    fun getRedRecoveryPerMinute(): Int =
        config.getInt("alignment-recovery.red-per-minute", 9).coerceAtLeast(1)

    /** 赤が解除されたときの Alignment（灰色期間の長さ）。Default: -60（約60分） */
    fun getPostRedAlignment(): Int =
        config.getInt("alignment-recovery.post-red-alignment", -60).coerceIn(-1000, -1)

    // === Command Charge Settings ===

    /**
     * Get the charge amount for a specific command.
     * @param commandKey Command identifier (e.g., "ec", "inspect", "guild-home")
     * @return Charge amount in gold, 0.0 if not configured
     */
    fun getCommandCharge(commandKey: String): Double =
        config.getDouble("command-charges.$commandKey", 0.0)

    init {
        plugin.saveDefaultConfig()
    }

    fun getMySQLConfig(): MySQLConfig {
        return MySQLConfig(
            host = config.getString("database.mysql.host", "localhost") ?: "localhost",
            port = config.getInt("database.mysql.port", 3306),
            database = config.getString("database.mysql.database", "notoriety") ?: "notoriety",
            username = config.getString("database.mysql.username", "minecraft") ?: "minecraft",
            password = config.getString("database.mysql.password", "") ?: "",
            poolSize = config.getInt("database.mysql.pool.maximum-pool-size", 10)
        )
    }

    fun reload() {
        plugin.reloadConfig()
    }
}
