package me.kavishdevar.librepods.repository

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import me.kavishdevar.librepods.core.bluetooth.MacAddress
import me.kavishdevar.librepods.core.data.apple.AppleCache
import me.kavishdevar.librepods.database.apple.AppleDao
import me.kavishdevar.librepods.database.apple.AppleEntity
import me.kavishdevar.librepods.core.devices.AppleMetadata
import me.kavishdevar.librepods.core.devices.AppleSettings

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

    /** Updates only the fields owned by this observer, with the latest row under the lock. */
    suspend fun updateCache(macAddress: MacAddress, update: (AppleCache) -> AppleCache) {
        mutex.withLock {
            val cached = dao.get(macAddress)?.cache ?: AppleCache()
            val updated = update(cached)
            if (updated != cached) dao.saveCache(macAddress, updated)
        }
    }
}
