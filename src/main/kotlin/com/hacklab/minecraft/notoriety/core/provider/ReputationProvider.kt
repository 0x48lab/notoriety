package com.hacklab.minecraft.notoriety.core.provider

import com.hacklab.minecraft.notoriety.reputation.NameColor
import org.bukkit.entity.Player
import java.util.UUID

interface ReputationProvider {
    fun getNameColor(playerUuid: UUID): NameColor?
    fun getLocalizedTitle(playerUuid: UUID): String?
    fun updateDisplay(player: Player)
}
