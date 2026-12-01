package com.hacklab.minecraft.notoriety.charge

import com.hacklab.minecraft.notoriety.core.config.ConfigManager
import com.hacklab.minecraft.notoriety.core.economy.EconomyService
import com.hacklab.minecraft.notoriety.core.i18n.I18nManager
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import org.bukkit.GameMode
import org.bukkit.entity.Player
import java.util.logging.Logger

class CommandChargeService(
    private val configManager: ConfigManager,
    private val economyService: EconomyService,
    private val i18nManager: I18nManager,
    private val logger: Logger
) {

    /**
     * Attempt to charge a player for a command execution.
     *
     * @param player The player executing the command
     * @param commandKey Command identifier (e.g., "ec", "inspect", "guild-home")
     * @return true if charge succeeded (or was exempt), false if insufficient funds
     */
    fun charge(player: Player, commandKey: String): Boolean {
        // Creative mode is exempt
        if (player.gameMode == GameMode.CREATIVE) return true

        val cost = getCost(commandKey)
        if (cost <= 0.0) return true

        if (!economyService.isAvailable()) {
            player.sendMessage(
                Component.text(i18nManager.get(player.uniqueId, "charge.economy_unavailable", "Economy system is not available"))
                    .color(NamedTextColor.RED)
            )
            return false
        }

        val balance = economyService.getBalance(player.uniqueId)
        if (balance < cost) {
            player.sendMessage(
                Component.text(i18nManager.get(player.uniqueId, "charge.insufficient", "Insufficient funds (Required: %s gold, Balance: %s gold)",
                    economyService.format(cost), economyService.format(balance)))
                    .color(NamedTextColor.RED)
            )
            logger.warning("CommandCharge: ${player.name} insufficient funds for command '$commandKey' (cost: $cost, balance: $balance)")
            return false
        }

        if (!economyService.withdraw(player.uniqueId, cost)) {
            return false
        }

        val newBalance = economyService.getBalance(player.uniqueId)
        player.sendMessage(
            Component.text(i18nManager.get(player.uniqueId, "charge.paid", "Paid %s gold (Balance: %s gold)",
                economyService.format(cost), economyService.format(newBalance)))
                .color(NamedTextColor.GRAY)
        )
        logger.info("CommandCharge: ${player.name} paid $cost for command '$commandKey' (balance: $newBalance)")
        return true
    }

    /**
     * Refund a previous charge when the command failed after payment.
     * Mirrors the exemptions of [charge] so that exempt players are never paid out.
     *
     * @param player The player to refund
     * @param commandKey Command identifier used for the original charge
     */
    fun refund(player: Player, commandKey: String) {
        if (player.gameMode == GameMode.CREATIVE) return

        val cost = getCost(commandKey)
        if (cost <= 0.0) return
        if (!economyService.isAvailable()) return

        if (!economyService.deposit(player.uniqueId, cost)) {
            logger.warning("CommandCharge: failed to refund $cost to ${player.name} for command '$commandKey'")
            return
        }

        val newBalance = economyService.getBalance(player.uniqueId)
        player.sendMessage(
            Component.text(i18nManager.get(player.uniqueId, "charge.refunded", "Refunded %s gold (Balance: %s gold)",
                economyService.format(cost), economyService.format(newBalance)))
                .color(NamedTextColor.GRAY)
        )
        logger.info("CommandCharge: refunded $cost to ${player.name} for command '$commandKey' (balance: $newBalance)")
    }

    fun getCost(commandKey: String): Double =
        configManager.getCommandCharge(commandKey).coerceAtLeast(0.0)
}
