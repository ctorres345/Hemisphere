package io.github.ctorres345.hemisphere.core.fs

import io.github.ctorres345.hemisphere.core.model.VolumeId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/**
 * Grants and removable ids in memory; removable ids are `saved-1`, `saved-2`, ... `core:fs` tests
 * cannot use `core:testing`'s fake.
 */
internal class TestVolumeStore : VolumeStore {
    val removables = mutableListOf<Triple<VolumeId, String, Long>>()

    val grants = MutableStateFlow<Map<VolumeId, TreeGrant>>(emptyMap())

    override suspend fun saveGrant(
        volume: VolumeId,
        grant: TreeGrant,
    ) = grants.update { it + (volume to grant) }

    override suspend fun grantFor(volume: VolumeId): TreeGrant? = grants.value[volume]

    override suspend fun removeGrant(volume: VolumeId) = grants.update { it - volume }

    override fun observeGrants(): Flow<Map<VolumeId, TreeGrant>> = grants

    override suspend fun findRemovableId(
        label: String,
        capacityBytes: Long,
    ): RemovableMatch {
        val ids = removables.filter { it.second == label && it.third == capacityBytes }.map { it.first }
        return when (ids.size) {
            0 -> RemovableMatch.None
            1 -> RemovableMatch.One(ids.single())
            else -> RemovableMatch.Ambiguous(ids)
        }
    }

    override suspend fun findOrCreateRemovableId(
        label: String,
        capacityBytes: Long,
    ): RemovableMatch =
        findRemovableId(label, capacityBytes).takeUnless { it == RemovableMatch.None }
            ?: RemovableMatch.One(createRemovableId(label, capacityBytes))

    override suspend fun createRemovableId(
        label: String,
        capacityBytes: Long,
    ): VolumeId = VolumeId("saved-${removables.size + 1}").also { removables += Triple(it, label, capacityBytes) }

    override suspend fun removeRemovableId(id: VolumeId) {
        removables.removeAll { it.first == id }
    }
}
