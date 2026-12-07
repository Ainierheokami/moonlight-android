package com.limelight.heokami.pref

import android.content.Context
import android.content.Intent
import android.preference.Preference
import android.util.AttributeSet
import com.limelight.heokami.backup.BackupRestoreActivity

/** Settings row that opens the backup and restore page. */
class BackupRestorePreference(context: Context, attrs: AttributeSet?) : Preference(context, attrs) {
    @Deprecated("Deprecated in Java")
    override fun onClick() {
        super.onClick()
        context.startActivity(Intent(context, BackupRestoreActivity::class.java))
    }
}
