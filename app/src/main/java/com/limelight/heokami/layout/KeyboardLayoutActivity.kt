package com.limelight.heokami.layout

import android.app.Activity
import android.content.Intent
import android.os.Bundle

/** [KeyboardLayoutPage] as its own screen, for Settings. */
class KeyboardLayoutActivity : Activity() {
    private lateinit var page: KeyboardLayoutPage

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        page = KeyboardLayoutPage(this, null, object : KeyboardLayoutPage.Host {
            override fun close() = finish()
            override fun startForResult(intent: Intent, requestCode: Int) = startActivityForResult(intent, requestCode)
        })
        setContentView(page.root)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (!page.onBackPressed()) super.onBackPressed()
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (!page.onActivityResult(requestCode, resultCode, data)) super.onActivityResult(requestCode, resultCode, data)
    }
}
