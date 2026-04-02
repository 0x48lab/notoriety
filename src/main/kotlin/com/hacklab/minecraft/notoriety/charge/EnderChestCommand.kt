package com.hacklab.minecraft.notoriety.charge

import org.bukkit.command.Command
import org.bukkit.command.CommandExecutor
import org.bukkit.command.CommandSender
import org.bukkit.entity.Player

class EnderChestCommand(
    private val chargeService: CommandChargeService
) : CommandExecutor {

    override fun onCommand(sender: CommandSender, command: Command, label: String, args: Array<out String>): Boolean {
        val player = sender as? Player ?: run {
            sender.sendMessage("This command can only be used by players")
            return true
        }

        if (!chargeService.charge(player, "ec")) return true

        player.openInventory(player.enderChest)
        return true
    }
}
