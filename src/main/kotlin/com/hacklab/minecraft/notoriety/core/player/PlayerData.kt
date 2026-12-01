package com.hacklab.minecraft.notoriety.core.player

import com.hacklab.minecraft.notoriety.reputation.NameColor
import java.time.Instant
import java.util.*

data class PlayerData(
    val uuid: UUID,
    var alignment: Int = 0,      // -1000〜+1000（善悪軸）
    var pkCount: Int = 0,        // 殺人回数
    var fame: Int = 0,           // 名声
    var playTimeMinutes: Long = 0,
    var lastSeen: Instant = Instant.now(),
    var locale: String? = null,  // プレイヤーの言語設定（null=サーバーデフォルト）
    // アチーブメント用統計カウンター
    var redKills: Int = 0,           // 赤プレイヤー討伐回数
    var tradeCount: Int = 0,         // 村人取引回数
    var golemKills: Int = 0,         // ゴーレム討伐回数
    var totalBountyEarned: Long = 0, // 懸賞金累計獲得額
    // 犯罪者タイマー残り秒数（窃盗・のぞき見・所有物破壊で設定。オンライン中のみ減少）
    // 残っている間は Alignment に関係なく灰になる
    var criminalSecondsRemaining: Int = 0,
    // 犯罪モード（UOの犯罪行為トグル相当）。false=犯罪防止（犯罪行為は取り消される）、true=犯罪を許可（ペナルティあり）
    var crimeModeEnabled: Boolean = false
) {
    fun getNameColor(): NameColor = when {
        pkCount >= 1 -> NameColor.RED
        alignment < 0 || criminalSecondsRemaining > 0 -> NameColor.GRAY
        else -> NameColor.BLUE
    }

    /** 犯罪者タイマーが動いているか */
    fun isCriminalFlagged(): Boolean = criminalSecondsRemaining > 0

    /**
     * 犯罪者タイマーを設定する（既存の残り時間より長い場合のみ上書き＝延長）
     */
    fun markCriminal(durationSeconds: Int) {
        criminalSecondsRemaining = maxOf(criminalSecondsRemaining, durationSeconds)
    }

    /**
     * 犯罪者タイマーを進める（オンライン中のみ呼ぶ）
     */
    fun tickCriminalTimer(elapsedSeconds: Int) {
        if (criminalSecondsRemaining > 0) {
            criminalSecondsRemaining = (criminalSecondsRemaining - elapsedSeconds).coerceAtLeast(0)
        }
    }

    /**
     * Alignmentを増減する
     * 善行で+、悪行で-
     */
    fun addAlignment(amount: Int) {
        alignment = (alignment + amount).coerceIn(-1000, 1000)
    }

    /**
     * 時間経過による回復処理
     * Alignmentは0に向かって回復する
     * 赤プレイヤーはAlignmentが0以上になるとPKCount -1、Alignment -1000にリセット
     * @return 状態が変化したかどうか
     */
    fun decayAlignment(
        amount: Int,
        redAmount: Int = amount,
        postRedAlignment: Int = -1000
    ): Boolean {
        if (pkCount >= 1) {
            // 赤プレイヤーの場合: 0に向かって回復（赤専用の回復速度）
            if (alignment < 0) {
                alignment = (alignment + redAmount).coerceAtMost(0)
            }
            if (alignment >= 0) {
                pkCount--
                // PKCount減少後は灰色期間を経る必要がある（PKCount>=1が残る場合は次の赤期間の起点）
                alignment = if (pkCount >= 1) -1000 else postRedAlignment.coerceIn(-1000, -1)
                return true // 状態変化あり
            }
        } else if (alignment < 0) {
            // 灰プレイヤーの場合: 0に向かって回復
            val oldAlignment = alignment
            alignment = (alignment + amount).coerceAtMost(0)
            if (oldAlignment < 0 && alignment >= 0) {
                return true // 灰→青の変化
            }
        }
        // 青プレイヤーはalignmentが正の場合も0に向かって減少
        else if (alignment > 0) {
            alignment = (alignment - amount).coerceAtLeast(0)
        }
        return false
    }

    fun addFame(amount: Int) {
        fame = (fame + amount).coerceIn(0, 1000)
    }

    fun resetAlignment() {
        alignment = 0
    }

    // アチーブメント統計カウンター操作メソッド
    fun incrementRedKills(): Int = ++redKills
    fun incrementTradeCount(): Int = ++tradeCount
    fun incrementGolemKills(): Int = ++golemKills
    fun addBountyEarned(amount: Long) { totalBountyEarned += amount }
}
