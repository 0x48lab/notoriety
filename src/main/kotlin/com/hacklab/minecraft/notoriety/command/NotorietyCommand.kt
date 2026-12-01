package com.hacklab.minecraft.notoriety.command

import com.hacklab.minecraft.notoriety.Notoriety
import com.hacklab.minecraft.notoriety.achievement.command.AchievementCommand
import com.hacklab.minecraft.notoriety.inspect.InspectCommand
import com.hacklab.minecraft.notoriety.zone.command.ZoneCommand
import org.bukkit.command.Command
import org.bukkit.command.CommandExecutor
import org.bukkit.command.CommandSender
import org.bukkit.command.TabCompleter

class NotorietyCommand(private val plugin: Notoriety) : CommandExecutor, TabCompleter {

    internal val zoneCommand by lazy { ZoneCommand(plugin.zoneService!!, plugin.i18nManager) }

    // サブコマンドの所属モジュール
    private val notorietySubCommands = setOf("status", "history", "bounty", "trust", "abandon", "crime", "admin", "inspect", "achievements", "ach")
    private val territorySubCommands = setOf("guild", "chat", "zone")

    private val subCommands: Map<String, SubCommand> by lazy {
        val commands = mutableMapOf<String, SubCommand>()

        // 常に有効
        commands["locale"] = LocaleCommand(plugin)

        // 名声モジュール
        if (plugin.moduleRegistry.isNotorietyEnabled) {
            commands["status"] = StatusCommand(plugin)
            commands["history"] = HistoryCommand(plugin)
            commands["bounty"] = BountyCommand(plugin)
            commands["trust"] = TrustCommand(plugin)
            commands["abandon"] = AbandonCommand(plugin.ownershipService!!)
            commands["crime"] = CrimeModeCommand(plugin)
            commands["admin"] = AdminCommand(plugin)
            if (plugin.inspectService != null && plugin.inspectionStick != null && plugin.commandChargeService != null) {
                commands["inspect"] = InspectCommand(plugin.inspectService!!, plugin.inspectionStick!!, plugin.i18nManager, plugin.commandChargeService!!)
            }
            if (plugin.achievementService != null) {
                val achievementCommand = AchievementCommand(plugin.achievementService!!, plugin.i18nManager)
                commands["achievements"] = achievementCommand
                commands["ach"] = achievementCommand
            }
        }

        // 領域モジュール
        if (plugin.moduleRegistry.isTerritoryEnabled) {
            commands["guild"] = GuildCommandWrapper(plugin)
            if (plugin.chatService != null) {
                commands["chat"] = ChatCommandWrapper(plugin.chatService!!)
            }
            commands["zone"] = zoneCommand
        }

        commands
    }

    override fun onCommand(
        sender: CommandSender,
        command: Command,
        label: String,
        args: Array<out String>
    ): Boolean {
        if (args.isEmpty()) {
            showHelp(sender)
            return true
        }

        val subCommandName = args[0].lowercase()

        // モジュール無効チェック
        if (subCommandName in notorietySubCommands && !plugin.moduleRegistry.isNotorietyEnabled) {
            sender.sendMessage(plugin.i18nManager.get("module.disabled", "This feature is disabled"))
            return true
        }
        if (subCommandName in territorySubCommands && !plugin.moduleRegistry.isTerritoryEnabled) {
            sender.sendMessage(plugin.i18nManager.get("module.disabled", "This feature is disabled"))
            return true
        }

        val subCommand = subCommands[subCommandName]
        if (subCommand == null) {
            sender.sendMessage("Unknown subcommand: ${args[0]}")
            showHelp(sender)
            return true
        }

        return subCommand.execute(sender, args.drop(1).toTypedArray())
    }

    override fun onTabComplete(
        sender: CommandSender,
        command: Command,
        label: String,
        args: Array<out String>
    ): List<String> {
        if (args.size == 1) {
            return subCommands.keys.filter { it.startsWith(args[0].lowercase()) }
        }

        val subCommand = subCommands[args[0].lowercase()]
        return subCommand?.tabComplete(sender, args.drop(1).toTypedArray()) ?: emptyList()
    }

    private fun showHelp(sender: CommandSender) {
        sender.sendMessage("=== Notoriety Commands ===")
        if (plugin.moduleRegistry.isNotorietyEnabled) {
            sender.sendMessage("/noty status [player] - Show reputation status")
            sender.sendMessage("/noty history [player] - Show crime history")
            sender.sendMessage("/noty bounty <set|list|check> - Bounty system")
            sender.sendMessage("/noty trust <add|remove|list|check> - Trust system")
            sender.sendMessage("/noty abandon - Abandon ownership of target block")
            sender.sendMessage("/noty crime [on|off] - Toggle crime mode (OFF = crimes are prevented)")
            sender.sendMessage("/noty inspect [tool] - Inspect mode / Get inspection stick")
            sender.sendMessage("/noty achievements [player] [category] - Achievement list")
            sender.sendMessage("/noty admin ... - Admin commands")
        }
        if (plugin.moduleRegistry.isTerritoryEnabled) {
            sender.sendMessage("/noty guild <subcommand> - Guild system")
            sender.sendMessage("/noty chat <mode> - Chat settings")
            sender.sendMessage("/noty zone <subcommand> - Zone protection (Admin)")
        }
        sender.sendMessage("/noty locale [ja|en|reset] - Change language")
    }
}
