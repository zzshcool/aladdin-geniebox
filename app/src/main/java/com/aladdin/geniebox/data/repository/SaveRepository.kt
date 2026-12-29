package com.aladdin.geniebox.data.repository

import com.aladdin.geniebox.data.db.dao.SaveMetadataDao
import com.aladdin.geniebox.data.db.entity.SaveMetadataEntity
import com.aladdin.geniebox.data.storage.StorageManager
import com.aladdin.geniebox.domain.model.CoreDescriptor
import com.aladdin.geniebox.domain.model.PlatformType
import com.aladdin.geniebox.domain.model.SaveMetadata
import com.aladdin.geniebox.domain.model.SaveType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.withContext
import com.aladdin.geniebox.data.db.dao.GameDao
import com.aladdin.geniebox.data.db.dao.GameUriRef
import com.aladdin.geniebox.data.db.dao.romDocumentKey
import java.io.File
import java.io.DataInputStream

sealed class SramLoadResult {
    data object NotFound : SramLoadResult()
    data class Loaded(val bytes: ByteArray) : SramLoadResult()
    data object ReadError : SramLoadResult()
}

class SaveRepository(
    private val saveMetadataDao: SaveMetadataDao,
    private val storageManager: StorageManager,
    private val gameDao: GameDao
) {
    companion object {
        const val STATE_FORMAT_VERSION = 1

        fun isCompatible(
            save: SaveMetadata,
            coreId: String,
            coreVersion: String,
            slotIndex: Int? = null
        ): Boolean = (slotIndex == null || save.slotIndex == slotIndex) &&
            save.coreId == coreId &&
            save.coreVersion == coreVersion &&
            save.formatVersion == STATE_FORMAT_VERSION

        fun isCompatible(
            save: SaveMetadata,
            core: CoreDescriptor?,
            slotIndex: Int? = null
        ): Boolean = core != null && isCompatible(save, core.coreId, core.version, slotIndex)
    }

    private fun resolveAliases(
        gameId: String,
        documentUri: String?,
        platformRefs: List<GameUriRef>
    ): List<String> {
        val documentAliases = if (documentUri == null) emptyList() else {
            val key = romDocumentKey(documentUri)
            platformRefs.filter { romDocumentKey(it.documentUri) == key }.map { it.id }
        }
        return listOf(gameId) + (documentAliases + storageManager.backupAliases(gameId))
            .filter { it != gameId }.distinct().sorted()
    }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    fun getSavesForGame(gameId: String): Flow<List<SaveMetadata>> =
        gameDao.observeGameEntity(gameId).flatMapLatest { game ->
            val refsFlow = if (game == null) flowOf(emptyList())
            else gameDao.observePlatformGameUris(game.platform)
            refsFlow.flatMapLatest { refs ->
                val aliases = resolveAliases(gameId, game?.documentUri, refs)
                gameDao.observeAliasSaves(aliases).map { saves ->
                    saves.map { save ->
                        val alias = aliases.indexOf(save.gameId)
                        save.toDomain().copy(
                            slotIndex = if (alias == 0 || save.slotIndex == 0) save.slotIndex
                            else alias * 100 + save.slotIndex
                        )
                    }
                }
            }
        }.flowOn(Dispatchers.IO)

    private fun isSaveFileReadable(save: SaveMetadata): Boolean {
        val file = File(save.filePath)
        val backup = File(file.parentFile, "${file.name}.bak")
        return (file.isFile && file.canRead()) || (backup.isFile && backup.canRead())
    }

    fun getAvailableSavesForGame(gameId: String): Flow<List<SaveMetadata>> =
        getSavesForGame(gameId).map { saves ->
            saves.filter(::isSaveFileReadable)
        }.flowOn(Dispatchers.IO)

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    fun observeLatestContinue(
        continueGames: Flow<List<com.aladdin.geniebox.domain.model.Game>>,
        cores: Map<PlatformType, CoreDescriptor>
    ): Flow<Pair<com.aladdin.geniebox.domain.model.Game, SaveMetadata>?> = combine(
        continueGames,
        gameDao.observeLatestAutoSaveTimestamp()
    ) { games, _ -> games }
        .mapLatest { games ->
            if (games.isEmpty()) null else findFirstCompatibleContinue(games, cores)
        }
        .flowOn(Dispatchers.IO)

    suspend fun findFirstCompatibleContinue(
        candidates: List<com.aladdin.geniebox.domain.model.Game>,
        cores: Map<PlatformType, CoreDescriptor>
    ): Pair<com.aladdin.geniebox.domain.model.Game, SaveMetadata>? = withContext(Dispatchers.IO) {
        val platformRefsCache = mutableMapOf<String, List<GameUriRef>>()
        for (game in candidates) {
            val core = cores[game.platform] ?: continue
            val refs = platformRefsCache.getOrPut(game.platform.id) {
                gameDao.getPlatformGameUris(game.platform.id)
            }
            val aliases = resolveAliases(game.id, game.documentUri, refs)
            val saves = gameDao.getAliasSaves(aliases)
            val match = saves.asSequence()
                .map { it.toDomain() }
                .firstOrNull { isCompatible(it, core, slotIndex = 0) && isSaveFileReadable(it) }
            if (match != null) return@withContext game to match
        }
        null
    }

    suspend fun saveState(
        gameId: String,
        coreId: String,
        coreVersion: String,
        slotIndex: Int,
        stateData: ByteArray,
        thumbnailPath: String? = null
    ): Boolean = withContext(Dispatchers.IO) {
        val saveType = if (slotIndex == 0) SaveType.AUTO_RESUME else SaveType.MANUAL_STATE
        val dir = storageManager.getStateDir(coreId, gameId)
        val file = File(dir, "slot_${slotIndex}.state")

        val previous = if (slotIndex in 1..5) {
            getSavesForGame(gameId).first().firstOrNull {
                it.gameId == gameId && it.coreId == coreId && it.slotIndex == slotIndex
            }
        } else null
        val entity = SaveMetadataEntity(
            id = "${gameId}_${coreId}_slot_${slotIndex}",
            gameId = gameId,
            coreId = coreId,
            coreVersion = coreVersion,
            formatVersion = STATE_FORMAT_VERSION,
            saveType = saveType.name,
            slotIndex = slotIndex,
            timestamp = System.currentTimeMillis(),
            filePath = file.absolutePath,
            thumbnailPath = thumbnailPath,
            sizeBytes = stateData.size.toLong()
        )
        storageManager.writeSaveState(file, stateData, previous, entity)
    }

    suspend fun loadStateData(gameId: String, coreId: String, expectedCoreVersion: String, slotIndex: Int, previous: Boolean = false): ByteArray? = withContext(Dispatchers.IO) {
        val entity = getAvailableSavesForGame(gameId).first().firstOrNull {
            it.slotIndex == slotIndex && it.coreId == coreId &&
                (previous || isCompatible(it, coreId, expectedCoreVersion))
        } ?: return@withContext null
        if (previous) {
            return@withContext try {
                DataInputStream(File("${entity.filePath}.previous").inputStream().buffered()).use {
                    if (it.readUTF() != expectedCoreVersion || it.readInt() != STATE_FORMAT_VERSION) return@withContext null
                    it.readLong()
                    val size = it.readInt()
                    if (size <= 0 || size.toLong() > File("${entity.filePath}.previous").length()) return@withContext null
                    ByteArray(size).also { bytes -> it.readFully(bytes) }
                }
            } catch (e: java.io.IOException) { null }
        }
        if (!isCompatible(entity, coreId, expectedCoreVersion)) return@withContext null
        val file = File(entity.filePath)
        storageManager.readBytes(file)
    }

    suspend fun previousStateTimestamp(filePath: String, coreVersion: String): Long? = withContext(Dispatchers.IO) {
        try {
            DataInputStream(File("$filePath.previous").inputStream().buffered()).use {
                if (it.readUTF() != coreVersion || it.readInt() != STATE_FORMAT_VERSION) null else it.readLong()
            }
        } catch (e: java.io.IOException) { null }
    }

    suspend fun saveSram(platform: PlatformType, gameId: String, sramData: ByteArray): Boolean = withContext(Dispatchers.IO) {
        val dir = storageManager.getSramDir(platform, gameId)
        val file = File(dir, "save.srm")
        storageManager.atomicWrite(file, sramData)
    }

    suspend fun loadSramResult(platform: PlatformType, gameId: String): SramLoadResult = withContext(Dispatchers.IO) {
        val dir = storageManager.getSramDir(platform, gameId)
        val file = File(dir, "save.srm")
        val backup = File(dir, "save.srm.bak")
        if (file.exists() || backup.exists()) {
            val bytes = storageManager.readBytes(file)
            return@withContext if (bytes != null) SramLoadResult.Loaded(bytes) else SramLoadResult.ReadError
        }

        val game = gameDao.getGameEntity(gameId)
        val refs = gameDao.getPlatformGameUris(platform.id)
        val aliases = resolveAliases(gameId, game?.documentUri, refs).filter { it != gameId }
        val aliasFiles = aliases.map { alias ->
            File(storageManager.getSramDir(platform, alias), "save.srm")
        }.filter { f ->
            f.exists() || File(f.parentFile, "${f.name}.bak").exists()
        }.sortedByDescending { f ->
            maxOf(f.lastModified(), File(f.parentFile, "${f.name}.bak").lastModified())
        }

        if (aliasFiles.isEmpty()) return@withContext SramLoadResult.NotFound
        for (aliasFile in aliasFiles) {
            val bytes = storageManager.readBytes(aliasFile)
            if (bytes != null) return@withContext SramLoadResult.Loaded(bytes)
        }
        SramLoadResult.ReadError
    }

    suspend fun loadSram(platform: PlatformType, gameId: String): ByteArray? =
        (loadSramResult(platform, gameId) as? SramLoadResult.Loaded)?.bytes

    private fun SaveMetadataEntity.toDomain(): SaveMetadata {
        return SaveMetadata(
            id = id,
            gameId = gameId,
            coreId = coreId,
            coreVersion = coreVersion,
            formatVersion = formatVersion,
            saveType = try { SaveType.valueOf(saveType) } catch (e: Exception) { SaveType.MANUAL_STATE },
            slotIndex = slotIndex,
            timestamp = timestamp,
            filePath = filePath,
            thumbnailPath = thumbnailPath,
            sizeBytes = sizeBytes
        )
    }
}
