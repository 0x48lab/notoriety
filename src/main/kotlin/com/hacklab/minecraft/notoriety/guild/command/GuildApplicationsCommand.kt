package com.hacklab.minecraft.notoriety.guild.command

import com.hacklab.minecraft.notoriety.guild.service.GuildException
import com.hacklab.minecraft.notoriety.guild.service.GuildService
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.event.ClickEvent
import net.kyori.adventure.text.format.NamedTextColor
import org.bukkit.Bukkit
import org.bukkit.command.CommandSender
import org.bukkit.entity.Player
import java.time.Duration
import java.time.Instant

class GuildApplicationsCommand(
    private val guildService: GuildService
) : GuildSubCommand {

    override val name = "applications"
    override val description = "Manage guild applications (Master/Vice-Master only)"
    override val usage = "/guild applications [accept|reject <player>]"

    override fun execute(sender: CommandSender, args: Array<out String>): Boolean {
        val player = sender as Player

        val (guild, cleanedArgs) = resolveTargetGuild(player, args, guildService)
        if (guild == null) {
            player.sendError("You are not in a guild")
            return true
        }

        // サブコマンドなしの場合は一覧表示
        if (cleanedArgs.isEmpty()) {
            return listApplications(player, guild.id)
        }

        return when (cleanedArgs[0].lowercase()) {
            "accept", "approve" -> handleAccept(player, guild.id, cleanedArgs)
            "reject", "deny" -> handleReject(player, guild.id, cleanedArgs)
            else -> {
                player.sendInfo("Usage: $usage")
                true
            }
        }
    }

    private fun listApplications(player: Player, guildId: Long): Boolean {
        val applications = guildService.getPendingApplications(guildId)

        if (applications.isEmpty()) {
            player.sendInfo("No pending applications")
            return true
        }

        player.sendMessage(Component.text("=== Pending Applications (${applications.size}) ===")
            .color(NamedTextColor.GOLD))

        applications.forEach { application ->
            val applicantName = Bukkit.getOfflinePlayer(application.applicantUuid).name ?: "Unknown"
            val timeLeft = Duration.between(Instant.now(), application.expiresAt)
            val daysLeft = timeLeft.toDays()
            val hoursLeft = timeLeft.toHours() % 24

            val expiryText = when {
                daysLeft > 0 -> "${daysLeft}d ${hoursLeft}h left"
                hoursLeft > 0 -> "${hoursLeft}h left"
                else -> "expires soon"
            }

            val messageText = if (!application.message.isNullOrBlank()) {
                " - \"${application.message}\""
            } else ""

            player.sendMessage(Component.text()
                .append(Component.text(applicantName).color(NamedTextColor.YELLOW))
                .append(Component.text(messageText).color(NamedTextColor.GRAY))
                .append(Component.text(" ($expiryText)").color(NamedTextColor.DARK_GRAY))
                .build())
            player.sendMessage(Component.text()
                .append(Component.text("  "))
                .append(Component.text("[Accept]")
                    .color(NamedTextColor.GREEN)
                    .clickEvent(ClickEvent.runCommand("/guild applications accept $applicantName")))
                .append(Component.text(" "))
                .append(Component.text("[Reject]")
                    .color(NamedTextColor.RED)
                    .clickEvent(ClickEvent.runCommand("/guild applications reject $applicantName")))
                .build())
        }

        return true
    }

    private fun handleAccept(player: Player, guildId: Long, args: Array<String>): Boolean {
        if (args.size < 2) {
            player.sendInfo("Usage: /guild applications accept <player>")
            return true
        }

        val targetName = args[1]
        val target = Bukkit.getOfflinePlayer(targetName)
        val application = guildService.findApplicationByGuildAndApplicant(guildId, target.uniqueId)

        if (application == null) {
            player.sendError("No application found from $targetName")
            return true
        }

        try {
            guildService.approveApplication(application.id, player.uniqueId)
            player.sendSuccess("Approved ${targetName}'s application")

            Bukkit.getPlayer(target.uniqueId)?.let { onlineTarget ->
                val guild = guildService.getGuild(guildId)
                if (guild != null) {
                    onlineTarget.sendMessage(Component.text()
                        .append(Component.text("Your application to ").color(NamedTextColor.GREEN))
                        .append(Component.text("[${guild.tag}] ").color(guild.tagColor.namedTextColor))
                        .append(Component.text(guild.name).color(NamedTextColor.WHITE))
                        .append(Component.text(" has been approved!").color(NamedTextColor.GREEN))
                        .build())
                }
            }
        } catch (e: GuildException.NotMasterOrVice) {
            player.sendError("Only the Master or Vice-Master can approve applications")
        } catch (e: GuildException.ApplicationExpired) {
            player.sendError("This application has expired")
        } catch (e: GuildException.GuildFull) {
            player.sendError("The guild is full")
        } catch (e: GuildException) {
            player.sendError("Failed to approve: ${e.message}")
        }

        return true
    }

    private fun handleReject(player: Player, guildId: Long, args: Array<String>): Boolean {
        if (args.size < 2) {
            player.sendInfo("Usage: /guild applications reject <player>")
            return true
        }

        val targetName = args[1]
        val target = Bukkit.getOfflinePlayer(targetName)
        val application = guildService.findApplicationByGuildAndApplicant(guildId, target.uniqueId)

        if (application == null) {
            player.sendError("No application found from $targetName")
            return true
        }

        try {
            guildService.rejectApplication(application.id, player.uniqueId)
            player.sendSuccess("Rejected ${targetName}'s application")

            Bukkit.getPlayer(target.uniqueId)?.let { onlineTarget ->
                val guild = guildService.getGuild(guildId)
                if (guild != null) {
                    onlineTarget.sendMessage(Component.text()
                        .append(Component.text("Your application to ").color(NamedTextColor.RED))
                        .append(Component.text("[${guild.tag}] ").color(guild.tagColor.namedTextColor))
                        .append(Component.text(guild.name).color(NamedTextColor.WHITE))
                        .append(Component.text(" has been rejected").color(NamedTextColor.RED))
                        .build())
                }
            }
        } catch (e: GuildException.NotMasterOrVice) {
            player.sendError("Only the Master or Vice-Master can reject applications")
        } catch (e: GuildException) {
            player.sendError("Failed to reject: ${e.message}")
        }

        return true
    }

    override fun tabComplete(sender: CommandSender, args: Array<out String>): List<String> {
        val cleaned = stripGovFlag(args)
        return when (cleaned.size) {
            1 -> listOf("accept", "reject")
                .filter { it.startsWith(cleaned[0].lowercase()) }
            2 -> if (cleaned[0].lowercase() in listOf("accept", "approve", "reject", "deny")) {
                val player = sender as? Player ?: return emptyList()
                val guild = guildService.getPlayerGuild(player.uniqueId) ?: return emptyList()
                val applications = guildService.getPendingApplications(guild.id)
                applications.mapNotNull { app ->
                    Bukkit.getOfflinePlayer(app.applicantUuid).name
                }.filter { it.lowercase().startsWith(cleaned[1].lowercase()) }
            } else emptyList()
            else -> emptyList()
        }
    }
}
