package com.hacklab.minecraft.notoriety.ownership

import com.hacklab.minecraft.notoriety.NotorietyService
import com.hacklab.minecraft.notoriety.core.toBlockLoc
import com.hacklab.minecraft.notoriety.crime.CrimeType
import com.hacklab.minecraft.notoriety.guild.service.GuildService
import com.hacklab.minecraft.notoriety.reputation.NameColor
import org.bukkit.GameMode
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.Tag
import org.bukkit.block.Block
import org.bukkit.block.ChiseledBookshelf
import org.bukkit.block.Container
import org.bukkit.block.Jukebox
import org.bukkit.block.Shelf
import org.bukkit.entity.AbstractHorse
import org.bukkit.entity.Player
import org.bukkit.entity.Tameable
import org.bukkit.event.Cancellable
import org.bukkit.event.Event
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.block.Action
import org.bukkit.event.block.BlockBreakEvent
import org.bukkit.event.block.BlockDamageEvent
import org.bukkit.event.block.BlockPlaceEvent
import org.bukkit.event.inventory.InventoryClickEvent
import org.bukkit.event.inventory.InventoryCloseEvent
import org.bukkit.event.inventory.InventoryMoveItemEvent
import org.bukkit.event.inventory.InventoryOpenEvent
import org.bukkit.event.player.PlayerInteractEvent
import org.bukkit.event.player.PlayerTakeLecternBookEvent
import org.bukkit.inventory.EquipmentSlot
import org.bukkit.plugin.java.JavaPlugin
import java.time.Instant
import java.util.UUID

class OwnershipListener(
    private val plugin: JavaPlugin,
    private val ownershipService: OwnershipService,
    private val guildService: GuildService,
    private val notorietyService: NotorietyService,
    private val getPlayerNameColor: (Player) -> NameColor?
) : Listener {

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onBlockPlace(event: BlockPlaceEvent) {
        val player = event.player

        // クリエイティブモードは所有権システムをスキップ
        if (player.gameMode == GameMode.CREATIVE) return

        val color = getPlayerNameColor(player) ?: return

        // 青プレイヤーのみ所有権を登録
        if (color == NameColor.BLUE) {
            ownershipService.registerOwnership(event.block.location, player.uniqueId)
        }

        // 保留犯罪のキャンセルチェック
        val location = event.block.location.toBlockLoc()
        ownershipService.cancelPendingCrime(location, player.uniqueId, event.block.type)
    }

    /**
     * コンテナを開いた時に警告を表示（ラージチェストは両側をチェック）
     */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onInventoryOpen(event: InventoryOpenEvent) {
        val player = event.player as? Player ?: return

        // クリエイティブモードはスキップ
        if (player.gameMode == GameMode.CREATIVE) return

        // NotorietyServiceで犯罪チェック（警告表示も含む）
        ContainerAccess.allLocations(event.inventory.holder)
            .firstOrNull { ownershipService.getOwner(it) != null }
            ?.let { notorietyService.checkContainerAccessCrime(player, it) }
    }

    /**
     * ブロックを壊し始めた時に警告を表示
     */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onBlockDamage(event: BlockDamageEvent) {
        val player = event.player

        // クリエイティブモードはスキップ
        if (player.gameMode == GameMode.CREATIVE) return

        val block = event.block
        val isContainer = block.state is Container

        // NotorietyServiceで犯罪チェック（警告表示も含む）
        notorietyService.checkBlockBreakCrime(player, block.location, isContainer)
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    fun onBlockBreak(event: BlockBreakEvent) {
        val player = event.player

        // クリエイティブモードは犯罪判定をスキップ
        if (player.gameMode == GameMode.CREATIVE) return

        val block = event.block
        val owner = ownershipService.getOwner(block.location) ?: return

        // 本人または信頼されたプレイヤーは許可（ギルドメンバー含む）
        if (ownershipService.canAccess(block.location, player.uniqueId, guildService)) {
            ownershipService.removeOwnership(block.location)
            return
        }

        // 犯罪モードOFFなら破壊を取り消して注意
        if (notorietyService.blockIfCrimePrevented(player, event)) return

        val isContainer = block.state is Container

        // コンテナは即時犯罪
        if (isContainer) {
            notorietyService.commitCrime(
                criminal = player.uniqueId,
                crimeType = CrimeType.DESTROY,
                alignmentPenalty = 5,
                victim = owner,
                location = block.location,
                detail = block.type.name
            )
        } else {
            // 保留犯罪として登録
            ownershipService.addPendingCrime(PendingCrime(
                location = block.location.toBlockLoc(),
                blockType = block.type,
                playerUuid = player.uniqueId,
                ownerUuid = owner,
                brokenAt = Instant.now(),
                alignmentPenalty = 5
            ))
        }
    }

    /**
     * コンテナ（ブロック・ラージチェスト・テイム済みの荷物持ち動物）からの取り出しを判定
     *
     * 上段（コンテナ側）のアイテムが減る操作はすべて取り出しとみなす:
     * Shift+クリック、掴む（そのまま閉じる・捨てる・ドラッグ含む）、数字キー/F、Q捨て、ダブルクリック収集、バンドル 等
     */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    fun onInventoryClick(event: InventoryClickEvent) {
        val player = event.whoClicked as? Player ?: return

        // クリエイティブモードは犯罪判定をスキップ
        if (player.gameMode == GameMode.CREATIVE) return

        val holder = event.view.topInventory.holder ?: return
        val slot = ContainerAccess.removedTopSlot(event) ?: return

        val (owner, location, containerKey) = when (holder) {
            // テイム済みのロバ・ラバ・ラマ・馬（鞍・荷物）
            is AbstractHorse -> {
                val tamer = (holder as Tameable).owner?.uniqueId ?: return
                Triple(tamer, holder.location, "entity:${holder.uniqueId}")
            }
            else -> {
                val loc = ContainerAccess.resolveLocation(holder, slot) ?: return
                val blockOwner = ownershipService.getOwner(loc) ?: return
                Triple(blockOwner, loc, "${loc.world.name}:${loc.blockX}:${loc.blockY}:${loc.blockZ}")
            }
        }

        handleTakeAttempt(player, owner, location, containerKey, event)
    }

    /**
     * ホッパー・ホッパー付きトロッコによる吸い出しを防止
     * 所有権のあるコンテナから、所有者（または所有者が信頼する人）のものではない入れ物へは移動させない
     */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    fun onInventoryMoveItem(event: InventoryMoveItemEvent) {
        val sourceOwners = ContainerAccess.allLocations(event.source.holder)
            .mapNotNull { ownershipService.getOwner(it) }
            .toSet()
        if (sourceOwners.isEmpty()) return

        // 移動先の所有者（エンティティ＝トロッコ等や所有者なしのブロックは null）
        val destinationOwner = ContainerAccess.allLocations(event.destination.holder)
            .firstNotNullOfOrNull { ownershipService.getOwner(it) }

        val allowed = destinationOwner != null && sourceOwners.all { sourceOwner ->
            sourceOwner == destinationOwner || guildService.isAccessAllowed(sourceOwner, destinationOwner)
        }
        if (!allowed) {
            event.isCancelled = true
        }
    }

    /**
     * 書見台から本を取る
     */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    fun onTakeLecternBook(event: PlayerTakeLecternBookEvent) {
        val player = event.player
        if (player.gameMode == GameMode.CREATIVE) return
        val location = event.lectern?.block?.location ?: return
        val owner = ownershipService.getOwner(location) ?: return
        handleTakeAttempt(player, owner, location, blockKey(location), event)
    }

    /**
     * ブロックを右クリックしてアイテムを取り出す（模様入りの本棚・ジュークボックス・植木鉢）
     */
    @EventHandler(priority = EventPriority.HIGH)
    fun onInteractTakeFromBlock(event: PlayerInteractEvent) {
        if (event.action != Action.RIGHT_CLICK_BLOCK) return
        if (event.hand != EquipmentSlot.HAND) return
        if (event.useInteractedBlock() == Event.Result.DENY) return
        val player = event.player
        if (player.gameMode == GameMode.CREATIVE) return
        if (player.isSneaking && !player.inventory.itemInMainHand.type.isAir) return // ブロック設置操作

        val block = event.clickedBlock ?: return
        if (!takesItemOnInteract(block, event)) return

        val owner = ownershipService.getOwner(block.location) ?: return
        handleTakeAttempt(player, owner, block.location, blockKey(block.location), event)
    }

    /**
     * 右クリックでブロックからアイテムが取り出されるか
     */
    private fun takesItemOnInteract(block: Block, event: PlayerInteractEvent): Boolean {
        val type = block.type
        return when {
            type == Material.CHISELED_BOOKSHELF -> {
                val shelf = block.state as? ChiseledBookshelf ?: return false
                val position = event.clickedPosition ?: return false
                val slot = shelf.getSlot(position)
                slot in 0 until shelf.inventory.size && shelf.inventory.getItem(slot)?.type?.isAir == false
            }
            type == Material.JUKEBOX -> (block.state as? Jukebox)?.hasRecord() == true
            // 棚（右クリックで手持ちと入れ替わる。どの段かは API で取れないため、中身があれば取り出しとみなす）
            block.state is Shelf -> (block.state as Shelf).inventory.contents.any { it != null && !it.type.isAir }
            Tag.FLOWER_POTS.isTagged(type) && type != Material.FLOWER_POT -> true
            else -> false
        }
    }

    /**
     * 他人の所有物からの取り出し試行を共通処理する
     * - 本人: 許可
     * - DISTRUST: 取り消し
     * - TRUST / ギルドメンバー: 許可（犯罪なし）
     * - 犯罪モードOFF: 取り消して注意
     * - それ以外: 窃盗（同一セッション内は1回）
     */
    private fun handleTakeAttempt(
        player: Player,
        owner: UUID,
        location: Location,
        containerKey: String,
        event: Cancellable
    ) {
        if (owner == player.uniqueId) return

        // DISTRUST（不信頼）の場合は取り出し不可
        if (!guildService.canTakeFromContainer(owner, player.uniqueId)) {
            event.isCancelled = true
            return
        }

        // TRUSTまたは同じギルドメンバーの場合は犯罪なし
        if (guildService.isAccessAllowed(owner, player.uniqueId)) return

        // 犯罪モードOFFなら取り出しを取り消して注意
        if (notorietyService.blockIfCrimePrevented(player, event)) return

        // セッション統合: 同一コンテナセッション内では1回の窃盗として扱う
        if (notorietyService.isTheftAlreadyCommittedInSession(player.uniqueId, containerKey)) return
        notorietyService.markTheftInSession(player.uniqueId, containerKey)

        // エスカレーションを考慮したペナルティ計算
        val penalty = notorietyService.calculateTheftPenalty(player.uniqueId, owner)

        // 窃盗として犯罪確定（犯罪者タイマーで灰に固定される）
        notorietyService.commitCrime(
            criminal = player.uniqueId,
            crimeType = CrimeType.THEFT,
            alignmentPenalty = penalty,
            victim = owner,
            location = location
        )
    }

    private fun blockKey(location: Location): String =
        "${location.world.name}:${location.blockX}:${location.blockY}:${location.blockZ}"

    /**
     * コンテナを閉じた時にセッションをクリア
     */
    @EventHandler(priority = EventPriority.MONITOR)
    fun onInventoryClose(event: InventoryCloseEvent) {
        val player = event.player as? Player ?: return
        val holder = event.inventory.holder ?: return
        val keys = when (holder) {
            is AbstractHorse -> listOf("entity:${holder.uniqueId}")
            else -> ContainerAccess.allLocations(holder).map { blockKey(it) }
        }
        keys.forEach { notorietyService.clearTheftSession(player.uniqueId, it) }
    }
}
