package com.limelight.heokami.pref

import android.content.Context
import android.content.Intent
import android.preference.Preference
import android.util.AttributeSet
import com.limelight.heokami.layout.KeyboardLayoutActivity

/** Settings row that opens the keyboard layouts page (outside a stream). */
class LayoutProfilesPreference(context: Context, attrs: AttributeSet?) : Preference(context, attrs) {
    @Deprecated("Deprecated in Java")
    override fun onClick() {
        super.onClick()
        context.startActivity(Intent(context, KeyboardLayoutActivity::class.java))
    }
}
