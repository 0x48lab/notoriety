package com.hacklab.minecraft.notoriety.command

import com.hacklab.minecraft.notoriety.Notoriety
import org.bukkit.command.CommandSender
import org.bukkit.entity.Player

/**
 * /noty crime [on|off] - 犯罪モードの切り替え
 *
 * OFF（既定）: 犯罪にあたる行動は未然に取り消される
 * ON        : 意図的に攻撃・窃盗などができる（通常どおりペナルティあり）
 */
class CrimeModeCommand(private val plugin: Notoriety) : SubCommand {

    override fun execute(sender: CommandSender, args: Array<out String>): Boolean {
        val player = sender as? Player ?: run {
            sender.sendMessage("This command can only be used by players")
            return true
        }
        val service = plugin.notorietyService ?: return true
        val i18n = plugin.i18nManager

        val current = service.isCrimeModeEnabled(player.uniqueId)
        val enable = when (args.firstOrNull()?.lowercase()) {
            null -> !current
            "on" -> true
            "off" -> false
            "status" -> {
                player.sendMessage(statusMessage(player, current))
                return true
            }
            else -> {
                player.sendMessage("/noty crime [on|off|status]")
                return true
            }
        }

        service.setCrimeMode(player, enable)
        val key = if (enable) "crime_mode.enabled" else "crime_mode.disabled"
        val default = if (enable) {
            "⚔ Crime mode ON: you can now attack and steal intentionally. Crimes are penalized as usual."
        } else {
            "🛡 Crime mode OFF: actions that would be crimes are now prevented."
        }
        player.sendMessage(i18n.get(player.uniqueId, key, default))
        return true
    }

    private fun statusMessage(player: Player, enabled: Boolean): String {
        val key = if (enabled) "crime_mode.status_on" else "crime_mode.status_off"
        val default = if (enabled) "Crime mode: ON" else "Crime mode: OFF"
        return plugin.i18nManager.get(player.uniqueId, key, default)
    }

    override fun tabComplete(sender: CommandSender, args: Array<out String>): List<String> {
        if (args.size == 1) {
            return listOf("on", "off", "status").filter { it.startsWith(args[0].lowercase()) }
        }
        return emptyList()
    }
}
