package com.hacklab.minecraft.notoriety.core.database

import org.bukkit.plugin.java.JavaPlugin
import java.sql.Connection
import java.sql.ResultSet

/**
 * SQLite → MySQL データ移行
 *
 * MySQLが設定されているが空の場合、SQLiteファイルが存在すれば自動的にデータを移行する。
 * 移行後はSQLiteファイルを .bak にリネームして二重移行を防止する。
 */
class SqliteToMysqlMigrator(
    private val plugin: JavaPlugin,
    private val sqliteFileName: String,
    private val serverId: String = "default"
) {

    /** 移行対象テーブルとカラム定義 */
    private val tables = listOf(
        TableDef("player_data",
            "uuid, alignment, pk_count, fame, play_time_minutes, last_seen, locale"),
        TableDef("block_ownership",
            "id, world, x, y, z, owner_uuid, placed_at, server_id"),
        TableDef("player_trust",
            "id, truster_uuid, trusted_uuid, state, created_at"),
        TableDef("crime_history",
            "id, criminal_uuid, crime_type, victim_uuid, victim_name, world, x, y, z, detail, crime_point, committed_at"),
        TableDef("guilds",
            "id, name, tag, tag_color, description, master_uuid, created_at, max_members, is_government"),
        TableDef("guild_memberships",
            "id, guild_id, player_uuid, role, joined_at"),
        TableDef("guild_invitations",
            "id, guild_id, inviter_uuid, invitee_uuid, invited_at, expires_at"),
        TableDef("guild_applications",
            "id, guild_id, applicant_uuid, applied_at, expires_at"),
        TableDef("player_chat_settings",
            "player_uuid, chat_mode, romaji_enabled, warnings_enabled"),
        TableDef("guild_territories",
            "id, guild_id, created_at, mob_spawn_enabled, server_id"),
        TableDef("territory_chunks",
            "id, territory_id, world_name, chunk_x, chunk_z, sigil_id, add_order, added_at, center_x, center_z, beacon_y, server_id"),
        TableDef("territory_sigils",
            "id, territory_id, name, world_name, x, y, z, mob_spawn_enabled, created_at"),
        TableDef("guild_bases",
            "id, guild_id, world_name, x, y, z, yaw, pitch, set_by, created_at, server_id"),
        TableDef("protected_zones",
            "id, name, world_name, x1, y1, z1, x2, y2, z2, creator_uuid, created_at, server_id")
    )

    /**
     * 移行が必要かチェックし、必要なら実行する
     * @param mysqlProvider MySQL接続プロバイダ
     * @return 移行を実行した場合true
     */
    fun migrateIfNeeded(mysqlProvider: DatabaseProvider): Boolean {
        val sqliteFile = plugin.dataFolder.resolve(sqliteFileName)
        if (!sqliteFile.exists()) {
            plugin.logger.info("[Migration] No SQLite file found, skipping migration")
            return false
        }

        // MySQLにデータがあるかチェック
        val hasData = mysqlProvider.useConnection { conn ->
            try {
                conn.createStatement().use { stmt ->
                    stmt.executeQuery("SELECT COUNT(*) FROM player_data").use { rs ->
                        rs.next() && rs.getInt(1) > 0
                    }
                }
            } catch (e: Exception) {
                false
            }
        }

        if (hasData) {
            plugin.logger.info("[Migration] MySQL already has data, skipping migration")
            return false
        }

        plugin.logger.info("[Migration] ========================================")
        plugin.logger.info("[Migration] SQLite → MySQL データ移行を開始します")
        plugin.logger.info("[Migration] ========================================")

        // SQLite接続を開く
        val sqliteProvider = SQLiteProvider(plugin, sqliteFileName)
        sqliteProvider.initialize()

        try {
            // 外部キーチェックを無効化（移行中のFK制約エラーを回避）
            mysqlProvider.useConnection { conn ->
                conn.createStatement().use { it.executeUpdate("SET FOREIGN_KEY_CHECKS = 0") }
            }

            var totalRows = 0
            for (table in tables) {
                val count = migrateTable(sqliteProvider, mysqlProvider, table)
                if (count > 0) {
                    plugin.logger.info("[Migration] ${table.name}: $count rows migrated")
                    totalRows += count
                }
            }

            // 外部キーチェックを再有効化
            mysqlProvider.useConnection { conn ->
                conn.createStatement().use { it.executeUpdate("SET FOREIGN_KEY_CHECKS = 1") }
            }

            plugin.logger.info("[Migration] ========================================")
            plugin.logger.info("[Migration] 移行完了: 合計 $totalRows rows")
            plugin.logger.info("[Migration] ========================================")

            // SQLiteファイルをバックアップにリネーム
            val backupFile = plugin.dataFolder.resolve("$sqliteFileName.bak")
            if (sqliteFile.renameTo(backupFile)) {
                plugin.logger.info("[Migration] SQLiteファイルを ${backupFile.name} にリネームしました")
            } else {
                plugin.logger.warning("[Migration] SQLiteファイルのリネームに失敗しました。手動で削除またはリネームしてください")
            }

            return true
        } catch (e: Exception) {
            plugin.logger.severe("[Migration] データ移行に失敗しました: ${e.message}")
            e.printStackTrace()
            return false
        } finally {
            sqliteProvider.shutdown()
        }
    }

    private fun migrateTable(
        sqliteProvider: DatabaseProvider,
        mysqlProvider: DatabaseProvider,
        table: TableDef
    ): Int {
        val columns = table.columns

        // SQLiteからデータ読み込み
        val migrationData: Pair<List<String>, List<List<Any?>>>
        try {
            migrationData = sqliteProvider.useConnection { conn ->
                // テーブルに実際に存在するカラムだけ使う
                val actualColumns = getExistingColumns(conn, table.name, columns)
                if (actualColumns.isEmpty()) return@useConnection emptyList<String>() to emptyList<List<Any?>>()

                val columnList = actualColumns.joinToString(", ")
                conn.createStatement().use { stmt ->
                    stmt.executeQuery("SELECT $columnList FROM ${table.name}").use { rs ->
                        val result = mutableListOf<List<Any?>>()
                        val meta = rs.metaData
                        val colCount = meta.columnCount
                        while (rs.next()) {
                            val row = (1..colCount).map { i -> getValueSafe(rs, i) }
                            result.add(row)
                        }
                        actualColumns to result
                    }
                }
            }
        } catch (e: Exception) {
            // テーブルが存在しない場合はスキップ
            plugin.logger.fine("[Migration] Table ${table.name} not found in SQLite, skipping")
            return 0
        }

        val (actualColumns, data) = migrationData
        if (data.isEmpty()) return 0

        // タイムスタンプカラムのインデックスを特定
        val timestampColumns = setOf(
            "last_seen", "placed_at", "created_at", "committed_at",
            "joined_at", "invited_at", "expires_at", "applied_at", "added_at"
        )
        val timestampIndices = actualColumns.mapIndexedNotNull { index, col ->
            if (col in timestampColumns) index else null
        }.toSet()

        // server_idカラムのインデックスを特定
        val serverIdIndex = actualColumns.indexOf("server_id")

        // タイムスタンプ変換 + server_id置換
        val convertedData = data.map { row ->
            row.mapIndexed { index, value ->
                when {
                    index in timestampIndices -> convertTimestamp(value)
                    index == serverIdIndex -> serverId  // config.ymlのserver.idで上書き
                    else -> value
                }
            }
        }

        // MySQLに書き込み
        mysqlProvider.useConnection { conn ->
            val columnList = actualColumns.joinToString(", ")
            val placeholders = actualColumns.joinToString(", ") { "?" }
            val sql = "INSERT INTO ${table.name} ($columnList) VALUES ($placeholders)"

            conn.autoCommit = false
            try {
                conn.prepareStatement(sql).use { pstmt ->
                    for (row in convertedData) {
                        for (i in row.indices) {
                            pstmt.setObject(i + 1, row[i])
                        }
                        pstmt.addBatch()
                    }
                    pstmt.executeBatch()
                }
                conn.commit()
            } catch (e: Exception) {
                conn.rollback()
                throw e
            } finally {
                conn.autoCommit = true
            }
        }

        return data.size
    }

    /**
     * テーブルに実際に存在するカラムだけをフィルタする
     */
    private fun getExistingColumns(conn: Connection, tableName: String, columns: String): List<String> {
        val requested = columns.split(",").map { it.trim() }
        val existing = mutableSetOf<String>()

        try {
            conn.createStatement().use { stmt ->
                stmt.executeQuery("PRAGMA table_info($tableName)").use { rs ->
                    while (rs.next()) {
                        existing.add(rs.getString("name"))
                    }
                }
            }
        } catch (e: Exception) {
            return emptyList()
        }

        return requested.filter { it in existing }
    }

    /**
     * SQLiteのタイムスタンプ値をMySQL互換のjava.sql.Timestampに変換
     * - エポックミリ秒（Long） → Timestamp
     * - ISO/datetime文字列 → そのまま
     * - null → null
     */
    private fun convertTimestamp(value: Any?): Any? {
        if (value == null) return null
        return when (value) {
            is Long -> java.sql.Timestamp(value)
            is Int -> java.sql.Timestamp(value.toLong())
            is String -> {
                // 数字だけならエポックミリ秒
                val asLong = value.toLongOrNull()
                if (asLong != null) {
                    java.sql.Timestamp(asLong)
                } else {
                    // ISO形式やdatetime形式はそのまま
                    value
                }
            }
            else -> value
        }
    }

    private fun getValueSafe(rs: ResultSet, index: Int): Any? {
        val value = rs.getObject(index)
        return if (rs.wasNull()) null else value
    }

    private data class TableDef(val name: String, val columns: String)
}
