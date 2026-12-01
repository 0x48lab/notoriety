package com.hacklab.minecraft.notoriety

import com.hacklab.minecraft.notoriety.crime.CrimeRecord
import com.hacklab.minecraft.notoriety.crime.CrimeType
import com.hacklab.minecraft.notoriety.reputation.NameColor
import org.bukkit.Bukkit
import org.bukkit.Location
import java.util.*

class NotorietyAPIImpl(private val plugin: Notoriety) : NotorietyAPI {

    private val isNotorietyEnabled: Boolean
        get() = plugin.moduleRegistry.isNotorietyEnabled

    // === Alignment ===
    override fun getAlignment(player: UUID): Int {
        if (!isNotorietyEnabled) return 0
        return plugin.playerManager.getPlayer(player)?.alignment ?: 0
    }

    override fun setAlignment(player: UUID, value: Int) {
        if (!isNotorietyEnabled) return
        plugin.playerManager.getPlayer(player)?.let {
            it.alignment = value.coerceIn(-1000, 1000)
            updateDisplayIfOnline(player)
        }
    }

    override fun addAlignment(player: UUID, amount: Int) {
        if (!isNotorietyEnabled) return
        plugin.playerManager.getPlayer(player)?.let {
            it.addAlignment(amount)
            updateDisplayIfOnline(player)
        }
    }

    // === PKCount ===
    override fun getPKCount(player: UUID): Int {
        if (!isNotorietyEnabled) return 0
        return plugin.playerManager.getPlayer(player)?.pkCount ?: 0
    }

    override fun setPKCount(player: UUID, value: Int) {
        if (!isNotorietyEnabled) return
        plugin.playerManager.getPlayer(player)?.let {
            it.pkCount = maxOf(0, value)
            updateDisplayIfOnline(player)
        }
    }

    override fun addPKCount(player: UUID, amount: Int) {
        if (!isNotorietyEnabled) return
        plugin.playerManager.getPlayer(player)?.let {
            it.pkCount = maxOf(0, it.pkCount + amount)
            updateDisplayIfOnline(player)
        }
    }

    // === Fame ===
    override fun getFame(player: UUID): Int {
        if (!isNotorietyEnabled) return 0
        return plugin.playerManager.getPlayer(player)?.fame ?: 0
    }

    override fun setFame(player: UUID, value: Int) {
        if (!isNotorietyEnabled) return
        plugin.playerManager.getPlayer(player)?.let {
            it.fame = value.coerceIn(0, 1000)
            updateDisplayIfOnline(player)
        }
    }

    override fun addFame(player: UUID, amount: Int) {
        if (!isNotorietyEnabled) return
        plugin.playerManager.getPlayer(player)?.let {
            it.addFame(amount)
            updateDisplayIfOnline(player)
        }
    }

    // === 状態取得 ===
    override fun getNameColor(player: UUID): NameColor {
        if (!isNotorietyEnabled) return NameColor.BLUE
        return plugin.playerManager.getPlayer(player)?.getNameColor() ?: NameColor.BLUE
    }

    override fun getTitle(player: UUID): String? {
        if (!isNotorietyEnabled) return null
        return plugin.notorietyService?.getTitleKey(player)?.let { key ->
            plugin.i18nManager.getForLocale("en", key, key)
        }
    }

    override fun getLocalizedTitle(player: UUID): String? {
        if (!isNotorietyEnabled) return null
        return plugin.notorietyService?.getLocalizedTitle(player)
    }

    // === 所有権操作 ===
    override fun getBlockOwner(location: Location): UUID? {
        if (!isNotorietyEnabled) return null
        return plugin.ownershipService?.getOwner(location)
    }

    override fun setBlockOwner(location: Location, owner: UUID) {
        if (!isNotorietyEnabled) return
        plugin.ownershipService?.registerOwnership(location, owner)
    }

    override fun removeBlockOwner(location: Location) {
        if (!isNotorietyEnabled) return
        plugin.ownershipService?.removeOwnership(location)
    }

    // === 信頼操作 ===
    override fun isTrusted(owner: UUID, player: UUID): Boolean {
        if (!isNotorietyEnabled) return false
        return plugin.trustService?.isTrusted(owner, player) ?: false
    }

    override fun addTrust(owner: UUID, player: UUID) {
        if (!isNotorietyEnabled) return
        plugin.trustService?.addTrust(owner, player)
    }

    override fun removeTrust(owner: UUID, player: UUID) {
        if (!isNotorietyEnabled) return
        plugin.trustService?.removeTrust(owner, player)
    }

    override fun getTrustedPlayers(owner: UUID): List<UUID> {
        if (!isNotorietyEnabled) return emptyList()
        return plugin.trustService?.getTrustedPlayers(owner) ?: emptyList()
    }

    // === 犯罪履歴 ===
    override fun recordCrime(
        criminal: UUID,
        crimeType: CrimeType,
        victim: UUID?,
        location: Location?,
        detail: String?
    ) {
        if (!isNotorietyEnabled) return
        plugin.notorietyService?.commitCrime(
            criminal = criminal,
            crimeType = crimeType,
            alignmentPenalty = crimeType.defaultPenalty,
            victim = victim,
            location = location,
            detail = detail
        )
    }

    override fun markCriminal(player: UUID) {
        if (!isNotorietyEnabled) return
        plugin.notorietyService?.markCriminal(player)
    }

    override fun getCriminalSecondsRemaining(player: UUID): Int {
        if (!isNotorietyEnabled) return 0
        return plugin.playerManager.getPlayer(player)?.criminalSecondsRemaining ?: 0
    }

    override fun isCrimeBlocked(player: UUID): Boolean {
        if (!isNotorietyEnabled) return false
        return plugin.notorietyService?.isCrimeBlocked(player) == true
    }

    override fun getCrimeModeState(player: UUID): Boolean? {
        if (!isNotorietyEnabled) return null
        return plugin.notorietyService?.getCrimeModeState(player)
    }

    override fun getCrimeHistory(player: UUID, limit: Int): List<CrimeRecord> {
        if (!isNotorietyEnabled) return emptyList()
        return plugin.notorietyService?.getHistory(player, 1, limit) ?: emptyList()
    }

    private fun updateDisplayIfOnline(player: UUID) {
        Bukkit.getPlayer(player)?.let {
            plugin.notorietyService?.updateDisplay(it)
        }
    }
}
