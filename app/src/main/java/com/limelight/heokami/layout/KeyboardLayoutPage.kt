package com.limelight.heokami.layout

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.text.Editable
import android.text.TextWatcher
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import com.limelight.R
import com.limelight.computers.ComputerDatabaseManager
import com.limelight.heokami.layout.KeyboardLayoutStore.ImportMode
import com.limelight.heokami.ui.PageUi
import com.limelight.nvstream.http.ComputerDetails
import com.limelight.nvstream.StreamConfiguration
import com.limelight.utils.AppToast
import com.limelight.utils.OverlayAlertDialog
import java.io.ByteArrayOutputStream
import java.io.IOException

/**
 * The "keyboard layouts" page: every layout as a card (use, rename, copy, export, delete, and
 * where it is used automatically), new layouts, and importing layout files.
 *
 * It is a view, not an Activity, so the stream can show it over the running stream
 * ([KeyboardLayoutOverlay]); Settings shows it in [KeyboardLayoutActivity]. [stream] is set when it
 * is opened from a stream: bindings then offer "this computer" / "this app", and the keyboard is
 * rebuilt whenever the active layout changes.
 */
class KeyboardLayoutPage(
    private val activity: Activity,
    private val stream: KeyboardLayoutContext?,
    private val host: Host,
) {
    interface Host {
        /** Leaves the page. */
        fun close()

        /** Starts a file picker; its result must come back through [onActivityResult]. */
        fun startForResult(intent: Intent, requestCode: Int)
    }

    private val ui = PageUi(activity)
    private val page: PageUi.Page = ui.page(
        activity.getString(R.string.layout_dialog_title), null,
        activity.getString(R.string.layout_page_new), { openNewPanel() },
        onBack = { host.close() },
    )

    val root: View get() = page.root

    /** A file picked for import, waiting for the user to choose how to import it. */
    private class PendingImport(val text: String, val fileName: String, val parsed: LayoutFormat.Parsed, var name: String)

    // State that survives re-rendering: open panels and typed text are never dropped by a refresh.
    private var expandedId: String? = null
    private var newPanelOpen = false
    private var newName: String? = null
    private val draftNames = HashMap<String, String>()
    private var pendingImport: PendingImport? = null
    private var exportId: String? = null
    private var computers: List<ComputerDetails>? = null

    init {
        val store = store()
        store.syncActive(workingCopy())     // so the active layout's button count is current
        expandedId = store.getActiveId()
        render()
    }

    private fun store() = LayoutProfileManager.get(activity)
    private fun workingCopy() = LayoutProfileManager.workingCopy(activity)
    private fun str(id: Int, vararg args: Any): String = activity.getString(id, *args)

    /** Opens the "new layout" panel (the stream menu's "+"). */
    fun openNewPanel() {
        newPanelOpen = true
        render()
        page.scroll.post { page.scroll.smoothScrollTo(0, 0) }
    }

    /** Back: closes an open panel first. Returns false when the page itself should close. */
    fun onBackPressed(): Boolean {
        if (pendingImport != null) {
            pendingImport = null
            render()
            return true
        }
        if (newPanelOpen) {
            newPanelOpen = false
            render()
            return true
        }
        return false
    }

    // ------------------------------------------------------------------------------ rendering

    private fun render() {
        val scrollY = page.scroll.scrollY
        val store = store()
        val content = page.content
        content.removeAllViews()

        val profiles = store.list()
        val activeId = store.getActiveId()
        val active = store.getActive()
        page.subtitle.text = if (active != null) str(R.string.layout_page_in_use, active.name) else ""
        page.subtitle.visibility = if (active != null) View.VISIBLE else View.GONE

        pendingImport?.let { renderImport(content, it) }
        if (newPanelOpen) renderNew(content)

        ui.section(content, str(R.string.layout_section_layouts))
        for (profile in profiles) {
            renderProfile(content, store, profile, profile.id == activeId, profiles.size > 1)
        }

        ui.section(content, str(R.string.layout_section_files))
        val files = ui.panel(content)
        ui.helper(files, str(R.string.layout_files_help), topMarginDp = 0)
        ui.button(files, str(R.string.layout_import_file), PageUi.ButtonStyle.PRIMARY) { pickImport() }
        if (activeId != null) {
            ui.button(files, str(R.string.layout_export_active), PageUi.ButtonStyle.SECONDARY) { pickExport(activeId) }
        }

        page.scroll.post { page.scroll.scrollTo(0, scrollY) }
    }

    private fun renderNew(content: LinearLayout) {
        val panel = ui.panel(content)
        panel.addView(ui.text(str(R.string.layout_new_title), 17f, ui.textPrimary, bold = true))
        val field = ui.field(panel, str(R.string.layout_field_name), str(R.string.layout_name_default_new),
            newName ?: str(R.string.layout_name_default_new))
        field.onChange { newName = it }
        ui.helper(panel, str(R.string.layout_new_help))
        ui.button(panel, str(R.string.layout_new_copy), PageUi.ButtonStyle.PRIMARY, topMarginDp = 16) { createNew(copy = true, field) }
        ui.button(panel, str(R.string.layout_new_blank), PageUi.ButtonStyle.SECONDARY) { createNew(copy = false, field) }
        ui.button(panel, str(android.R.string.cancel), PageUi.ButtonStyle.SECONDARY) {
            newPanelOpen = false
            newName = null
            render()
        }
    }

    private fun renderImport(content: LinearLayout, pending: PendingImport) {
        val panel = ui.panel(content)
        panel.addView(ui.text(str(R.string.layout_import_title, pending.fileName), 17f, ui.textPrimary, bold = true))
        val count = pending.parsed.elements.size
        var summary = activity.resources.getQuantityString(R.plurals.layout_element_count, count, count)
        if (pending.parsed.skipped > 0) {
            summary += " · " + activity.resources.getQuantityString(
                R.plurals.layout_import_skipped, pending.parsed.skipped, pending.parsed.skipped)
        }
        ui.helper(panel, summary, topMarginDp = 6)
        val field = ui.field(panel, str(R.string.layout_field_name), str(R.string.layout_name_default_new), pending.name)
        field.onChange { pending.name = it }
        ui.button(panel, str(R.string.layout_import_as_new), PageUi.ButtonStyle.PRIMARY, topMarginDp = 16) {
            doImport(pending, ImportMode.AS_NEW)
        }
        val activeName = store().getActive()?.name ?: ""
        ui.button(panel, str(R.string.layout_import_replace, activeName), PageUi.ButtonStyle.SECONDARY) {
            confirm(str(R.string.layout_import_replace_confirm_title), str(R.string.layout_import_replace_confirm_message, activeName),
                str(R.string.layout_import_replace_confirm)) { doImport(pending, ImportMode.REPLACE_ACTIVE) }
        }
        ui.button(panel, str(R.string.layout_import_append, activeName), PageUi.ButtonStyle.SECONDARY) {
            doImport(pending, ImportMode.APPEND_TO_ACTIVE)
        }
        ui.button(panel, str(android.R.string.cancel), PageUi.ButtonStyle.SECONDARY) {
            pendingImport = null
            render()
        }
    }

    private fun renderProfile(content: LinearLayout, store: KeyboardLayoutStore, profile: KeyboardLayoutStore.Profile,
                              isActive: Boolean, canDelete: Boolean) {
        val card = ui.panel(content, clickable = true)
        card.setOnClickListener {
            expandedId = if (expandedId == profile.id) null else profile.id
            render()
        }

        val header = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(ui.text(profile.name, 17f, ui.textPrimary, bold = true).apply { maxLines = 1 },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        if (isActive) header.addView(ui.text(str(R.string.layout_badge_in_use), 12f, ui.textSecondary, bold = true))
        card.addView(header)
        ui.helper(card, summaryOf(store, profile), topMarginDp = 6)

        if (expandedId != profile.id) return
        // The expanded part is not a click target: taps on its padding must not collapse the card.
        val details = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            isClickable = true
        }
        card.addView(details)
        ui.divider(details)

        if (!isActive) {
            ui.button(details, str(R.string.layout_action_use), PageUi.ButtonStyle.PRIMARY, topMarginDp = 0) { use(profile) }
        }

        val nameField = ui.field(details, str(R.string.layout_field_name), str(R.string.layout_name_default_new),
            draftNames[profile.id] ?: profile.name, firstInPanel = isActive)
        nameField.onChange { draftNames[profile.id] = it }
        ui.button(details, str(R.string.layout_save_name), PageUi.ButtonStyle.SECONDARY, topMarginDp = 8) {
            rename(profile, nameField)
        }
        ui.button(details, str(R.string.layout_duplicate), PageUi.ButtonStyle.SECONDARY) { duplicate(profile) }
        ui.button(details, str(R.string.layout_export_file), PageUi.ButtonStyle.SECONDARY) { pickExport(profile.id) }

        renderBindings(details, store, profile)

        if (isActive) {
            ui.button(details, str(R.string.layout_clear), PageUi.ButtonStyle.DANGER, topMarginDp = 18) {
                confirm(str(R.string.layout_clear_confirm_title), str(R.string.layout_clear_confirm_message, profile.name),
                    str(R.string.layout_clear)) { clear(profile) }
            }
        }
        if (canDelete) {
            ui.button(details, str(R.string.layout_action_delete), PageUi.ButtonStyle.DANGER, topMarginDp = if (isActive) 12 else 18) {
                confirm(str(R.string.layout_delete_confirm_title), str(R.string.layout_delete_confirm_message, profile.name),
                    str(R.string.layout_action_delete)) { delete(profile) }
            }
        }
    }

    /** "12 buttons · default · this computer · 2 apps" */
    private fun summaryOf(store: KeyboardLayoutStore, profile: KeyboardLayoutStore.Profile): String {
        val parts = ArrayList<String>()
        val count = store.elementCount(profile.id)
        parts.add(if (count >= 0) activity.resources.getQuantityString(R.plurals.layout_element_count, count, count)
            else str(R.string.layout_unreadable))
        if (store.getGlobalBinding() == profile.id) parts.add(str(R.string.layout_tag_global))
        for ((uuid, id) in store.getComputerBindings()) {
            if (id != profile.id) continue
            parts.add(if (uuid == stream?.computerUuid) str(R.string.layout_tag_computer) else computerName(uuid))
        }
        val apps = store.getAppBindings().count { it.profileId == profile.id }
        if (apps > 0) parts.add(activity.resources.getQuantityString(R.plurals.layout_tag_apps, apps, apps))
        return parts.joinToString(" · ")
    }

    private fun renderBindings(parent: LinearLayout, store: KeyboardLayoutStore, profile: KeyboardLayoutStore.Profile) {
        ui.section(parent, str(R.string.layout_section_auto))
        ui.helper(parent, str(R.string.layout_auto_help), topMarginDp = 0)

        bindSwitch(parent, str(R.string.layout_bind_default), store.getGlobalBinding() == profile.id) { on ->
            store.bindGlobal(if (on) profile.id else null)
        }

        val uuid = stream?.computerUuid
        if (stream != null && uuid != null) {
            val computer = stream.computerName ?: uuid
            bindSwitch(parent, str(R.string.layout_bind_this_computer, computer), store.getComputerBinding(uuid) == profile.id) { on ->
                store.bindComputer(uuid, if (on) profile.id else null)
            }
            if (stream.appId != StreamConfiguration.INVALID_APP_ID && !stream.appName.isNullOrEmpty()) {
                val app = stream.appName
                bindSwitch(parent, str(R.string.layout_bind_this_app, app),
                    store.getAppBinding(uuid, stream.appId)?.profileId == profile.id) { on ->
                    store.bindApp(uuid, stream.appId, app, if (on) profile.id else null)
                }
            }
        } else {
            for (pc in computers()) {
                val pcUuid = pc.uuid ?: continue
                bindSwitch(parent, str(R.string.layout_bind_on_computer, pc.name ?: pcUuid),
                    store.getComputerBinding(pcUuid) == profile.id) { on ->
                    store.bindComputer(pcUuid, if (on) profile.id else null)
                }
            }
        }

        // App bindings are made from a stream; here they can be seen and removed.
        for (binding in store.getAppBindings()) {
            if (binding.profileId != profile.id) continue
            if (binding.computerUuid == uuid && binding.appId == stream?.appId) continue
            bindSwitch(parent, str(R.string.layout_bind_app_on_computer, binding.appName, computerName(binding.computerUuid)), true) { on ->
                store.bindApp(binding.computerUuid, binding.appId, binding.appName, if (on) profile.id else null)
            }
        }
    }

    private fun bindSwitch(parent: LinearLayout, title: String, checked: Boolean, onChange: (Boolean) -> Unit) {
        val switch = ui.switchRow(parent, title, null, checked)
        switch.setOnCheckedChangeListener { view, on ->
            onChange(on)
            // Re-render after the switch has finished animating its own change.
            view.post { render() }
        }
    }

    private fun computers(): List<ComputerDetails> {
        computers?.let { return it }
        val list = try {
            val db = ComputerDatabaseManager(activity)
            try { db.allComputers } finally { db.close() }
        } catch (e: Exception) {
            Log.w(TAG, "Unable to read the saved computers", e)
            emptyList<ComputerDetails>()
        }
        return list.sortedBy { (it.name ?: "").lowercase() }.also { computers = it }
    }

    private fun computerName(uuid: String): String =
        computers().firstOrNull { it.uuid == uuid }?.name ?: str(R.string.layout_unknown_computer)

    // ------------------------------------------------------------------------------ actions

    private fun changedActive() {
        stream?.onLayoutChanged?.run()
    }

    private fun use(profile: KeyboardLayoutStore.Profile) {
        if (LayoutProfileManager.switchTo(activity, profile.id)) {
            toast(str(R.string.layout_switched, profile.name))
            changedActive()
        }
        render()
    }

    private fun rename(profile: KeyboardLayoutStore.Profile, field: EditText) {
        val store = store()
        store.rename(profile.id, field.text.toString())
        draftNames.remove(profile.id)
        hideKeyboard(field)
        val name = store.get(profile.id)?.name ?: ""
        toast(str(R.string.layout_renamed, name))
        render()
    }

    private fun duplicate(profile: KeyboardLayoutStore.Profile) {
        val copy = store().duplicate(profile.id, str(R.string.layout_name_default_copy, profile.name), workingCopy())
        if (copy != null) {
            toast(str(R.string.layout_created, copy.name))
            expandedId = copy.id
        }
        render()
    }

    private fun createNew(copy: Boolean, field: EditText) {
        val store = store()
        val name = field.text.toString()
        val created = if (copy) {
            store.saveWorkingCopyAsNew(name, workingCopy())
        } else {
            store.createBlank(name).also { store.switchTo(it.id, workingCopy()) }
        }
        hideKeyboard(field)
        newPanelOpen = false
        newName = null
        expandedId = created.id
        toast(str(R.string.layout_created, created.name))
        changedActive()
        render()
    }

    private fun clear(profile: KeyboardLayoutStore.Profile) {
        val store = store()
        if (store.getActiveId() != profile.id) return
        val wc = workingCopy()
        wc.replace(emptyMap())
        store.syncActive(wc)
        toast(str(R.string.layout_cleared, profile.name))
        changedActive()
        render()
    }

    private fun delete(profile: KeyboardLayoutStore.Profile) {
        val store = store()
        val wasActive = store.getActiveId() == profile.id
        if (store.delete(profile.id, workingCopy())) {
            toast(str(R.string.layout_deleted, profile.name))
            draftNames.remove(profile.id)
            if (expandedId == profile.id) expandedId = null
            if (wasActive) changedActive()
        } else {
            toast(str(R.string.layout_cannot_delete_last))
        }
        render()
    }

    private fun doImport(pending: PendingImport, mode: ImportMode) {
        val result = try {
            LayoutProfileManager.importText(activity, pending.text, mode, pending.name)
        } catch (e: LayoutFormat.InvalidLayoutException) {
            toast(problemText(e.problem))
            return
        }
        pendingImport = null
        expandedId = result.profile.id
        when (mode) {
            ImportMode.AS_NEW -> toast(str(R.string.layout_imported_new, result.profile.name))
            ImportMode.REPLACE_ACTIVE -> toast(str(R.string.layout_imported_replace, result.profile.name))
            ImportMode.APPEND_TO_ACTIVE -> toast(activity.resources.getQuantityString(
                R.plurals.layout_imported_append, result.imported, result.imported, result.profile.name))
        }
        if (mode != ImportMode.AS_NEW) changedActive()
        render()
    }

    // ------------------------------------------------------------------------------ files

    private fun pickImport() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType("*/*")
        launch(intent, REQUEST_IMPORT)
    }

    private fun pickExport(id: String) {
        val name = store().get(id)?.name ?: return
        exportId = id
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType("application/json")
            .putExtra(Intent.EXTRA_TITLE, fileNameFor(name))
        launch(intent, REQUEST_EXPORT)
    }

    private fun launch(intent: Intent, requestCode: Int) {
        try {
            host.startForResult(intent, requestCode)
        } catch (e: ActivityNotFoundException) {
            toast(str(R.string.layout_no_file_picker))
        }
    }

    /** Takes the result of a picker this page started. Returns false for other requests. */
    fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?): Boolean {
        if (requestCode != REQUEST_IMPORT && requestCode != REQUEST_EXPORT) return false
        val uri = data?.data
        if (resultCode != Activity.RESULT_OK || uri == null) {
            exportId = null
            return true
        }
        if (requestCode == REQUEST_IMPORT) onImportPicked(uri) else onExportPicked(uri)
        return true
    }

    private fun onImportPicked(uri: Uri) {
        val text = try {
            readText(uri)
        } catch (e: IOException) {
            Log.w(TAG, "Unable to read $uri", e)
            toast(str(R.string.layout_file_read_failed))
            return
        } catch (e: SecurityException) {
            Log.w(TAG, "Unable to read $uri", e)
            toast(str(R.string.layout_file_read_failed))
            return
        }
        val parsed = try {
            LayoutFormat.read(text)
        } catch (e: LayoutFormat.InvalidLayoutException) {
            toast(problemText(e.problem))
            return
        }
        val fileName = displayName(uri) ?: str(R.string.layout_unnamed_file)
        pendingImport = PendingImport(text, fileName, parsed, fileName.substringBeforeLast('.').ifBlank { fileName })
        newPanelOpen = false
        render()
        page.scroll.post { page.scroll.smoothScrollTo(0, 0) }
    }

    private fun onExportPicked(uri: Uri) {
        val id = exportId ?: return
        exportId = null
        val text = try {
            store().exportText(id, workingCopy())
        } catch (e: org.json.JSONException) {
            Log.w(TAG, "Unable to export $id", e)
            null
        }
        if (text == null) {
            toast(str(R.string.layout_export_failed))
            return
        }
        try {
            val out = activity.contentResolver.openOutputStream(uri, "wt") ?: throw IOException("No output stream for $uri")
            out.use { it.write(text.toByteArray(Charsets.UTF_8)) }
            toast(str(R.string.layout_exported, displayName(uri) ?: ""))
        } catch (e: Exception) {
            Log.w(TAG, "Unable to write $uri", e)
            toast(str(R.string.layout_export_failed))
        }
    }

    @Throws(IOException::class)
    private fun readText(uri: Uri): String {
        val input = activity.contentResolver.openInputStream(uri) ?: throw IOException("No input stream for $uri")
        input.use {
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(16 * 1024)
            while (true) {
                val n = it.read(buffer)
                if (n < 0) break
                out.write(buffer, 0, n)
                if (out.size() > MAX_FILE_BYTES) throw IOException("Layout file too large")
            }
            return out.toString("UTF-8").removePrefix(BOM)
        }
    }

    private fun displayName(uri: Uri): String? = try {
        activity.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst() && !c.isNull(0)) c.getString(0) else null
        }
    } catch (e: Exception) {
        null
    } ?: uri.lastPathSegment?.substringAfterLast('/')

    private fun fileNameFor(name: String): String =
        name.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_").trim().ifEmpty { "layout" } + ".json"

    private fun problemText(problem: LayoutFormat.Problem): String = when (problem) {
        LayoutFormat.Problem.NOT_JSON -> str(R.string.layout_problem_not_json)
        LayoutFormat.Problem.NOT_A_LAYOUT -> str(R.string.layout_problem_not_layout)
        LayoutFormat.Problem.NO_USABLE_ELEMENTS -> str(R.string.layout_problem_no_elements)
    }

    // ------------------------------------------------------------------------------ helpers

    private fun confirm(title: String, message: String, action: String, onConfirm: () -> Unit) {
        OverlayAlertDialog.Builder(activity)
            .setTitle(title)
            .setMessage(message)
            .setPositiveButton(action) { _, _ -> onConfirm() }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun hideKeyboard(view: View) {
        view.clearFocus()
        val imm = activity.getSystemService(Activity.INPUT_METHOD_SERVICE) as? android.view.inputmethod.InputMethodManager
        imm?.hideSoftInputFromWindow(view.windowToken, 0)
    }

    private fun toast(text: String) {
        AppToast.makeText(activity, text, AppToast.LENGTH_SHORT).show()
    }

    private fun EditText.onChange(onText: (String) -> Unit) {
        addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                onText(s?.toString() ?: "")
            }
        })
    }

    companion object {
        private const val TAG = "KeyboardLayouts"
        const val REQUEST_IMPORT = 0x4C01
        const val REQUEST_EXPORT = 0x4C02
        private const val MAX_FILE_BYTES = 8 * 1024 * 1024

        /** A UTF-8 byte-order mark some editors put at the start of text files. */
        private val BOM = 0xFEFF.toChar().toString()
    }
}
