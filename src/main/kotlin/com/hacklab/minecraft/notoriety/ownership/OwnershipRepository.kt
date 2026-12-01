package com.hacklab.minecraft.notoriety.ownership

import com.hacklab.minecraft.notoriety.core.BlockLocation
import com.hacklab.minecraft.notoriety.core.database.DatabaseManager
import com.hacklab.minecraft.notoriety.core.toBlockLoc
import org.bukkit.Location
import java.time.Instant
import java.util.*

class OwnershipRepository(
    private val databaseManager: DatabaseManager,
    private val serverId: String = "default"
) {

    fun setOwner(location: BlockLocation, ownerUuid: UUID) {
        databaseManager.provider.useConnection { conn ->
            val sql = if (databaseManager.isMysql) {
                """
                INSERT INTO block_ownership (server_id, world, x, y, z, owner_uuid)
                VALUES (?, ?, ?, ?, ?, ?)
                ON DUPLICATE KEY UPDATE
                    owner_uuid = VALUES(owner_uuid),
                    placed_at = CURRENT_TIMESTAMP
                """.trimIndent()
            } else {
                """
                INSERT INTO block_ownership (server_id, world, x, y, z, owner_uuid)
                VALUES (?, ?, ?, ?, ?, ?)
                ON CONFLICT(server_id, world, x, y, z) DO UPDATE SET
                    owner_uuid = excluded.owner_uuid,
                    placed_at = CURRENT_TIMESTAMP
                """.trimIndent()
            }
            val stmt = conn.prepareStatement(sql)

            stmt.setString(1, serverId)
            stmt.setString(2, location.world)
            stmt.setInt(3, location.x)
            stmt.setInt(4, location.y)
            stmt.setInt(5, location.z)
            stmt.setString(6, ownerUuid.toString())
            stmt.executeUpdate()
        }
    }

    fun getOwner(location: BlockLocation): UUID? {
        return databaseManager.provider.useConnection { conn ->
            val stmt = conn.prepareStatement(
                "SELECT owner_uuid FROM block_ownership WHERE server_id = ? AND world = ? AND x = ? AND y = ? AND z = ?"
            )
            stmt.setString(1, serverId)
            stmt.setString(2, location.world)
            stmt.setInt(3, location.x)
            stmt.setInt(4, location.y)
            stmt.setInt(5, location.z)

            val rs = stmt.executeQuery()
            if (rs.next()) {
                UUID.fromString(rs.getString("owner_uuid"))
            } else {
                null
            }
        }
    }

    fun removeOwner(location: BlockLocation) {
        databaseManager.provider.useConnection { conn ->
            val stmt = conn.prepareStatement(
                "DELETE FROM block_ownership WHERE server_id = ? AND world = ? AND x = ? AND y = ? AND z = ?"
            )
            stmt.setString(1, serverId)
            stmt.setString(2, location.world)
            stmt.setInt(3, location.x)
            stmt.setInt(4, location.y)
            stmt.setInt(5, location.z)
            stmt.executeUpdate()
        }
    }

    fun getBlocksByOwner(ownerUuid: UUID): List<BlockLocation> {
        return databaseManager.provider.useConnection { conn ->
            val stmt = conn.prepareStatement(
                "SELECT world, x, y, z FROM block_ownership WHERE server_id = ? AND owner_uuid = ?"
            )
            stmt.setString(1, serverId)
            stmt.setString(2, ownerUuid.toString())

            val rs = stmt.executeQuery()
            val blocks = mutableListOf<BlockLocation>()
            while (rs.next()) {
                blocks.add(BlockLocation(
                    world = rs.getString("world"),
                    x = rs.getInt("x"),
                    y = rs.getInt("y"),
                    z = rs.getInt("z")
                ))
            }
            blocks
        }
    }

    fun getOwnershipInfo(location: Location): BlockOwnershipInfo? {
        return getOwnershipInfoByBlockLoc(location.toBlockLoc())
    }

    fun getOwnershipInfoByBlockLoc(blockLoc: BlockLocation): BlockOwnershipInfo? {
        return databaseManager.provider.useConnection { conn ->
            val stmt = conn.prepareStatement(
                "SELECT owner_uuid, placed_at FROM block_ownership WHERE server_id = ? AND world = ? AND x = ? AND y = ? AND z = ?"
            )
            stmt.setString(1, serverId)
            stmt.setString(2, blockLoc.world)
            stmt.setInt(3, blockLoc.x)
            stmt.setInt(4, blockLoc.y)
            stmt.setInt(5, blockLoc.z)

            val rs = stmt.executeQuery()
            if (rs.next()) {
                val ownerUuid = UUID.fromString(rs.getString("owner_uuid"))
                val placedAt = rs.getTimestamp("placed_at")?.toInstant()
                BlockOwnershipInfo(ownerUuid, placedAt)
            } else {
                null
            }
        }
    }
}
