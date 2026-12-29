package com.audmist.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.float
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.put
import kotlinx.serialization.json.boolean

private const val FORMAT = "audmist-project"
private const val VERSION = 1

/**
 * project.json, described in PROJECT_FORMAT.md. The names in the file are
 * written out here on purpose: renaming something in the code must not change
 * what is on disk.
 */
object ProjectJson {
    private val json = Json { prettyPrint = true }

    fun write(project: Project): String = json.encodeToString(JsonObject.serializer(), buildJsonObject {
        put("format", FORMAT)
        put("version", VERSION)
        put("name", project.name)
        put("sampleRate", project.sampleRate)
        put("nextId", project.nextId)
        put("sources", array(project.sources) { source ->
            put("id", source.id)
            put("file", source.file)
            put("name", source.name)
            put("sampleRate", source.sampleRate)
            put("channels", source.channels)
            put("frames", source.frames)
        })
        put("tracks", array(project.tracks) { track ->
            put("id", track.id)
            put("name", track.name)
            put("gainDb", track.gainDb)
            put("pan", track.pan)
            put("muted", track.isMuted)
            put("solo", track.isSolo)
            put("color", track.color)
            put("clips", array(track.clips) { clip ->
                put("id", clip.id)
                put("source", clip.sourceId)
                put("start", clip.range.start)
                put("end", clip.range.end)
                put("position", clip.position)
                put("gainDb", clip.gainDb)
                put("fadeIn", clip.fadeIn)
                put("fadeOut", clip.fadeOut)
            })
        })
        put("markers", array(project.markers) { marker ->
            put("id", marker.id)
            put("start", marker.range.start)
            put("end", marker.range.end)
            put("name", marker.name)
        })
    })

    /**
     * Unknown fields are ignored and missing optional ones get their defaults.
     * Never throws: a file that is not a project gives [AppError.UnsupportedFormat],
     * a newer one [AppError.NewerVersion], a broken one [AppError.CorruptedData].
     */
    fun read(text: String): Outcome<Project> = try {
        val root = json.parseToJsonElement(text).jsonObject
        val version = root["version"]?.jsonPrimitive?.int
        when {
            (root["format"] as? JsonPrimitive)?.content != FORMAT -> Outcome.Failure(AppError.UnsupportedFormat())
            version != null && version > VERSION -> Outcome.Failure(AppError.NewerVersion())
            version != VERSION -> Outcome.Failure(AppError.CorruptedData())
            else -> Outcome.Success(project(root))
        }
    } catch (e: Exception) {
        // Bad syntax, a wrong type, a missing field or a rule of the model
        Outcome.Failure(AppError.CorruptedData(e))
    }

    private fun project(root: JsonObject) = Project(
        name = root.text("name"),
        sampleRate = root.required("sampleRate").int,
        nextId = root.required("nextId").long,
        sources = root.objects("sources").map { source ->
            Source(
                id = source.required("id").long,
                file = source.text("file"),
                name = source.text("name"),
                sampleRate = source.required("sampleRate").int,
                channels = source.required("channels").int,
                frames = source.required("frames").long,
            )
        },
        tracks = root.objects("tracks").map { track ->
            Track(
                id = track.required("id").long,
                name = track.text("name"),
                clips = track.objects("clips").map { clip(it) }.sortedBy { it.position },
                gainDb = track.optional("gainDb")?.float ?: 0f,
                pan = track.optional("pan")?.float ?: 0f,
                isMuted = track.optional("muted")?.boolean ?: false,
                isSolo = track.optional("solo")?.boolean ?: false,
                color = track.optional("color")?.int ?: 0,
            )
        },
        markers = root.objects("markers").map { marker ->
            Marker(
                id = marker.required("id").long,
                range = FrameRange(marker.required("start").long, marker.required("end").long),
                name = marker.optional("name")?.content ?: "",
            )
        }.sortedBy { it.range.start },
    )

    private fun clip(clip: JsonObject) = Clip(
        id = clip.required("id").long,
        sourceId = clip.required("source").long,
        range = FrameRange(clip.required("start").long, clip.required("end").long),
        position = clip.required("position").long,
        gainDb = clip.optional("gainDb")?.float ?: 0f,
        fadeIn = clip.optional("fadeIn")?.long ?: 0,
        fadeOut = clip.optional("fadeOut")?.long ?: 0,
    )

    private fun <T> array(items: List<T>, fill: JsonObjectBuilder.(T) -> Unit): JsonArray =
        buildJsonArray { items.forEach { item -> add(buildJsonObject { fill(item) }) } }

    private fun JsonObject.optional(key: String): JsonPrimitive? = get(key)?.jsonPrimitive

    private fun JsonObject.required(key: String): JsonPrimitive =
        requireNotNull(optional(key)) { "Missing $key" }

    private fun JsonObject.text(key: String): String =
        required(key).also { require(it.isString) { "$key is not text" } }.content

    /** A missing list is an empty one. */
    private fun JsonObject.objects(key: String): List<JsonObject> =
        get(key)?.jsonArray?.map { it.jsonObject }.orEmpty()
}
