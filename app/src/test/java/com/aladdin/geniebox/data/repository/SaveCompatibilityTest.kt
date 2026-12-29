package com.aladdin.geniebox.data.repository

import com.aladdin.geniebox.domain.model.CoreDescriptor
import com.aladdin.geniebox.domain.model.PlatformType
import com.aladdin.geniebox.domain.model.SaveMetadata
import com.aladdin.geniebox.domain.model.SaveType
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SaveCompatibilityTest {

    private val nesCore = CoreDescriptor(
        coreId = "fceumm",
        platform = PlatformType.NES,
        displayName = "FCEUmm",
        version = "1.0",
        soFileName = "libfceumm_libretro_android.so"
    )

    private fun sampleSave(
        coreId: String = "fceumm",
        coreVersion: String = "1.0",
        formatVersion: Int = SaveRepository.STATE_FORMAT_VERSION,
        slotIndex: Int = 0
    ) = SaveMetadata(
        id = "g1_${coreId}_slot_$slotIndex",
        gameId = "g1",
        coreId = coreId,
        coreVersion = coreVersion,
        formatVersion = formatVersion,
        saveType = if (slotIndex == 0) SaveType.AUTO_RESUME else SaveType.MANUAL_STATE,
        slotIndex = slotIndex,
        timestamp = 1_700_000_000_000L,
        filePath = "/tmp/slot_$slotIndex.state",
        thumbnailPath = null,
        sizeBytes = 1024L
    )

    @Test
    fun compatibleSaveMatchesCoreAndSlot() {
        val save = sampleSave(slotIndex = 0)
        assertTrue(SaveRepository.isCompatible(save, nesCore))
        assertTrue(SaveRepository.isCompatible(save, nesCore, slotIndex = 0))
        assertFalse(SaveRepository.isCompatible(save, nesCore, slotIndex = 1))
    }

    @Test
    fun rejectsMismatchedCoreVersionFormatOrNullCore() {
        assertFalse(SaveRepository.isCompatible(sampleSave(coreId = "snes9x"), nesCore))
        assertFalse(SaveRepository.isCompatible(sampleSave(coreVersion = "2.0"), nesCore))
        assertFalse(SaveRepository.isCompatible(sampleSave(formatVersion = 99), nesCore))
        assertFalse(SaveRepository.isCompatible(sampleSave(), null))
    }
}
