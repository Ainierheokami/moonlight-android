package com.limelight.heokami.layout

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.TreeMap
import java.util.UUID

/**
 * Named virtual-keyboard layouts and which one applies where.
 *
 * The keyboard keeps reading and writing one set of elements, the "working copy" (the `OSK`
 * SharedPreferences). A layout is a stored snapshot of such a set. Editing always changes the
 * working copy, which belongs to the *active* layout; its snapshot is brought up to date whenever
 * the active layout changes, is copied or exported. Switching is therefore: store the working copy
 * into the active layout, load the target into the working copy.
 *
 * Layouts can be bound to the whole app (global default), to a computer, or to one app of a
 * computer; the most specific binding wins. No Android dependencies, so it is unit tested.
 *
 * On disk: `index.json` (layouts, active id, bindings) and one `<id>.json` per layout in the
 * layout file format ([LayoutFormat]). Files are replaced atomically.
 */
class KeyboardLayoutStore @JvmOverloads constructor(
    private val dir: File,
    private val ids: IdGenerator = IdGenerator { UUID.randomUUID().toString() },
    private val clock: Clock = Clock { System.currentTimeMillis() },
) {
    /** The keyboard's current elements, keyed by element id. Implemented over the OSK prefs. */
    interface WorkingCopy {
        fun read(): Map<Int, String>

        fun replace(elements: Map<Int, String>)
    }

    fun interface IdGenerator {
        fun newId(): String
    }

    fun interface Clock {
        fun now(): Long
    }

    class Profile internal constructor(
        @JvmField val id: String,
        @JvmField val name: String,
        @JvmField val createdAt: Long,
        @JvmField val updatedAt: Long,
    )

    class AppBinding internal constructor(
        @JvmField val computerUuid: String,
        @JvmField val appId: Int,
        @JvmField val appName: String,
        @JvmField val profileId: String,
    )

    /** How imported layout text is used. */
    enum class ImportMode {
        /** A new layout; the active one is left alone. */
        AS_NEW,

        /** The active layout's elements are replaced. */
        REPLACE_ACTIVE,

        /** The elements are added to the active layout (ids that clash are renumbered). */
        APPEND_TO_ACTIVE,
    }

    class ImportResult internal constructor(
        /** The layout that received the elements. */
        @JvmField val profile: Profile,
        @JvmField val imported: Int,
        @JvmField val skipped: Int,
    )

    private val profiles = ArrayList<Profile>()
    private var activeId: String? = null
    private var globalBinding: String? = null
    private val computerBindings = LinkedHashMap<String, String>()
    private val appBindings = LinkedHashMap<String, AppBinding>()
    private var loaded = false

    // ---------------------------------------------------------------- lifecycle

    /**
     * Loads the index, or on first use (or if it is unreadable) creates it with a single layout
     * holding whatever the keyboard currently has, so existing users keep their layout.
     */
    @Synchronized
    fun ensureInitialized(workingCopy: WorkingCopy, defaultName: String) {
        if (loaded) return
        if (!loadIndex()) {
            profiles.clear()
            computerBindings.clear()
            appBindings.clear()
            globalBinding = null
            activeId = writeNewProfile(defaultName, workingCopy.read()).id
            saveIndex()
        }
        loaded = true
    }

    // ---------------------------------------------------------------- queries

    @Synchronized
    fun list(): List<Profile> = ArrayList(profiles)

    @Synchronized
    fun getActiveId(): String? = activeId

    @Synchronized
    fun get(id: String?): Profile? = find(id)

    @Synchronized
    fun getActive(): Profile? = find(activeId)

    // ---------------------------------------------------------------- layout operations

    /** Stores the working copy into the active layout. Cheap; call before anything that copies. */
    @Synchronized
    fun syncActive(workingCopy: WorkingCopy) {
        val active = find(activeId) ?: return
        writeElements(active.id, workingCopy.read())
        touch(active.id)
        saveIndex()
    }

    @Synchronized
    fun createBlank(name: String?): Profile {
        val profile = writeNewProfile(name, TreeMap())
        saveIndex()
        return profile
    }

    /** Forks what is on screen into a new layout and makes it the active one. */
    @Synchronized
    fun saveWorkingCopyAsNew(name: String?, workingCopy: WorkingCopy): Profile {
        syncActive(workingCopy)
        val profile = writeNewProfile(name, workingCopy.read())
        activeId = profile.id
        saveIndex()
        return profile
    }

    @Synchronized
    fun duplicate(id: String, name: String?, workingCopy: WorkingCopy): Profile? {
        if (find(id) == null) return null
        if (id == activeId) syncActive(workingCopy)
        val elements = readElements(id) ?: return null
        val profile = writeNewProfile(name, elements)
        saveIndex()
        return profile
    }

    /** Layout text stored as a new layout, without validation beyond parsing. */
    @Synchronized
    @Throws(JSONException::class)
    fun importProfile(name: String?, layoutText: String): Profile {
        val profile = writeNewProfile(name, LayoutFormat.read(layoutText).elements)
        saveIndex()
        return profile
    }

    /**
     * Imports layout text. [name] names the new layout for [ImportMode.AS_NEW] and is ignored
     * otherwise. Throws [LayoutFormat.InvalidLayoutException] without changing anything when the
     * text is not a usable layout.
     */
    @Synchronized
    @Throws(LayoutFormat.InvalidLayoutException::class)
    fun importText(text: String, mode: ImportMode, name: String?, workingCopy: WorkingCopy): ImportResult {
        val parsed = LayoutFormat.read(text)
        val profile = when (mode) {
            ImportMode.AS_NEW -> writeNewProfile(name, parsed.elements).also { saveIndex() }
            ImportMode.REPLACE_ACTIVE -> {
                workingCopy.replace(parsed.elements)
                syncActive(workingCopy)
                find(activeId)
            }
            ImportMode.APPEND_TO_ACTIVE -> {
                workingCopy.replace(LayoutFormat.append(workingCopy.read(), parsed.elements))
                syncActive(workingCopy)
                find(activeId)
            }
        } ?: throw IllegalStateException("No active layout")
        return ImportResult(profile, parsed.elements.size, parsed.skipped)
    }

    @Synchronized
    fun rename(id: String, name: String?): Boolean {
        val index = indexOf(id)
        if (index < 0) return false
        val old = profiles[index]
        profiles[index] = Profile(old.id, uniqueName(name, id), old.createdAt, clock.now())
        saveIndex()
        return true
    }

    /**
     * Deletes a layout (never the last one). If it was active, the first remaining layout is
     * loaded into the working copy. Bindings that pointed at it are dropped.
     */
    @Synchronized
    fun delete(id: String, workingCopy: WorkingCopy): Boolean {
        val index = indexOf(id)
        if (index < 0 || profiles.size <= 1) return false
        val wasActive = id == activeId
        if (!wasActive) syncActive(workingCopy)
        profiles.removeAt(index)
        File(dir, "$id.json").delete()
        removeBindingsTo(id)

        if (wasActive) {
            val next = profiles[0].id
            workingCopy.replace(readElements(next) ?: TreeMap())
            activeId = next
        }
        saveIndex()
        return true
    }

    /** Makes [id] the active layout: stores the working copy, then loads the target. */
    @Synchronized
    fun switchTo(id: String, workingCopy: WorkingCopy): Boolean {
        if (find(id) == null) return false
        if (id == activeId) return true
        val target = readElements(id) ?: return false
        syncActive(workingCopy)
        workingCopy.replace(target)
        activeId = id
        saveIndex()
        return true
    }

    /** The layout as layout file text, or null if it does not exist. */
    @Synchronized
    @Throws(JSONException::class)
    fun exportText(id: String, workingCopy: WorkingCopy): String? {
        if (find(id) == null) return null
        if (id == activeId) syncActive(workingCopy)
        val elements = readElements(id) ?: return null
        return LayoutFormat.toJson(elements, clock.now()).toString(4)
    }

    /** How many elements a stored layout has (the active one as of its last sync), or -1 if unreadable. */
    @Synchronized
    fun elementCount(id: String): Int = if (find(id) == null) -1 else readElements(id)?.size ?: -1

    /** A stored layout's elements (id → element JSON), the active one as of its last sync; null if unreadable. */
    @Synchronized
    fun elements(id: String): Map<Int, String>? = if (find(id) == null) null else readElements(id)

    // ---------------------------------------------------------------- bindings

    @Synchronized
    fun bindGlobal(profileId: String?) {
        globalBinding = if (profileId != null && find(profileId) != null) profileId else null
        saveIndex()
    }

    @Synchronized
    fun bindComputer(computerUuid: String?, profileId: String?) {
        if (computerUuid == null) return
        if (profileId != null && find(profileId) != null) {
            computerBindings[computerUuid] = profileId
        } else {
            computerBindings.remove(computerUuid)
        }
        saveIndex()
    }

    @Synchronized
    fun bindApp(computerUuid: String?, appId: Int, appName: String?, profileId: String?) {
        if (computerUuid == null) return
        val key = appKey(computerUuid, appId)
        if (profileId != null && find(profileId) != null) {
            appBindings[key] = AppBinding(computerUuid, appId, appName ?: "", profileId)
        } else {
            appBindings.remove(key)
        }
        saveIndex()
    }

    @Synchronized
    fun getGlobalBinding(): String? = globalBinding

    @Synchronized
    fun getComputerBinding(computerUuid: String?): String? = computerBindings[computerUuid]

    @Synchronized
    fun getAppBinding(computerUuid: String?, appId: Int): AppBinding? =
        computerUuid?.let { appBindings[appKey(it, appId)] }

    @Synchronized
    fun getComputerBindings(): Map<String, String> = LinkedHashMap(computerBindings)

    @Synchronized
    fun getAppBindings(): List<AppBinding> = ArrayList(appBindings.values)

    /**
     * The layout for this session: the app binding, else the computer binding, else the global
     * default, else null (keep whatever is active). An app binding also matches by name if the
     * app id changed on the host (ids are not stable on every host).
     */
    @Synchronized
    fun resolve(computerUuid: String?, appId: Int, appName: String?): String? {
        var candidate: String? = null
        if (computerUuid != null) {
            var app = appBindings[appKey(computerUuid, appId)]
            if (app == null && !appName.isNullOrEmpty()) {
                app = appBindings.values.firstOrNull { it.computerUuid == computerUuid && it.appName == appName }
            }
            candidate = app?.profileId ?: computerBindings[computerUuid]
        }
        if (candidate == null) candidate = globalBinding
        return if (candidate != null && find(candidate) != null) candidate else null
    }

    /** Activates the layout bound to this computer/app, if any. Returns the active id. */
    @Synchronized
    fun applyForSession(computerUuid: String?, appId: Int, appName: String?, workingCopy: WorkingCopy): String? {
        val resolved = resolve(computerUuid, appId, appName)
        if (resolved != null && resolved != activeId) switchTo(resolved, workingCopy)
        return activeId
    }

    // ---------------------------------------------------------------- storage

    private fun find(id: String?): Profile? = profiles.firstOrNull { it.id == id }

    private fun indexOf(id: String?): Int = profiles.indexOfFirst { it.id == id }

    private fun touch(id: String) {
        val index = indexOf(id)
        if (index >= 0) {
            val old = profiles[index]
            profiles[index] = Profile(old.id, old.name, old.createdAt, clock.now())
        }
    }

    private fun writeNewProfile(name: String?, elements: Map<Int, String>): Profile {
        val id = ids.newId()
        val now = clock.now()
        val profile = Profile(id, uniqueName(name, null), now, now)
        writeElements(id, elements)
        profiles.add(profile)
        return profile
    }

    private fun uniqueName(requested: String?, ignoreId: String?): String {
        val base = requested?.trim()?.takeIf { it.isNotEmpty() } ?: "Layout"
        var candidate = base
        var n = 2
        while (profiles.any { it.name.equals(candidate, ignoreCase = true) && it.id != ignoreId }) {
            candidate = "$base (${n++})"
        }
        return candidate
    }

    private fun removeBindingsTo(id: String) {
        if (id == globalBinding) globalBinding = null
        // Iterators, not removeIf: Collection.removeIf needs API 24 and minSdk is 21.
        val computers = computerBindings.values.iterator()
        while (computers.hasNext()) if (computers.next() == id) computers.remove()
        val apps = appBindings.values.iterator()
        while (apps.hasNext()) if (apps.next().profileId == id) apps.remove()
    }

    private fun writeElements(id: String, elements: Map<Int, String>) {
        try {
            writeAtomically(File(dir, "$id.json"), LayoutFormat.toJson(elements).toString())
        } catch (e: JSONException) {
            throw IllegalStateException("Unable to store layout $id", e)
        } catch (e: IOException) {
            throw IllegalStateException("Unable to store layout $id", e)
        }
    }

    /** Null if the layout file is missing or unreadable. */
    private fun readElements(id: String): Map<Int, String>? = try {
        readFile(File(dir, "$id.json"))?.let { LayoutFormat.readStored(it) }
    } catch (e: JSONException) {
        null
    } catch (e: IOException) {
        null
    }

    private fun loadIndex(): Boolean {
        try {
            val root = JSONObject(readFile(File(dir, INDEX_FILE)) ?: return false)
            profiles.clear()
            computerBindings.clear()
            appBindings.clear()
            val array = root.getJSONArray("profiles")
            for (i in 0 until array.length()) {
                val p = array.getJSONObject(i)
                profiles.add(Profile(p.getString("id"), p.getString("name"), p.optLong("createdAt"), p.optLong("updatedAt")))
            }
            if (profiles.isEmpty()) return false
            activeId = root.optString("activeId", "").takeIf { find(it) != null } ?: profiles[0].id
            val bindings = root.optJSONObject("bindings")
            if (bindings != null) {
                globalBinding = bindings.optString("global", "").takeIf { find(it) != null }
                bindings.optJSONObject("computers")?.let { computers ->
                    val keys = computers.keys()
                    while (keys.hasNext()) {
                        val uuid = keys.next()
                        val profileId = computers.getString(uuid)
                        if (find(profileId) != null) computerBindings[uuid] = profileId
                    }
                }
                bindings.optJSONArray("apps")?.let { apps ->
                    for (i in 0 until apps.length()) {
                        val a = apps.getJSONObject(i)
                        val profileId = a.getString("profileId")
                        if (find(profileId) != null) {
                            val b = AppBinding(a.getString("computer"), a.getInt("appId"), a.optString("appName", ""), profileId)
                            appBindings[appKey(b.computerUuid, b.appId)] = b
                        }
                    }
                }
            }
            return true
        } catch (e: JSONException) {
            return false
        } catch (e: IOException) {
            return false
        }
    }

    private fun saveIndex() {
        try {
            val root = JSONObject()
            root.put("version", INDEX_VERSION)
            root.put("activeId", activeId)
            val array = JSONArray()
            for (p in profiles) {
                array.put(JSONObject().put("id", p.id).put("name", p.name).put("createdAt", p.createdAt).put("updatedAt", p.updatedAt))
            }
            root.put("profiles", array)

            val bindings = JSONObject()
            bindings.put("global", globalBinding ?: "")
            val computers = JSONObject()
            for ((uuid, profileId) in computerBindings) computers.put(uuid, profileId)
            bindings.put("computers", computers)
            val apps = JSONArray()
            for (b in appBindings.values) {
                apps.put(JSONObject().put("computer", b.computerUuid).put("appId", b.appId).put("appName", b.appName).put("profileId", b.profileId))
            }
            bindings.put("apps", apps)
            root.put("bindings", bindings)

            writeAtomically(File(dir, INDEX_FILE), root.toString())
        } catch (e: JSONException) {
            throw IllegalStateException("Unable to store the layout index", e)
        } catch (e: IOException) {
            throw IllegalStateException("Unable to store the layout index", e)
        }
    }

    @Throws(IOException::class)
    private fun writeAtomically(target: File, text: String) {
        if (!dir.isDirectory && !dir.mkdirs()) throw IOException("Cannot create $dir")
        val tmp = File(dir, target.name + ".tmp")
        FileOutputStream(tmp).use { out ->
            out.write(text.toByteArray(Charsets.UTF_8))
            out.fd.sync()
        }
        if (!tmp.renameTo(target)) {
            // renameTo replaces atomically on Android's filesystems; some JVMs refuse to overwrite.
            if (target.exists() && !target.delete()) throw IOException("Cannot replace $target")
            if (!tmp.renameTo(target)) throw IOException("Cannot move $tmp to $target")
        }
    }

    companion object {
        private const val INDEX_VERSION = 1
        private const val INDEX_FILE = "index.json"

        /** Layout text as elements by id; both the current and the legacy format. */
        @JvmStatic
        @Throws(JSONException::class)
        fun parseLayoutText(data: String): Map<Int, String> = LayoutFormat.read(data).elements

        private fun appKey(computerUuid: String, appId: Int) = "$computerUuid|$appId"

        @Throws(IOException::class)
        private fun readFile(file: File): String? = if (file.isFile) file.readText(Charsets.UTF_8) else null
    }
}
