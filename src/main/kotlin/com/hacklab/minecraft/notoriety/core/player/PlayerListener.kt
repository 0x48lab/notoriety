package com.hacklab.minecraft.notoriety.core.player

import com.hacklab.minecraft.notoriety.NotorietyService
import com.hacklab.minecraft.notoriety.core.module.ModuleRegistry
import com.hacklab.minecraft.notoriety.reputation.TeamManager
import com.hacklab.minecraft.notoriety.village.VillagerService
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.player.PlayerJoinEvent
import org.bukkit.event.player.PlayerQuitEvent
import java.time.Instant

class PlayerListener(
    private val playerManager: PlayerManager,
    private val notorietyService: NotorietyService? = null,
    private val teamManager: TeamManager? = null,
    private val villagerService: VillagerService? = null,
    private val moduleRegistry: ModuleRegistry? = null
) : Listener {

    @EventHandler(priority = EventPriority.LOWEST)
    fun onPlayerJoin(event: PlayerJoinEvent) {
        val player = event.player

        // プレイヤーデータをロード
        val data = playerManager.loadPlayer(player.uniqueId)
        data.lastSeen = Instant.now()

        // 名声モジュール有効時のみ表示更新
        notorietyService?.updateDisplay(player)

        // 領域モジュール有効時のみギルドタグ更新
        moduleRegistry?.guildProvider?.let { provider ->
            val tag = provider.getGuildTag(player.uniqueId)
            if (tag != null && teamManager != null) {
                // ギルドタグはTeamManagerのupdatePlayerTeam内で処理される
                // notorietyServiceがnullの場合はギルドタグのみ更新
                if (notorietyService == null) {
                    teamManager.updatePlayerTeamGuildTagOnly(player, tag, provider.getGuildTagColor(player.uniqueId))
                }
            }
        }
    }

    /**
     * ログイン時に犯罪モード（ON/OFF）を通知
     * データロード（LOWEST）と他プラグインの参加メッセージの後に出すため MONITOR
     */
    @EventHandler(priority = EventPriority.MONITOR)
    fun onPlayerJoinNotifyCrimeMode(event: PlayerJoinEvent) {
        notorietyService?.notifyCrimeModeOnJoin(event.player)
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    fun onPlayerQuit(event: PlayerQuitEvent) {
        val player = event.player
        val uuid = player.uniqueId

        // プレイヤーデータを保存してアンロード
        playerManager.unloadPlayer(uuid)

        // Teamから削除
        teamManager?.removePlayerTeam(player)

        // プレイヤー関連のキャッシュを削除
        notorietyService?.cleanupPlayer(uuid)
        villagerService?.cleanupPlayer(uuid)
    }
}
