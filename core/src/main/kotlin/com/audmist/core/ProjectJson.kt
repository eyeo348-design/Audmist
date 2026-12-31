package com.audmist.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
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
 * One step for every version that was ever replaced: the key is the old version.
 * Raising [VERSION] without adding the step fails to open old projects, so add
 * both together, with a sample file of the old version in the tests.
 */
private val UPGRADES = emptyMap<Int, Upgrade>()

/** Features beyond version 1 that this app can play, by their id in "requires". */
private val SUPPORTED = setOf("silence", "gain", "fade")

private val PROJECT_KEYS = setOf("format", "version", "savedBy", "name", "sampleRate", "nextId", "sources", "tracks", "markers")
private val SOURCE_KEYS = setOf("id", "file", "name", "sampleRate", "channels", "frames")
private val TRACK_KEYS = setOf("id", "name", "gainDb", "pan", "muted", "solo", "color", "clips")
private val CLIP_KEYS = setOf("id", "source", "start", "end", "position", "gainDb", "fadeIn", "fadeOut", "silent", "ramps")
private val MARKER_KEYS = setOf("id", "start", "end", "name")

/**
 * [missingFeatures] names what the project uses and this version cannot play.
 * It still opens and saves without losing them.
 *
 * [savedBy] is the version of the app that last saved it. [upgradedFrom] is set
 * when the file is of an older format: keep a copy of it before saving over it.
 */
data class LoadedProject(
    val project: Project,
    val missingFeatures: List<String> = emptyList(),
    val savedBy: String? = null,
    val upgradedFrom: Int? = null,
)

/**
 * project.json, described in PROJECT_FORMAT.md. The names in the file are
 * written out here on purpose: renaming something in the code must not change
 * what is on disk.
 */
object ProjectJson {
    private val json = Json { prettyPrint = true }

    fun write(project: Project, savedBy: String? = null): String = json.encodeToString(JsonObject.serializer(), buildJsonObject {
        put("format", FORMAT)
        put("version", VERSION)
        if (savedBy != null) put("savedBy", savedBy)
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
            extras(source.extras)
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
                if (clip.isSilent) put("silent", true)
                if (clip.ramps.isNotEmpty()) {
                    put("ramps", array(clip.ramps) { ramp ->
                        put("start", ramp.start)
                        put("end", ramp.end)
                        put("in", ramp.isIn)
                    })
                }
                extras(clip.extras)
            })
            extras(track.extras)
        })
        put("markers", array(project.markers) { marker ->
            put("id", marker.id)
            put("start", marker.range.start)
            put("end", marker.range.end)
            put("name", marker.name)
            extras(marker.extras)
        })
        requirements(project)
        // Last: it may hold the higher version the file came with
        extras(project.extras - "requires")
    })

    /**
     * What an app needs to play this project as it sounds: what the file asked
     * for when it was opened, and what has been used since.
     */
    private fun JsonObjectBuilder.requirements(project: Project) {
        val clips = project.tracks.flatMap { it.clips }
        val used = listOfNotNull(
            ("silence" to "الإسكات").takeIf { clips.any { it.isSilent } },
            ("gain" to "تغيير مستوى الصوت").takeIf { clips.any { it.gainDb != 0f } },
            ("fade" to "التلاشي التدريجي").takeIf { clips.any { it.isFaded } },
        )
        val kept = foreignRequirements(project.extras)
        if (used.isEmpty() && kept.isEmpty()) return
        put("requires", buildJsonArray {
            kept.forEach { add(it) }
            used.forEach { (id, name) ->
                add(buildJsonObject {
                    put("id", id)
                    put("name", name)
                })
            }
        })
    }

    /**
     * A newer project opens too: what is unknown is kept, and missing optional
     * fields get their defaults. Never throws: a file that is not a project gives
     * [AppError.UnsupportedFormat], a broken one [AppError.CorruptedData], and
     * [AppError.NewerVersion] only when a newer version says, with "minVersion",
     * that this one would misread it.
     */
    fun read(text: String): Outcome<LoadedProject> = try {
        val root = json.parseToJsonElement(text).jsonObject
        val version = root["version"]?.jsonPrimitive?.int ?: 0
        val minVersion = root["minVersion"]?.jsonPrimitive?.int ?: 1
        when {
            (root["format"] as? JsonPrimitive)?.content != FORMAT -> Outcome.Failure(AppError.UnsupportedFormat())
            version < 1 -> Outcome.Failure(AppError.CorruptedData())
            minVersion > VERSION -> Outcome.Failure(AppError.NewerVersion())
            else -> {
                var project = project(root.upgraded(version, VERSION, UPGRADES))
                // Saved back with its own version, not lowered to ours
                if (version > VERSION) {
                    project = project.copy(extras = project.extras + ("version" to version.toString()))
                }
                Outcome.Success(
                    LoadedProject(
                        project = project,
                        missingFeatures = missingFeatures(root),
                        savedBy = (root["savedBy"] as? JsonPrimitive)?.content,
                        upgradedFrom = version.takeIf { it < VERSION },
                    ),
                )
            }
        }
    } catch (e: Exception) {
        // Bad syntax, a wrong type, a missing field or a rule of the model
        Outcome.Failure(AppError.CorruptedData(e))
    }

    private fun foreignRequirements(extras: Map<String, String>): List<JsonElement> =
        extras["requires"]?.let { json.parseToJsonElement(it) as? JsonArray }.orEmpty()
            .filter { ((it as? JsonObject)?.get("id") as? JsonPrimitive)?.content !in SUPPORTED }

    /** What this app can play is worked out again at each save: only the rest is carried. */
    private fun withoutOwnRequirements(extras: Map<String, String>): Map<String, String> {
        if ("requires" !in extras) return extras
        val kept = foreignRequirements(extras)
        return if (kept.isEmpty()) extras - "requires" else extras + ("requires" to JsonArray(kept).toString())
    }

    /** The newer app writes each feature with a name, so that an older one can say it. */
    private fun missingFeatures(root: JsonObject): List<String> = root.objects("requires")
        .filter { it.text("id") !in SUPPORTED }
        .map { it.optional("name")?.content ?: it.text("id") }

    private fun project(root: JsonObject) = Project(
        name = root.text("name"),
        sampleRate = root.required("sampleRate").int,
        nextId = root.required("nextId").long,
        extras = withoutOwnRequirements(root.unknown(PROJECT_KEYS)),
        sources = root.objects("sources").map { source ->
            Source(
                id = source.required("id").long,
                file = source.text("file"),
                name = source.text("name"),
                sampleRate = source.required("sampleRate").int,
                channels = source.required("channels").int,
                frames = source.required("frames").long,
                extras = source.unknown(SOURCE_KEYS),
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
                extras = track.unknown(TRACK_KEYS),
            )
        },
        markers = root.objects("markers").map { marker ->
            Marker(
                id = marker.required("id").long,
                range = FrameRange(marker.required("start").long, marker.required("end").long),
                name = marker.optional("name")?.content ?: "",
                extras = marker.unknown(MARKER_KEYS),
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
        isSilent = clip.optional("silent")?.boolean ?: false,
        ramps = clip.objects("ramps").map {
            Ramp(it.required("start").long, it.required("end").long, it.required("in").boolean)
        },
        extras = clip.unknown(CLIP_KEYS),
    )

    private fun <T> array(items: List<T>, fill: JsonObjectBuilder.(T) -> Unit): JsonArray =
        buildJsonArray { items.forEach { item -> add(buildJsonObject { fill(item) }) } }

    private fun JsonObject.unknown(known: Set<String>): Map<String, String> =
        filterKeys { it !in known }.mapValues { it.value.toString() }

    private fun JsonObjectBuilder.extras(extras: Map<String, String>) {
        extras.forEach { (key, value) -> put(key, json.parseToJsonElement(value)) }
    }

    private fun JsonObject.optional(key: String): JsonPrimitive? = get(key)?.jsonPrimitive

    private fun JsonObject.required(key: String): JsonPrimitive =
        requireNotNull(optional(key)) { "Missing $key" }

    private fun JsonObject.text(key: String): String =
        required(key).also { require(it.isString) { "$key is not text" } }.content

    /** A missing list is an empty one. */
    private fun JsonObject.objects(key: String): List<JsonObject> =
        get(key)?.jsonArray?.map { it.jsonObject }.orEmpty()
}
