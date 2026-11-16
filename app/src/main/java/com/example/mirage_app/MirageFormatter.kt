package com.example.mirage_app

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.roundToInt

/**
 * Turns the JSON record from `cactus_describe` into readable text. Mirage does not write prose:
 * the "Description" lines are its `reasoning` trace, the same text the official web sandbox shows.
 */
fun formatDescription(json: String): String {
    val root = parseMirageJson(json)

    val objects = root.optJSONArray("objects").orEmpty()
    val namesById = objects.associate { it.optInt("id", -1) to it.optString("name", "?") }

    val sections = listOfNotNull(
        section("Description", reasoningLines(root)),
        section("Objects", objects.map(::objectLine)),
        section("Relations", root.optJSONArray("relations").orEmpty().map { relationLine(it, namesById) }),
        section("Text", root.optJSONArray("text").orEmpty().map(::textLine)),
        section("Scene", sceneLines(root.opt("scene"))),
    )
    return sections.joinToString("\n\n").ifEmpty { "Nothing recognised in this frame." }
}

private fun section(title: String, lines: List<String>): String? =
    lines.filter { it.isNotBlank() }.takeIf { it.isNotEmpty() }
        ?.joinToString(separator = "\n", prefix = "$title\n") { "• $it" }

private fun reasoningLines(root: JSONObject): List<String> =
    root.optNonBlank("reasoning").orEmpty()
        .split('|')
        .map { it.trim() }
        .filter { it.isNotEmpty() && !LANGUAGE_TAG.containsMatchIn(it) }

private fun objectLine(item: JSONObject): String {
    val attributes = item.opt("description").asText()
    return buildString {
        append(item.optString("name", "?"))
        if (attributes.isNotEmpty()) append(" — ").append(attributes)
        item.percent("score")?.let { append(" ($it)") }
    }
}

private fun relationLine(item: JSONObject, namesById: Map<Int, String>): String {
    fun name(key: String) = item.opt(key).let { ref -> (ref as? Int)?.let(namesById::get) ?: ref.asText() }
    return "${name("subject")} ${item.optString("predicate").replace('_', ' ')} ${name("object")}"
}

private fun textLine(item: JSONObject): String {
    val score = item.percent("score")?.let { " ($it)" }.orEmpty()
    return "“${item.optString("string")}”$score"
}

private fun sceneLines(scene: Any?): List<String> = when (scene) {
    is JSONObject -> scene.keys().asSequence()
        .mapNotNull { key -> scene.opt(key).asText().takeIf { it.isNotEmpty() }?.let { "${key.replace('_', ' ')}: $it" } }
        .toList()
    else -> listOf(scene.asText())
}

/** Flattens any JSON value into a short comma-separated string. */
private fun Any?.asText(): String = when (this) {
    null, JSONObject.NULL -> ""
    is JSONObject -> keys().asSequence().map { opt(it).asText() }.filter { it.isNotEmpty() }.joinToString(", ")
    is JSONArray -> (0 until length()).map { opt(it).asText() }.filter { it.isNotEmpty() }.joinToString(", ")
    else -> toString().replace('_', ' ')
}

private fun JSONObject.percent(key: String): String? =
    optDouble(key).takeUnless { it.isNaN() }?.let { "${(it * 100).roundToInt()}%" }

/**
 * Parses engine output. The engine prints non-finite scores as bare `nan` / `-nan(ind)`, which is not JSON,
 * so those values become null first. Throws if the engine reported an error.
 */
internal fun parseMirageJson(json: String): JSONObject {
    val root = JSONObject(NON_FINITE.replace(json, "null"))
    root.optNonBlank("error")?.let { error(it) }
    return root
}

internal fun JSONObject.optNonBlank(key: String): String? =
    if (isNull(key)) null else optString(key).takeIf { it.isNotBlank() }

internal fun JSONArray?.orEmpty(): List<JSONObject> =
    if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }

private val NON_FINITE = Regex("""(?<=[:\[,])(\s*)-?(?:nan|inf(?:inity)?)(?:\([a-z]*\))?(?=\s*[,}\]])""", RegexOption.IGNORE_CASE)
private val LANGUAGE_TAG = Regex("""^lang\s*:""", RegexOption.IGNORE_CASE)
