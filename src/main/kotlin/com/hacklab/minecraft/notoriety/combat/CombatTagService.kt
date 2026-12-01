package com.hacklab.minecraft.notoriety.combat

import org.bukkit.entity.Player
import java.time.Duration
import java.time.Instant
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * 戦闘タグサービス
 * プレイヤーへの直接ダメージ履歴を管理し、落下死などの間接PKで原因プレイヤーを特定する
 */
class CombatTagService(
    /** タグ保持期間（秒） */
    private val tagDurationSeconds: Long = 10,
    /** 正当防衛の有効期間（秒）。双方の最後の交戦からこの秒数以内は反撃が免責される */
    private val selfDefenseDurationSeconds: Long = 120,
    /** 正当防衛システムの有効/無効 */
    private val selfDefenseEnabled: Boolean = true
) {
    // 戦闘タグマップ（被害者UUID → タグ情報）
    private val combatTags = ConcurrentHashMap<UUID, CombatTag>()

    /** 先制攻撃の記録キー（攻撃者 → 被害者） */
    private data class AggressionKey(val aggressorUuid: UUID, val victimUuid: UUID)

    // 先制攻撃マップ（攻撃者→被害者 の組 → 最後に攻撃した時刻）
    // 反撃（被害者側の攻撃）はここには記録されない
    private val aggressions = ConcurrentHashMap<AggressionKey, Instant>()

    /**
     * プレイヤーへの直接ダメージを記録
     * @param victim ダメージを受けたプレイヤー
     * @param attacker ダメージを与えたプレイヤー
     * @param damage ダメージ量
     * @param hasKnockback ノックバックが発生したか
     */
    fun tagPlayer(victim: Player, attacker: Player, damage: Double, hasKnockback: Boolean) {
        // 自己ダメージは追跡しない
        if (victim.uniqueId == attacker.uniqueId) return

        combatTags[victim.uniqueId] = CombatTag(
            victimUuid = victim.uniqueId,
            attackerUuid = attacker.uniqueId,
            damage = damage,
            hasKnockback = hasKnockback
        )

        // 先制攻撃の記録
        recordAggression(aggressor = attacker.uniqueId, victim = victim.uniqueId)
    }

    /**
     * 先制攻撃を記録する（プレイヤーへの攻撃、またはプレイヤーのペットへの攻撃）
     * ペットへの攻撃は飼い主への攻撃とみなし、飼い主が攻撃者に反撃しても正当防衛になる
     * @param aggressor 攻撃した側
     * @param victim 攻撃された側（ペットの場合は飼い主）
     */
    fun recordAggression(aggressor: UUID, victim: UUID) {
        if (!selfDefenseEnabled || aggressor == victim) return
        if (isSelfDefense(defender = aggressor, aggressor = victim)) {
            // 反撃: 戦闘継続中とみなし、元の先制攻撃（被害者→攻撃者）の期限を延長する
            // 反撃自体は先制攻撃として記録しない
            // （灰が先に殴り、青が反撃した後に灰が殺す → 正当防衛にならないようにするため）
            aggressions[AggressionKey(victim, aggressor)] = Instant.now()
        } else {
            aggressions[AggressionKey(aggressor, victim)] = Instant.now()
        }
    }

    /**
     * 正当防衛かどうかを判定
     * defender が aggressor から有効期間内に先制攻撃を受けていれば true
     * @param defender 反撃する側（今回の攻撃者/殺害者）
     * @param aggressor 先に攻撃してきた側（今回の被害者）
     */
    fun isSelfDefense(defender: UUID, aggressor: UUID): Boolean {
        if (!selfDefenseEnabled) return false
        val lastAttack = aggressions[AggressionKey(aggressor, defender)] ?: return false
        return Duration.between(lastAttack, Instant.now()).seconds < selfDefenseDurationSeconds
    }

    /**
     * 指定プレイヤーが関わる先制攻撃記録をすべて削除
     * 死亡時に呼び出し、リスポーン後まで正当防衛が持ち越されないようにする
     */
    fun clearAggressions(playerUuid: UUID) {
        aggressions.keys.removeIf { it.aggressorUuid == playerUuid || it.victimUuid == playerUuid }
    }

    /**
     * 最後にダメージを与えたプレイヤーを検索
     * @param victimUuid 被害者のUUID
     * @return 攻撃者のUUID、見つからない場合はnull
     */
    fun findLastAttacker(victimUuid: UUID): UUID? {
        val tag = combatTags[victimUuid] ?: return null
        val now = Instant.now()

        return if (Duration.between(tag.taggedAt, now).seconds < tagDurationSeconds) {
            tag.attackerUuid
        } else {
            null
        }
    }

    /**
     * 最後の戦闘タグを取得
     * @param victimUuid 被害者のUUID
     * @return 戦闘タグ、見つからないか期限切れの場合はnull
     */
    fun getTag(victimUuid: UUID): CombatTag? {
        val tag = combatTags[victimUuid] ?: return null
        val now = Instant.now()

        return if (Duration.between(tag.taggedAt, now).seconds < tagDurationSeconds) {
            tag
        } else {
            null
        }
    }

    /**
     * 戦闘タグをクリア
     * @param victimUuid 被害者のUUID
     */
    fun clearTag(victimUuid: UUID) {
        combatTags.remove(victimUuid)
    }

    /**
     * 期限切れのタグを削除
     * 1秒ごとに呼び出されることを想定
     */
    fun cleanupExpiredTags() {
        val now = Instant.now()
        combatTags.entries.removeIf {
            Duration.between(it.value.taggedAt, now).seconds >= tagDurationSeconds
        }
        aggressions.entries.removeIf {
            Duration.between(it.value, now).seconds >= selfDefenseDurationSeconds
        }
    }

    /**
     * タグ保持期間（秒）
     */
    fun getTagDurationSeconds(): Long = tagDurationSeconds

    /**
     * 正当防衛の有効期間（秒）
     */
    fun getSelfDefenseDurationSeconds(): Long = selfDefenseDurationSeconds
}
