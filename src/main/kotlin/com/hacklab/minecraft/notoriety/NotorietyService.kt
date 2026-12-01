package com.hacklab.minecraft.notoriety

import com.hacklab.minecraft.notoriety.chat.service.ChatService
import com.hacklab.minecraft.notoriety.combat.CombatTagService
import com.hacklab.minecraft.notoriety.core.config.ConfigManager
import com.hacklab.minecraft.notoriety.core.i18n.I18nManager
import com.hacklab.minecraft.notoriety.core.player.PlayerData
import com.hacklab.minecraft.notoriety.core.player.PlayerManager
import com.hacklab.minecraft.notoriety.core.provider.ReputationProvider
import com.hacklab.minecraft.notoriety.hazard.HazardTrackingService
import com.hacklab.minecraft.notoriety.crime.CrimeRecord
import com.hacklab.minecraft.notoriety.crime.CrimeRepository
import com.hacklab.minecraft.notoriety.crime.CrimeType
import com.hacklab.minecraft.notoriety.event.PlayerColorChangeEvent
import com.hacklab.minecraft.notoriety.event.PlayerCrimeEvent
import com.hacklab.minecraft.notoriety.event.PlayerGoodDeedEvent
import com.hacklab.minecraft.notoriety.guild.service.GuildService
import com.hacklab.minecraft.notoriety.ownership.OwnershipService
import com.hacklab.minecraft.notoriety.reputation.NameColor
import com.hacklab.minecraft.notoriety.reputation.TeamManager
import com.hacklab.minecraft.notoriety.reputation.TitleResolver
import com.hacklab.minecraft.notoriety.trust.TrustService
import org.bukkit.Bukkit
import org.bukkit.Location
import org.bukkit.entity.IronGolem
import org.bukkit.entity.Player
import org.bukkit.entity.Tameable
import org.bukkit.entity.Villager
import org.bukkit.entity.memory.MemoryKey
import org.bukkit.event.Cancellable
import org.bukkit.event.entity.EntityDamageEvent
import java.time.Duration
import java.time.Instant
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * 名声システムの中核サービス
 * 犯罪判定、警告、Alignment/Fame操作、表示更新を一元管理
 */
class NotorietyService(
    private val playerManager: PlayerManager,
    private val crimeRepository: CrimeRepository,
    val teamManager: TeamManager,
    private val ownershipService: OwnershipService,
    private val trustService: TrustService,
    private val guildService: GuildService,
    private val chatService: ChatService? = null,
    private val i18nManager: I18nManager,
    private val configManager: ConfigManager,
    private val hazardTrackingService: HazardTrackingService? = null,
    private val combatTagService: CombatTagService? = null
) : ReputationProvider {
    // 警告のクールダウン管理（一元化）
    private data class WarningKey(val playerUuid: UUID, val targetId: String)
    private val warningCooldowns = ConcurrentHashMap<WarningKey, Instant>()
    private val WARNING_COOLDOWN_SECONDS = 10L

    // 窃盗セッション管理（コンテナ開閉で1回の窃盗として統合）
    // key: プレイヤーUUID -> コンテナ位置文字列 のセット（現在開いているセッション中に窃盗確定済み）
    private val activeTheftSessions = ConcurrentHashMap<UUID, MutableSet<String>>()

    // 窃盗エスカレーション管理（同一被害者への繰り返し窃盗）
    private data class TheftEscalationKey(val criminalUuid: UUID, val victimUuid: UUID)
    private data class TheftEscalationData(val count: Int, val lastTheftAt: Instant)
    private val theftEscalations = ConcurrentHashMap<TheftEscalationKey, TheftEscalationData>()

    /**
     * プレイヤー関連の警告クールダウンを削除
     */
    fun cleanupPlayer(playerUuid: UUID) {
        warningCooldowns.keys.removeIf { it.playerUuid == playerUuid }
        activeTheftSessions.remove(playerUuid)
        theftEscalations.keys.removeIf { it.criminalUuid == playerUuid }
    }

    /**
     * 期限切れの警告クールダウンエントリを削除
     */
    fun cleanupExpiredWarnings() {
        val threshold = Instant.now().minusSeconds(WARNING_COOLDOWN_SECONDS * 2)
        warningCooldowns.values.removeIf { it.isBefore(threshold) }

        // 期限切れの窃盗エスカレーションデータをクリーンアップ
        val escalationResetSeconds = configManager.theftEscalationResetSeconds
        val escalationThreshold = Instant.now().minusSeconds(escalationResetSeconds)
        theftEscalations.values.removeIf { it.lastTheftAt.isBefore(escalationThreshold) }
    }

    // ========== ReputationProvider / 称号取得（一元化） ==========

    override fun getNameColor(playerUuid: UUID): NameColor? {
        return playerManager.getPlayer(playerUuid)?.getNameColor()
    }

    /**
     * プレイヤーのローカライズ済み称号を取得（一元化されたAPI）
     * 全てのコンポーネントはこのメソッドを使用すること
     */
    override fun getLocalizedTitle(playerUuid: UUID): String? {
        val data = playerManager.getPlayer(playerUuid) ?: return null
        val titleKey = TitleResolver.getTitleKey(data) ?: return null
        return i18nManager.get(playerUuid, titleKey, titleKey)
    }

    /**
     * プレイヤーの称号キーを取得
     */
    fun getTitleKey(playerUuid: UUID): String? {
        val data = playerManager.getPlayer(playerUuid) ?: return null
        return TitleResolver.getTitleKey(data)
    }

    // ========== 表示更新 ==========

    /**
     * プレイヤーの表示（名前色、称号）を更新
     */
    override fun updateDisplay(player: Player) {
        val data = playerManager.getPlayer(player) ?: return
        val color = data.getNameColor()
        val title = getLocalizedTitle(player.uniqueId)
        teamManager.updatePlayerTeam(player, color, title)
    }

    // ========== 犯罪処理 ==========

    /**
     * 犯罪を確定する（Alignment減少、履歴記録、イベント発火）
     */
    fun commitCrime(
        criminal: UUID,
        crimeType: CrimeType,
        alignmentPenalty: Int,
        victim: UUID? = null,
        location: Location? = null,
        detail: String? = null
    ) {
        val player = playerManager.getPlayer(criminal) ?: return
        val oldColor = player.getNameColor()

        // Alignment減少
        player.addAlignment(-alignmentPenalty)

        // 他プレイヤーの財産に対する犯罪（窃盗・のぞき見・所有物破壊）は犯罪者タイマーで灰に固定
        // Alignment がいくら高くても、取引やモンスター討伐で即座に青へ戻れないようにする
        if (victim != null && victim != criminal && crimeType in CRIMINAL_FLAG_CRIMES) {
            player.markCriminal(configManager.getCriminalFlagMinutes() * 60)
        }

        // 色変化チェック
        val newColor = player.getNameColor()
        if (oldColor != newColor) {
            Bukkit.getPluginManager().callEvent(
                PlayerColorChangeEvent(criminal, oldColor, newColor)
            )
        }

        // 被害者名を取得
        val victimName = victim?.let { Bukkit.getOfflinePlayer(it).name }

        // 犯罪履歴に記録
        crimeRepository.recordCrime(CrimeRecord(
            criminalUuid = criminal,
            crimeType = crimeType,
            victimUuid = victim,
            victimName = victimName,
            world = location?.world?.name,
            x = location?.blockX,
            y = location?.blockY,
            z = location?.blockZ,
            detail = detail,
            alignmentPenalty = alignmentPenalty,
            committedAt = Instant.now()
        ))

        // イベント発火
        Bukkit.getPluginManager().callEvent(
            PlayerCrimeEvent(criminal, crimeType, alignmentPenalty, victim, victimName)
        )

        // 表示更新
        Bukkit.getPlayer(criminal)?.let { updateDisplay(it) }
    }

    /**
     * 犯罪履歴のみを記録する（Alignment減少なし）
     */
    fun recordCrimeHistory(
        criminal: UUID,
        crimeType: CrimeType,
        alignmentPenalty: Int = 0,
        victim: UUID? = null,
        location: Location? = null,
        detail: String? = null
    ) {
        val victimName = victim?.let { Bukkit.getOfflinePlayer(it).name }

        crimeRepository.recordCrime(CrimeRecord(
            criminalUuid = criminal,
            crimeType = crimeType,
            victimUuid = victim,
            victimName = victimName,
            world = location?.world?.name,
            x = location?.blockX,
            y = location?.blockY,
            z = location?.blockZ,
            detail = detail,
            alignmentPenalty = alignmentPenalty,
            committedAt = Instant.now()
        ))
    }

    // ========== 犯罪者タイマー ==========

    /**
     * 犯罪者タイマーを設定する（サードパーティAPI用）
     */
    fun markCriminal(playerUuid: UUID, durationSeconds: Int = configManager.getCriminalFlagMinutes() * 60) {
        val data = playerManager.getPlayer(playerUuid) ?: return
        val oldColor = data.getNameColor()
        data.markCriminal(durationSeconds)
        val newColor = data.getNameColor()
        if (oldColor != newColor) {
            Bukkit.getPluginManager().callEvent(PlayerColorChangeEvent(playerUuid, oldColor, newColor))
        }
        Bukkit.getPlayer(playerUuid)?.let { updateDisplay(it) }
    }

    // ========== 犯罪防止トグル ==========

    /**
     * 犯罪行為を未然に防ぐ状態か（犯罪モードOFF）
     */
    fun isCrimeBlocked(playerUuid: UUID): Boolean {
        if (!configManager.isCrimePreventionEnabled()) return false
        val data = playerManager.getPlayer(playerUuid) ?: return false
        return !data.crimeModeEnabled
    }

    /**
     * 犯罪モードを設定する
     */
    fun setCrimeMode(player: Player, enabled: Boolean) {
        val data = playerManager.getPlayer(player) ?: return
        data.crimeModeEnabled = enabled
    }

    /**
     * 犯罪モードを取得する
     */
    fun isCrimeModeEnabled(playerUuid: UUID): Boolean =
        playerManager.getPlayer(playerUuid)?.crimeModeEnabled == true

    /**
     * 犯罪にあたる行動で、犯罪モードOFFならイベントを取り消して注意する
     * @return 取り消した場合 true
     */
    fun blockIfCrimePrevented(player: Player, result: CrimeCheckResult, event: Cancellable): Boolean {
        if (result == CrimeCheckResult.NOT_A_CRIME) return false
        return blockIfCrimePrevented(player, event)
    }

    /**
     * 犯罪モードOFFならイベントを取り消して注意する（犯罪判定済みの呼び出し元用）
     * @return 取り消した場合 true
     */
    fun blockIfCrimePrevented(player: Player, event: Cancellable): Boolean {
        if (!isCrimeBlocked(player.uniqueId)) return false
        event.isCancelled = true
        notifyCrimeBlocked(player)
        return true
    }

    /**
     * 犯罪防止で行動を取り消したことを通知
     */
    fun notifyCrimeBlocked(player: Player) {
        // 行動が取り消された理由は警告OFF設定でも必ず伝える（クールダウンのみ適用）
        val key = WarningKey(player.uniqueId, "crime_prevention")
        val now = Instant.now()
        val last = warningCooldowns[key]
        if (last != null && Duration.between(last, now).seconds < WARNING_COOLDOWN_SECONDS) return
        warningCooldowns[key] = now
        player.sendMessage(
            i18nManager.get(
                player.uniqueId,
                "crime_mode.blocked",
                "🛡 Crime prevention: this action is a crime, so it was cancelled. Use /noty crime on to allow crimes (penalties apply)."
            )
        )
    }

    /**
     * 犯罪モードの状態を返す（スコアボード表示用）
     * @return true=ON, false=OFF, null=犯罪防止が無効 or データ未ロード
     */
    fun getCrimeModeState(playerUuid: UUID): Boolean? {
        if (!configManager.isCrimePreventionEnabled()) return null
        return playerManager.getPlayer(playerUuid)?.crimeModeEnabled
    }

    /**
     * ログイン時に現在の犯罪モードを知らせる（犯罪防止が無効なら何もしない）
     */
    fun notifyCrimeModeOnJoin(player: Player) {
        val enabled = getCrimeModeState(player.uniqueId) ?: return
        val message = if (enabled) {
            i18nManager.get(player.uniqueId, "crime_mode.join_on",
                "⚔ Crime mode: ON - attacking/stealing is a crime and is penalized. Use /noty crime off to prevent it.")
        } else {
            i18nManager.get(player.uniqueId, "crime_mode.join_off",
                "🛡 Crime mode: OFF - actions that would be crimes are cancelled. Use /noty crime on to allow them.")
        }
        player.sendMessage(message)
    }

    // ========== 善行処理 ==========

    /**
     * 善行によるAlignment/Fame増加
     */
    fun onGoodDeed(playerUuid: UUID, alignmentGain: Int, fameGain: Int) {
        val data = playerManager.getPlayer(playerUuid) ?: return
        val oldColor = data.getNameColor()

        data.addAlignment(alignmentGain)
        data.addFame(fameGain)

        val newColor = data.getNameColor()
        if (oldColor != newColor) {
            Bukkit.getPluginManager().callEvent(
                PlayerColorChangeEvent(playerUuid, oldColor, newColor)
            )
        }

        Bukkit.getPluginManager().callEvent(
            PlayerGoodDeedEvent(playerUuid, alignmentGain, fameGain)
        )

        Bukkit.getPlayer(playerUuid)?.let { updateDisplay(it) }
    }

    // ========== PK処理 ==========

    /**
     * プレイヤー殺害時の処理
     */
    fun onPlayerKill(killerUuid: UUID, victimUuid: UUID) {
        val killerData = playerManager.getPlayer(killerUuid) ?: return
        val victimData = playerManager.getPlayer(victimUuid) ?: return
        val oldColor = killerData.getNameColor()

        when (victimData.getNameColor()) {
            NameColor.BLUE -> {
                killerData.pkCount++
                killerData.alignment = -1000

                val newColor = killerData.getNameColor()
                if (oldColor != newColor) {
                    Bukkit.getPluginManager().callEvent(
                        PlayerColorChangeEvent(killerUuid, oldColor, newColor)
                    )
                }
            }
            NameColor.RED -> {
                killerData.addAlignment(50)
                killerData.addFame(50)

                if (victimData.fame > killerData.fame) {
                    killerData.fame = victimData.fame
                }
            }
            NameColor.GRAY -> {
                // ペナルティなし
            }
        }

        Bukkit.getPlayer(killerUuid)?.let { updateDisplay(it) }
    }

    // ========== 正当防衛 ==========

    /**
     * 正当防衛かどうかを判定
     * defender が aggressor から有効期間内に先制攻撃を受けていれば true
     */
    fun isSelfDefense(defender: UUID, aggressor: UUID): Boolean =
        combatTagService?.isSelfDefense(defender = defender, aggressor = aggressor) == true

    /**
     * 正当防衛が適用されたことを通知
     */
    fun notifySelfDefense(defender: Player, aggressorName: String) {
        val message = i18nManager.get("self_defense.exempt", "🛡 Self-defense: %s attacked you first, so this is not a crime / PK")
            .format(aggressorName)
        defender.sendMessage(message)
    }

    // ========== 間接PK処理 ==========

    /**
     * 間接PKをチェックし、該当する場合はPK処理を実行
     * @param victim 死亡したプレイヤー
     * @param deathLocation 死亡位置
     * @param deathCause 死因
     * @return 間接PKとして処理された場合true
     */
    fun checkAndProcessIndirectPK(
        victim: Player,
        deathLocation: Location,
        deathCause: EntityDamageEvent.DamageCause
    ): Boolean {
        // 間接PK検知が無効の場合は処理しない
        if (!configManager.isIndirectPkEnabled()) return false

        // 被害者のデータを取得
        val victimData = playerManager.getPlayer(victim) ?: return false

        // 被害者が青プレイヤーでない場合は間接PKにならない
        if (victimData.getNameColor() != NameColor.BLUE) return false

        // 死因に応じて原因プレイヤーを特定
        val (killerUuid, causeName) = when (deathCause) {
            // マグマ/火災ダメージ
            EntityDamageEvent.DamageCause.LAVA,
            EntityDamageEvent.DamageCause.FIRE,
            EntityDamageEvent.DamageCause.FIRE_TICK -> {
                if (!configManager.isLavaTrackingEnabled()) return false
                val placer = hazardTrackingService?.findLavaPlacer(deathLocation)
                Pair(placer, i18nManager.get("indirect_pk.cause_lava", "Lava"))
            }

            // 爆発ダメージ
            EntityDamageEvent.DamageCause.ENTITY_EXPLOSION,
            EntityDamageEvent.DamageCause.BLOCK_EXPLOSION -> {
                if (!configManager.isTntTrackingEnabled()) return false
                val igniter = hazardTrackingService?.findTntIgniter(deathLocation)
                Pair(igniter, i18nManager.get("indirect_pk.cause_tnt", "TNT Explosion"))
            }

            // 落下ダメージ
            EntityDamageEvent.DamageCause.FALL -> {
                if (!configManager.isFallTrackingEnabled()) return false
                val attacker = combatTagService?.findLastAttacker(victim.uniqueId)
                Pair(attacker, i18nManager.get("indirect_pk.cause_fall", "Fall Damage"))
            }

            // 窒息ダメージ（ピストン、水流）
            EntityDamageEvent.DamageCause.SUFFOCATION -> {
                if (!configManager.isPistonTrackingEnabled() && !configManager.isWaterTrackingEnabled()) return false
                // TODO: P3で実装
                return false
            }

            else -> return false
        }

        // 原因プレイヤーが特定できない場合は処理しない
        if (killerUuid == null) return false

        // 自殺の場合は処理しない
        if (killerUuid == victim.uniqueId) return false

        val killerPlayer = Bukkit.getPlayer(killerUuid)

        // クリエイティブモードのプレイヤーは除外
        if (killerPlayer?.gameMode == org.bukkit.GameMode.CREATIVE) return false

        // 原因プレイヤーが被害者を信頼している場合は処理しない
        if (trustService.isTrusted(victim.uniqueId, killerUuid)) return false

        // 正当防衛: 被害者が先に攻撃してきていた場合は処理しない
        if (isSelfDefense(defender = killerUuid, aggressor = victim.uniqueId)) return false

        // 間接PK処理を実行
        processIndirectPK(killerUuid, victim.uniqueId, deathLocation, causeName)

        return true
    }

    /**
     * 間接PKを処理（PK判定、履歴記録）
     */
    private fun processIndirectPK(
        killerUuid: UUID,
        victimUuid: UUID,
        deathLocation: Location,
        causeName: String
    ) {
        // 通常のPK処理と同様
        onPlayerKill(killerUuid, victimUuid)

        // 犯罪履歴を記録
        recordCrimeHistory(
            criminal = killerUuid,
            crimeType = CrimeType.INDIRECT_PK,
            alignmentPenalty = 0, // PK処理でAlignmentは既に変更済み
            victim = victimUuid,
            location = deathLocation,
            detail = causeName
        )

        // 通知メッセージを送信
        val killerName = Bukkit.getOfflinePlayer(killerUuid).name ?: "???"
        val victimName = Bukkit.getOfflinePlayer(victimUuid).name ?: "???"
        val message = i18nManager.get("indirect_pk.detected", "⚠ %s indirectly killed %s (%s)")
            .format(killerName, victimName, causeName)

        // 関係者に通知
        Bukkit.getPlayer(killerUuid)?.sendMessage(message)
        Bukkit.getPlayer(victimUuid)?.sendMessage(message)
    }

    // ========== 履歴取得 ==========

    fun getHistory(player: UUID, page: Int, pageSize: Int = 10): List<CrimeRecord> =
        crimeRepository.getHistory(player, page, pageSize)

    fun getHistoryCount(player: UUID): Int =
        crimeRepository.getHistoryCount(player)

    // ========== 警告システム ==========

    /**
     * 警告を表示すべきかチェック（cooldown込み）
     */
    private fun shouldShowWarning(playerUuid: UUID, targetId: String): Boolean {
        if (chatService?.isWarningsEnabled(playerUuid) == false) return false

        val warningKey = WarningKey(playerUuid, targetId)
        val lastWarning = warningCooldowns[warningKey]
        val now = Instant.now()

        if (lastWarning != null && Duration.between(lastWarning, now).seconds < WARNING_COOLDOWN_SECONDS) {
            return false
        }

        warningCooldowns[warningKey] = now
        return true
    }

    /**
     * 警告メッセージを送信
     */
    private fun sendWarning(player: Player, messageKey: String, vararg args: Any) {
        val message = i18nManager.get(messageKey, messageKey).format(*args)
        player.sendMessage(message)
    }

    // ========== 所有権ベースの犯罪判定・警告 ==========

    /**
     * ブロック破壊が犯罪になるかチェックし、必要なら警告を出す
     * @return 犯罪になる場合true
     */
    fun checkBlockBreakCrime(player: Player, location: Location, isContainer: Boolean): CrimeCheckResult {
        val owner = ownershipService.getOwner(location) ?: return CrimeCheckResult.NOT_A_CRIME

        // アクセス権がある場合は犯罪にならない
        if (ownershipService.canAccess(location, player.uniqueId, guildService)) {
            return CrimeCheckResult.NOT_A_CRIME
        }

        val ownerName = Bukkit.getOfflinePlayer(owner).name ?: "???"
        val targetId = "block:${location.world.name}:${location.blockX}:${location.blockY}:${location.blockZ}"

        // 警告表示
        if (shouldShowWarning(player.uniqueId, targetId)) {
            val messageKey = if (isContainer) "warning.container_break" else "warning.block_break"
            sendWarning(player, messageKey, ownerName)
        }

        return CrimeCheckResult.IsCrime(owner, if (isContainer) 10 else 10)
    }

    /**
     * コンテナからのアイテム取り出しが犯罪になるかチェックし、必要なら警告を出す
     * @return 犯罪になる場合true
     */
    fun checkContainerAccessCrime(player: Player, location: Location): CrimeCheckResult {
        val owner = ownershipService.getOwner(location) ?: return CrimeCheckResult.NOT_A_CRIME

        // 取り出し権限がある場合は犯罪にならない
        if (ownershipService.canTakeFromContainer(location, player.uniqueId, guildService)) {
            return CrimeCheckResult.NOT_A_CRIME
        }

        val ownerName = Bukkit.getOfflinePlayer(owner).name ?: "???"
        val targetId = "container:${location.world.name}:${location.blockX}:${location.blockY}:${location.blockZ}"

        // 警告表示（コンテナを開いた時）
        if (shouldShowWarning(player.uniqueId, targetId)) {
            sendWarning(player, "warning.chest_open", ownerName)
        }

        return CrimeCheckResult.IsCrime(owner, configManager.theftBasePenalty)
    }

    // ========== 窃盗セッション管理 ==========

    /**
     * 窃盗セッション中かどうかをチェック（同一コンテナを開いている間の重複窃盗を防ぐ）
     * @return true: 既にこのセッションで窃盗確定済み（追加ペナルティなし）
     */
    fun isTheftAlreadyCommittedInSession(playerUuid: UUID, containerLocationKey: String): Boolean {
        val sessions = activeTheftSessions[playerUuid] ?: return false
        return containerLocationKey in sessions
    }

    /**
     * 窃盗セッションを記録（このコンテナで窃盗確定済みとマーク）
     */
    fun markTheftInSession(playerUuid: UUID, containerLocationKey: String) {
        activeTheftSessions.computeIfAbsent(playerUuid) { mutableSetOf() }.add(containerLocationKey)
    }

    /**
     * コンテナセッション終了時にセッションデータをクリア
     */
    fun clearTheftSession(playerUuid: UUID, containerLocationKey: String) {
        activeTheftSessions[playerUuid]?.remove(containerLocationKey)
    }

    /**
     * 窃盗エスカレーションを考慮したペナルティ量を計算
     * 同一被害者に対する繰り返し窃盗で段階的にペナルティが増加する
     */
    fun calculateTheftPenalty(criminalUuid: UUID, victimUuid: UUID): Int {
        val key = TheftEscalationKey(criminalUuid, victimUuid)
        val now = Instant.now()
        val resetSeconds = configManager.theftEscalationResetSeconds
        val basePenalty = configManager.theftBasePenalty
        val escalationPenalties = configManager.theftEscalationPenalties

        val existing = theftEscalations[key]

        // エスカレーションリセット判定
        val count = if (existing == null || Duration.between(existing.lastTheftAt, now).seconds >= resetSeconds) {
            0  // リセット: 初回窃盗
        } else {
            existing.count
        }

        // エスカレーション記録を更新
        theftEscalations[key] = TheftEscalationData(count + 1, now)

        // ペナルティ計算: 初回=base, 2回目以降=escalation配列から
        return if (count == 0) {
            basePenalty
        } else {
            val escalationIndex = (count - 1).coerceAtMost(escalationPenalties.size - 1)
            escalationPenalties[escalationIndex]
        }
    }

    // ========== プレイヤー攻撃の犯罪判定・警告 ==========

    /**
     * プレイヤー攻撃が犯罪になるかチェックし、必要なら警告を出す
     */
    fun checkPlayerAttackCrime(attacker: Player, victim: Player): CrimeCheckResult {
        // 被害者が加害者を信頼していれば犯罪にならない
        if (trustService.isTrusted(victim.uniqueId, attacker.uniqueId)) {
            return CrimeCheckResult.NOT_A_CRIME
        }

        val victimData = playerManager.getPlayer(victim) ?: return CrimeCheckResult.NOT_A_CRIME

        // 青プレイヤーへの攻撃のみ犯罪
        if (victimData.getNameColor() != NameColor.BLUE) {
            return CrimeCheckResult.NOT_A_CRIME
        }

        // 正当防衛: 被害者が先に攻撃してきていれば反撃は犯罪にならない
        if (isSelfDefense(defender = attacker.uniqueId, aggressor = victim.uniqueId)) {
            return CrimeCheckResult.NOT_A_CRIME
        }

        val targetId = "player:${victim.uniqueId}"

        if (shouldShowWarning(attacker.uniqueId, targetId)) {
            sendWarning(attacker, "warning.attack_player", victim.name)
        }

        return CrimeCheckResult.IsCrime(victim.uniqueId, 1)
    }

    /**
     * ペット攻撃が犯罪になるかチェックし、必要なら警告を出す
     */
    fun checkPetAttackCrime(attacker: Player, pet: Tameable): CrimeCheckResult {
        if (!pet.isTamed) return CrimeCheckResult.NOT_A_CRIME

        val owner = pet.owner as? Player ?: return CrimeCheckResult.NOT_A_CRIME

        if (owner.uniqueId == attacker.uniqueId) return CrimeCheckResult.NOT_A_CRIME

        if (trustService.isTrusted(owner.uniqueId, attacker.uniqueId)) {
            return CrimeCheckResult.NOT_A_CRIME
        }

        val ownerData = playerManager.getPlayer(owner) ?: return CrimeCheckResult.NOT_A_CRIME

        if (ownerData.getNameColor() != NameColor.BLUE) {
            return CrimeCheckResult.NOT_A_CRIME
        }

        // 正当防衛: 飼い主が先に攻撃してきていれば、そのペットへの反撃も犯罪にならない
        if (isSelfDefense(defender = attacker.uniqueId, aggressor = owner.uniqueId)) {
            return CrimeCheckResult.NOT_A_CRIME
        }

        val targetId = "pet:${pet.uniqueId}"

        if (shouldShowWarning(attacker.uniqueId, targetId)) {
            sendWarning(attacker, "warning.attack_pet", owner.name)
        }

        return CrimeCheckResult.IsCrime(owner.uniqueId, 1)
    }

    // ========== 村人関連の犯罪判定・警告 ==========

    /**
     * 村人のベッド破壊が犯罪になるかチェック
     */
    fun checkVillagerBedCrime(player: Player, location: Location): CrimeCheckResult {
        // 自分で設置したブロック、または信頼されたプレイヤーなら犯罪にならない
        val owner = ownershipService.getOwner(location)
        if (owner != null && (owner == player.uniqueId || trustService.isTrusted(owner, player.uniqueId))) {
            return CrimeCheckResult.NOT_A_CRIME
        }

        // このベッドに紐づいている村人を探す
        val villager = findVillagerWithBed(location) ?: return CrimeCheckResult.NOT_A_CRIME

        val targetId = "villager_bed:${location.world.name}:${location.blockX}:${location.blockY}:${location.blockZ}"

        if (shouldShowWarning(player.uniqueId, targetId)) {
            sendWarning(player, "warning.villager_bed")
        }

        return CrimeCheckResult.VillageCrime(1)
    }

    /**
     * 村人の仕事場破壊が犯罪になるかチェック
     */
    fun checkVillagerWorkstationCrime(player: Player, location: Location): CrimeCheckResult {
        val owner = ownershipService.getOwner(location)
        if (owner != null && (owner == player.uniqueId || trustService.isTrusted(owner, player.uniqueId))) {
            return CrimeCheckResult.NOT_A_CRIME
        }

        val villager = findVillagerWithWorkstation(location) ?: return CrimeCheckResult.NOT_A_CRIME

        val targetId = "villager_workstation:${location.world.name}:${location.blockX}:${location.blockY}:${location.blockZ}"

        if (shouldShowWarning(player.uniqueId, targetId)) {
            sendWarning(player, "warning.villager_workstation")
        }

        return CrimeCheckResult.VillageCrime(1)
    }

    /**
     * 村人攻撃が犯罪になるかチェック
     */
    fun checkVillagerAttackCrime(attacker: Player, villager: Villager): CrimeCheckResult {
        val targetId = "villager:${villager.uniqueId}"

        if (shouldShowWarning(attacker.uniqueId, targetId)) {
            sendWarning(attacker, "warning.attack_villager")
        }

        return CrimeCheckResult.VillageCrime(1)
    }

    /**
     * ゴーレム攻撃が犯罪になるかチェック
     */
    fun checkGolemAttackCrime(attacker: Player, golem: IronGolem): CrimeCheckResult {
        val targetId = "golem:${golem.uniqueId}"

        if (shouldShowWarning(attacker.uniqueId, targetId)) {
            sendWarning(attacker, "warning.attack_golem")
        }

        return CrimeCheckResult.VillageCrime(50)
    }

    // ========== ヘルパーメソッド ==========

    private fun findVillagerWithBed(bedLocation: Location): Villager? {
        val searchRange = 64.0
        return bedLocation.world.getNearbyEntities(
            bedLocation, searchRange, searchRange, searchRange
        ).filterIsInstance<Villager>()
            .firstOrNull { villager ->
                val home = villager.getMemory(MemoryKey.HOME)
                home != null &&
                    home.blockX == bedLocation.blockX &&
                    home.blockY == bedLocation.blockY &&
                    home.blockZ == bedLocation.blockZ
            }
    }

    private fun findVillagerWithWorkstation(blockLocation: Location): Villager? {
        val searchRange = 64.0
        return blockLocation.world.getNearbyEntities(
            blockLocation, searchRange, searchRange, searchRange
        ).filterIsInstance<Villager>()
            .firstOrNull { villager ->
                val jobSite = villager.getMemory(MemoryKey.JOB_SITE)
                jobSite != null &&
                    jobSite.blockX == blockLocation.blockX &&
                    jobSite.blockY == blockLocation.blockY &&
                    jobSite.blockZ == blockLocation.blockZ
            }
    }
}

/**
 * 犯罪チェックの結果
 */
/** 犯罪者タイマーの対象となる犯罪（他プレイヤーの財産に対する犯罪） */
private val CRIMINAL_FLAG_CRIMES = setOf(CrimeType.THEFT, CrimeType.DESTROY)

sealed class CrimeCheckResult {
    /** 犯罪にならない */
    object NOT_A_CRIME : CrimeCheckResult()

    /** 所有権ベースの犯罪 */
    data class IsCrime(val victimUuid: UUID, val penalty: Int) : CrimeCheckResult()

    /** 村人関連の犯罪（被害者なし） */
    data class VillageCrime(val penalty: Int) : CrimeCheckResult()
}
