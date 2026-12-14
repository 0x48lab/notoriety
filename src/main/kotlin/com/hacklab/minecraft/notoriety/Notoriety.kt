package com.hacklab.minecraft.notoriety

import com.hacklab.minecraft.notoriety.achievement.listener.AchievementListener
import com.hacklab.minecraft.notoriety.achievement.repository.AchievementRepository
import com.hacklab.minecraft.notoriety.achievement.service.AchievementService
import com.hacklab.minecraft.notoriety.achievement.service.AchievementServiceImpl
import com.hacklab.minecraft.notoriety.bounty.BountyService
import com.hacklab.minecraft.notoriety.charge.CommandChargeService
import com.hacklab.minecraft.notoriety.charge.EnderChestCommand
import com.hacklab.minecraft.notoriety.bounty.BountySignListener
import com.hacklab.minecraft.notoriety.chat.ChatListener
import com.hacklab.minecraft.notoriety.chat.command.WhisperCommand
import com.hacklab.minecraft.notoriety.chat.repository.ChatSettingsRepository
import com.hacklab.minecraft.notoriety.chat.service.ChatService
import com.hacklab.minecraft.notoriety.combat.CombatListener
import com.hacklab.minecraft.notoriety.combat.CombatTagService
import com.hacklab.minecraft.notoriety.command.NotorietyCommand
import com.hacklab.minecraft.notoriety.core.config.ConfigManager
import com.hacklab.minecraft.notoriety.core.database.DatabaseManager
import com.hacklab.minecraft.notoriety.core.economy.EconomyService
import com.hacklab.minecraft.notoriety.core.i18n.I18nManager
import com.hacklab.minecraft.notoriety.core.module.ModuleRegistry
import com.hacklab.minecraft.notoriety.core.player.PlayerListener
import com.hacklab.minecraft.notoriety.core.player.PlayerManager
import com.hacklab.minecraft.notoriety.core.player.PlayerRepository
import com.hacklab.minecraft.notoriety.core.provider.GuildProvider
import com.hacklab.minecraft.notoriety.core.toLocation
import com.hacklab.minecraft.notoriety.crime.CrimeNotificationListener
import com.hacklab.minecraft.notoriety.crime.CrimeRepository
import com.hacklab.minecraft.notoriety.crime.CrimeType
import com.hacklab.minecraft.notoriety.event.PlayerColorChangeEvent
import com.hacklab.minecraft.notoriety.guild.cache.GuildCache
import com.hacklab.minecraft.notoriety.guild.display.GuildTagManager
import com.hacklab.minecraft.notoriety.guild.gui.GuildGUIManager
import com.hacklab.minecraft.notoriety.guild.listener.GuildEventListener
import com.hacklab.minecraft.notoriety.guild.repository.GuildApplicationRepository
import com.hacklab.minecraft.notoriety.guild.repository.GuildInvitationRepository
import com.hacklab.minecraft.notoriety.guild.repository.GuildMembershipRepository
import com.hacklab.minecraft.notoriety.guild.repository.GuildRepository
import com.hacklab.minecraft.notoriety.guild.service.GuildService
import com.hacklab.minecraft.notoriety.guild.service.GuildServiceImpl
import com.hacklab.minecraft.notoriety.hazard.HazardPlacementListener
import com.hacklab.minecraft.notoriety.hazard.HazardTrackingService
import com.hacklab.minecraft.notoriety.hazard.TerritoryHazardProtectionListener
import com.hacklab.minecraft.notoriety.inspect.InspectListener
import com.hacklab.minecraft.notoriety.inspect.InspectService
import com.hacklab.minecraft.notoriety.inspect.InspectionStick
import com.hacklab.minecraft.notoriety.ownership.CropTrampleProtectionListener
import com.hacklab.minecraft.notoriety.ownership.ExplosionProtectionListener
import com.hacklab.minecraft.notoriety.ownership.OwnershipListener
import com.hacklab.minecraft.notoriety.ownership.OwnershipRepository
import com.hacklab.minecraft.notoriety.ownership.OwnershipService
import com.hacklab.minecraft.notoriety.reputation.TeamManager
import com.hacklab.minecraft.notoriety.trust.TrustRepository
import com.hacklab.minecraft.notoriety.trust.TrustService
import com.hacklab.minecraft.notoriety.territory.beacon.BeaconManager
import com.hacklab.minecraft.notoriety.territory.beacon.BeaconManagerImpl
import com.hacklab.minecraft.notoriety.territory.listener.BeaconVerifyListener
import com.hacklab.minecraft.notoriety.territory.listener.TerritoryEntryListener
import com.hacklab.minecraft.notoriety.territory.listener.TerritoryProtectionListener
import com.hacklab.minecraft.notoriety.territory.repository.SigilRepository
import com.hacklab.minecraft.notoriety.territory.repository.TerritoryRepository
import com.hacklab.minecraft.notoriety.territory.repository.GuildBaseRepository
import com.hacklab.minecraft.notoriety.territory.service.GuildBaseService
import com.hacklab.minecraft.notoriety.territory.service.GuildBaseServiceImpl
import com.hacklab.minecraft.notoriety.territory.service.SigilService
import com.hacklab.minecraft.notoriety.territory.service.SigilServiceImpl
import com.hacklab.minecraft.notoriety.territory.service.TerritoryService
import com.hacklab.minecraft.notoriety.territory.service.TerritoryServiceImpl
import com.hacklab.minecraft.notoriety.village.GolemService
import com.hacklab.minecraft.notoriety.village.TradeListener
import com.hacklab.minecraft.notoriety.village.VillagerListener
import com.hacklab.minecraft.notoriety.village.VillagerService
import com.hacklab.minecraft.notoriety.zone.listener.ZoneEntryListener
import com.hacklab.minecraft.notoriety.zone.listener.ZoneProtectionListener
import com.hacklab.minecraft.notoriety.zone.repository.ProtectedZoneRepository
import com.hacklab.minecraft.notoriety.zone.service.ZoneService
import com.hacklab.minecraft.notoriety.zone.service.ZoneServiceImpl
import org.bukkit.Bukkit
import org.bukkit.command.CommandSender
import org.bukkit.command.TabCompleter
import org.bukkit.plugin.java.JavaPlugin

class Notoriety : JavaPlugin() {
    // === 共通基盤（常にロード） ===
    lateinit var configManager: ConfigManager
        private set
    lateinit var databaseManager: DatabaseManager
        private set
    lateinit var i18nManager: I18nManager
        private set
    lateinit var economyService: EconomyService
        private set
    lateinit var playerManager: PlayerManager
        private set
    lateinit var moduleRegistry: ModuleRegistry
        private set
    lateinit var teamManager: TeamManager
        private set

    // === 名声モジュール（notoriety ON時のみ初期化） ===
    var ownershipService: OwnershipService? = null
        private set
    var trustService: TrustService? = null
        private set
    var notorietyService: NotorietyService? = null
        private set
    var villagerService: VillagerService? = null
        private set
    var golemService: GolemService? = null
        private set
    var bountyService: BountyService? = null
        private set
    var inspectService: InspectService? = null
        private set
    var inspectionStick: InspectionStick? = null
        private set
    var commandChargeService: CommandChargeService? = null
        private set
    var hazardTrackingService: HazardTrackingService? = null
        private set
    var combatTagService: CombatTagService? = null
        private set
    var achievementService: AchievementService? = null
        private set
    private var ownershipRepository: OwnershipRepository? = null
    private var crimeRepository: CrimeRepository? = null

    // === 領域モジュール（territory ON時のみ初期化） ===
    var guildService: GuildService? = null
        private set
    var chatService: ChatService? = null
        private set
    var guildGUIManager: GuildGUIManager? = null
        private set
    var zoneService: ZoneService? = null
        private set
    var territoryService: TerritoryService? = null
        private set
    var sigilService: SigilService? = null
        private set
    var guildBaseService: GuildBaseService? = null
        private set
    private var beaconManager: BeaconManager? = null
    private var guildCache: GuildCache? = null
    private var whisperCommand: WhisperCommand? = null
    private var guildTagManager: GuildTagManager? = null
    private var crossServerBridge: com.hacklab.minecraft.notoriety.chat.bridge.CrossServerChatBridge? = null

    val api: NotorietyAPI by lazy { NotorietyAPIImpl(this) }

    override fun onEnable() {
        // 1. 共通基盤（常に初期化）
        configManager = ConfigManager(this)
        val moduleConfig = configManager.moduleConfig
        moduleRegistry = ModuleRegistry(moduleConfig)

        i18nManager = I18nManager(this, configManager.locale)

        // 2. データベース初期化（全テーブル作成、モジュール無関係）
        databaseManager = DatabaseManager(this, configManager)
        databaseManager.initialize()

        // 3. 経済システム連携
        economyService = EconomyService(this)
        economyService.initialize()

        // 4. コアサービス初期化
        val playerRepository = PlayerRepository(databaseManager)
        playerManager = PlayerManager(this, playerRepository)
        i18nManager.getPlayerLocale = { uuid -> playerManager.getPlayer(uuid)?.locale }
        teamManager = TeamManager(this)

        // 5. 名声モジュール（notoriety ON の場合のみ）
        if (moduleConfig.notorietyEnabled) {
            enableNotorietyModule(playerRepository)
        }

        // 6. 領域モジュール（territory ON の場合のみ）
        if (moduleConfig.territoryEnabled) {
            enableTerritoryModule()
        }

        // 7. モジュール間連携（両方ONの場合の追加設定）
        if (moduleConfig.notorietyEnabled && moduleConfig.territoryEnabled) {
            enableCrossModuleIntegration()
        }

        // 8. イベントリスナー登録
        registerCommonListeners()
        if (moduleConfig.notorietyEnabled) registerNotorietyListeners()
        if (moduleConfig.territoryEnabled) registerTerritoryListeners()

        // 9. コマンド登録（常に全コマンド登録）
        registerCommands()

        // 10. 定期タスク
        startCommonScheduledTasks()
        if (moduleConfig.notorietyEnabled) startNotorietyScheduledTasks()
        if (moduleConfig.territoryEnabled) startTerritoryScheduledTasks()

        // 11. プラグイン起動後、全オンラインプレイヤーの表示を更新
        server.scheduler.runTaskLater(this, Runnable {
            teamManager.cleanupEmptyTeams()
            Bukkit.getOnlinePlayers().forEach { player ->
                playerManager.loadPlayer(player.uniqueId)
                notorietyService?.updateDisplay(player)
            }
            if (Bukkit.getOnlinePlayers().isNotEmpty()) {
                logger.info("Updated display for ${Bukkit.getOnlinePlayers().size} online player(s)")
            }
        }, 1L)

        // 12. APIをBukkitサービスとして登録（常に登録）
        server.servicesManager.register(
            NotorietyAPI::class.java,
            api,
            this,
            org.bukkit.plugin.ServicePriority.Normal
        )

        logger.info("Notoriety enabled! server_id=${configManager.serverId}, modules: notoriety=${moduleConfig.notorietyEnabled}, territory=${moduleConfig.territoryEnabled}")
    }

    override fun onDisable() {
        crossServerBridge?.unregister()
        if (::playerManager.isInitialized) {
            playerManager.saveAll()
        }
        if (::databaseManager.isInitialized) {
            databaseManager.shutdown()
        }
        logger.info("Notoriety has been disabled!")
    }

    // ========== モジュール初期化 ==========

    private fun enableNotorietyModule(playerRepository: PlayerRepository) {
        val serverId = configManager.serverId
        val ownershipRepo = OwnershipRepository(databaseManager, serverId)
        ownershipRepository = ownershipRepo
        ownershipService = OwnershipService(ownershipRepo, playerRepository, configManager)

        val trustRepo = TrustRepository(databaseManager)
        trustService = TrustService(trustRepo)

        crimeRepository = CrimeRepository(databaseManager)

        // コマンド課金サービス
        commandChargeService = CommandChargeService(configManager, economyService, i18nManager, logger)

        // 間接PK防止システム
        val trackingDurationSeconds = configManager.getIndirectPkTrackingDurationSeconds()
        hazardTrackingService = HazardTrackingService(
            trackingDurationSeconds = trackingDurationSeconds,
            maxDistanceBlocks = configManager.getIndirectPkMaxDistanceBlocks()
        )
        combatTagService = CombatTagService(
            tagDurationSeconds = trackingDurationSeconds,
            selfDefenseDurationSeconds = configManager.getSelfDefenseDurationSeconds(),
            selfDefenseEnabled = configManager.isSelfDefenseEnabled()
        )

        // NotorietyService（guildServiceは後でcross-module統合で渡す可能性あり）
        notorietyService = NotorietyService(
            playerManager = playerManager,
            crimeRepository = crimeRepository!!,
            teamManager = teamManager,
            ownershipService = ownershipService!!,
            trustService = trustService!!,
            guildService = guildService ?: createNoOpGuildService(),
            i18nManager = i18nManager,
            configManager = configManager,
            hazardTrackingService = hazardTrackingService,
            combatTagService = combatTagService
        )

        // Provider登録
        moduleRegistry.reputationProvider = notorietyService
        moduleRegistry.trustProvider = trustService

        // その他サービス
        villagerService = VillagerService(playerManager, i18nManager)
        golemService = GolemService(playerManager)
        bountyService = BountyService(this, economyService).also { it.initializeSignManager() }
        inspectionStick = InspectionStick(this, i18nManager)

        // アチーブメントシステム
        val achievementRepository = AchievementRepository(databaseManager)
        achievementService = AchievementServiceImpl(
            plugin = this,
            repository = achievementRepository,
            playerManager = playerManager,
            i18nManager = i18nManager
        )

        logger.info("Notoriety module: reputation system enabled")
    }

    private fun enableTerritoryModule() {
        // 保護エリアシステム
        val serverId = configManager.serverId
        val protectedZoneRepository = ProtectedZoneRepository(databaseManager, serverId)
        zoneService = ZoneServiceImpl(protectedZoneRepository).also { it.loadAll() }

        // ギルドシステム
        val guildRepository = GuildRepository(databaseManager)
        val membershipRepository = GuildMembershipRepository(databaseManager)
        val invitationRepository = GuildInvitationRepository(databaseManager)
        val applicationRepository = GuildApplicationRepository(databaseManager)
        val chatSettingsRepository = ChatSettingsRepository(databaseManager)
        guildCache = GuildCache()
        guildTagManager = GuildTagManager(teamManager)

        val guildServiceImpl = GuildServiceImpl(
            plugin = this,
            guildRepository = guildRepository,
            membershipRepository = membershipRepository,
            invitationRepository = invitationRepository,
            applicationRepository = applicationRepository,
            trustProvider = moduleRegistry.trustProvider,
            guildCache = guildCache!!,
            guildTagManager = guildTagManager!!
        )
        guildService = guildServiceImpl

        // ChatService
        chatService = ChatService(
            chatSettingsRepository = chatSettingsRepository,
            guildService = guildService!!,
            playerManager = playerManager,
            reputationProvider = moduleRegistry.reputationProvider
        )

        // 領地システム
        val territoryRepository = TerritoryRepository(databaseManager, serverId)
        val sigilRepository = SigilRepository(databaseManager)
        val bm = BeaconManagerImpl()
        beaconManager = bm

        val territoryServiceImpl = TerritoryServiceImpl(
            plugin = this,
            repository = territoryRepository,
            sigilRepository = sigilRepository,
            guildService = guildService!!,
            beaconManager = bm,
            configManager = configManager
        )
        territoryService = territoryServiceImpl

        sigilService = SigilServiceImpl(
            plugin = this,
            sigilRepository = sigilRepository,
            beaconManager = bm,
            guildService = guildService!!,
            cache = territoryServiceImpl.getCache(),
            configManager = configManager
        )

        // GuildBaseService
        val guildBaseRepository = GuildBaseRepository(databaseManager, serverId)
        guildBaseService = GuildBaseServiceImpl(guildBaseRepository, sigilService!!)

        // 起動時ビーコン検証
        territoryServiceImpl.scheduleStartupBeaconVerification()

        // Guild GUI
        guildGUIManager = GuildGUIManager(this, guildService!!, territoryService!!)

        // Provider登録
        moduleRegistry.guildProvider = guildServiceImpl

        logger.info("Territory module: guild/territory/zone/chat enabled")
    }

    private fun enableCrossModuleIntegration() {
        // NotorietyServiceにchatServiceを渡す（警告表示用）
        // NotorietyServiceのコンストラクタでchatServiceがnullだった場合の再構築
        val ns = notorietyService
        val cs = chatService
        val gs = guildService
        if (ns != null && cs != null && gs != null) {
            notorietyService = NotorietyService(
                playerManager = playerManager,
                crimeRepository = crimeRepository!!,
                teamManager = teamManager,
                ownershipService = ownershipService!!,
                trustService = trustService!!,
                guildService = gs,
                chatService = cs,
                i18nManager = i18nManager,
                configManager = configManager,
                hazardTrackingService = hazardTrackingService,
                combatTagService = combatTagService
            )
            moduleRegistry.reputationProvider = notorietyService
        }

        // InspectServiceはギルド・領地情報が必要
        inspectService = InspectService(
            this, ownershipRepository!!, trustService!!, i18nManager,
            territoryService!!, guildService!!
        )

        logger.info("Cross-module integration enabled (notoriety + territory)")
    }

    /**
     * 名声モジュールがterritoryモジュールより先に初期化される場合のダミーGuildService
     * NotorietyServiceのコンストラクタに渡すため
     */
    private fun createNoOpGuildService(): GuildService {
        // guildServiceがまだnullの場合、後でcross-module統合で差し替える
        // ここでは一時的にダミーを使う（両方ONの場合のみこのパスを通る）
        return object : GuildService {
            override fun createGuild(creator: java.util.UUID, name: String, tag: String, description: String?) = throw UnsupportedOperationException()
            override fun createGovernmentGuild(creator: java.util.UUID, name: String, tag: String, description: String?) = throw UnsupportedOperationException()
            override fun getGuild(guildId: Long) = null
            override fun getGuildByName(name: String) = null
            override fun getPlayerGuild(playerUuid: java.util.UUID) = null
            override fun getPlayerCivilianGuild(playerUuid: java.util.UUID) = null
            override fun getPlayerGovernmentGuild(playerUuid: java.util.UUID) = null
            override fun getPlayerGuilds(playerUuid: java.util.UUID) = emptyList<com.hacklab.minecraft.notoriety.guild.model.Guild>()
            override fun dissolveGuild(guildId: Long, requester: java.util.UUID) {}
            override fun setTagColor(guildId: Long, color: com.hacklab.minecraft.notoriety.guild.model.TagColor, requester: java.util.UUID) {}
            override fun setName(guildId: Long, name: String, requester: java.util.UUID) {}
            override fun setTag(guildId: Long, tag: String, requester: java.util.UUID) {}
            override fun setDescription(guildId: Long, description: String?, requester: java.util.UUID) {}
            override fun getAllGuilds(page: Int, pageSize: Int) = emptyList<com.hacklab.minecraft.notoriety.guild.model.Guild>()
            override fun getGuildCount() = 0
            override fun getMembers(guildId: Long, page: Int, pageSize: Int) = emptyList<com.hacklab.minecraft.notoriety.guild.model.GuildMembership>()
            override fun getMemberCount(guildId: Long) = 0
            override fun getMembership(playerUuid: java.util.UUID) = null
            override fun getMembership(playerUuid: java.util.UUID, guildId: Long) = null
            override fun kickMember(guildId: Long, targetUuid: java.util.UUID, requester: java.util.UUID) {}
            override fun leaveGuild(playerUuid: java.util.UUID) {}
            override fun leaveGuild(playerUuid: java.util.UUID, guildId: Long) {}
            override fun promoteToViceMaster(guildId: Long, targetUuid: java.util.UUID, requester: java.util.UUID) {}
            override fun demoteToMember(guildId: Long, targetUuid: java.util.UUID, requester: java.util.UUID) {}
            override fun transferMaster(guildId: Long, newMasterUuid: java.util.UUID, currentMaster: java.util.UUID) {}
            override fun invitePlayer(guildId: Long, inviteeUuid: java.util.UUID, inviter: java.util.UUID) = throw UnsupportedOperationException()
            override fun acceptInvitation(invitationId: Long, playerUuid: java.util.UUID) {}
            override fun acceptInvitationByGuildId(guildId: Long, playerUuid: java.util.UUID) {}
            override fun acceptInvitationByGuildName(guildName: String, playerUuid: java.util.UUID) {}
            override fun declineInvitation(invitationId: Long, playerUuid: java.util.UUID) {}
            override fun declineInvitationByGuildId(guildId: Long, playerUuid: java.util.UUID) {}
            override fun declineInvitationByGuildName(guildName: String, playerUuid: java.util.UUID) {}
            override fun cancelInvitation(guildId: Long, inviter: java.util.UUID, inviteeUuid: java.util.UUID) {}
            override fun getPendingInvitations(playerUuid: java.util.UUID) = emptyList<com.hacklab.minecraft.notoriety.guild.model.GuildInvitation>()
            override fun getSentInvitations(guildId: Long) = emptyList<com.hacklab.minecraft.notoriety.guild.model.GuildInvitation>()
            override fun hasInvitation(guildId: Long, playerUuid: java.util.UUID) = false
            override fun cleanupExpiredInvitations() {}
            override fun applyToGuild(guildId: Long, applicantUuid: java.util.UUID, message: String?) = throw UnsupportedOperationException()
            override fun approveApplication(applicationId: Long, approverUuid: java.util.UUID) {}
            override fun rejectApplication(applicationId: Long, rejectorUuid: java.util.UUID) {}
            override fun cancelApplication(guildId: Long, applicantUuid: java.util.UUID) {}
            override fun getPendingApplications(guildId: Long) = emptyList<com.hacklab.minecraft.notoriety.guild.model.GuildApplication>()
            override fun getPlayerApplications(playerUuid: java.util.UUID) = emptyList<com.hacklab.minecraft.notoriety.guild.model.GuildApplication>()
            override fun hasApplication(guildId: Long, playerUuid: java.util.UUID) = false
            override fun findApplicationByGuildAndApplicant(guildId: Long, applicantUuid: java.util.UUID) = null
            override fun cleanupExpiredApplications() {}
            override fun areInSameGuild(player1: java.util.UUID, player2: java.util.UUID) = false
            override fun isAccessAllowed(owner: java.util.UUID, accessor: java.util.UUID) = false
            override fun canTakeFromContainer(owner: java.util.UUID, accessor: java.util.UUID) = true
            override fun setTrustState(truster: java.util.UUID, trusted: java.util.UUID, state: com.hacklab.minecraft.notoriety.trust.TrustState) {}
            override fun removeTrustState(truster: java.util.UUID, trusted: java.util.UUID) {}
            override fun getTrustState(truster: java.util.UUID, trusted: java.util.UUID) = null
        }
    }

    // ========== リスナー登録 ==========

    private fun registerCommonListeners() {
        val pm = server.pluginManager
        pm.registerEvents(
            PlayerListener(
                playerManager = playerManager,
                notorietyService = notorietyService,
                teamManager = teamManager,
                villagerService = villagerService,
                moduleRegistry = moduleRegistry
            ),
            this
        )
        pm.registerEvents(
            com.hacklab.minecraft.notoriety.core.player.SafeLoginListener(this, i18nManager),
            this
        )
    }

    private fun registerNotorietyListeners() {
        val pm = server.pluginManager
        val os = ownershipService ?: return
        val ns = notorietyService ?: return
        val ts = trustService ?: return

        pm.registerEvents(
            OwnershipListener(
                plugin = this,
                ownershipService = os,
                guildService = guildService ?: createNoOpGuildService(),
                notorietyService = ns,
                getPlayerNameColor = { player -> playerManager.getPlayer(player)?.getNameColor() }
            ),
            this
        )
        pm.registerEvents(ExplosionProtectionListener(os), this)
        pm.registerEvents(CropTrampleProtectionListener(os, territoryService), this)
        pm.registerEvents(
            VillagerListener(
                playerManager = playerManager,
                villagerService = villagerService!!,
                golemService = golemService!!,
                notorietyService = ns,
                ownershipService = os,
                guildService = guildService ?: createNoOpGuildService(),
                territoryService = territoryService
            ),
            this
        )
        pm.registerEvents(TradeListener(playerManager, ns), this)
        pm.registerEvents(
            CombatListener(
                playerManager = playerManager,
                notorietyService = ns,
                bountyService = bountyService!!,
                trustService = ts,
                combatTagService = combatTagService!!
            ),
            this
        )
        pm.registerEvents(CrimeNotificationListener(i18nManager), this)
        pm.registerEvents(BountySignListener(bountyService!!.signManager), this)

        // Inspect（両方ONの場合はcross-moduleで初期化済み、名声単独はここ）
        if (inspectService == null) {
            inspectService = InspectService(this, ownershipRepository!!, ts, i18nManager, null, null)
        }
        pm.registerEvents(InspectListener(inspectService!!, inspectionStick!!), this)

        // アチーブメントリスナー
        pm.registerEvents(AchievementListener(achievementService!!, playerManager), this)

        // 間接PK防止リスナー
        pm.registerEvents(HazardPlacementListener(hazardTrackingService!!, configManager), this)
        if (territoryService != null && guildService != null) {
            pm.registerEvents(TerritoryHazardProtectionListener(territoryService!!, guildService!!, i18nManager), this)
        }
    }

    private fun registerTerritoryListeners() {
        val pm = server.pluginManager
        val gs = guildService ?: return
        val ts = territoryService ?: return
        val zs = zoneService ?: return
        val bm = beaconManager ?: return

        // ギルドシステムリスナー
        pm.registerEvents(
            GuildEventListener(gs, chatService!!, guildTagManager!!, notorietyService, ts, i18nManager),
            this
        )
        // クロスサーバーチャットブリッジ初期化
        val bridge = com.hacklab.minecraft.notoriety.chat.bridge.CrossServerChatBridge(this, gs)
        bridge.register()
        crossServerBridge = bridge

        val chatListener = ChatListener(chatService!!, gs, bridge)
        pm.registerEvents(chatListener, this)
        pm.registerEvents(guildGUIManager!!, this)
        pm.registerEvents(guildGUIManager!!.inputManager, this)

        // 領地システムリスナー
        pm.registerEvents(TerritoryProtectionListener(ts, gs, bm, i18nManager), this)
        pm.registerEvents(TerritoryEntryListener(ts, gs, i18nManager), this)
        pm.registerEvents(BeaconVerifyListener(ts as TerritoryServiceImpl), this)

        // 保護エリアシステムリスナー
        pm.registerEvents(ZoneProtectionListener(zs, i18nManager), this)
        pm.registerEvents(ZoneEntryListener(zs, i18nManager), this)
    }

    // ========== コマンド登録 ==========

    private fun registerCommands() {
        val mainCommand = NotorietyCommand(this)

        // ZoneToolListener は廃止（WorldEditの選択を直接使用する）

        getCommand("notoriety")?.let {
            it.setExecutor(mainCommand)
            it.tabCompleter = mainCommand
        }

        // エイリアスコマンド - 名声モジュール
        val disabledExecutor = { sender: CommandSender ->
            sender.sendMessage(i18nManager.get("module.disabled", "This feature is disabled"))
            true
        }

        getCommand("bounty")?.let {
            if (moduleRegistry.isNotorietyEnabled) {
                it.setExecutor { sender, _, _, args ->
                    mainCommand.onCommand(sender, it, "bounty", arrayOf("bounty") + args)
                }
                it.tabCompleter = TabCompleter { sender, _, _, args ->
                    mainCommand.onTabComplete(sender, it, "bounty", arrayOf("bounty") + args)
                }
            } else {
                it.setExecutor { sender, _, _, _ -> disabledExecutor(sender) }
            }
        }

        getCommand("trust")?.let {
            if (moduleRegistry.isNotorietyEnabled) {
                it.setExecutor { sender, _, _, args ->
                    mainCommand.onCommand(sender, it, "trust", arrayOf("trust") + args)
                }
                it.tabCompleter = TabCompleter { sender, _, _, args ->
                    mainCommand.onTabComplete(sender, it, "trust", arrayOf("trust") + args)
                }
            } else {
                it.setExecutor { sender, _, _, _ -> disabledExecutor(sender) }
            }
        }

        getCommand("wanted")?.let {
            if (moduleRegistry.isNotorietyEnabled) {
                it.setExecutor { sender, _, _, args ->
                    mainCommand.onCommand(sender, it, "wanted", arrayOf("bounty") + args)
                }
                it.tabCompleter = TabCompleter { sender, _, _, args ->
                    mainCommand.onTabComplete(sender, it, "wanted", arrayOf("bounty") + args)
                }
            } else {
                it.setExecutor { sender, _, _, _ -> disabledExecutor(sender) }
            }
        }

        getCommand("inspect")?.let {
            if (moduleRegistry.isNotorietyEnabled) {
                it.setExecutor { sender, _, _, args ->
                    mainCommand.onCommand(sender, it, "inspect", arrayOf("inspect") + args)
                }
                it.tabCompleter = TabCompleter { sender, _, _, args ->
                    mainCommand.onTabComplete(sender, it, "inspect", arrayOf("inspect") + args)
                }
            } else {
                it.setExecutor { sender, _, _, _ -> disabledExecutor(sender) }
            }
        }

        // エイリアスコマンド - 領域モジュール
        getCommand("guild")?.let {
            if (moduleRegistry.isTerritoryEnabled) {
                it.setExecutor { sender, _, _, args ->
                    mainCommand.onCommand(sender, it, "guild", arrayOf("guild") + args)
                }
                it.tabCompleter = TabCompleter { sender, _, _, args ->
                    mainCommand.onTabComplete(sender, it, "guild", arrayOf("guild") + args)
                }
            } else {
                it.setExecutor { sender, _, _, _ -> disabledExecutor(sender) }
            }
        }

        getCommand("chat")?.let {
            if (moduleRegistry.isTerritoryEnabled) {
                it.setExecutor { sender, _, _, args ->
                    mainCommand.onCommand(sender, it, "chat", arrayOf("chat") + args)
                }
                it.tabCompleter = TabCompleter { sender, _, _, args ->
                    mainCommand.onTabComplete(sender, it, "chat", arrayOf("chat") + args)
                }
            } else {
                it.setExecutor { sender, _, _, _ -> disabledExecutor(sender) }
            }
        }

        // /enderchest - 名声モジュールの課金が必要
        getCommand("enderchest")?.let {
            if (moduleRegistry.isNotorietyEnabled && commandChargeService != null) {
                it.setExecutor(EnderChestCommand(commandChargeService!!))
            } else {
                // 課金なしでも動作可（名声OFFでもEC自体は使える）
                val freeChargeService = CommandChargeService(configManager, economyService, i18nManager, logger)
                it.setExecutor(EnderChestCommand(freeChargeService))
            }
        }

        // ウィスパーコマンド - 領域モジュール
        if (moduleRegistry.isTerritoryEnabled && chatService != null) {
            whisperCommand = WhisperCommand(chatService!!, crossServerBridge)
            getCommand("w")?.let {
                it.setExecutor(whisperCommand)
                it.tabCompleter = whisperCommand
            }
            getCommand("r")?.let {
                it.setExecutor(whisperCommand)
                it.tabCompleter = whisperCommand
            }
        } else {
            getCommand("w")?.setExecutor { sender, _, _, _ -> disabledExecutor(sender) }
            getCommand("r")?.setExecutor { sender, _, _, _ -> disabledExecutor(sender) }
        }
    }

    // ========== 定期タスク ==========

    private fun startCommonScheduledTasks() {
        // 定期保存（5分ごと）
        server.scheduler.runTaskTimerAsynchronously(this, Runnable {
            playerManager.saveAll()
        }, 6000L, 6000L)
    }

    private fun startNotorietyScheduledTasks() {
        val ns = notorietyService ?: return
        val os = ownershipService ?: return

        // 1時間ごとの定期処理（Fame減少）
        server.scheduler.runTaskTimer(this, Runnable {
            playerManager.getOnlinePlayers().forEach { data ->
                data.addFame(-1)
            }
        }, 72000L, 72000L)

        // 1分ごとのAlignment回復・犯罪者タイマー・プレイ時間（オンラインのみ）
        server.scheduler.runTaskTimer(this, Runnable {
            val recovery = configManager.getAlignmentRecoveryPerMinute()
            val redRecovery = configManager.getRedRecoveryPerMinute()
            val postRedAlignment = configManager.getPostRedAlignment()
            playerManager.getOnlinePlayers().forEach { data ->
                data.playTimeMinutes++
                val oldColor = data.getNameColor()
                data.tickCriminalTimer(60)
                val stateChanged = data.decayAlignment(recovery, redRecovery, postRedAlignment)
                val newColor = data.getNameColor()
                if (oldColor != newColor || stateChanged) {
                    Bukkit.getPluginManager().callEvent(
                        PlayerColorChangeEvent(data.uuid, oldColor, newColor)
                    )
                }
                Bukkit.getPlayer(data.uuid)?.let { ns.updateDisplay(it) }
            }
        }, 1200L, 1200L)

        // 毎秒クリーンアップタスク
        server.scheduler.runTaskTimer(this, Runnable {
            os.getExpiredPendingCrimes().forEach { pending ->
                ns.commitCrime(
                    criminal = pending.playerUuid,
                    crimeType = CrimeType.DESTROY,
                    alignmentPenalty = pending.alignmentPenalty,
                    victim = pending.ownerUuid,
                    location = pending.location.toLocation(),
                    detail = pending.blockType.name
                )
            }
            hazardTrackingService?.cleanupExpiredEntries()
            combatTagService?.cleanupExpiredTags()
            golemService?.cleanupDeadGolems()
            ns.cleanupExpiredWarnings()
        }, 20L, 20L)

        // 懸賞金看板の更新（10秒ごと）
        server.scheduler.runTaskTimer(this, Runnable {
            bountyService?.signManager?.updateAllSigns()
        }, 200L, 200L)
    }

    private fun startTerritoryScheduledTasks() {
        val gs = guildService ?: return

        // 期限切れ招待・申請のクリーンアップ（1時間ごと）
        server.scheduler.runTaskTimerAsynchronously(this, Runnable {
            gs.cleanupExpiredInvitations()
            gs.cleanupExpiredApplications()
        }, 72000L, 72000L)
    }
}
