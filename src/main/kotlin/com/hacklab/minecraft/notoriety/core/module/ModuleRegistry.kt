package com.hacklab.minecraft.notoriety.core.module

import com.hacklab.minecraft.notoriety.core.provider.GuildProvider
import com.hacklab.minecraft.notoriety.core.provider.ReputationProvider
import com.hacklab.minecraft.notoriety.core.provider.TrustProvider

class ModuleRegistry(val config: ModuleConfig) {
    var guildProvider: GuildProvider? = null
    var reputationProvider: ReputationProvider? = null
    var trustProvider: TrustProvider? = null

    val isNotorietyEnabled: Boolean get() = config.notorietyEnabled
    val isTerritoryEnabled: Boolean get() = config.territoryEnabled
}
