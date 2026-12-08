package org.markup.poet.tck.adapter

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.markup.poet.asciidoc.asg.serialization.AsgDocumentJsonSerializer
import org.markup.poet.asciidoc.asg.serialization.AsgExportProfile
import org.markup.poet.asciidoc.parser.asg.BlockTreeParser
import org.markup.poet.asciidoc.preprocessor.Preprocessor
import org.markup.poet.asciidoc.preprocessor.PreprocessedLine
import org.markup.poet.asciidoc.preprocessor.PreprocessorResult

/**
 * The message the official TCK harness writes to the adapter's stdin.
 * See asciidoc-tck `harness/lib/adapter-manager.js` (AdapterCliManager).
 */
@Serializable
data class AdapterRequest(
    val contents: String,
    val path: String? = null,
    val type: String,
    val options: AdapterOptions = AdapterOptions(),
    /** Files an include directive may refer to; announced by the TCK, not used by its tests yet. */
    val additionalFiles: List<AdapterFile> = emptyList(),
)

@Serializable
data class AdapterOptions(
    val attributes: Map<String, JsonElement> = emptyMap(),
)

@Serializable
data class AdapterFile(
    val path: String,
    val contents: String,
)

/**
 * Handles one TCK adapter request: parses the AsciiDoc contents and returns
 * the ASG as a JSON string (which the caller must print to stdout, unpolluted).
 */
class Adapter(
    private val emitLocations: Boolean = false,
    private val profile: AsgExportProfile = AsgExportProfile.TCK,
) {
    private val json = Json { ignoreUnknownKeys = true }

    /** A line that the preprocessor acts on (or its escaped form). */
    private val directiveRegex = Regex("""(?m)^\\?(?:include|ifdef|ifndef|ifeval|endif)::""")

    fun handle(requestJson: String): String {
        val request = json.decodeFromString(AdapterRequest.serializer(), requestJson)
        val parser = BlockTreeParser()
        val serializer = AsgDocumentJsonSerializer(emitLocations, profile)
        if (request.type == "preprocessor") return preprocess(request)
        return when (request.type) {
            "inline" -> serializer.serializeInlines(parser.parseInline(request.contents))
            else -> block(parser, serializer, request)
        }
    }

    /**
     * A block test. A document with preprocessor directives goes through the preprocessor first:
     * conditionals are evaluated and includes are resolved against the request's
     * `additionalFiles`. The locations in the result are then mapped back to where each line
     * comes from. A document without directives is parsed as it is.
     */
    private fun block(parser: BlockTreeParser, serializer: AsgDocumentJsonSerializer, request: AdapterRequest): String {
        if (!directiveRegex.containsMatchIn(request.contents)) {
            return serializer.serializeDocument(parser.parseDocument(request.contents))
        }
        val rootPath = request.path ?: "input.adoc"
        val lines = runPreprocessor(request).lines
        val document = parser.parseDocument(lines.joinToString("\n") { it.text }, lines.map { it.leveloffset })
        val asg = json.parseToJsonElement(serializer.serializeDocument(document))
        return sourceLocations(asg, lines, rootPath).toString()
    }

    /**
     * Rewrites every position in [node] from a line of the preprocessed text to the line of the
     * file it comes from; a position in an included file names that file in `file`.
     */
    private fun sourceLocations(node: JsonElement, lines: List<PreprocessedLine>, rootPath: String): JsonElement = when (node) {
        is JsonObject -> JsonObject(
            node.mapValues { (key, value) ->
                if (key == "location" && value is JsonArray) {
                    JsonArray(value.map { sourcePosition(it, lines, rootPath) })
                } else {
                    sourceLocations(value, lines, rootPath)
                }
            },
        )
        is JsonArray -> JsonArray(node.map { sourceLocations(it, lines, rootPath) })
        else -> node
    }

    private fun sourcePosition(position: JsonElement, lines: List<PreprocessedLine>, rootPath: String): JsonElement {
        val line = (position as? JsonObject)?.get("line")?.let { (it as? JsonPrimitive)?.intOrNull } ?: return position
        val source = lines.getOrNull(line - 1) ?: return position
        return buildJsonObject {
            position.forEach { (key, value) -> if (key != "line") put(key, value) }
            put("line", source.line)
            if (source.path != rootPath) put("file", buildJsonArray { add(JsonPrimitive(source.path)) })
        }
    }

    private fun runPreprocessor(request: AdapterRequest): PreprocessorResult {
        val attributes = request.options.attributes.mapValues { (_, value) ->
            when {
                value is JsonNull -> null
                value is JsonPrimitive && value.booleanOrNull == false -> null
                value is JsonPrimitive && value.booleanOrNull == true -> ""
                value is JsonPrimitive -> value.content
                else -> value.toString()
            }
        }
        val files = request.additionalFiles.associate { it.path to it.contents }
        return Preprocessor(attributes, readFile = { files[it] })
            .process(request.contents, request.path ?: "input.adoc")
    }

    /**
     * A test of type `preprocessor`: runs the preprocessor only and returns its output lines,
     * each with the file and line it comes from, and the diagnostics.
     */
    private fun preprocess(request: AdapterRequest): String {
        val result = runPreprocessor(request)
        val output: JsonObject = buildJsonObject {
            put(
                "lines",
                buildJsonArray {
                    for (line in result.lines) {
                        add(
                            buildJsonObject {
                                put("text", line.text)
                                put("path", line.path)
                                put("line", line.line)
                                if (line.leveloffset != 0) put("leveloffset", line.leveloffset)
                            },
                        )
                    }
                },
            )
            if (result.diagnostics.isNotEmpty()) {
                put(
                    "diagnostics",
                    buildJsonArray {
                        for (diagnostic in result.diagnostics) {
                            add(
                                buildJsonObject {
                                    put("severity", diagnostic.severity.name.lowercase())
                                    put("path", diagnostic.path)
                                    put("line", diagnostic.line)
                                    put("message", diagnostic.message)
                                },
                            )
                        }
                    },
                )
            }
        }
        return output.toString()
    }
}
