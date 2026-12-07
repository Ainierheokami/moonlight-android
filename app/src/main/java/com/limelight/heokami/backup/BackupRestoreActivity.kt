package com.limelight.heokami.backup

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.text.InputType
import android.text.format.DateFormat
import android.util.Log
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import com.limelight.PcView
import com.limelight.R
import com.limelight.heokami.InvalidBackupException
import com.limelight.heokami.SystemSettingsBackupHelper
import com.limelight.heokami.WrongPasswordException
import com.limelight.heokami.ui.PageUi
import com.limelight.utils.AppExecutors
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Backing up and restoring settings, the saved computers, keyboard layouts and (with a password)
 * the pairing credentials. One page: the password is typed here, the file is picked with the
 * system picker, and a restore shows what the file holds before anything is replaced.
 */
class BackupRestoreActivity : Activity() {
    private lateinit var ui: PageUi
    private lateinit var page: PageUi.Page

    /** A backup file picked for restoring. */
    private class Picked(val name: String, val text: String, val info: SystemSettingsBackupHelper.BackupInfo)

    private enum class Phase { IDLE, WORKING, DONE }

    // Kept across re-renders; typed passwords stay in their fields.
    private var backupPhase = Phase.IDLE
    private var backupStatus: String? = null
    private var backupStatusIsError = false
    private var picked: Picked? = null
    private var restorePhase = Phase.IDLE
    private var restoreStatus: String? = null
    private var restoreStatusIsError = false
    private var restoredCredentials = false

    private lateinit var backupPassword: EditText
    private lateinit var backupConfirm: EditText
    private lateinit var restorePassword: EditText

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ui = PageUi(this)
        page = ui.page(getString(R.string.category_backup_restore), getString(R.string.backup_page_subtitle))
        backupPassword = passwordField(R.string.backup_password_hint)
        backupConfirm = passwordField(R.string.backup_password_confirm_hint)
        restorePassword = passwordField(R.string.backup_password_hint)
        setContentView(page.root)
        render()
    }

    override fun onDestroy() {
        // Do not leave the passwords in the fields' buffers longer than needed.
        backupPassword.text.clear()
        backupConfirm.text.clear()
        restorePassword.text.clear()
        super.onDestroy()
    }

    // ------------------------------------------------------------------------------ rendering

    private fun render() {
        val content = page.content
        detach(backupPassword, backupConfirm, restorePassword)
        content.removeAllViews()

        ui.section(content, getString(R.string.backup_section_backup))
        val backup = ui.panel(content)
        backup.addView(ui.text(getString(R.string.backup_help), 13f, ui.textLabel))
        addField(backup, getString(R.string.backup_password_label), backupPassword)
        addField(backup, null, backupConfirm)
        ui.helper(backup, getString(R.string.backup_password_optional))
        val backupButton = ui.button(backup, getString(R.string.backup_action_save), PageUi.ButtonStyle.PRIMARY, topMarginDp = 16) { startBackup() }
        backupButton.isEnabled = backupPhase != Phase.WORKING
        backupStatus?.let { ui.helper(backup, it, topMarginDp = 10, color = if (backupStatusIsError) ui.textDanger else ui.textLabel) }

        ui.section(content, getString(R.string.restore_section))
        val restore = ui.panel(content)
        restore.addView(ui.text(getString(R.string.restore_help), 13f, ui.textLabel))
        if (restorePhase != Phase.DONE) {
            val pick = ui.button(restore, getString(if (picked == null) R.string.restore_pick else R.string.restore_pick_other),
                if (picked == null) PageUi.ButtonStyle.PRIMARY else PageUi.ButtonStyle.SECONDARY, topMarginDp = 16) { pickRestore() }
            pick.isEnabled = restorePhase != Phase.WORKING
        }
        picked?.let { renderPicked(content, it) }
    }

    private fun renderPicked(content: LinearLayout, file: Picked) {
        val panel = ui.panel(content)
        panel.addView(ui.text(file.name, 17f, ui.textPrimary, bold = true))
        file.info.backupTime?.let {
            ui.helper(panel, getString(R.string.restore_backup_time, formatTime(it)), topMarginDp = 6)
        }
        ui.helper(panel, contentsOf(file.info), topMarginDp = 4)

        when (restorePhase) {
            Phase.DONE -> {
                ui.divider(panel)
                panel.addView(ui.text(getString(if (restoredCredentials) R.string.restore_credentials_success
                    else R.string.restore_settings_only_success), 15f, ui.textPrimary, bold = true))
                if (!restoredCredentials) ui.helper(panel, getString(R.string.restore_settings_only_note))
                ui.helper(panel, getString(R.string.restore_restart_help))
                ui.button(panel, getString(R.string.restore_restart_now), PageUi.ButtonStyle.PRIMARY, topMarginDp = 16) { restartApp() }
            }
            else -> {
                val working = restorePhase == Phase.WORKING
                if (file.info.needsPassword) {
                    ui.helper(panel, getString(R.string.restore_password_message), topMarginDp = 12)
                    addField(panel, getString(R.string.restore_password_label), restorePassword)
                    ui.button(panel, getString(R.string.restore_action_all), PageUi.ButtonStyle.PRIMARY, topMarginDp = 16) {
                        restore(file, withPassword = true)
                    }.isEnabled = !working
                    ui.button(panel, getString(R.string.restore_skip_credentials), PageUi.ButtonStyle.SECONDARY) {
                        restore(file, withPassword = false)
                    }.isEnabled = !working
                } else {
                    ui.button(panel, getString(R.string.restore_action_restore), PageUi.ButtonStyle.PRIMARY, topMarginDp = 16) {
                        restore(file, withPassword = false)
                    }.isEnabled = !working
                }
                ui.button(panel, getString(android.R.string.cancel), PageUi.ButtonStyle.SECONDARY) {
                    picked = null
                    restoreStatus = null
                    restorePassword.text.clear()
                    render()
                }.isEnabled = !working
            }
        }
        restoreStatus?.let { ui.helper(panel, it, topMarginDp = 10, color = if (restoreStatusIsError) ui.textDanger else ui.textLabel) }
    }

    /** "Settings · 3 computers · keyboard layouts · pairing credentials" */
    private fun contentsOf(info: SystemSettingsBackupHelper.BackupInfo): String {
        val parts = ArrayList<String>()
        if (info.hasSettings) parts.add(getString(R.string.restore_has_settings))
        parts.add(resources.getQuantityString(R.plurals.restore_computers, info.computerCount, info.computerCount))
        if (info.hasLayouts) parts.add(getString(R.string.restore_has_layouts))
        when {
            info.needsPassword -> parts.add(getString(R.string.restore_has_credentials_password))
            info.hasLegacyCredentials -> parts.add(getString(R.string.restore_has_credentials))
            else -> parts.add(getString(R.string.restore_no_credentials))
        }
        return parts.joinToString(" · ")
    }

    private fun passwordField(hint: Int): EditText = EditText(this).apply {
        setHint(hint)
        isSingleLine = true
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        typeface = android.graphics.Typeface.DEFAULT     // a password input type switches to monospace
        setTextColor(ui.textPrimary)
        setHintTextColor(ui.textSecondary)
        textSize = 15f
        setBackgroundResource(R.drawable.add_pc_input_background)
        setPadding(ui.dp(14), ui.dp(12), ui.dp(14), ui.dp(12))
    }

    /** Places a kept field (its text survives re-rendering) under an optional label. */
    private fun addField(parent: LinearLayout, label: String?, field: EditText) {
        if (label != null) {
            parent.addView(ui.text(label, 13f, ui.textLabel, bold = true), LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = ui.dp(16) })
        }
        parent.addView(field, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, ui.dp(50)).apply {
            topMargin = ui.dp(8)
        })
    }

    private fun detach(vararg views: View) {
        for (view in views) (view.parent as? LinearLayout)?.removeView(view)
    }

    // ------------------------------------------------------------------------------ backup

    private fun startBackup() {
        if (!sameText(backupPassword.text, backupConfirm.text)) {
            backupStatus = getString(R.string.backup_password_mismatch)
            backupStatusIsError = true
            render()
            return
        }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType("application/json")
            .putExtra(Intent.EXTRA_TITLE, "Moonlight_Backup_$stamp.json")
        launch(intent, REQUEST_BACKUP)
    }

    private fun writeBackup(uri: Uri) {
        val password = backupPassword.text.toCharArray()
        backupPhase = Phase.WORKING
        backupStatus = getString(R.string.backup_in_progress)
        backupStatusIsError = false
        render()
        AppExecutors.execute {
            var withCredentials = false
            val error = try {
                val text = SystemSettingsBackupHelper.exportSystemBackup(this, if (password.isEmpty()) null else password)
                    ?: throw IOException("The backup came out empty")
                // The credentials are left out when there are none yet, password or not.
                withCredentials = SystemSettingsBackupHelper.inspectBackup(text).needsPassword
                val out = contentResolver.openOutputStream(uri, "wt") ?: throw IOException("No output stream for $uri")
                out.use { it.write(text.toByteArray(Charsets.UTF_8)) }
                null
            } catch (e: Exception) {
                Log.e(TAG, "Backup failed", e)
                e
            } finally {
                password.fill('\u0000')
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                backupPhase = Phase.IDLE
                if (error == null) {
                    backupStatus = getString(if (withCredentials) R.string.backup_saved_with_credentials else R.string.backup_saved_settings_only,
                        displayName(uri) ?: "")
                    backupStatusIsError = false
                    backupPassword.text.clear()
                    backupConfirm.text.clear()
                } else {
                    backupStatus = getString(R.string.backup_save_error_retry)
                    backupStatusIsError = true
                }
                render()
            }
        }
    }

    // ------------------------------------------------------------------------------ restore

    private fun pickRestore() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType("*/*")
        launch(intent, REQUEST_RESTORE)
    }

    private fun onRestorePicked(uri: Uri) {
        val name = displayName(uri) ?: getString(R.string.layout_unnamed_file)
        val text = try {
            readText(uri)
        } catch (e: Exception) {
            Log.w(TAG, "Unable to read $uri", e)
            showPickError(getString(R.string.layout_file_read_failed))
            return
        }
        val info = try {
            SystemSettingsBackupHelper.inspectBackup(text)
        } catch (e: InvalidBackupException) {
            showPickError(getString(R.string.restore_invalid_file))
            return
        }
        picked = Picked(name, text, info)
        restoreStatus = null
        restorePassword.text.clear()
        render()
        page.scroll.post { page.scroll.smoothScrollTo(0, page.content.height) }
    }

    private fun showPickError(message: String) {
        picked = null
        render()
        com.limelight.utils.AppToast.makeText(this, message, com.limelight.utils.AppToast.LENGTH_LONG).show()
    }

    private fun restore(file: Picked, withPassword: Boolean) {
        val password = if (withPassword) restorePassword.text.toCharArray() else null
        if (password != null && password.isEmpty()) {
            restoreStatus = getString(R.string.restore_password_empty)
            restoreStatusIsError = true
            render()
            return
        }
        restorePhase = Phase.WORKING
        restoreStatus = getString(R.string.restore_in_progress)
        restoreStatusIsError = false
        render()
        AppExecutors.execute {
            var result: SystemSettingsBackupHelper.RestoreResult? = null
            var wrongPassword = false
            try {
                result = SystemSettingsBackupHelper.importSystemBackup(this, file.text, password)
            } catch (e: WrongPasswordException) {
                wrongPassword = true
            } catch (e: Exception) {
                Log.e(TAG, "Restore failed", e)
            } finally {
                password?.fill('\u0000')
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                when {
                    wrongPassword -> {
                        restorePhase = Phase.IDLE
                        restoreStatus = getString(R.string.restore_password_wrong)
                        restoreStatusIsError = true
                    }
                    result == null -> {
                        restorePhase = Phase.IDLE
                        restoreStatus = getString(R.string.restore_failed)
                        restoreStatusIsError = true
                    }
                    else -> {
                        restorePhase = Phase.DONE
                        restoredCredentials = result == SystemSettingsBackupHelper.RestoreResult.CREDENTIALS_RESTORED
                        restoreStatus = null
                        restorePassword.text.clear()
                    }
                }
                render()
            }
        }
    }

    /** Restored settings, computers and credentials are read at start-up: start the app again. */
    private fun restartApp() {
        val intent = Intent(this, PcView::class.java)
        intent.flags = Intent.FLAG_ACTIVITY_CLEAR_TASK or Intent.FLAG_ACTIVITY_NEW_TASK
        startActivity(intent)
        finish()
    }

    // ------------------------------------------------------------------------------ files

    private fun launch(intent: Intent, requestCode: Int) {
        try {
            startActivityForResult(intent, requestCode)
        } catch (e: ActivityNotFoundException) {
            com.limelight.utils.AppToast.makeText(this, getString(R.string.layout_no_file_picker), com.limelight.utils.AppToast.LENGTH_LONG).show()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        val uri = data?.data
        if (resultCode != RESULT_OK || uri == null) {
            super.onActivityResult(requestCode, resultCode, data)
            return
        }
        when (requestCode) {
            REQUEST_BACKUP -> writeBackup(uri)
            REQUEST_RESTORE -> onRestorePicked(uri)
            else -> super.onActivityResult(requestCode, resultCode, data)
        }
    }

    @Throws(IOException::class)
    private fun readText(uri: Uri): String {
        val input = contentResolver.openInputStream(uri) ?: throw IOException("No input stream for $uri")
        input.use {
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(16 * 1024)
            while (true) {
                val n = it.read(buffer)
                if (n < 0) break
                out.write(buffer, 0, n)
                if (out.size() > MAX_FILE_BYTES) throw IOException("Backup file too large")
            }
            return out.toString("UTF-8")
        }
    }

    private fun displayName(uri: Uri): String? = try {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst() && !c.isNull(0)) c.getString(0) else null
        }
    } catch (e: Exception) {
        null
    } ?: uri.lastPathSegment?.substringAfterLast('/')

    private fun formatTime(millis: Long): String =
        DateFormat.getMediumDateFormat(this).format(Date(millis)) + " " + DateFormat.getTimeFormat(this).format(Date(millis))

    /** Compares the two password fields without copying them into Strings. */
    private fun sameText(a: CharSequence, b: CharSequence): Boolean {
        if (a.length != b.length) return false
        for (i in a.indices) if (a[i] != b[i]) return false
        return true
    }

    private fun android.text.Editable.toCharArray(): CharArray {
        val out = CharArray(length)
        getChars(0, length, out, 0)
        return out
    }

    companion object {
        private const val TAG = "BackupRestore"
        private const val REQUEST_BACKUP = 0x4B01
        private const val REQUEST_RESTORE = 0x4B02
        private const val MAX_FILE_BYTES = 32 * 1024 * 1024
    }
}
