package com.hacklab.minecraft.notoriety.ownership

import org.bukkit.Location
import org.bukkit.block.DoubleChest
import org.bukkit.event.inventory.InventoryAction
import org.bukkit.event.inventory.InventoryClickEvent
import org.bukkit.inventory.BlockInventoryHolder
import org.bukkit.inventory.InventoryHolder

/**
 * コンテナの位置解決と「コンテナからアイテムが減る操作」の判定
 *
 * 窃盗判定の抜け道（ラージチェスト、数字キー、Q捨て、掴んだまま閉じる等）を塞ぐため、
 * 操作の種類を許可リストで列挙するのではなく「上段（コンテナ側）のアイテムが減る操作はすべて取り出し」とみなす。
 */
object ContainerAccess {

    /** ラージチェストの片側のスロット数 */
    private const val SINGLE_CHEST_SIZE = 27

    /**
     * 上段のアイテムを減らさない操作（＝預け入れ・何もしない）
     * これ以外の操作で、クリックした上段スロットにアイテムがあれば取り出しとみなす
     * Paper のバージョン差に備え、名前で比較する
     */
    private val NON_REMOVAL_ACTIONS = setOf(
        "NOTHING",
        "PLACE_ALL",
        "PLACE_SOME",
        "PLACE_ONE",
        "PLACE_ALL_INTO_BUNDLE",
        "PLACE_SOME_INTO_BUNDLE",
        "PLACE_FROM_BUNDLE"
    )

    /**
     * インベントリの保持者から、指定スロットが属するブロックの位置を解決する
     * - ラージチェスト: スロット番号で左右どちらの半分かを判定
     * - その他のブロックコンテナ: そのブロックの位置
     * - エンティティ（トロッコ・ロバ等）: null
     */
    fun resolveLocation(holder: InventoryHolder?, rawSlot: Int? = null): Location? = when (holder) {
        is DoubleChest -> {
            val side = if (rawSlot != null && rawSlot >= SINGLE_CHEST_SIZE) holder.rightSide else holder.leftSide
            (side as? BlockInventoryHolder)?.block?.location ?: holder.location
        }
        is BlockInventoryHolder -> holder.block.location
        else -> null
    }

    /**
     * インベントリの保持者を構成するすべてのブロック位置（ラージチェストは両側）
     */
    fun allLocations(holder: InventoryHolder?): List<Location> = when (holder) {
        is DoubleChest -> listOfNotNull(
            (holder.leftSide as? BlockInventoryHolder)?.block?.location,
            (holder.rightSide as? BlockInventoryHolder)?.block?.location
        )
        is BlockInventoryHolder -> listOf(holder.block.location)
        else -> emptyList()
    }

    /**
     * このクリックで上段（コンテナ側）からアイテムが取り出されるなら、そのスロット番号（rawSlot）を返す
     * 取り出しでなければ null
     */
    fun removedTopSlot(event: InventoryClickEvent): Int? {
        val top = event.view.topInventory

        // ダブルクリック（カーソルに同種アイテムを集める）は上段からも集める
        if (event.action == InventoryAction.COLLECT_TO_CURSOR) {
            val cursor = event.cursor
            if (cursor.type.isAir) return null
            for (slot in 0 until top.size) {
                val item = top.getItem(slot) ?: continue
                if (item.isSimilar(cursor)) return slot
            }
            return null
        }

        if (event.clickedInventory != top) return null
        val current = event.currentItem ?: return null
        if (current.type.isAir) return null
        if (event.action.name in NON_REMOVAL_ACTIONS) return null
        return event.rawSlot
    }
}
