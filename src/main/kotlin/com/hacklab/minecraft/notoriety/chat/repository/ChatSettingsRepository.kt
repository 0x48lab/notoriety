package com.hacklab.minecraft.notoriety.chat.repository

import com.hacklab.minecraft.notoriety.chat.model.ChatMode
import com.hacklab.minecraft.notoriety.chat.model.PlayerChatSettings
import com.hacklab.minecraft.notoriety.core.database.DatabaseManager
import java.sql.PreparedStatement
import java.util.UUID

class ChatSettingsRepository(private val databaseManager: DatabaseManager) {

    companion object {
        private val DEFAULT_CHAT_MODE = ChatMode.LOCAL
        private const val DEFAULT_ROMAJI_ENABLED = false
        private const val DEFAULT_WARNINGS_ENABLED = true
    }

    fun findByPlayerUuid(playerUuid: UUID): PlayerChatSettings? {
        return databaseManager.provider.useConnection { conn ->
            val sql = "SELECT * FROM player_chat_settings WHERE player_uuid = ?"
            conn.prepareStatement(sql).use { stmt ->
                stmt.setString(1, playerUuid.toString())
                stmt.executeQuery().use { rs ->
                    if (rs.next()) {
                        // warnings_enabled カラムが存在しない場合のデフォルト値
                        val warningsEnabled = try {
                            rs.getBoolean("warnings_enabled")
                        } catch (e: Exception) {
                            true // デフォルト: ON
                        }
                        PlayerChatSettings(
                            playerUuid = UUID.fromString(rs.getString("player_uuid")),
                            chatMode = ChatMode.fromString(rs.getString("chat_mode")) ?: ChatMode.LOCAL,
                            romajiEnabled = rs.getBoolean("romaji_enabled"),
                            warningsEnabled = warningsEnabled
                        )
                    } else null
                }
            }
        }
    }

    fun save(settings: PlayerChatSettings) {
        databaseManager.provider.useConnection { conn ->
            conn.prepareStatement(upsertSql("chat_mode", "romaji_enabled", "warnings_enabled")).use { stmt ->
                bindAll(stmt, settings.playerUuid, settings.chatMode, settings.romajiEnabled, settings.warningsEnabled)
                stmt.executeUpdate()
            }
        }
    }

    fun updateChatMode(playerUuid: UUID, mode: ChatMode) {
        databaseManager.provider.useConnection { conn ->
            conn.prepareStatement(upsertSql("chat_mode")).use { stmt ->
                bindAll(stmt, playerUuid, mode, DEFAULT_ROMAJI_ENABLED, DEFAULT_WARNINGS_ENABLED)
                stmt.executeUpdate()
            }
        }
    }

    fun updateRomajiEnabled(playerUuid: UUID, enabled: Boolean) {
        databaseManager.provider.useConnection { conn ->
            conn.prepareStatement(upsertSql("romaji_enabled")).use { stmt ->
                bindAll(stmt, playerUuid, DEFAULT_CHAT_MODE, enabled, DEFAULT_WARNINGS_ENABLED)
                stmt.executeUpdate()
            }
        }
    }

    fun updateWarningsEnabled(playerUuid: UUID, enabled: Boolean) {
        databaseManager.provider.useConnection { conn ->
            conn.prepareStatement(upsertSql("warnings_enabled")).use { stmt ->
                bindAll(stmt, playerUuid, DEFAULT_CHAT_MODE, DEFAULT_ROMAJI_ENABLED, enabled)
                stmt.executeUpdate()
            }
        }
    }

    /**
     * 全カラムをINSERTしつつ、指定カラムのみ更新するUPSERT文を生成する。
     * SQLiteの INSERT OR REPLACE はMySQL非対応のため、DB種別で分岐する。
     */
    private fun upsertSql(vararg updateColumns: String): String {
        val conflictClause = if (databaseManager.isMysql) {
            "ON DUPLICATE KEY UPDATE " + updateColumns.joinToString(", ") { "$it = VALUES($it)" }
        } else {
            "ON CONFLICT(player_uuid) DO UPDATE SET " +
                updateColumns.joinToString(", ") { "$it = excluded.$it" }
        }
        return """
            INSERT INTO player_chat_settings (player_uuid, chat_mode, romaji_enabled, warnings_enabled)
            VALUES (?, ?, ?, ?)
            $conflictClause
        """.trimIndent()
    }

    private fun bindAll(
        stmt: PreparedStatement,
        playerUuid: UUID,
        chatMode: ChatMode,
        romajiEnabled: Boolean,
        warningsEnabled: Boolean
    ) {
        stmt.setString(1, playerUuid.toString())
        stmt.setString(2, chatMode.name)
        stmt.setBoolean(3, romajiEnabled)
        stmt.setBoolean(4, warningsEnabled)
    }

    fun resetGuildChatMode(playerUuids: List<UUID>) {
        if (playerUuids.isEmpty()) return
        databaseManager.provider.useConnection { conn ->
            val placeholders = playerUuids.joinToString(",") { "?" }
            val sql = """
                UPDATE player_chat_settings
                SET chat_mode = 'LOCAL'
                WHERE player_uuid IN ($placeholders) AND chat_mode = 'GUILD'
            """.trimIndent()
            conn.prepareStatement(sql).use { stmt ->
                playerUuids.forEachIndexed { index, uuid ->
                    stmt.setString(index + 1, uuid.toString())
                }
                stmt.executeUpdate()
            }
        }
    }

    fun getOrCreate(playerUuid: UUID): PlayerChatSettings {
        return findByPlayerUuid(playerUuid) ?: PlayerChatSettings(playerUuid).also { save(it) }
    }
}
