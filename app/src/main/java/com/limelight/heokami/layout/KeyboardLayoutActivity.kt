package com.limelight.heokami.layout

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import com.limelight.nvstream.StreamConfiguration

/**
 * [KeyboardLayoutPage] as its own screen: for Settings, and from a computer's or an app's long-press
 * menu ([intent]), where layouts can then be bound to that computer or app.
 */
class KeyboardLayoutActivity : Activity() {
    private lateinit var page: KeyboardLayoutPage

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        page = KeyboardLayoutPage(this, target(), object : KeyboardLayoutPage.Host {
            override fun close() = finish()
            override fun startForResult(intent: Intent, requestCode: Int) = startActivityForResult(intent, requestCode)
        })
        setContentView(page.root)
    }

    private fun target(): KeyboardLayoutContext? {
        val uuid = intent.getStringExtra(EXTRA_UUID) ?: return null
        return KeyboardLayoutContext(uuid, intent.getStringExtra(EXTRA_COMPUTER),
            intent.getIntExtra(EXTRA_APP_ID, StreamConfiguration.INVALID_APP_ID), intent.getStringExtra(EXTRA_APP)) {}
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (!page.onBackPressed()) super.onBackPressed()
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (!page.onActivityResult(requestCode, resultCode, data)) super.onActivityResult(requestCode, resultCode, data)
    }

    companion object {
        private const val EXTRA_UUID = "computer_uuid"
        private const val EXTRA_COMPUTER = "computer_name"
        private const val EXTRA_APP_ID = "app_id"
        private const val EXTRA_APP = "app_name"

        @JvmStatic
        fun intent(context: Context, uuid: String, computerName: String?, appId: Int, appName: String?): Intent =
            Intent(context, KeyboardLayoutActivity::class.java)
                .putExtra(EXTRA_UUID, uuid)
                .putExtra(EXTRA_COMPUTER, computerName)
                .putExtra(EXTRA_APP_ID, appId)
                .putExtra(EXTRA_APP, appName)
    }
}
