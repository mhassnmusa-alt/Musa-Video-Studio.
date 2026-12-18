package com.musa.videostudio

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

enum class TrackKind { VIDEO, AUDIO, TEXT, OVERLAY }

data class TimelineClip(
    val id: String = UUID.randomUUID().toString(),
    val sourceUri: String,
    val trackId: String,
    val sourceStartMs: Long = 0L,
    val sourceEndMs: Long = 0L,
    val timelineStartMs: Long = 0L,
    val volume: Float = 1f,
    val speed: Float = 1f,
    val label: String = ""
) {
    val timelineEndMs: Long
        get() = timelineStartMs + ((sourceEndMs - sourceStartMs).coerceAtLeast(0L) / speed.coerceIn(0.25f, 4f)).toLong()
}

data class TimelineTrack(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val kind: TrackKind,
    val muted: Boolean = false,
    val locked: Boolean = false,
    val clips: List<TimelineClip> = emptyList()
)

data class VideoProject(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val width: Int = 1920,
    val height: Int = 1080,
    val frameRate: Int = 24,
    val tracks: List<TimelineTrack> = listOf(
        TimelineTrack(name = "الفيديو الرئيسي", kind = TrackKind.VIDEO),
        TimelineTrack(name = "الصوت", kind = TrackKind.AUDIO),
        TimelineTrack(name = "النصوص والترجمة", kind = TrackKind.TEXT),
        TimelineTrack(name = "الشعارات والطبقات", kind = TrackKind.OVERLAY)
    ),
    val updatedAt: Long = System.currentTimeMillis()
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id); put("name", name); put("width", width); put("height", height)
        put("frameRate", frameRate); put("updatedAt", updatedAt)
        put("tracks", JSONArray().apply {
            tracks.forEach { track ->
                put(JSONObject().apply {
                    put("id", track.id); put("name", track.name); put("kind", track.kind.name)
                    put("muted", track.muted); put("locked", track.locked)
                    put("clips", JSONArray().apply {
                        track.clips.forEach { clip ->
                            put(JSONObject().apply {
                                put("id", clip.id); put("sourceUri", clip.sourceUri); put("trackId", clip.trackId)
                                put("sourceStartMs", clip.sourceStartMs); put("sourceEndMs", clip.sourceEndMs)
                                put("timelineStartMs", clip.timelineStartMs); put("volume", clip.volume)
                                put("speed", clip.speed); put("label", clip.label)
                            })
                        }
                    })
                })
            }
        })
    }

    companion object {
        fun fromJson(json: JSONObject): VideoProject {
            val tracksJson = json.optJSONArray("tracks") ?: JSONArray()
            val tracks = (0 until tracksJson.length()).map { i ->
                val t = tracksJson.getJSONObject(i)
                val clipsJson = t.optJSONArray("clips") ?: JSONArray()
                val clips = (0 until clipsJson.length()).map { j ->
                    val c = clipsJson.getJSONObject(j)
                    TimelineClip(
                        id = c.optString("id", UUID.randomUUID().toString()),
                        sourceUri = c.optString("sourceUri"),
                        trackId = c.optString("trackId", t.optString("id")),
                        sourceStartMs = c.optLong("sourceStartMs"),
                        sourceEndMs = c.optLong("sourceEndMs"),
                        timelineStartMs = c.optLong("timelineStartMs"),
                        volume = c.optDouble("volume", 1.0).toFloat(),
                        speed = c.optDouble("speed", 1.0).toFloat(),
                        label = c.optString("label")
                    )
                }
                TimelineTrack(
                    id = t.optString("id", UUID.randomUUID().toString()),
                    name = t.optString("name", "مسار"),
                    kind = runCatching { TrackKind.valueOf(t.optString("kind", "VIDEO")) }.getOrDefault(TrackKind.VIDEO),
                    muted = t.optBoolean("muted"),
                    locked = t.optBoolean("locked"),
                    clips = clips
                )
            }
            return VideoProject(
                id = json.optString("id", UUID.randomUUID().toString()),
                name = json.optString("name", "مشروع جديد"),
                width = json.optInt("width", 1920),
                height = json.optInt("height", 1080),
                frameRate = json.optInt("frameRate", 24),
                tracks = tracks.ifEmpty { VideoProject(name = "مشروع").tracks },
                updatedAt = json.optLong("updatedAt", System.currentTimeMillis())
            )
        }
    }
}

/** Persistent project storage plus bounded undo/redo snapshots. */
class VideoProjectStore(context: Context) {
    private val prefs = context.getSharedPreferences("all_video_projects_v1", Context.MODE_PRIVATE)
    private val undo = ArrayDeque<String>()
    private val redo = ArrayDeque<String>()

    fun save(project: VideoProject) {
        prefs.edit().putString("project_${project.id}", project.toJson().toString()).putString("last_project", project.id).apply()
    }

    fun load(projectId: String): VideoProject? =
        prefs.getString("project_$projectId", null)?.let { raw -> runCatching { VideoProject.fromJson(JSONObject(raw)) }.getOrNull() }

    fun loadLast(): VideoProject? = prefs.getString("last_project", null)?.let(::load)

    fun list(): List<VideoProject> = prefs.all.keys.filter { it.startsWith("project_") }
        .mapNotNull { key -> prefs.getString(key, null)?.let { raw -> runCatching { VideoProject.fromJson(JSONObject(raw)) }.getOrNull() } }
        .sortedByDescending { it.updatedAt }

    fun checkpoint(project: VideoProject) {
        undo.addLast(project.toJson().toString())
        while (undo.size > 50) undo.removeFirst()
        redo.clear()
    }

    fun undo(current: VideoProject): VideoProject? {
        if (undo.isEmpty()) return null
        redo.addLast(current.toJson().toString())
        return runCatching { VideoProject.fromJson(JSONObject(undo.removeLast())) }.getOrNull()
    }

    fun redo(current: VideoProject): VideoProject? {
        if (redo.isEmpty()) return null
        undo.addLast(current.toJson().toString())
        return runCatching { VideoProject.fromJson(JSONObject(redo.removeLast())) }.getOrNull()
    }
}
