package com.hacklab.minecraft.notoriety

import com.hacklab.minecraft.notoriety.crime.CrimeRecord
import com.hacklab.minecraft.notoriety.crime.CrimeType
import com.hacklab.minecraft.notoriety.reputation.NameColor
import org.bukkit.Location
import java.util.*

interface NotorietyAPI {
    // === Alignment操作（善悪軸: -1000〜+1000） ===
    fun getAlignment(player: UUID): Int
    fun setAlignment(player: UUID, value: Int)
    fun addAlignment(player: UUID, amount: Int)

    // === PKCount操作 ===
    fun getPKCount(player: UUID): Int
    fun setPKCount(player: UUID, value: Int)
    fun addPKCount(player: UUID, amount: Int)

    // === Fame操作 ===
    fun getFame(player: UUID): Int
    fun setFame(player: UUID, value: Int)
    fun addFame(player: UUID, amount: Int)

    // === 状態取得 ===
    fun getNameColor(player: UUID): NameColor
    /** 英語の称号を取得（API互換性用） */
    fun getTitle(player: UUID): String?
    /** ローカライズ済み称号を取得 */
    fun getLocalizedTitle(player: UUID): String?

    // === 犯罪者タイマー・犯罪防止トグル ===
    /** 犯罪者タイマーを設定する（Alignment に関係なく一定時間灰に固定。秒数は config の既定値） */
    fun markCriminal(player: UUID)
    /** 犯罪者タイマーの残り秒数（0 なら非適用） */
    fun getCriminalSecondsRemaining(player: UUID): Int
    /** 犯罪防止中（犯罪モードOFF）か。true の間、犯罪行為は取り消すべき */
    fun isCrimeBlocked(player: UUID): Boolean
    /** 犯罪モードの状態（true=ON, false=OFF, null=犯罪防止が無効 or 未ロード）。表示用 */
    fun getCrimeModeState(player: UUID): Boolean?

    // === 所有権操作 ===
    fun getBlockOwner(location: Location): UUID?
    fun setBlockOwner(location: Location, owner: UUID)
    fun removeBlockOwner(location: Location)

    // === 信頼操作 ===
    fun isTrusted(owner: UUID, player: UUID): Boolean
    fun addTrust(owner: UUID, player: UUID)
    fun removeTrust(owner: UUID, player: UUID)
    fun getTrustedPlayers(owner: UUID): List<UUID>

    // === 犯罪履歴 ===
    fun recordCrime(criminal: UUID, crimeType: CrimeType, victim: UUID?, location: Location?, detail: String?)
    fun getCrimeHistory(player: UUID, limit: Int): List<CrimeRecord>
}
