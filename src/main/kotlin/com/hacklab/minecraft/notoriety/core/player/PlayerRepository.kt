package com.hacklab.minecraft.notoriety.core.player

import com.hacklab.minecraft.notoriety.core.database.DatabaseManager
import java.sql.Timestamp
import java.time.Instant
import java.util.*

class PlayerRepository(private val databaseManager: DatabaseManager) {

    fun load(uuid: UUID): PlayerData? {
        return databaseManager.provider.useConnection { conn ->
            val stmt = conn.prepareStatement(
                "SELECT * FROM player_data WHERE uuid = ?"
            )
            stmt.setString(1, uuid.toString())
            val rs = stmt.executeQuery()

            if (rs.next()) {
                PlayerData(
                    uuid = uuid,
                    alignment = rs.getInt("alignment"),
                    pkCount = rs.getInt("pk_count"),
                    fame = rs.getInt("fame"),
                    playTimeMinutes = rs.getLong("play_time_minutes"),
                    lastSeen = rs.getTimestamp("last_seen")?.toInstant() ?: Instant.now(),
                    locale = rs.getString("locale"),
                    redKills = rs.getInt("red_kills"),
                    tradeCount = rs.getInt("trade_count"),
                    golemKills = rs.getInt("golem_kills"),
                    totalBountyEarned = rs.getLong("total_bounty_earned"),
                    criminalSecondsRemaining = rs.getInt("criminal_seconds"),
                    crimeModeEnabled = rs.getInt("crime_mode") != 0
                )
            } else {
                null
            }
        }
    }

    fun save(data: PlayerData) {
        databaseManager.provider.useConnection { conn ->
            val sql = if (databaseManager.isMysql) {
                """
                INSERT INTO player_data (uuid, alignment, pk_count, fame, play_time_minutes, last_seen, locale, red_kills, trade_count, golem_kills, total_bounty_earned, criminal_seconds, crime_mode)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                ON DUPLICATE KEY UPDATE
                    alignment = VALUES(alignment),
                    pk_count = VALUES(pk_count),
                    fame = VALUES(fame),
                    play_time_minutes = VALUES(play_time_minutes),
                    last_seen = VALUES(last_seen),
                    locale = VALUES(locale),
                    red_kills = VALUES(red_kills),
                    trade_count = VALUES(trade_count),
                    golem_kills = VALUES(golem_kills),
                    total_bounty_earned = VALUES(total_bounty_earned),
                    criminal_seconds = VALUES(criminal_seconds),
                    crime_mode = VALUES(crime_mode)
                """.trimIndent()
            } else {
                """
                INSERT INTO player_data (uuid, alignment, pk_count, fame, play_time_minutes, last_seen, locale, red_kills, trade_count, golem_kills, total_bounty_earned, criminal_seconds, crime_mode)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT(uuid) DO UPDATE SET
                    alignment = excluded.alignment,
                    pk_count = excluded.pk_count,
                    fame = excluded.fame,
                    play_time_minutes = excluded.play_time_minutes,
                    last_seen = excluded.last_seen,
                    locale = excluded.locale,
                    red_kills = excluded.red_kills,
                    trade_count = excluded.trade_count,
                    golem_kills = excluded.golem_kills,
                    total_bounty_earned = excluded.total_bounty_earned,
                    criminal_seconds = excluded.criminal_seconds,
                    crime_mode = excluded.crime_mode
                """.trimIndent()
            }
            val stmt = conn.prepareStatement(sql)

            stmt.setString(1, data.uuid.toString())
            stmt.setInt(2, data.alignment)
            stmt.setInt(3, data.pkCount)
            stmt.setInt(4, data.fame)
            stmt.setLong(5, data.playTimeMinutes)
            stmt.setTimestamp(6, Timestamp.from(data.lastSeen))
            stmt.setString(7, data.locale)
            stmt.setInt(8, data.redKills)
            stmt.setInt(9, data.tradeCount)
            stmt.setInt(10, data.golemKills)
            stmt.setLong(11, data.totalBountyEarned)
            stmt.setInt(12, data.criminalSecondsRemaining)
            stmt.setInt(13, if (data.crimeModeEnabled) 1 else 0)
            stmt.executeUpdate()
        }
    }

    fun delete(uuid: UUID) {
        databaseManager.provider.useConnection { conn ->
            val stmt = conn.prepareStatement("DELETE FROM player_data WHERE uuid = ?")
            stmt.setString(1, uuid.toString())
            stmt.executeUpdate()
        }
    }

    /**
     * 灰色プレイヤーを取得（(alignment < 0 または犯罪者タイマー中) かつ pk_count == 0）
     */
    fun findGrayPlayers(): List<PlayerData> {
        return databaseManager.provider.useConnection { conn ->
            val stmt = conn.prepareStatement(
                "SELECT * FROM player_data WHERE (alignment < 0 OR criminal_seconds > 0) AND pk_count = 0 ORDER BY alignment ASC"
            )
            val rs = stmt.executeQuery()
            val players = mutableListOf<PlayerData>()
            while (rs.next()) {
                players.add(resultSetToPlayerData(rs))
            }
            players
        }
    }

    /**
     * 赤プレイヤーを取得（pk_count >= 1）
     */
    fun findRedPlayers(): List<PlayerData> {
        return databaseManager.provider.useConnection { conn ->
            val stmt = conn.prepareStatement(
                "SELECT * FROM player_data WHERE pk_count >= 1 ORDER BY pk_count DESC"
            )
            val rs = stmt.executeQuery()
            val players = mutableListOf<PlayerData>()
            while (rs.next()) {
                players.add(resultSetToPlayerData(rs))
            }
            players
        }
    }

    private fun resultSetToPlayerData(rs: java.sql.ResultSet): PlayerData {
        return PlayerData(
            uuid = UUID.fromString(rs.getString("uuid")),
            alignment = rs.getInt("alignment"),
            pkCount = rs.getInt("pk_count"),
            fame = rs.getInt("fame"),
            playTimeMinutes = rs.getLong("play_time_minutes"),
            lastSeen = rs.getTimestamp("last_seen")?.toInstant() ?: Instant.now(),
            locale = rs.getString("locale"),
            redKills = rs.getInt("red_kills"),
            tradeCount = rs.getInt("trade_count"),
            golemKills = rs.getInt("golem_kills"),
            totalBountyEarned = rs.getLong("total_bounty_earned"),
            criminalSecondsRemaining = rs.getInt("criminal_seconds"),
            crimeModeEnabled = rs.getInt("crime_mode") != 0
        )
    }

    /**
     * プレイヤーの最終ログイン日時を取得
     */
    fun getLastSeen(uuid: UUID): Instant? {
        return databaseManager.provider.useConnection { conn ->
            val stmt = conn.prepareStatement(
                "SELECT last_seen FROM player_data WHERE uuid = ?"
            )
            stmt.setString(1, uuid.toString())
            val rs = stmt.executeQuery()
            if (rs.next()) {
                rs.getTimestamp("last_seen")?.toInstant()
            } else {
                null
            }
        }
    }
}
