package com.aladdin.geniebox.feature.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdateParserTest {

    @Test
    fun versionComparisonHandlesSegmentsAndInvalidInput() {
        assertTrue(isNewer("1.0.6", "1.0.5"))
        assertTrue(isNewer("1.10.0", "1.9.9"))
        assertTrue(isNewer("1.0.5.1", "1.0.5"))
        assertFalse(isNewer("1.0.5", "1.0.5"))
        assertFalse(isNewer("1.0.4", "1.0.5"))
        assertFalse(isNewer("invalid", "1.0.5"))
        assertFalse(isNewer("1.0.6", "bad"))
    }

    @Test
    fun driveHostAllowlistRejectsUntrustedDomains() {
        assertTrue(isAllowedDriveDownloadHost("drive.google.com"))
        assertTrue(isAllowedDriveDownloadHost("DRIVE.USERCONTENT.GOOGLE.COM"))
        assertTrue(isAllowedDriveDownloadHost("doc-0s-12-docs.googleusercontent.com"))
        assertFalse(isAllowedDriveDownloadHost("evil-drive.google.com.example.com"))
        assertFalse(isAllowedDriveDownloadHost("googleusercontent.com.evil.org"))
        assertFalse(isAllowedDriveDownloadHost("example.com"))
    }

    @Test
    fun parseDriveFolderPicksHighestValidApkVersion() {
        val html = """
            <div class="flip-entries">
              <div id="entry-1AbCdEfGhIjKlMnOpQr" class="flip-entry">
                <div class="flip-entry-title">aladdin-geniebox-v1.0.5.apk</div>
              </div>
              <div id="entry-2ZyXwVuTsRqPoNmLkJi" class="flip-entry">
                <div class="flip-entry-title">aladdin-geniebox-v1.0.6.apk</div>
              </div>
              <div id="entry-3NotesFileId1234567" class="flip-entry">
                <div class="flip-entry-title">changelog-v9.9.9.txt</div>
              </div>
              <div id="entry-short" class="flip-entry">
                <div class="flip-entry-title">aladdin-geniebox-v9.9.9.apk</div>
              </div>
              <div id="entry-4MalformedVer123456" class="flip-entry">
                <div class="flip-entry-title">aladdin-geniebox-v9.8.7.6.5.apk</div>
              </div>
            </div>
        """.trimIndent()

        val candidate = parseDriveFolder(html)
        assertNotNull(candidate)
        assertEquals("1.0.6", candidate!!.version)
        assertEquals(UpdateSource.GOOGLE_DRIVE, candidate.source)
        assertEquals("2ZyXwVuTsRqPoNmLkJi", candidate.fileId)
        assertNull(parseDriveFolder("<div class=\"flip-entries\"></div>"))
    }
}
