package com.solidsketchapp.app

import java.io.File
import java.io.FileOutputStream

/**
 * The autosaved model (milestone 7, step 7.3; web save / load with localStorage 'solidsketch.doc'), in the app's own
 * storage. Owner's M7 answer 8: the full .ss document, gzipped (kept sketches too, unlike the web build's copy), with
 * no size limit (the web build drops a copy of 4,000,000 characters or more). Free of Android and the native core, so
 * the JVM unit tests check it.
 *
 * A write goes to "autosave.ss.part" first and replaces "autosave.ss" only when it is complete, so a write stopped
 * half-way (the app swiped away) leaves the last good copy. A copy that cannot be read is ignored (web: "corrupt or
 * empty"), and so is a write that fails.
 */
class Autosave(private val dir: File) {
    val file get() = File(dir, NAME)

    /** Writes [bytes] (a .ss file) in place of the stored copy; false if it could not be written. */
    fun write(bytes: ByteArray): Boolean = try {
        val part = File(dir, "$NAME.part")
        FileOutputStream(part).use { it.write(bytes); it.fd.sync() }
        part.renameTo(file) || (file.delete() && part.renameTo(file))
    } catch (e: Exception) {
        false
    }

    /** The stored copy, or null if there is none or it cannot be read. */
    fun read(): SsDoc.File? = try {
        if (file.isFile) SsDoc.decode(file.readBytes()) else null
    } catch (e: Exception) {
        null
    }

    companion object {
        const val NAME = "autosave.ss"

        /** web load: "Restored 2 bodies from your last session" (" and 1 profile" when there are profiles); null when
         *  there are neither bodies nor profiles. */
        fun restoredText(bodies: Int, profiles: Int): String? {
            if (bodies == 0 && profiles == 0) return null
            val p = if (profiles > 0) " and $profiles profile${if (profiles == 1) "" else "s"}" else ""
            return "Restored $bodies bod${if (bodies == 1) "y" else "ies"}$p from your last session"
        }

        /**
         * Owner's M7 answer 8b, "after the same changes as the web build": it saves after a change of the model's
         * bodies (web commit: extrude, booleans, delete, Open, Clear all, the end of a move or a face move, a body hidden
         * or shown in the Items list) or of what an opened file brought, and after every Undo / Redo ([forced]); sketch
         * lines alone go with the next of these. Never while a drag, an extrusion or a worker is still going ([busy]).
         */
        fun <B> due(forced: Boolean, busy: Boolean, bodies: List<B>, doc: Any?, savedBodies: List<B>?, savedDoc: Any?): Boolean {
            if (busy) return false
            if (forced) return true
            if (savedBodies == null) return false  // nothing restored or saved yet: not before the start's restore is done
            return doc !== savedDoc || bodies.size != savedBodies.size || bodies.indices.any { bodies[it] !== savedBodies[it] }
        }
    }
}
