package com.hacklab.minecraft.notoriety.core.provider

import com.hacklab.minecraft.notoriety.trust.TrustState
import java.util.UUID

interface TrustProvider {
    fun isTrusted(owner: UUID, accessor: UUID): Boolean
    fun getTrustState(owner: UUID, target: UUID): TrustState?
    fun setTrustState(owner: UUID, target: UUID, state: TrustState)
    fun removeTrustState(owner: UUID, target: UUID)
}
