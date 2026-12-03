package com.warraq.scanner.data

import android.content.Context
import com.warraq.scanner.core.PageFilter
import com.warraq.scanner.core.Placement
import com.warraq.scanner.core.Pt
import com.warraq.scanner.core.Quad
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Keeps the unsaved document on disk so it survives the app being closed. */
class DraftStore(context: Context) {
    val dir = File(context.filesDir, "draft").apply { mkdirs() }
    private val index = File(dir, "draft.json")

    fun newFile(extension: String): File {
        dir.mkdirs()
        return File(dir, "${newId()}.$extension")
    }

    @Synchronized
    fun save(draft: Draft) {
        dir.mkdirs()
        val pages = JSONArray()
        for (p in draft.pages) {
            val quad = JSONArray()
            p.quad.points().forEach { quad.put(it.x.toDouble()).put(it.y.toDouble()) }
            val stamps = JSONArray()
            for (s in p.stamps) {
                stamps.put(
                    JSONObject()
                        .put("id", s.id)
                        .put("image", File(s.image).name)
                        .put("cx", s.placement.cx.toDouble())
                        .put("cy", s.placement.cy.toDouble())
                        .put("w", s.placement.width.toDouble())
                        .put("a", s.placement.angle.toDouble()),
                )
            }
            val texts = JSONArray()
            for (t in p.textOverlays) texts.put(JSONObject().put("id", t.id).put("text", t.text)
                .put("x", t.x.toDouble()).put("y", t.y.toDouble()).put("size", t.size.toDouble()).put("color", t.color))
            pages.put(
                JSONObject()
                    .put("id", p.id)
                    .put("source", File(p.source).name)
                    .put("quad", quad)
                    .put("rotation", p.rotation)
                    .put("filter", p.filter.name)
                    .put("stamps", stamps)
                    .put("texts", texts),
            )
        }
        val json = JSONObject().put("name", draft.name).put("folder", draft.folder).put("pages", pages)
        val temp = File(dir, "draft.tmp")
        temp.writeText(json.toString())
        temp.renameTo(index)
    }

    @Synchronized
    fun load(): Draft = runCatching {
        val json = JSONObject(index.readText())
        val array = json.getJSONArray("pages")
        val pages = (0 until array.length()).mapNotNull { i ->
            val o = array.getJSONObject(i)
            val source = File(dir, o.getString("source"))
            if (!source.exists()) return@mapNotNull null
            val q = o.getJSONArray("quad")
            fun point(n: Int) = Pt(q.getDouble(n * 2).toFloat(), q.getDouble(n * 2 + 1).toFloat())
            val s = o.getJSONArray("stamps")
            val texts = o.optJSONArray("texts") ?: JSONArray()
            DraftPage(
                id = o.getString("id"),
                source = source.path,
                quad = Quad(point(0), point(1), point(2), point(3)),
                rotation = o.getInt("rotation"),
                filter = PageFilter.valueOf(o.getString("filter")),
                stamps = (0 until s.length()).mapNotNull { j ->
                    val st = s.getJSONObject(j)
                    val image = File(dir, st.getString("image"))
                    if (!image.exists()) null else Stamp(
                        st.getString("id"),
                        image.path,
                        Placement(
                            st.getDouble("cx").toFloat(), st.getDouble("cy").toFloat(),
                            st.getDouble("w").toFloat(), st.getDouble("a").toFloat(),
                        ),
                    )
                },
                textOverlays = (0 until texts.length()).map { j ->
                    val t = texts.getJSONObject(j)
                    TextOverlay(t.getString("id"), t.getString("text"), t.getDouble("x").toFloat(),
                        t.getDouble("y").toFloat(), t.getDouble("size").toFloat(), t.optInt("color", android.graphics.Color.BLACK))
                },
            )
        }
        Draft(json.getString("name"), json.getString("folder"), pages)
    }.getOrDefault(Draft())

    /** Deletes files that no page of [draft] refers to. */
    @Synchronized
    fun prune(draft: Draft) {
        val used = draft.pages.flatMap { p -> listOf(p.source) + p.stamps.map { it.image } }
            .map { File(it).name }.toSet()
        dir.listFiles()?.forEach { if (it.name != index.name && it.name !in used) it.delete() }
    }
}
