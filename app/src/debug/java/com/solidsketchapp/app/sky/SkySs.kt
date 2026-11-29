package com.solidsketchapp.app.sky

import com.solidsketchapp.app.Extruder
import com.solidsketchapp.app.SsFile
import com.solidsketchapp.app.SsNative
import org.json.JSONArray
import org.json.JSONObject

/**
 * M10 K2 (MAPPING sections 5 and 6): Sky in the .ss body entry. Written only for bodies with Sky ops:
 * "sky": {"v": 1, "baseMesh": {"vp": [...], "tv": [...]}, "ops": [{type, axis, region, p}]}; the body's own vp / tv are the
 * shown mesh, so the web build and older apps open it as a plain body and keep the field. "extrudeDir": [x, y, z] when
 * the body has one. Unknown op types are kept in the field as they were.
 */
object SkySs {
    /** A Sky body's shown mesh as vp / tv (null: no Sky). Worker-safe. */
    fun shownArrays(b: Extruder.Body): Pair<DoubleArray, IntArray>? {
        if (b.sky.isEmpty()) return null
        return SkyCache.with(b.mesh, b.sky) { e -> (SsFile.points(e.shown) ?: return@with null) to (SsFile.triangles(e.shown) ?: return@with null) }
    }

    /** The body entry's other fields with "sky" and "extrudeDir" as [b] has them (removed when it has none). */
    fun extra(extra: String?, b: Extruder.Body): String? {
        val o = if (extra != null) JSONObject(extra) else JSONObject()
        if (b.sky.isEmpty()) o.remove("sky")
        else {
            val unknown = o.optJSONObject("sky")?.optJSONArray("ops")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) }.filter { SkyOp.of(it) == null } } ?: emptyList()
            o.put("sky", JSONObject().put("v", 1)
                .put("baseMesh", JSONObject().put("vp", JSONArray().apply { for (x in SsFile.points(b.mesh)!!) put(x) })
                    .put("tv", JSONArray().apply { for (x in SsFile.triangles(b.mesh)!!) put(x) }))
                .put("ops", JSONArray().apply { for (op in b.sky) put(op.json()); for (u in unknown) put(u) }))
        }
        val d = b.extrudeDir
        if (d == null) o.remove("extrudeDir") else o.put("extrudeDir", JSONArray().put(d[0]).put(d[1]).put(d[2]))
        return if (o.length() == 0) null else o.toString()
    }

    /** The body read from a file: a Sky body (its base from "baseMesh", its ops) or the plain [mesh]. Worker-safe. */
    fun read(extra: String?, id: Int, name: String, color: Int, mesh: Long): Extruder.Body {
        val o = extra?.let { runCatching { JSONObject(it) }.getOrNull() } ?: return Extruder.Body(id, name, color, mesh)
        val dir = o.optJSONArray("extrudeDir")?.let { a -> DoubleArray(3) { a.optDouble(it, 0.0) } }
        val sky = o.optJSONObject("sky")
        if (sky == null || sky.optInt("v", 0) != 1) return Extruder.Body(id, name, color, mesh, emptyList(), dir)
        val bm = sky.optJSONObject("baseMesh")
        val vp = bm?.optJSONArray("vp"); val tv = bm?.optJSONArray("tv")
        val base = if (vp != null && tv != null) SsFile.body(DoubleArray(vp.length()) { vp.getDouble(it) }, IntArray(tv.length()) { tv.getInt(it) }) else 0L
        val ops = sky.optJSONArray("ops")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it)?.let { j -> SkyOp.of(j) } } } ?: emptyList()
        if (base == 0L || ops.isEmpty()) { if (base != 0L) SsNative.free(base); return Extruder.Body(id, name, color, mesh, emptyList(), dir) }
        SsNative.free(mesh)  // the shown mesh from the file: the body is base + ops
        return Extruder.Body(id, name, color, base, ops, dir)
    }
}
