package com.hacklab.minecraft.notoriety.command

import com.hacklab.minecraft.notoriety.Notoriety
import org.bukkit.Bukkit
import org.bukkit.command.CommandSender
import org.bukkit.entity.Player

class StatusCommand(private val plugin: Notoriety) : SubCommand {

    override fun execute(sender: CommandSender, args: Array<out String>): Boolean {
        val target = if (args.isEmpty()) {
            (sender as? Player)?.uniqueId ?: run {
                sender.sendMessage("Player name required")
                return true
            }
        } else {
            Bukkit.getOfflinePlayer(args[0]).uniqueId
        }

        val data = plugin.playerManager.getPlayer(target)
        if (data == null) {
            sender.sendMessage("Player not found or not loaded")
            return true
        }

        // 称号はNotorietyServiceから一元取得
        val title = plugin.notorietyService!!.getLocalizedTitle(target)
        val color = data.getNameColor()
        val playerName = Bukkit.getOfflinePlayer(target).name ?: "Unknown"

        sender.sendMessage("=== [$playerName] の名声情報 ===")
        sender.sendMessage("状態: ${color.name}")
        sender.sendMessage("称号: ${title ?: "なし"}")
        sender.sendMessage("Alignment: ${data.alignment} (-1000〜+1000)")
        sender.sendMessage("PKCount: ${data.pkCount}")
        sender.sendMessage("Fame: ${data.fame} / 1000")
        if (data.criminalSecondsRemaining > 0) {
            val minutes = (data.criminalSecondsRemaining + 59) / 60
            sender.sendMessage("犯罪者タイマー: 残り約${minutes}分（オンライン中のみ減少。この間は灰）")
        }
        // 犯罪モードは本人の安全装置なので、本人と管理者にだけ表示する
        // （他人に見えると「OFF の相手は反撃してこない」と標的選びに使われるため）
        val isSelf = (sender as? Player)?.uniqueId == target
        if (isSelf || sender.hasPermission("notoriety.admin")) {
            val crimeMode = if (data.crimeModeEnabled) "ON（犯罪を許可・ペナルティあり）" else "OFF（犯罪行為は取り消されます）"
            sender.sendMessage("犯罪モード: $crimeMode")
        }

        return true
    }

    override fun tabComplete(sender: CommandSender, args: Array<out String>): List<String> {
        if (args.size == 1) {
            return Bukkit.getOnlinePlayers().map { it.name }
                .filter { it.lowercase().startsWith(args[0].lowercase()) }
        }
        return emptyList()
    }
}
