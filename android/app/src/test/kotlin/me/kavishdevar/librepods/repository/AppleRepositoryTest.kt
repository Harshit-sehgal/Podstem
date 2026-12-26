package me.kavishdevar.librepods.repository

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import me.kavishdevar.librepods.core.bluetooth.MacAddress
import me.kavishdevar.librepods.core.bluetooth.aacp.types.ControlCommandIdentifier
import me.kavishdevar.librepods.core.bluetooth.aacp.types.MagicKeyType
import me.kavishdevar.librepods.database.apple.AppleDao
import me.kavishdevar.librepods.database.apple.AppleEntity
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertNotNull

class AppleRepositoryTest {
    @Test
    fun `concurrent cache updates preserve independently reported fields`() = runBlocking {
        val address = MacAddress("01:23:45:67:89:AB")
        val dao = InMemoryAppleDao()
        val repository = AppleRepository(dao)
        val key = byteArrayOf(1, 2, 3)
        val mode = byteArrayOf(2)

        val writeKey = async {
            repository.updateCache(address) { cache ->
                cache.copy(magicKeys = cache.magicKeys + (MagicKeyType.IRK to key))
            }
        }
        dao.firstWriteStarted.await()

        val writeMode = async(start = CoroutineStart.UNDISPATCHED) {
            repository.updateCache(address) { cache ->
                cache.copy(controlStates = cache.controlStates + (ControlCommandIdentifier.LISTENING_MODE to mode))
            }
        }
        dao.finishFirstWrite.complete(Unit)
        writeKey.await()
        writeMode.await()

        val cache = assertNotNull(repository.load(address)).cache
        assertContentEquals(key, cache.magicKeys[MagicKeyType.IRK])
        assertContentEquals(mode, cache.controlStates[ControlCommandIdentifier.LISTENING_MODE])
    }

    private class InMemoryAppleDao : AppleDao {
        private var row: AppleEntity? = null
        val firstWriteStarted = CompletableDeferred<Unit>()
        val finishFirstWrite = CompletableDeferred<Unit>()

        override suspend fun get(macAddress: MacAddress) = row?.takeIf { it.macAddress == macAddress }

        override suspend fun getAll() = listOfNotNull(row)

        override suspend fun upsert(device: AppleEntity) {
            if (firstWriteStarted.complete(Unit)) finishFirstWrite.await()
            row = device
        }
    }
}
