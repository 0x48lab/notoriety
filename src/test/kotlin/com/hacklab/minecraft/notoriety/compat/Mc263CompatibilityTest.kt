package com.hacklab.minecraft.notoriety.compat

import com.hacklab.minecraft.notoriety.village.VillageBlocks
import org.bukkit.Material
import org.bukkit.configuration.file.YamlConfiguration
import org.bukkit.event.Event
import org.bukkit.event.EventHandler
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File
import java.io.InputStreamReader

/**
 * Minecraft 26.3（Paper 26.3）移行の回帰テスト
 *
 * コンパイルでは検出できない「実行時に初めて壊れる」箇所と、
 * 26.3 で追加されたブロックへの犯罪判定の対応漏れを検出する。
 */
class Mc263CompatibilityTest {

    // ========== イベントリスナーが 26.3 でも登録できるか ==========

    /** Bukkit の SimplePluginManager#getRegistrationClass と同じ規則で HandlerList を探す */
    private fun hasRegistrationClass(eventClass: Class<*>): Boolean {
        var clazz: Class<*>? = eventClass
        while (clazz != null && clazz != Event::class.java && Event::class.java.isAssignableFrom(clazz)) {
            if (clazz.declaredMethods.any { it.name == "getHandlerList" && it.parameterCount == 0 }) return true
            clazz = clazz.superclass
        }
        return false
    }

    @Test
    fun `すべての EventHandler のイベントに HandlerList がある`() {
        val root = File(javaClass.protectionDomain.codeSource.location.toURI())
            .resolve("../../../classes/kotlin/main").normalize()
        assertTrue(root.isDirectory, "main classes not found: $root")

        val problems = mutableListOf<String>()
        var handlerCount = 0
        root.walkTopDown().filter { it.extension == "class" }.forEach { file ->
            val className = file.relativeTo(root).path.removeSuffix(".class").replace(File.separatorChar, '.')
            val clazz = runCatching { Class.forName(className, false, javaClass.classLoader) }.getOrNull()
                ?: return@forEach
            val methods = runCatching { clazz.declaredMethods }.getOrElse {
                problems += "$className: メソッドを解決できない ($it)"
                return@forEach
            }
            methods.filter { it.isAnnotationPresent(EventHandler::class.java) }.forEach { method ->
                handlerCount++
                val eventType = method.parameterTypes.singleOrNull()
                when {
                    eventType == null || !Event::class.java.isAssignableFrom(eventType) ->
                        problems += "$className#${method.name}: 引数がイベントではない"
                    !hasRegistrationClass(eventType) ->
                        problems += "$className#${method.name}: ${eventType.name} に HandlerList がない"
                }
            }
        }
        assertTrue(handlerCount > 0, "EventHandler が1つも見つからない")
        assertTrue(problems.isEmpty(), problems.joinToString("\n"))
    }

    // ========== 設定 ==========

    @Test
    fun `config_yml が読み込める`() {
        val stream = javaClass.classLoader.getResourceAsStream("config.yml") ?: error("config.yml not found")
        val config = InputStreamReader(stream, Charsets.UTF_8).use { YamlConfiguration.loadConfiguration(it) }
        assertTrue(config.getKeys(false).isNotEmpty())
    }

    @Test
    fun `日英の言語ファイルのキーが一致する`() {
        fun keys(name: String): Set<String> {
            val stream = javaClass.classLoader.getResourceAsStream(name) ?: error("$name not found")
            return InputStreamReader(stream, Charsets.UTF_8).use { YamlConfiguration.loadConfiguration(it) }
                .getKeys(true)
        }
        val ja = keys("lang/ja.yml")
        val en = keys("lang/en.yml")
        assertTrue((ja - en).isEmpty() && (en - ja).isEmpty(), "ja のみ: ${ja - en} / en のみ: ${en - ja}")
    }

    // ========== 26.3 で追加されたコンテンツへの対応 ==========

    @Test
    fun `すべてのベッドが村の家具として扱われる（STRAW_BED を含む）`() {
        val beds = Material.entries.filter { !it.isLegacy && it.name.endsWith("_BED") }
        assertTrue(Material.STRAW_BED in beds)
        val missing = beds.filter { !VillageBlocks.isBed(it) || !VillageBlocks.isFurniture(it) }
        assertTrue(missing.isEmpty(), "家具として扱われない: $missing")
    }

    @Test
    fun `棚は全種類が 26_3 にも存在する（窃盗判定の対象）`() {
        val shelves = Material.entries.filter { !it.isLegacy && it.name.endsWith("_SHELF") }
        assertTrue(Material.POPLAR_SHELF in shelves, "POPLAR_SHELF が見つからない")
    }
}
