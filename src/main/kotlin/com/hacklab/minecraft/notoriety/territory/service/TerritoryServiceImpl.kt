package com.hacklab.minecraft.notoriety.territory.service

import com.hacklab.minecraft.notoriety.core.config.ConfigManager
import com.hacklab.minecraft.notoriety.guild.service.GuildService
import com.hacklab.minecraft.notoriety.territory.beacon.BeaconManager
import com.hacklab.minecraft.notoriety.territory.cache.TerritoryCache
import com.hacklab.minecraft.notoriety.territory.model.GuildTerritory
import com.hacklab.minecraft.notoriety.territory.model.TerritoryChunk
import com.hacklab.minecraft.notoriety.territory.model.TerritorySigil
import com.hacklab.minecraft.notoriety.territory.repository.SigilRepository
import com.hacklab.minecraft.notoriety.territory.repository.TerritoryRepository
import org.bukkit.Bukkit
import org.bukkit.Location
import org.bukkit.plugin.java.JavaPlugin
import java.util.UUID

/**
 * 領地サービスの実装
 */
class TerritoryServiceImpl(
    private val plugin: JavaPlugin,
    private val repository: TerritoryRepository,
    private val sigilRepository: SigilRepository,
    private val guildService: GuildService,
    private val beaconManager: BeaconManager,
    private val configManager: ConfigManager
) : TerritoryService {

    private val cache = TerritoryCache()
    private val migrationService by lazy {
        TerritoryMigrationService(
            repository = repository,
            sigilRepository = sigilRepository,
            beaconManager = beaconManager,
            cache = cache,
            logger = plugin.logger
        )
    }

    companion object {
        /** 領地確保に必要な最小メンバー数（新方式: 不要、1人でも可能） */
        const val MIN_MEMBERS_FOR_TERRITORY = 1

        /** 新方式: 1 + floor(memberCount / 3) の除数 */
        const val MEMBERS_PER_CHUNK_DIVISOR = 3

        /** 旧方式: 1チャンクあたりの必要メンバー数（後方互換用） */
        @Deprecated("Use MEMBERS_PER_CHUNK_DIVISOR instead")
        const val MEMBERS_PER_CHUNK = 5
    }

    init {
        // 起動時にキャッシュを読み込み
        reloadCache()
        // マイグレーションは無効化 - 新規作成のみサポート
        // runMigration()
    }

    /**
     * 既存領地のシギルマイグレーションを実行
     *
     * @deprecated マイグレーション機能は無効化されています。新規作成のみサポートします。
     */
    @Suppress("unused")
    private fun runMigration() {
        val result = migrationService.migrateExistingTerritories()
        if (result.territories > 0) {
            plugin.logger.info("Migrated ${result.territories} territories with ${result.sigils} sigils and ${result.chunks} chunks")
        }
    }

    /**
     * キャッシュを取得（SigilServiceと共有するため）
     */
    fun getCache(): TerritoryCache = cache

    // === 領地管理 ===

    override fun claimTerritory(guildId: Long, location: Location, requester: UUID?, sigilName: String?): ClaimResult {
        // ギルド存在チェック
        val guild = guildService.getGuild(guildId) ?: return ClaimResult.GuildNotFound

        // 権限チェック（ギルドマスターのみ、requesterがnullの場合はスキップ=管理者モード）
        if (requester != null && guild.masterUuid != requester) return ClaimResult.NotGuildMaster

        // メンバー数チェック
        val memberCount = guildService.getMemberCount(guildId)
        if (memberCount < MIN_MEMBERS_FOR_TERRITORY) return ClaimResult.NotEnoughMembers

        // 政府ギルドでなければチャンク上限チェック
        if (!guild.isGovernment) {
            val maxByConfig = configManager.territoryMaxChunks
            val maxByMembers = calculateAllowedChunks(memberCount)
            val currentChunks = getTerritory(guildId)?.chunkCount ?: 0

            if (currentChunks >= maxByConfig) return ClaimResult.MaxChunksReached
            if (currentChunks >= maxByMembers) return ClaimResult.MemberChunkLimitReached
        }

        // チャンク座標計算（Minecraft native chunk coords）
        val worldName = location.world?.name ?: return ClaimResult.GuildNotFound
        val (chunkX, chunkZ) = TerritoryChunk.fromBlockCoords(location.blockX, location.blockZ)

        // 他ギルドとの重複チェック
        val overlappingGuildId = repository.findOverlappingGuildId(worldName, chunkX, chunkZ, guildId)
        if (overlappingGuildId != null) {
            val otherGuild = guildService.getGuild(overlappingGuildId)
            return ClaimResult.OverlapOtherGuild(otherGuild?.name ?: "Unknown")
        }

        // 領地作成/取得
        var territory = getTerritory(guildId)
        val territoryId: Long
        val isFirstChunk: Boolean
        if (territory == null) {
            territoryId = repository.createTerritory(guildId)
            territory = GuildTerritory(id = territoryId, guildId = guildId)
            cache.addTerritory(territory)
            isFirstChunk = true
        } else {
            territoryId = territory.id
            isFirstChunk = territory.chunkCount == 0

            // 同じチャンクを既に持っているかチェック
            if (territory.getChunkByCoords(worldName, chunkX, chunkZ) != null) {
                return ClaimResult.AlreadyClaimed
            }
        }

        // 隣接チャンクとシギルの判定
        val adjacentChunks = findAdjacentChunks(guildId, worldName, chunkX, chunkZ)
        val adjacentSigilIds = territory.getAdjacentSigilIds(worldName, chunkX, chunkZ)
        val isEnclave = adjacentChunks.isEmpty() && !isFirstChunk

        // シギル処理
        var sigil: TerritorySigil? = null
        var isNewSigil = false
        var mergedSigilIds = emptyList<Long>()
        var assignedSigilId: Long? = null

        when {
            // 初回チャンク or 飛び地 → 新規シギル作成
            isFirstChunk || isEnclave -> {
                // シギル名バリデーション
                if (sigilName != null && !TerritorySigil.isValidName(sigilName)) {
                    return ClaimResult.InvalidSigilName("名前は32文字以内で、英数字・ひらがな・カタカナ・漢字のみ使用可能です")
                }
                if (sigilName != null && sigilRepository.existsByName(territoryId, sigilName)) {
                    return ClaimResult.SigilNameAlreadyExists(sigilName)
                }

                val actualName = sigilName ?: TerritorySigil.generateDefaultName(territory.sigilCount)
                val newSigil = TerritorySigil(
                    territoryId = territoryId,
                    name = actualName,
                    worldName = worldName,
                    x = location.x,
                    y = location.y,
                    z = location.z
                )
                val sigilId = sigilRepository.create(newSigil)
                sigil = newSigil.copy(id = sigilId)
                assignedSigilId = sigilId
                isNewSigil = true

                // ビーコン設置
                beaconManager.placeBeacon(location)

                cache.addSigil(sigil, guildId)
                plugin.logger.info("New sigil created: '${sigil.name}' for guild ${guild.name}")
            }

            // 複数グループを接続 → マージ
            adjacentSigilIds.size > 1 -> {
                val targetSigilId = mergeGroups(guildId, adjacentSigilIds)
                assignedSigilId = targetSigilId
                mergedSigilIds = adjacentSigilIds.filter { it != targetSigilId }
                sigil = targetSigilId?.let { cache.getSigilById(it) }
                plugin.logger.info("Groups merged: ${adjacentSigilIds.size} groups -> 1 for guild ${guild.name}")
            }

            // 隣接チャンクあり → 既存シギルに追加
            adjacentSigilIds.size == 1 -> {
                assignedSigilId = adjacentSigilIds.first()
                sigil = cache.getSigilById(assignedSigilId)
            }
        }

        // チャンク追加
        val newChunk = TerritoryChunk(
            territoryId = territoryId,
            worldName = worldName,
            chunkX = chunkX,
            chunkZ = chunkZ,
            sigilId = assignedSigilId,
            addOrder = territory.getNextAddOrder()
        )
        val chunkId = repository.addChunk(newChunk)
        val savedChunk = newChunk.copy(id = chunkId)

        // キャッシュ更新
        cache.addChunk(savedChunk, guildId)

        val totalChunks = territory.chunkCount + 1
        plugin.logger.info("Territory claimed: Guild ${guild.name} (ID: $guildId) claimed chunk ($chunkX, $chunkZ) in $worldName. Total: $totalChunks chunks")

        return ClaimResult.Success(savedChunk, sigil, isNewSigil, mergedSigilIds)
    }

    // === 隣接・飛び地判定 ===

    override fun findAdjacentChunks(guildId: Long, worldName: String, chunkX: Int, chunkZ: Int): List<TerritoryChunk> {
        val territory = getTerritory(guildId) ?: return emptyList()
        return territory.findAdjacentChunks(worldName, chunkX, chunkZ)
    }

    override fun isEnclave(guildId: Long, worldName: String, chunkX: Int, chunkZ: Int): Boolean {
        val territory = getTerritory(guildId) ?: return true  // 領地なし = 最初のチャンク
        if (territory.chunkCount == 0) return false  // 最初のチャンクは飛び地ではない
        return findAdjacentChunks(guildId, worldName, chunkX, chunkZ).isEmpty()
    }

    override fun mergeGroups(guildId: Long, adjacentSigilIds: Set<Long>): Long? {
        if (adjacentSigilIds.isEmpty()) return null
        if (adjacentSigilIds.size == 1) return adjacentSigilIds.first()

        val territory = getTerritory(guildId) ?: return null

        // 最も古いシギル（最初に作成されたもの）を残す
        val targetSigilId = adjacentSigilIds.minByOrNull { sigilId ->
            territory.getSigilById(sigilId)?.createdAt?.toEpochMilli() ?: Long.MAX_VALUE
        } ?: return null

        // 他のシギルのチャンクを対象シギルに移行
        for (oldSigilId in adjacentSigilIds) {
            if (oldSigilId == targetSigilId) continue

            // DBでチャンクのシギルIDを更新
            repository.updateChunksSigilId(oldSigilId, targetSigilId)

            // 古いシギルのビーコンを削除
            val oldSigil = cache.getSigilById(oldSigilId)
            oldSigil?.location?.let { beaconManager.removeBeacon(it) }

            // 古いシギルを削除
            sigilRepository.delete(oldSigilId)
            cache.removeSigil(oldSigilId, guildId)

            // キャッシュのチャンクも更新
            territory.chunks.filter { it.sigilId == oldSigilId }.forEach { chunk ->
                cache.updateChunkSigilId(chunk.id, targetSigilId, guildId)
            }
        }

        return targetSigilId
    }

    override fun releaseAllTerritory(guildId: Long, requester: UUID?): ReleaseResult {
        val guild = guildService.getGuild(guildId) ?: return ReleaseResult.GuildNotFound

        // 権限チェック（requesterがnullの場合はスキップ=管理者モード）
        if (requester != null && guild.masterUuid != requester) return ReleaseResult.NotGuildMaster

        val territory = getTerritory(guildId) ?: return ReleaseResult.NoTerritory

        val chunkCount = territory.chunkCount
        val sigilCount = territory.sigilCount

        // シギルのビーコンを削除
        territory.sigils.forEach { sigil ->
            sigil.location?.let { beaconManager.removeBeacon(it) }
        }

        // シギルをDBから削除
        sigilRepository.deleteByTerritory(territory.id)

        // 領地（チャンク含む）をDB削除
        repository.deleteTerritory(guildId)

        // キャッシュ更新
        cache.removeTerritory(guildId)

        plugin.logger.info("Territory released: Guild ${guild.name} (ID: $guildId) released all territory ($chunkCount chunks, $sigilCount sigils)")

        return ReleaseResult.Success(chunkCount)
    }

    override fun releaseChunk(guildId: Long, chunkNumber: Int, requester: UUID?): ReleaseResult {
        val guild = guildService.getGuild(guildId) ?: return ReleaseResult.GuildNotFound

        // 権限チェック（requesterがnullの場合はスキップ=管理者モード）
        if (requester != null && guild.masterUuid != requester) return ReleaseResult.NotGuildMaster

        val territory = getTerritory(guildId) ?: return ReleaseResult.NoTerritory

        // 指定番号のチャンクを検索
        val chunk = territory.chunks.find { it.addOrder == chunkNumber }
            ?: return ReleaseResult.ChunkNotFound(chunkNumber)

        // チャンクに紐づいたシギルを確認
        val sigilId = chunk.sigilId
        val sigil = sigilId?.let { territory.getSigilById(it) }

        // シギルがこのチャンク内にあるかチェック（シギル＝アンカー）
        val chunkContainsSigil = sigil != null && isChunkContainsSigil(chunk, sigil)

        if (chunkContainsSigil && sigil != null) {
            // シギルのあるチャンクを解放 → グループ全体を解放
            val chunksInGroup = territory.chunks.filter { it.sigilId == sigilId }
            val releasedCount = chunksInGroup.size

            // シギルのビーコンを削除
            sigil.location?.let { beaconManager.removeBeacon(it) }
            // シギルをDB削除
            sigilRepository.delete(sigil.id)
            // キャッシュからシギル削除
            cache.removeSigil(sigil.id, guildId)

            // グループ内の全チャンクを削除
            chunksInGroup.forEach { groupChunk ->
                repository.deleteChunk(groupChunk.id)
                cache.removeChunk(groupChunk, guildId)
            }

            // 全チャンク削除なら領地自体を削除
            if (territory.chunkCount <= releasedCount) {
                sigilRepository.deleteByTerritory(territory.id)
                repository.deleteTerritory(guildId)
                cache.removeTerritory(guildId)
            }

            plugin.logger.info("Territory sigil group released: Guild ${guild.name} (ID: $guildId) released sigil '${sigil.name}' with $releasedCount chunks")

            return ReleaseResult.Success(releasedCount)
        } else {
            // シギルのないチャンクを解放
            // まずそのチャンクを削除
            repository.deleteChunk(chunk.id)
            cache.removeChunk(chunk, guildId)

            // 同じシギルグループ内で分断チェック → シギルから到達不能なチャンクも連鎖削除
            val orphanedChunks = if (sigilId != null && sigil != null) {
                findOrphanedChunks(territory, sigilId, sigil)
            } else {
                emptyList()
            }

            // 孤立チャンクを削除
            orphanedChunks.forEach { orphan ->
                repository.deleteChunk(orphan.id)
                cache.removeChunk(orphan, guildId)
            }

            val totalReleased = 1 + orphanedChunks.size

            // シギルに属するチャンクが0になったらシギルも削除
            if (sigilId != null && sigil != null) {
                val remainingInGroup = territory.chunks.count { it.sigilId == sigilId }
                if (remainingInGroup == 0) {
                    sigil.location?.let { beaconManager.removeBeacon(it) }
                    sigilRepository.delete(sigil.id)
                    cache.removeSigil(sigil.id, guildId)
                }
            }

            // 全チャンク削除なら領地自体を削除
            if (territory.chunkCount == 0) {
                sigilRepository.deleteByTerritory(territory.id)
                repository.deleteTerritory(guildId)
                cache.removeTerritory(guildId)
            }

            if (orphanedChunks.isNotEmpty()) {
                plugin.logger.info("Territory chunk released: Guild ${guild.name} (ID: $guildId) released chunk #$chunkNumber + ${orphanedChunks.size} orphaned chunks")
            } else {
                plugin.logger.info("Territory chunk released: Guild ${guild.name} (ID: $guildId) released chunk #$chunkNumber")
            }

            return ReleaseResult.Success(totalReleased)
        }
    }

    /**
     * シギルから到達不能な孤立チャンクを検出する
     *
     * 同じシギルグループ内のチャンクに対してBFSを行い、
     * シギルのあるチャンクから隣接関係で到達できないチャンクを返す。
     * 他のシギルグループのチャンクには影響しない。
     */
    private fun findOrphanedChunks(
        territory: GuildTerritory,
        sigilId: Long,
        sigil: TerritorySigil
    ): List<TerritoryChunk> {
        // このシギルグループのチャンクだけ対象
        val groupChunks = territory.chunks.filter { it.sigilId == sigilId }
        if (groupChunks.isEmpty()) return emptyList()

        // シギルが存在するチャンクを特定
        val sigilChunk = groupChunks.find { isChunkContainsSigil(it, sigil) }
            ?: return groupChunks  // シギルチャンクが見つからない → 全部孤立

        // BFS: シギルチャンクから到達可能なチャンクを探索
        val reachable = mutableSetOf<Long>()
        val queue = ArrayDeque<TerritoryChunk>()
        queue.add(sigilChunk)
        reachable.add(sigilChunk.id)

        while (queue.isNotEmpty()) {
            val current = queue.removeFirst()
            for (neighbor in groupChunks) {
                if (neighbor.id !in reachable && current.isAdjacentTo(neighbor)) {
                    reachable.add(neighbor.id)
                    queue.add(neighbor)
                }
            }
        }

        // 到達不能なチャンク = 孤立チャンク
        return groupChunks.filter { it.id !in reachable }
    }

    /**
     * チャンクがシギル（ビーコン）を含んでいるかチェック
     */
    private fun isChunkContainsSigil(chunk: TerritoryChunk, sigil: TerritorySigil): Boolean {
        val sigilChunkX = sigil.x.toInt() shr 4
        val sigilChunkZ = sigil.z.toInt() shr 4
        return chunk.worldName == sigil.worldName &&
               chunk.chunkX == sigilChunkX &&
               chunk.chunkZ == sigilChunkZ
    }

    override fun shrinkTerritoryTo(guildId: Long, targetChunkCount: Int) {
        val territory = getTerritory(guildId) ?: return
        if (territory.chunkCount <= targetChunkCount) return

        val fromCount = territory.chunkCount
        val removeCount = territory.chunkCount - targetChunkCount

        // シギルを含むチャンクを特定
        val sigilChunks = territory.chunks.filter { chunk ->
            val sigil = chunk.sigilId?.let { territory.getSigilById(it) }
            sigil != null && isChunkContainsSigil(chunk, sigil)
        }.toSet()

        // LIFO順で削除（add_orderが大きい順）、シギルチャンクは後回し
        val nonSigilChunks = territory.getChunksByAddOrderDesc()
            .filter { it !in sigilChunks }
        val sigilChunksSorted = territory.getChunksByAddOrderDesc()
            .filter { it in sigilChunks }

        // 非シギルチャンクを優先して削除、足りなければシギルチャンクも削除
        val chunksToRemove = (nonSigilChunks + sigilChunksSorted).take(removeCount)

        // 削除されるチャンクに紐づくシギルIDを記録
        val affectedSigilIds = chunksToRemove.mapNotNull { it.sigilId }.toSet()

        // シギルチャンクが削除される場合、そのグループ全体を削除対象に追加
        val sigilChunksBeingRemoved = chunksToRemove.filter { it in sigilChunks }
        val additionalChunksToRemove = mutableListOf<TerritoryChunk>()
        for (sigilChunk in sigilChunksBeingRemoved) {
            val sigilId = sigilChunk.sigilId ?: continue
            // このシギルグループの他のチャンクも削除対象に追加
            val groupChunks = territory.chunks.filter {
                it.sigilId == sigilId && it !in chunksToRemove && it !in additionalChunksToRemove
            }
            additionalChunksToRemove.addAll(groupChunks)
        }

        val allChunksToRemove = chunksToRemove + additionalChunksToRemove

        allChunksToRemove.forEach { chunk ->
            // DB削除
            repository.deleteChunk(chunk.id)
            // キャッシュ更新
            cache.removeChunk(chunk, guildId)
        }

        // 全チャンク削除なら領地自体を削除
        val remainingChunks = territory.chunkCount - allChunksToRemove.size
        if (remainingChunks <= 0) {
            // 全シギルのビーコンを削除
            territory.sigils.forEach { sigil ->
                sigil.location?.let { beaconManager.removeBeacon(it) }
            }
            // シギル削除
            sigilRepository.deleteByTerritory(territory.id)
            // 領地削除
            repository.deleteTerritory(guildId)
            cache.removeTerritory(guildId)
        } else {
            // シギルのクリーンアップ - チャンクがなくなったシギルを削除
            val allAffectedSigilIds = allChunksToRemove.mapNotNull { it.sigilId }.toSet()
            cleanupEmptySigils(guildId, allAffectedSigilIds)
        }

        plugin.logger.info("Territory shrunk: Guild ID $guildId shrunk from $fromCount to $remainingChunks chunks (removed ${allChunksToRemove.size} chunks)")
    }

    /**
     * チャンクがなくなったシギルを削除
     */
    private fun cleanupEmptySigils(guildId: Long, affectedSigilIds: Set<Long>) {
        val territory = getTerritory(guildId) ?: return

        for (sigilId in affectedSigilIds) {
            val chunksForSigil = territory.getChunksForSigil(sigilId)
            if (chunksForSigil.isEmpty()) {
                val sigil = cache.getSigilById(sigilId) ?: continue
                // ビーコン削除
                sigil.location?.let { beaconManager.removeBeacon(it) }
                // DB削除
                sigilRepository.delete(sigilId)
                // キャッシュ削除
                cache.removeSigil(sigilId, guildId)
                plugin.logger.info("Sigil '${sigil.name}' deleted (no remaining chunks)")
            }
        }
    }

    // === 領地取得 ===

    override fun getTerritory(guildId: Long): GuildTerritory? {
        return cache.getTerritoryByGuild(guildId)
    }

    override fun getChunkAt(location: Location): TerritoryChunk? {
        val worldName = location.world?.name ?: return null
        return cache.findChunkAt(worldName, location.blockX, location.blockZ)?.first
    }

    override fun getTerritoryAt(location: Location): GuildTerritory? {
        val worldName = location.world?.name ?: return null
        return cache.findTerritoryAt(worldName, location.blockX, location.blockZ)
    }

    override fun getAllTerritories(): List<GuildTerritory> {
        return cache.getAllTerritories()
    }

    // === 判定 ===

    override fun isInTerritory(location: Location): Boolean {
        return getTerritoryAt(location) != null
    }

    override fun isInGuildTerritory(location: Location, guildId: Long): Boolean {
        val territory = getTerritoryAt(location) ?: return false
        return territory.guildId == guildId
    }

    override fun canAccessAt(location: Location, playerUuid: UUID): Boolean {
        val territory = getTerritoryAt(location) ?: return true  // 領地外は自由

        // いずれかの所属ギルドの領地であればアクセス許可（二重所属対応）
        val playerGuilds = guildService.getPlayerGuilds(playerUuid)
        return playerGuilds.any { it.id == territory.guildId }
    }

    // === 計算 ===

    /**
     * メンバー数から許可されるチャンク数を計算
     * 新方式: 1 + floor(memberCount / 3)
     */
    override fun calculateAllowedChunks(memberCount: Int): Int {
        if (memberCount < MIN_MEMBERS_FOR_TERRITORY) return 0
        // 新方式: 1 + floor(memberCount / 3)
        val calculatedMax = 1 + (memberCount / MEMBERS_PER_CHUNK_DIVISOR)
        return minOf(calculatedMax, configManager.territoryMaxChunks)
    }

    override fun canClaimMoreChunks(guildId: Long): Boolean {
        // 政府ギルドは無制限
        val guild = guildService.getGuild(guildId)
        if (guild?.isGovernment == true) return true

        val territory = getTerritory(guildId)
        val currentChunks = territory?.chunkCount ?: 0

        val memberCount = guildService.getMemberCount(guildId)
        val maxByMembers = calculateAllowedChunks(memberCount)
        val maxByConfig = configManager.territoryMaxChunks

        return currentChunks < maxByMembers && currentChunks < maxByConfig
    }

    // === キャッシュ管理 ===

    override fun reloadCache() {
        val territories = repository.getAllTerritories()
        cache.reload(territories)
        plugin.logger.info("Loaded ${territories.size} territories into cache")
    }

    // === 領地設定 ===

    override fun setMobSpawnEnabled(guildId: Long, enabled: Boolean): Boolean {
        val territory = getTerritory(guildId) ?: return false

        // 全シギルに一括適用
        for (sigil in territory.sigils) {
            sigilRepository.updateMobSpawnEnabled(sigil.id, enabled)
            sigil.mobSpawnEnabled = enabled
        }

        // GuildTerritory のフラグも同期（territory info 等の互換性維持）
        repository.updateMobSpawnEnabled(territory.id, enabled)
        territory.mobSpawnEnabled = enabled

        plugin.logger.info("Territory mob spawn setting changed (all sigils): Guild ID $guildId -> $enabled")
        return true
    }

    override fun setSigilMobSpawnEnabled(sigilId: Long, enabled: Boolean): Boolean {
        val sigil = cache.getSigilById(sigilId) ?: return false

        // DB更新
        sigilRepository.updateMobSpawnEnabled(sigilId, enabled)

        // キャッシュ更新
        sigil.mobSpawnEnabled = enabled

        plugin.logger.info("Sigil mob spawn setting changed: Sigil ID $sigilId (${sigil.name}) -> $enabled")
        return true
    }

    override fun isMobSpawnAllowed(location: Location): Boolean {
        val worldName = location.world?.name ?: return true
        val chunkResult = cache.findChunkAt(worldName, location.blockX, location.blockZ) ?: return true
        val (chunk, guildId) = chunkResult

        // チャンクが所属するシギルの設定を見る
        val sigilId = chunk.sigilId
        if (sigilId != null) {
            val sigil = cache.getSigilById(sigilId)
            if (sigil != null) {
                return sigil.mobSpawnEnabled
            }
        }

        // シギルに紐づいていないチャンクはギルド全体の設定にフォールバック
        val territory = cache.getTerritoryByGuild(guildId)
        return territory?.mobSpawnEnabled ?: true
    }

    // === ビーコン検証・修復 ===

    /**
     * 全シギルのビーコンを検証し、欠損があれば修復
     * サーバー起動時に1回だけ呼び出す
     * @return 修復したビーコン数
     */
    fun verifyAndRepairAllBeacons(): Int {
        var repairedCount = 0
        val territories = cache.getAllTerritories()

        for (territory in territories) {
            for (sigil in territory.sigils) {
                val location = sigil.location ?: continue
                if (beaconManager.repairBeaconIfMissing(location)) {
                    repairedCount++
                    val guildName = guildService.getGuild(territory.guildId)?.name ?: "Unknown"
                    plugin.logger.info("Repaired missing beacon for sigil '${sigil.name}' of guild $guildName at ${location.world?.name}(${location.blockX}, ${location.blockY}, ${location.blockZ})")
                }
            }
        }

        if (repairedCount > 0) {
            plugin.logger.info("Beacon verification complete: $repairedCount beacons repaired")
        }

        return repairedCount
    }

    /**
     * 指定チャンク内のシギルビーコンを検証・修復
     * ChunkLoadEvent時に呼び出す
     * @param worldName ワールド名
     * @param chunkX チャンクX座標
     * @param chunkZ チャンクZ座標
     * @return 修復したビーコン数
     */
    fun verifyBeaconsInChunk(worldName: String, chunkX: Int, chunkZ: Int): Int {
        var repairedCount = 0

        // このチャンク内にあるシギルを検索
        for (territory in cache.getAllTerritories()) {
            for (sigil in territory.sigils) {
                // シギルがこのチャンク内にあるか確認
                val sigilChunkX = sigil.x.toInt() shr 4
                val sigilChunkZ = sigil.z.toInt() shr 4

                if (sigil.worldName == worldName && sigilChunkX == chunkX && sigilChunkZ == chunkZ) {
                    val location = sigil.location ?: continue
                    if (beaconManager.repairBeaconIfMissing(location)) {
                        repairedCount++
                        val guildName = guildService.getGuild(territory.guildId)?.name ?: "Unknown"
                        plugin.logger.info("Repaired missing beacon for sigil '${sigil.name}' of guild $guildName on chunk load")
                    }
                }
            }
        }

        return repairedCount
    }

    /**
     * 起動時のビーコン検証をスケジュール
     * ワールドロード後に実行するため遅延させる
     */
    fun scheduleStartupBeaconVerification() {
        Bukkit.getScheduler().runTaskLater(plugin, Runnable {
            verifyAndRepairAllBeacons()
        }, 20L) // 1秒後
    }
}
