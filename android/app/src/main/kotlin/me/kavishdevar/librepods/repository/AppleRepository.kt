package me.kavishdevar.librepods.repository

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import me.kavishdevar.librepods.core.bluetooth.MacAddress
import me.kavishdevar.librepods.core.data.apple.AppleCache
import me.kavishdevar.librepods.database.apple.AppleDao
import me.kavishdevar.librepods.database.apple.AppleEntity
import me.kavishdevar.librepods.core.devices.AppleMetadata
import me.kavishdevar.librepods.core.devices.AppleSettings
import me.kavishdevar.librepods.core.devices.AppleState
class AppleRepository(
    private val dao: AppleDao,
) {
    // each save rewrites the whole row, so two at once would lose one
    private val mutex = Mutex()

    suspend fun load(macAddress: MacAddress): AppleEntity? {
        val entity = dao.get(macAddress)
        return entity
    }

    suspend fun saveSettings(macAddress: MacAddress, settings: AppleSettings) {
        mutex.withLock { dao.updateSettings(macAddress, settings) }
    }

    suspend fun saveMetadata(macAddress: MacAddress, metadata: AppleMetadata) {
        mutex.withLock { dao.updateMetadata(macAddress, metadata) }
    }

    suspend fun saveCache(macAddress: MacAddress, cache: AppleCache) {
        mutex.withLock { dao.saveCache(macAddress, cache) }
    }

    /** Keeps what was cached where [state] holds nothing, as right after connecting. */
    suspend fun saveCacheFromState(macAddress: MacAddress, state: AppleState) = mutex.withLock {
        val cached = dao.get(macAddress)?.cache ?: AppleCache()
        dao.saveCache(
            macAddress,
            AppleCache(
                capabilities = state.capabilities.ifEmpty { cached.capabilities },
                magicKeys = cached.magicKeys + state.magicKeys,
                controlStates = cached.controlStates + state.controlStates,
            )
        )
    }
}
