package com.musa.videostudio

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Persistent, app-private non-destructive project storage. */
data class TimelineClip(
    val id: String,
    val sourceUri: String,
    val track: Int,
    val startMs: Long,
    val endMs: Long,
    val sourceInMs: Long = 0L,
    val sourceOutMs: Long = endMs - startMs,
    val kind: String = "video"
)

data class StudioProject(
    val id: String,
    val name: String,
    val createdAt: Long,
    val updatedAt: Long,
    val clips: List<TimelineClip>,
    val subtitleText: String = "",
    val canvasWidth: Int = 1920,
    val canvasHeight: Int = 1080,
    val settings: Map<String, String> = emptyMap()
)

class ProjectStore(context: Context) {
    private val root = File(context.filesDir, "projects").apply { mkdirs() }

    fun save(project: StudioProject) {
        val clipArray = JSONArray()
        project.clips.forEach { c ->
            clipArray.put(JSONObject().apply {
                put("id", c.id); put("sourceUri", c.sourceUri); put("track", c.track)
                put("startMs", c.startMs); put("endMs", c.endMs)
                put("sourceInMs", c.sourceInMs); put("sourceOutMs", c.sourceOutMs)
                put("kind", c.kind)
            })
        }
        val json = JSONObject().apply {
            put("schema", 1); put("id", project.id); put("name", project.name)
            put("createdAt", project.createdAt); put("updatedAt", System.currentTimeMillis())
            put("clips", clipArray); put("subtitleText", project.subtitleText)
            put("canvasWidth", project.canvasWidth); put("canvasHeight", project.canvasHeight)
            put("settings", JSONObject(project.settings))
        }
        val target = File(root, "${safe(project.id)}.json")
        val temp = File(root, "${safe(project.id)}.json.tmp")
        temp.writeText(json.toString(), Charsets.UTF_8)
        if (target.exists()) target.delete()
        check(temp.renameTo(target)) { "Could not commit project file" }
    }

    fun load(id: String): StudioProject {
        val j = JSONObject(File(root, "${safe(id)}.json").readText(Charsets.UTF_8))
        val clipsJson = j.optJSONArray("clips") ?: JSONArray()
        val clips = (0 until clipsJson.length()).map { i ->
            val c = clipsJson.getJSONObject(i)
            TimelineClip(c.getString("id"), c.getString("sourceUri"), c.optInt("track"),
                c.optLong("startMs"), c.optLong("endMs"), c.optLong("sourceInMs"),
                c.optLong("sourceOutMs"), c.optString("kind", "video"))
        }
        return StudioProject(j.getString("id"), j.getString("name"), j.optLong("createdAt"),
            j.optLong("updatedAt"), clips, j.optString("subtitleText"),
            j.optInt("canvasWidth", 1920), j.optInt("canvasHeight", 1080),
            j.optJSONObject("settings")?.let { obj -> obj.keys().asSequence().associateWith { key -> obj.optString(key) } } ?: emptyMap())
    }

    fun list(): List<Pair<String, String>> = root.listFiles { f -> f.extension == "json" }
        ?.mapNotNull { f -> runCatching { val j=JSONObject(f.readText()); j.getString("id") to j.getString("name") }.getOrNull() }
        ?.sortedByDescending { (id, _) -> runCatching { File(root, "${safe(id)}.json").lastModified() }.getOrDefault(0L) }
        ?: emptyList()

    fun delete(id: String): Boolean = File(root, "${safe(id)}.json").delete()

    fun duplicate(id: String, newId: String, newName: String) {
        val old = load(id)
        save(old.copy(id = newId, name = newName, createdAt = System.currentTimeMillis(),
            updatedAt = System.currentTimeMillis()))
    }

    private fun safe(value: String) = value.replace(Regex("[^A-Za-z0-9_-]"), "_")
}
