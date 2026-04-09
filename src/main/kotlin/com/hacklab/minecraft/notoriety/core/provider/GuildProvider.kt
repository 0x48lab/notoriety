package com.hacklab.minecraft.notoriety.core.provider

import net.kyori.adventure.text.format.NamedTextColor
import java.util.UUID

interface GuildProvider {
    fun getGuildForPlayer(playerUuid: UUID): GuildInfo?
    fun isSameGuild(player1: UUID, player2: UUID): Boolean
    fun getGuildTag(playerUuid: UUID): String?
    fun getGuildTagColor(playerUuid: UUID): NamedTextColor?
}

data class GuildInfo(
    val id: Long,
    val name: String,
    val tag: String,
    val tagColor: String
)
