package com.hacklab.minecraft.notoriety.core.player

import org.bukkit.Material
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SafeSpotTest {

    /** サーバーなしで使える固体判定（テストで使うブロックだけ） */
    private val solids = setOf(
        Material.STONE, Material.GRASS_BLOCK, Material.NETHERRACK, Material.BEDROCK, Material.MAGMA_BLOCK
    )
    private val SafeSpot = com.hacklab.minecraft.notoriety.core.player.SafeSpot { it in solids }

    /** y → Material の柱。指定のない高さは AIR */
    private fun column(vararg layers: Pair<IntRange, Material>) = BlockColumn { y ->
        layers.firstOrNull { y in it.first }?.second ?: Material.AIR
    }

    // 地表が y=90（y<=90 が石）の地形
    private val hill = column(-64..90 to Material.STONE)

    @Test
    fun `地中に埋まっていれば stuck`() {
        assertTrue(SafeSpot.isStuck(hill, 76))
    }

    @Test
    fun `地表に立っていれば stuck ではない`() {
        assertFalse(SafeSpot.isStuck(hill, 91))
    }

    @Test
    fun `空中や水中は stuck ではない（救済しない）`() {
        assertFalse(SafeSpot.isStuck(hill, 150))
        val sea = column(-64..40 to Material.STONE, 41..62 to Material.WATER)
        assertFalse(SafeSpot.isStuck(sea, 50))
    }

    @Test
    fun `ベリーの茂みの中は stuck ではない`() {
        val bush = column(-64..63 to Material.GRASS_BLOCK, 64..64 to Material.SWEET_BERRY_BUSH)
        assertFalse(SafeSpot.isStuck(bush, 64))
    }

    @Test
    fun `溶岩の中は stuck`() {
        val lava = column(-64..10 to Material.STONE, 11..12 to Material.LAVA)
        assertTrue(SafeSpot.isStuck(lava, 11))
    }

    @Test
    fun `埋まっていたら上へ探して地表に出る`() {
        assertEquals(91, SafeSpot.findSafeY(hill, 76, -64, 320))
    }

    @Test
    fun `洞窟の中に埋まっていたら最寄りの上の空間に出る`() {
        // y<=70 石, 71..72 空洞, 73..90 石 → 76 で埋まっていると、上の地表 91 に出る（上を優先）
        val cave = column(-64..70 to Material.STONE, 73..90 to Material.STONE)
        assertEquals(91, SafeSpot.findSafeY(cave, 76, -64, 320))
        // 上に出口がない（天井まで石）なら下の空洞に出る
        val sealed = column(-64..70 to Material.STONE, 73..318 to Material.STONE)
        assertEquals(71, SafeSpot.findSafeY(sealed, 76, -64, 320))
    }

    @Test
    fun `溶岩の上には出さない`() {
        // 地表の直上が溶岩溜まりなら、その上の安全な床を探す
        val c = column(-64..80 to Material.STONE, 81..81 to Material.LAVA, 82..85 to Material.STONE)
        assertEquals(86, SafeSpot.findSafeY(c, 70, -64, 320))
    }

    @Test
    fun `ネザーは天井の上に出さない`() {
        // 岩盤の天井 y=127、その下 y<=100 が地面
        val nether = column(-64..100 to Material.NETHERRACK, 127..127 to Material.BEDROCK)
        assertEquals(101, SafeSpot.findSafeY(nether, 90, 0, 256, searchUpOnly = true))
        // 天井下に空きがなければ null（天井の上には出さない）
        val full = column(0..126 to Material.NETHERRACK, 127..127 to Material.BEDROCK)
        assertNull(SafeSpot.findSafeY(full, 90, 0, 256, searchUpOnly = true))
    }
}
