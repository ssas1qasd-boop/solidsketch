package com.solidsketchapp.app

import org.json.JSONArray
import org.json.JSONObject
import java.io.Writer

/** A JSON document written piece by piece, with the same text as its toString(). A model of some hundred thousand triangles is
 *  tens of megabytes of text: as one string (and once more as its bytes) it did not fit in the app's memory, and Save failed. */
object JsonOut {
    fun write(o: Any?, w: Writer) {
        when (o) {
            null, JSONObject.NULL -> w.write("null")
            is JSONObject -> {
                w.write("{"); var first = true
                for (k in o.keys()) { if (!first) w.write(","); first = false; w.write(JSONObject.quote(k)); w.write(":"); write(o.get(k), w) }
                w.write("}")
            }
            is JSONArray -> {
                w.write("[")
                for (i in 0 until o.length()) { if (i > 0) w.write(","); write(o.get(i), w) }
                w.write("]")
            }
            is Boolean -> w.write(o.toString())
            is Number -> w.write(JSONObject.numberToString(o))
            else -> w.write(JSONObject.quote(o.toString()))
        }
    }
}
