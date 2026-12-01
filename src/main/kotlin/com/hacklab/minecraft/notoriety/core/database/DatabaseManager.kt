package com.hacklab.minecraft.notoriety.core.database

import com.hacklab.minecraft.notoriety.core.config.ConfigManager
import org.bukkit.plugin.java.JavaPlugin
import java.sql.Connection

class DatabaseManager(
    private val plugin: JavaPlugin,
    private val configManager: ConfigManager
) {
    lateinit var provider: DatabaseProvider
        private set

    fun initialize() {
        provider = when (configManager.databaseType) {
            "mysql" -> MySQLProvider(configManager.getMySQLConfig())
            else -> SQLiteProvider(plugin, configManager.sqliteFileName)
        }
        provider.initialize()
        createTables()

        // MySQL設定時: SQLiteからの明示的データ移行
        if (configManager.databaseType == "mysql" && configManager.migrateFromSqlite) {
            val migrator = SqliteToMysqlMigrator(plugin, configManager.sqliteFileName, configManager.serverId)
            if (migrator.migrateIfNeeded(provider)) {
                plugin.logger.info("[Migration] 移行完了。config.yml の migrate-from-sqlite を false に戻してください")
            }
        }
    }

    fun shutdown() {
        if (::provider.isInitialized) {
            provider.shutdown()
        }
    }

    val isMysql: Boolean get() = configManager.databaseType == "mysql"
    private val autoIncrement: String get() = if (isMysql) "AUTO_INCREMENT" else "AUTOINCREMENT"

    private fun createTables() {

        provider.useConnection { conn ->
            conn.createStatement().use { stmt ->
                // Player data table
                stmt.executeUpdate("""
                    CREATE TABLE IF NOT EXISTS player_data (
                        uuid VARCHAR(36) PRIMARY KEY,
                        alignment INT DEFAULT 0,
                        pk_count INT DEFAULT 0,
                        fame INT DEFAULT 0,
                        play_time_minutes BIGINT DEFAULT 0,
                        last_seen TIMESTAMP DEFAULT CURRENT_TIMESTAMP
                    )
                """.trimIndent())

                // Migration: If old schema exists, migrate to new schema
                try {
                    stmt.executeUpdate("ALTER TABLE player_data ADD COLUMN alignment INT DEFAULT 0")
                } catch (e: Exception) {
                    // Column already exists, ignore
                }

                // Migration: Add locale column for per-player language setting
                try {
                    stmt.executeUpdate("ALTER TABLE player_data ADD COLUMN locale VARCHAR(8)")
                } catch (e: Exception) {
                    // Column already exists, ignore
                }

                // Block ownership table
                stmt.executeUpdate("""
                    CREATE TABLE IF NOT EXISTS block_ownership (
                        id INTEGER PRIMARY KEY $autoIncrement,
                        world VARCHAR(64) NOT NULL,
                        x INT NOT NULL,
                        y INT NOT NULL,
                        z INT NOT NULL,
                        owner_uuid VARCHAR(36) NOT NULL,
                        placed_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
                    )
                """.trimIndent())

                // Create unique index for block ownership
                tryExecute(stmt, """
                    CREATE UNIQUE INDEX IF NOT EXISTS idx_block_location
                    ON block_ownership (world, x, y, z)
                """.trimIndent())

                // Create index for owner lookup
                tryExecute(stmt, """
                    CREATE INDEX IF NOT EXISTS idx_block_owner
                    ON block_ownership (owner_uuid)
                """.trimIndent())

                // Player trust table
                stmt.executeUpdate("""
                    CREATE TABLE IF NOT EXISTS player_trust (
                        id INTEGER PRIMARY KEY $autoIncrement,
                        truster_uuid VARCHAR(36) NOT NULL,
                        trusted_uuid VARCHAR(36) NOT NULL,
                        created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
                    )
                """.trimIndent())

                // Create unique index for trust relationships
                tryExecute(stmt, """
                    CREATE UNIQUE INDEX IF NOT EXISTS idx_trust_pair
                    ON player_trust (truster_uuid, trusted_uuid)
                """.trimIndent())

                // Crime history table
                stmt.executeUpdate("""
                    CREATE TABLE IF NOT EXISTS crime_history (
                        id INTEGER PRIMARY KEY $autoIncrement,
                        criminal_uuid VARCHAR(36) NOT NULL,
                        crime_type VARCHAR(32) NOT NULL,
                        victim_uuid VARCHAR(36),
                        victim_name VARCHAR(64),
                        world VARCHAR(64),
                        x INT,
                        y INT,
                        z INT,
                        detail VARCHAR(255),
                        crime_point INT NOT NULL,
                        committed_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
                    )
                """.trimIndent())

                // Create indexes for crime history
                tryExecute(stmt, """
                    CREATE INDEX IF NOT EXISTS idx_crime_criminal
                    ON crime_history (criminal_uuid, committed_at)
                """.trimIndent())

                tryExecute(stmt, """
                    CREATE INDEX IF NOT EXISTS idx_crime_victim
                    ON crime_history (victim_uuid)
                """.trimIndent())

                // ===== Guild System Tables =====

                // Guilds table
                stmt.executeUpdate("""
                    CREATE TABLE IF NOT EXISTS guilds (
                        id INTEGER PRIMARY KEY $autoIncrement,
                        name VARCHAR(32) NOT NULL UNIQUE,
                        tag VARCHAR(4) NOT NULL UNIQUE,
                        tag_color VARCHAR(16) NOT NULL DEFAULT 'WHITE',
                        description VARCHAR(255),
                        master_uuid VARCHAR(36) NOT NULL,
                        created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
                        max_members INT DEFAULT 50
                    )
                """.trimIndent())

                tryExecute(stmt, """
                    CREATE INDEX IF NOT EXISTS idx_guild_master
                    ON guilds (master_uuid)
                """.trimIndent())

                tryExecute(stmt, """
                    CREATE INDEX IF NOT EXISTS idx_guild_tag
                    ON guilds (tag)
                """.trimIndent())

                // Guild memberships table
                stmt.executeUpdate("""
                    CREATE TABLE IF NOT EXISTS guild_memberships (
                        id INTEGER PRIMARY KEY $autoIncrement,
                        guild_id INTEGER NOT NULL,
                        player_uuid VARCHAR(36) NOT NULL UNIQUE,
                        role VARCHAR(16) NOT NULL DEFAULT 'MEMBER',
                        joined_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
                        FOREIGN KEY (guild_id) REFERENCES guilds(id) ON DELETE CASCADE
                    )
                """.trimIndent())

                tryExecute(stmt, """
                    CREATE INDEX IF NOT EXISTS idx_membership_guild
                    ON guild_memberships (guild_id)
                """.trimIndent())

                tryExecute(stmt, """
                    CREATE INDEX IF NOT EXISTS idx_membership_player
                    ON guild_memberships (player_uuid)
                """.trimIndent())

                // Guild invitations table
                stmt.executeUpdate("""
                    CREATE TABLE IF NOT EXISTS guild_invitations (
                        id INTEGER PRIMARY KEY $autoIncrement,
                        guild_id INTEGER NOT NULL,
                        inviter_uuid VARCHAR(36) NOT NULL,
                        invitee_uuid VARCHAR(36) NOT NULL,
                        invited_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
                        expires_at TIMESTAMP NOT NULL,
                        FOREIGN KEY (guild_id) REFERENCES guilds(id) ON DELETE CASCADE
                    )
                """.trimIndent())

                tryExecute(stmt, """
                    CREATE INDEX IF NOT EXISTS idx_invitation_invitee
                    ON guild_invitations (invitee_uuid)
                """.trimIndent())

                tryExecute(stmt, """
                    CREATE INDEX IF NOT EXISTS idx_invitation_guild
                    ON guild_invitations (guild_id)
                """.trimIndent())

                tryExecute(stmt, """
                    CREATE INDEX IF NOT EXISTS idx_invitation_expires
                    ON guild_invitations (expires_at)
                """.trimIndent())

                tryExecute(stmt, """
                    CREATE UNIQUE INDEX IF NOT EXISTS idx_invitation_unique
                    ON guild_invitations (guild_id, invitee_uuid)
                """.trimIndent())

                // Guild applications table (players apply to join guilds)
                stmt.executeUpdate("""
                    CREATE TABLE IF NOT EXISTS guild_applications (
                        id INTEGER PRIMARY KEY $autoIncrement,
                        guild_id INTEGER NOT NULL,
                        applicant_uuid VARCHAR(36) NOT NULL,
                        message VARCHAR(255),
                        applied_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
                        expires_at TIMESTAMP NOT NULL,
                        FOREIGN KEY (guild_id) REFERENCES guilds(id) ON DELETE CASCADE
                    )
                """.trimIndent())

                tryExecute(stmt, """
                    CREATE INDEX IF NOT EXISTS idx_application_applicant
                    ON guild_applications (applicant_uuid)
                """.trimIndent())

                tryExecute(stmt, """
                    CREATE INDEX IF NOT EXISTS idx_application_guild
                    ON guild_applications (guild_id)
                """.trimIndent())

                tryExecute(stmt, """
                    CREATE UNIQUE INDEX IF NOT EXISTS idx_application_unique
                    ON guild_applications (guild_id, applicant_uuid)
                """.trimIndent())

                // Migration: Add state column to player_trust for three-state trust
                try {
                    stmt.executeUpdate("ALTER TABLE player_trust ADD COLUMN state VARCHAR(16) NOT NULL DEFAULT 'TRUST'")
                } catch (e: Exception) {
                    // Column already exists, ignore
                }

                // Player chat settings table
                stmt.executeUpdate("""
                    CREATE TABLE IF NOT EXISTS player_chat_settings (
                        player_uuid VARCHAR(36) PRIMARY KEY,
                        chat_mode VARCHAR(16) NOT NULL DEFAULT 'LOCAL',
                        romaji_enabled BOOLEAN NOT NULL DEFAULT FALSE
                    )
                """.trimIndent())

                // Migration: Add warnings_enabled column to player_chat_settings
                try {
                    stmt.executeUpdate("ALTER TABLE player_chat_settings ADD COLUMN warnings_enabled BOOLEAN NOT NULL DEFAULT TRUE")
                } catch (e: Exception) {
                    // Column already exists, ignore
                }

                // ===== Guild Territory System Tables =====

                // Guild territories table (1 guild : 0..1 territory)
                stmt.executeUpdate("""
                    CREATE TABLE IF NOT EXISTS guild_territories (
                        id INTEGER PRIMARY KEY $autoIncrement,
                        guild_id INTEGER NOT NULL UNIQUE,
                        created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
                        FOREIGN KEY (guild_id) REFERENCES guilds(id) ON DELETE CASCADE
                    )
                """.trimIndent())

                tryExecute(stmt, """
                    CREATE INDEX IF NOT EXISTS idx_territory_guild
                    ON guild_territories (guild_id)
                """.trimIndent())

                // Territory chunks table (1 territory : N chunks)
                stmt.executeUpdate("""
                    CREATE TABLE IF NOT EXISTS territory_chunks (
                        id INTEGER PRIMARY KEY $autoIncrement,
                        territory_id INTEGER NOT NULL,
                        world_name VARCHAR(64) NOT NULL,
                        center_x INT NOT NULL,
                        center_z INT NOT NULL,
                        beacon_y INT NOT NULL,
                        add_order INT NOT NULL,
                        added_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
                        FOREIGN KEY (territory_id) REFERENCES guild_territories(id) ON DELETE CASCADE
                    )
                """.trimIndent())

                tryExecute(stmt, """
                    CREATE INDEX IF NOT EXISTS idx_chunk_territory
                    ON territory_chunks (territory_id)
                """.trimIndent())

                tryExecute(stmt, """
                    CREATE INDEX IF NOT EXISTS idx_chunk_world
                    ON territory_chunks (world_name)
                """.trimIndent())

                tryExecute(stmt, """
                    CREATE INDEX IF NOT EXISTS idx_chunk_coords
                    ON territory_chunks (world_name, center_x, center_z)
                """.trimIndent())

                // ===== Achievement System Tables =====

                // Player achievements table
                stmt.executeUpdate("""
                    CREATE TABLE IF NOT EXISTS player_achievements (
                        id INTEGER PRIMARY KEY $autoIncrement,
                        player_uuid VARCHAR(36) NOT NULL,
                        achievement_id VARCHAR(32) NOT NULL,
                        unlocked_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
                        UNIQUE(player_uuid, achievement_id)
                    )
                """.trimIndent())

                tryExecute(stmt, """
                    CREATE INDEX IF NOT EXISTS idx_player_achievements_player
                    ON player_achievements (player_uuid)
                """.trimIndent())

                // Migration: Add statistics columns to player_data
                try {
                    stmt.executeUpdate("ALTER TABLE player_data ADD COLUMN red_kills INT DEFAULT 0")
                } catch (e: Exception) {
                    // Column already exists, ignore
                }

                try {
                    stmt.executeUpdate("ALTER TABLE player_data ADD COLUMN trade_count INT DEFAULT 0")
                } catch (e: Exception) {
                    // Column already exists, ignore
                }

                try {
                    stmt.executeUpdate("ALTER TABLE player_data ADD COLUMN golem_kills INT DEFAULT 0")
                } catch (e: Exception) {
                    // Column already exists, ignore
                }

                try {
                    stmt.executeUpdate("ALTER TABLE player_data ADD COLUMN total_bounty_earned BIGINT DEFAULT 0")
                } catch (e: Exception) {
                    // Column already exists, ignore
                }

                // Migration: 犯罪者タイマー（窃盗・のぞき見・所有物破壊で一定時間灰に固定）
                try {
                    stmt.executeUpdate("ALTER TABLE player_data ADD COLUMN criminal_seconds INT DEFAULT 0")
                } catch (e: Exception) {
                    // Column already exists, ignore
                }

                // Migration: 犯罪モード（0=犯罪防止、1=犯罪を許可）。既存プレイヤーも含め既定は犯罪防止
                try {
                    stmt.executeUpdate("ALTER TABLE player_data ADD COLUMN crime_mode INT DEFAULT 0")
                } catch (e: Exception) {
                    // Column already exists, ignore
                }

                // ===== Feature 006: Territory Chunk Sigil System =====

                // Territory sigils table (1 territory : N sigils)
                stmt.executeUpdate("""
                    CREATE TABLE IF NOT EXISTS territory_sigils (
                        id INTEGER PRIMARY KEY $autoIncrement,
                        territory_id INTEGER NOT NULL,
                        name VARCHAR(32) NOT NULL,
                        world_name VARCHAR(64) NOT NULL,
                        x DOUBLE NOT NULL,
                        y DOUBLE NOT NULL,
                        z DOUBLE NOT NULL,
                        created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
                        FOREIGN KEY (territory_id) REFERENCES guild_territories(id) ON DELETE CASCADE,
                        UNIQUE (territory_id, name)
                    )
                """.trimIndent())

                tryExecute(stmt, """
                    CREATE INDEX IF NOT EXISTS idx_sigils_territory
                    ON territory_sigils (territory_id)
                """.trimIndent())

                // Migration: Add sigil_id column to territory_chunks
                try {
                    stmt.executeUpdate("ALTER TABLE territory_chunks ADD COLUMN sigil_id INTEGER")
                } catch (e: Exception) {
                    // Column already exists, ignore
                }

                // Migration: Add chunk_x and chunk_z columns (native Minecraft chunk coords)
                try {
                    stmt.executeUpdate("ALTER TABLE territory_chunks ADD COLUMN chunk_x INTEGER")
                } catch (e: Exception) {
                    // Column already exists, ignore
                }

                try {
                    stmt.executeUpdate("ALTER TABLE territory_chunks ADD COLUMN chunk_z INTEGER")
                } catch (e: Exception) {
                    // Column already exists, ignore
                }

                // Create index for chunk location using native coords
                tryExecute(stmt, """
                    CREATE INDEX IF NOT EXISTS idx_chunk_native_coords
                    ON territory_chunks (world_name, chunk_x, chunk_z)
                """.trimIndent())

                // Create index for sigil lookup
                tryExecute(stmt, """
                    CREATE INDEX IF NOT EXISTS idx_chunk_sigil
                    ON territory_chunks (sigil_id)
                """.trimIndent())

                // Migration: Add is_government column to guilds for government guilds
                try {
                    stmt.executeUpdate("ALTER TABLE guilds ADD COLUMN is_government BOOLEAN DEFAULT FALSE")
                } catch (e: Exception) {
                    // Column already exists, ignore
                }

                // Migration: Add mob_spawn_enabled column to guild_territories
                try {
                    stmt.executeUpdate("ALTER TABLE guild_territories ADD COLUMN mob_spawn_enabled BOOLEAN DEFAULT FALSE")
                } catch (e: Exception) {
                    // Column already exists, ignore
                }

                // Migration: Add mob_spawn_enabled column to territory_sigils (per-sigil setting)
                try {
                    stmt.executeUpdate("ALTER TABLE territory_sigils ADD COLUMN mob_spawn_enabled BOOLEAN DEFAULT FALSE")
                } catch (e: Exception) {
                    // Column already exists, ignore
                }

                // ===== Feature 011: Guild Base Teleport =====

                // Guild bases table (1 guild : 0..1 base)
                stmt.executeUpdate("""
                    CREATE TABLE IF NOT EXISTS guild_bases (
                        id INTEGER PRIMARY KEY $autoIncrement,
                        guild_id INTEGER NOT NULL UNIQUE,
                        world_name VARCHAR(64) NOT NULL,
                        x DOUBLE NOT NULL,
                        y DOUBLE NOT NULL,
                        z DOUBLE NOT NULL,
                        yaw FLOAT NOT NULL DEFAULT 0,
                        pitch FLOAT NOT NULL DEFAULT 0,
                        set_by VARCHAR(36) NOT NULL,
                        created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
                        FOREIGN KEY (guild_id) REFERENCES guilds(id) ON DELETE CASCADE
                    )
                """.trimIndent())

                tryExecute(stmt, """
                    CREATE INDEX IF NOT EXISTS idx_guild_bases_guild
                    ON guild_bases (guild_id)
                """.trimIndent())

                // ===== Feature 012: Silent Area Protection =====

                // Protected zones table
                stmt.executeUpdate("""
                    CREATE TABLE IF NOT EXISTS protected_zones (
                        id INTEGER PRIMARY KEY $autoIncrement,
                        name VARCHAR(32) NOT NULL UNIQUE,
                        world_name VARCHAR(64) NOT NULL,
                        x1 INT NOT NULL,
                        y1 INT NOT NULL,
                        z1 INT NOT NULL,
                        x2 INT NOT NULL,
                        y2 INT NOT NULL,
                        z2 INT NOT NULL,
                        creator_uuid VARCHAR(36) NOT NULL,
                        created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
                    )
                """.trimIndent())

                tryExecute(stmt, """
                    CREATE INDEX IF NOT EXISTS idx_protected_zones_name
                    ON protected_zones (name)
                """.trimIndent())

                tryExecute(stmt, """
                    CREATE INDEX IF NOT EXISTS idx_protected_zones_world
                    ON protected_zones (world_name)
                """.trimIndent())

                // ===== Feature 010: Dual Guild Membership =====
                // Migrate guild_memberships UNIQUE(player_uuid) → UNIQUE(player_uuid, guild_id)
                migrateMembershipUniqueConstraint(conn)

                // ===== Feature 016: Server ID for Multi-Server DB =====
                migrateServerIdColumns(conn)
            }
        }
        plugin.logger.info("Database tables initialized successfully")
    }

    /**
     * Add server_id column to coordinate-based tables for multi-server DB sharing.
     * Rebuilds unique indexes to include server_id.
     */
    private fun migrateServerIdColumns(conn: Connection) {
        val tables = listOf(
            "block_ownership", "guild_territories", "territory_chunks",
            "guild_bases", "protected_zones"
        )

        // Add server_id column to each table
        for (table in tables) {
            try {
                conn.createStatement().use { stmt ->
                    stmt.executeUpdate(
                        "ALTER TABLE $table ADD COLUMN server_id VARCHAR(32) NOT NULL DEFAULT 'default'"
                    )
                }
                plugin.logger.info("Added server_id column to $table")
            } catch (e: Exception) {
                // Column already exists, ignore
            }
        }

        // Rebuild indexes to include server_id
        conn.createStatement().use { stmt ->
            // block_ownership: (world, x, y, z) → (server_id, world, x, y, z)
            tryExecute(stmt, "DROP INDEX IF EXISTS idx_block_location")
            tryExecute(stmt, """
                CREATE UNIQUE INDEX IF NOT EXISTS idx_block_location
                ON block_ownership (server_id, world, x, y, z)
            """.trimIndent())

            // guild_territories: add (server_id, guild_id) unique index
            tryExecute(stmt, """
                CREATE UNIQUE INDEX IF NOT EXISTS idx_territory_guild_server
                ON guild_territories (server_id, guild_id)
            """.trimIndent())

            // territory_chunks: rebuild coordinate indexes
            tryExecute(stmt, "DROP INDEX IF EXISTS idx_chunk_coords")
            tryExecute(stmt, """
                CREATE INDEX IF NOT EXISTS idx_chunk_coords
                ON territory_chunks (server_id, world_name, center_x, center_z)
            """.trimIndent())
            tryExecute(stmt, "DROP INDEX IF EXISTS idx_chunk_native_coords")
            tryExecute(stmt, """
                CREATE INDEX IF NOT EXISTS idx_chunk_native_coords
                ON territory_chunks (server_id, world_name, chunk_x, chunk_z)
            """.trimIndent())

            // guild_bases: add (server_id, guild_id) unique index
            tryExecute(stmt, """
                CREATE UNIQUE INDEX IF NOT EXISTS idx_guild_bases_guild_server
                ON guild_bases (server_id, guild_id)
            """.trimIndent())

            // protected_zones: rebuild world index
            tryExecute(stmt, "DROP INDEX IF EXISTS idx_protected_zones_world")
            tryExecute(stmt, """
                CREATE INDEX IF NOT EXISTS idx_protected_zones_world
                ON protected_zones (server_id, world_name)
            """.trimIndent())
        }
    }

    private fun tryExecute(stmt: java.sql.Statement, sql: String) {
        try {
            stmt.executeUpdate(sql)
        } catch (e: Exception) {
            // Index operation failed, log and continue
            plugin.logger.fine("Index operation skipped: ${e.message}")
        }
    }

    /**
     * Migrate guild_memberships from UNIQUE(player_uuid) to UNIQUE(player_uuid, guild_id)
     * to support dual guild membership (government + civilian).
     */
    private fun migrateMembershipUniqueConstraint(conn: Connection) {
        // Check if migration is needed by testing if the composite index already exists
        val isSqlite = configManager.databaseType != "mysql"

        if (isSqlite) {
            // Check if composite index already exists
            val hasCompositeIndex = conn.createStatement().use { stmt ->
                stmt.executeQuery("SELECT name FROM sqlite_master WHERE type='index' AND name='idx_membership_player_guild'").use { rs ->
                    rs.next()
                }
            }
            if (hasCompositeIndex) return // Already migrated

            plugin.logger.info("Migrating guild_memberships for dual guild membership support (SQLite)...")

            val autoCommit = conn.autoCommit
            conn.autoCommit = false
            try {
                conn.createStatement().use { stmt ->
                    // 1. Rename existing table
                    stmt.executeUpdate("ALTER TABLE guild_memberships RENAME TO guild_memberships_old")

                    // 2. Create new table without UNIQUE on player_uuid alone
                    stmt.executeUpdate("""
                        CREATE TABLE guild_memberships (
                            id INTEGER PRIMARY KEY $autoIncrement,
                            guild_id INTEGER NOT NULL,
                            player_uuid VARCHAR(36) NOT NULL,
                            role VARCHAR(16) NOT NULL DEFAULT 'MEMBER',
                            joined_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
                            FOREIGN KEY (guild_id) REFERENCES guilds(id) ON DELETE CASCADE
                        )
                    """.trimIndent())

                    // 3. Copy data
                    stmt.executeUpdate("""
                        INSERT INTO guild_memberships (id, guild_id, player_uuid, role, joined_at)
                        SELECT id, guild_id, player_uuid, role, joined_at FROM guild_memberships_old
                    """.trimIndent())

                    // 4. Drop old table
                    stmt.executeUpdate("DROP TABLE guild_memberships_old")

                    // 5. Create new indexes
                    stmt.executeUpdate("""
                        CREATE UNIQUE INDEX idx_membership_player_guild
                        ON guild_memberships (player_uuid, guild_id)
                    """.trimIndent())
                    stmt.executeUpdate("""
                        CREATE INDEX IF NOT EXISTS idx_membership_guild
                        ON guild_memberships (guild_id)
                    """.trimIndent())
                    stmt.executeUpdate("""
                        CREATE INDEX IF NOT EXISTS idx_membership_player
                        ON guild_memberships (player_uuid)
                    """.trimIndent())
                }
                conn.commit()
                plugin.logger.info("guild_memberships migration completed successfully")
            } catch (e: Exception) {
                conn.rollback()
                plugin.logger.severe("guild_memberships migration failed, rolling back: ${e.message}")
                throw e
            } finally {
                conn.autoCommit = autoCommit
            }
        } else {
            // MySQL migration
            val hasCompositeIndex = conn.createStatement().use { stmt ->
                stmt.executeQuery("""
                    SELECT COUNT(*) FROM information_schema.STATISTICS
                    WHERE TABLE_SCHEMA = DATABASE()
                    AND TABLE_NAME = 'guild_memberships'
                    AND INDEX_NAME = 'idx_membership_player_guild'
                """.trimIndent()).use { rs ->
                    rs.next() && rs.getInt(1) > 0
                }
            }
            if (hasCompositeIndex) return // Already migrated

            plugin.logger.info("Migrating guild_memberships for dual guild membership support (MySQL)...")

            conn.createStatement().use { stmt ->
                // Drop the old UNIQUE on player_uuid
                try {
                    stmt.executeUpdate("ALTER TABLE guild_memberships DROP INDEX player_uuid")
                } catch (e: Exception) {
                    // Index might have a different name, try common alternatives
                    try {
                        stmt.executeUpdate("ALTER TABLE guild_memberships DROP INDEX idx_membership_player_unique")
                    } catch (e2: Exception) {
                        plugin.logger.warning("Could not drop old unique index on player_uuid: ${e.message}")
                    }
                }
                // Add composite unique index
                stmt.executeUpdate("""
                    ALTER TABLE guild_memberships
                    ADD UNIQUE INDEX idx_membership_player_guild (player_uuid, guild_id)
                """.trimIndent())
            }
            plugin.logger.info("guild_memberships migration completed successfully (MySQL)")
        }
    }
}
