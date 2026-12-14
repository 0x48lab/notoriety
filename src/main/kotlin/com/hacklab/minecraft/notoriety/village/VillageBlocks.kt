package com.hacklab.minecraft.notoriety.village

import org.bukkit.Material

/**
 * 村の犯罪判定に使うブロック分類
 *
 * ベッドは名前で判定し、新しいバージョンで追加されたベッド（例: 26.3 の STRAW_BED）も自動で含める。
 */
internal object VillageBlocks {

    private val furniture = setOf(
        // 作業台・テーブル系
        Material.CRAFTING_TABLE, Material.CARTOGRAPHY_TABLE, Material.FLETCHING_TABLE,
        Material.SMITHING_TABLE, Material.LOOM, Material.STONECUTTER, Material.GRINDSTONE,
        // かまど系
        Material.FURNACE, Material.BLAST_FURNACE, Material.SMOKER,
        // その他家具
        Material.ANVIL, Material.CHIPPED_ANVIL, Material.DAMAGED_ANVIL,
        Material.BREWING_STAND, Material.ENCHANTING_TABLE, Material.LECTERN,
        Material.BELL, Material.CAMPFIRE, Material.SOUL_CAMPFIRE,
        Material.CAULDRON, Material.COMPOSTER, Material.BEEHIVE, Material.BEE_NEST
    )

    fun isBed(material: Material): Boolean = material.name.endsWith("_BED")

    fun isFurniture(material: Material): Boolean = isBed(material) || material in furniture
}
