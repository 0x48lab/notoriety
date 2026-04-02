package com.hacklab.minecraft.notoriety.guild.command

import com.hacklab.minecraft.notoriety.guild.service.GuildException
import com.hacklab.minecraft.notoriety.guild.service.GuildService
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import org.bukkit.Bukkit
import org.bukkit.command.CommandSender
import org.bukkit.entity.Player

class GuildApplyCommand(
    private val guildService: GuildService
) : GuildSubCommand {

    override val name = "apply"
    override val description = "Apply to join a guild"
    override val usage = "/guild apply <guild-name> [message]"

    override fun execute(sender: CommandSender, args: Array<out String>): Boolean {
        val player = sender as Player

        if (args.isEmpty()) {
            player.sendInfo("Usage: $usage")
            return true
        }

        // 最初の引数がギルド名、残りがメッセージ
        val guildName = args[0]
        val message = if (args.size > 1) args.drop(1).joinToString(" ") else null

        val guild = guildService.getGuildByName(guildName)
        if (guild == null) {
            player.sendError("Guild '$guildName' not found")
            return true
        }

        try {
            guildService.applyToGuild(guild.id, player.uniqueId, message)

            player.sendMessage(Component.text()
                .append(Component.text("Applied to join ").color(NamedTextColor.GREEN))
                .append(Component.text("[${guild.tag}] ").color(guild.tagColor.namedTextColor))
                .append(Component.text(guild.name).color(NamedTextColor.WHITE))
                .build())

            // ギルドのマスター/副マスターにオンライン通知
            val members = guildService.getMembers(guild.id)
            members.filter { it.role.name == "MASTER" || it.role.name == "VICE_MASTER" }
                .forEach { member ->
                    Bukkit.getPlayer(member.playerUuid)?.sendMessage(
                        Component.text()
                            .append(Component.text(player.name).color(NamedTextColor.YELLOW))
                            .append(Component.text(" has applied to join the guild").color(NamedTextColor.GOLD))
                            .build()
                    )
                }
        } catch (e: GuildException.AlreadyApplied) {
            player.sendError("You have already applied to this guild")
        } catch (e: GuildException.AlreadyInGuild) {
            player.sendError("You are already in a guild of this type. Leave first with /guild leave")
        } catch (e: GuildException.GuildFull) {
            player.sendError("The guild is full")
        } catch (e: GuildException) {
            player.sendError("Failed to apply: ${e.message}")
        }

        return true
    }

    override fun tabComplete(sender: CommandSender, args: Array<out String>): List<String> {
        if (args.size == 1) {
            val input = args[0].lowercase()
            return guildService.getAllGuilds(0, 100)
                .map { it.name }
                .filter { it.lowercase().startsWith(input) }
        }
        return emptyList()
    }
}
