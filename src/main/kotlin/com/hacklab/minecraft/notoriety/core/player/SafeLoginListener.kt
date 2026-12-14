package com.hacklab.minecraft.notoriety.core.player

import com.hacklab.minecraft.notoriety.core.i18n.I18nManager
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.World
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.player.PlayerJoinEvent
import org.bukkit.plugin.java.JavaPlugin

/**
 * ログイン時の埋まり救済
 *
 * ログイン位置で足元か頭の位置が埋まっている（窒息する）場合、同じ X・Z の安全な高さへ移す。
 * ワールドの作り直し（26.3 移行）で保存位置が地形の中になった場合や、地形が変わった場合の救済。
 */
class SafeLoginListener(
    private val plugin: JavaPlugin,
    private val i18n: I18nManager
) : Listener {

    @EventHandler(priority = EventPriority.MONITOR)
    fun onJoin(event: PlayerJoinEvent) {
        val player = event.player
        // ログイン処理が終わってから判定する（他プラグインのテレポートを尊重）
        plugin.server.scheduler.runTask(plugin, Runnable { rescueIfStuck(player) })
    }

    private fun rescueIfStuck(player: Player) {
        if (!player.isOnline) return
        val loc = player.location
        val world = loc.world ?: return
        val x = loc.blockX
        val z = loc.blockZ
        val column = BlockColumn { y -> world.getBlockAt(x, y, z).type }
        // 空中・水中・落下中は対象外。実際に埋まっている（窒息する）ときだけ救済する
        if (!SafeSpot.DEFAULT.isStuck(column, loc.blockY)) return

        val y = SafeSpot.DEFAULT.findSafeY(column, loc.blockY, world.minHeight, world.maxHeight, searchUpOnly = world.environment == World.Environment.NETHER)
            ?: return
        val target = Location(world, x + 0.5, y.toDouble(), z + 0.5, loc.yaw, loc.pitch)
        player.fallDistance = 0f
        player.teleport(target)
        plugin.logger.info("[SafeLogin] ${player.name} was stuck at ${loc.blockX},${loc.blockY},${loc.blockZ} in ${world.name}; moved to y=$y")
        i18n.send(player, "message.safe_login", "埋まっていたため安全な場所へ移動しました")
    }
}

/** Y 座標 → ブロックの種類（テストのために World から切り離す） */
fun interface BlockColumn {
    fun typeAt(y: Int): Material
}

/**
 * 安全な立ち位置の判定と探索（純粋関数）
 * @param solid 固体ブロックか。本番は Material::isSolid（サーバーのレジストリが必要なためテストでは差し替える）
 */
class SafeSpot(private val solid: (Material) -> Boolean) {

    companion object {
        /** 本番用 */
        val DEFAULT = SafeSpot { it.isSolid }
    }

    /** 体が入れる（埋まらない）ブロックか */
    fun isPassable(m: Material): Boolean = !solid(m) && !isHazard(m)

    /** 立てる床か */
    fun isFloor(m: Material): Boolean = solid(m) && !isHazard(m)

    private fun isHazard(m: Material): Boolean =
        m == Material.LAVA || m == Material.FIRE || m == Material.SOUL_FIRE ||
            m == Material.MAGMA_BLOCK || m == Material.CAMPFIRE || m == Material.SOUL_CAMPFIRE ||
            m == Material.POWDER_SNOW || m == Material.SWEET_BERRY_BUSH || m == Material.WITHER_ROSE ||
            m == Material.CACTUS || m.name.endsWith("_SPIKE")

    /** 足元か頭が固体ブロックに埋まっている（溶岩の中も含む） */
    fun isStuck(c: BlockColumn, feetY: Int): Boolean =
        buries(c.typeAt(feetY)) || buries(c.typeAt(feetY + 1))

    private fun buries(m: Material): Boolean = solid(m) || m == Material.LAVA

    /** 足元（feetY）と頭（feetY+1）が空いていて、下（feetY-1）が床なら安全 */
    fun isSafe(c: BlockColumn, feetY: Int): Boolean =
        isPassable(c.typeAt(feetY)) && isPassable(c.typeAt(feetY + 1)) && isFloor(c.typeAt(feetY - 1))

    /**
     * 安全な足元の Y を探す。
     * - まず現在位置から上へ（埋まっているなら地表へ出るのが自然）
     * - 見つからなければ（searchUpOnly でない場合）下へ
     * ネザーは天井の岩盤の上に出ないよう上方向のみ・天井未満で探す。
     */
    fun findSafeY(c: BlockColumn, fromY: Int, minY: Int, maxY: Int, searchUpOnly: Boolean = false): Int? {
        val top = if (searchUpOnly) minOf(maxY - 2, 126) else maxY - 2
        val start = fromY.coerceIn(minY + 1, top)
        for (y in start..top) if (isSafe(c, y)) return y
        if (!searchUpOnly) for (y in start - 1 downTo minY + 1) if (isSafe(c, y)) return y
        return null
    }
}
