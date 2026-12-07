package com.limelight.heokami

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupInspectTest {
    @Test
    fun describesWhatABackupHolds() {
        val info = SystemSettingsBackupHelper.inspectBackup("""
            {"metadata":{"backup_time":1700000000000,"format_version":2},
             "preferences":{},"computers":[{"uuid":"a"},{"uuid":"b"}],
             "layout_profiles":{},"credentials_enc":"xx"}
        """)
        assertTrue(info.needsPassword)
        assertFalse(info.hasLegacyCredentials)
        assertEquals(1700000000000L, info.backupTime)
        assertTrue(info.hasSettings)
        assertEquals(2, info.computerCount)
        assertTrue(info.hasLayouts)
    }

    @Test
    fun olderBackupsWithoutMetadataStillRead() {
        val info = SystemSettingsBackupHelper.inspectBackup("""{"preferences":{"a":1},"credentials":"old"}""")
        assertFalse(info.needsPassword)
        assertTrue(info.hasLegacyCredentials)
        assertNull(info.backupTime)
        assertEquals(0, info.computerCount)
        assertFalse(info.hasLayouts)
    }

    @Test(expected = InvalidBackupException::class)
    fun aLayoutFileIsNotABackup() {
        SystemSettingsBackupHelper.inspectBackup("""{"metadata":{"format_version":2},"elements":[]}""")
    }

    @Test(expected = InvalidBackupException::class)
    fun textThatIsNotJsonIsNotABackup() {
        SystemSettingsBackupHelper.inspectBackup("hello")
    }
}
