package org.markup.poet.asciidoc.asg.serialization

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import org.markup.poet.asciidoc.asg.AsgDocument
import org.markup.poet.asciidoc.asg.BibliographyEntryBlock
import org.markup.poet.asciidoc.asg.Block
import org.markup.poet.asciidoc.asg.BlockMacro
import org.markup.poet.asciidoc.asg.BlockMacroName
import org.markup.poet.asciidoc.asg.BlockMetadata
import org.markup.poet.asciidoc.asg.BreakBlock
import org.markup.poet.asciidoc.asg.CommentBlock
import org.markup.poet.asciidoc.asg.ConditionalBlock
import org.markup.poet.asciidoc.asg.CustomBlockMacro
import org.markup.poet.asciidoc.asg.DListBlock
import org.markup.poet.asciidoc.asg.DListItem
import org.markup.poet.asciidoc.asg.DiscreteHeading
import org.markup.poet.asciidoc.asg.IncludeBlock
import org.markup.poet.asciidoc.asg.Inline
import org.markup.poet.asciidoc.asg.InlineAttributeRef
import org.markup.poet.asciidoc.asg.InlineCallout
import org.markup.poet.asciidoc.asg.InlineCitation
import org.markup.poet.asciidoc.asg.InlineFootnote
import org.markup.poet.asciidoc.asg.InlineMacro
import org.markup.poet.asciidoc.asg.InlineRaw
import org.markup.poet.asciidoc.asg.InlineRef
import org.markup.poet.asciidoc.asg.InlineReplacement
import org.markup.poet.asciidoc.asg.InlineSpan
import org.markup.poet.asciidoc.asg.InlineText
import org.markup.poet.asciidoc.asg.withReplacementsAsText
import org.markup.poet.asciidoc.asg.LeafBlock
import org.markup.poet.asciidoc.asg.LeafBlockForm
import org.markup.poet.asciidoc.asg.LeafBlockName
import org.markup.poet.asciidoc.asg.ListBlock
import org.markup.poet.asciidoc.asg.ListItem
import org.markup.poet.asciidoc.asg.Location
import org.markup.poet.asciidoc.asg.Position
import org.markup.poet.asciidoc.asg.ParentBlock
import org.markup.poet.asciidoc.asg.RawBlock
import org.markup.poet.asciidoc.asg.SectionIdGenerator
import org.markup.poet.asciidoc.asg.plainText
import org.markup.poet.asciidoc.asg.SectionBlock
import org.markup.poet.asciidoc.asg.TableBlock

/**
 * What an ASG export contains beyond the tree the parser built.
 */
enum class AsgExportProfile {
    /**
     * The shape the official AsciiDoc TCK compares: generated section and
     * heading ids are left out unless a cross-reference in the document points
     * at them. Ids declared in the source are always exported.
     */
    TCK,

    /** Everything: every section and discrete heading carries its id, generated ones included. */
    FULL,
}

/**
 * Thrown when a document contains a node the official ASG schema does not define.
 * [construct] names the kind of node (for example `TableBlock` or `inline macro kbd`),
 * so callers can report what is missing instead of a generic failure.
 */
class UnsupportedAsgNodeException(
    val construct: String,
    message: String,
) : IllegalStateException(message)

/**
 * Near-identity mapping from the ASG model to the official ASG JSON
 * (asciidoc-lang `asg/schema.json`). Unknown constructs fail loudly rather
 * than emitting placeholder nodes.
 */
class AsgDocumentJsonSerializer(
    private val emitLocations: Boolean = true,
    private val profile: AsgExportProfile = AsgExportProfile.TCK,
) {
    private val json = Json { prettyPrint = false }

    /** Section id generation for the document being serialized; null outside [serializeDocument]. */
    private var sectionIds: SectionIdGenerator? = null
    private val generatedIds = mutableSetOf<String>()

    /** The id of the first section or discrete heading with a given title text, for references by title. */
    private val idsByTitle = LinkedHashMap<String, String>()

    fun serializeDocument(document: AsgDocument): String {
        sectionIds = SectionIdGenerator.forDocument(document.attributes, document.unsetAttributes)
        generatedIds.clear()
        idsByTitle.clear()
        try {
            val full = withTitleReferencesResolved(documentToJson(document))
            val exported = when (profile) {
                AsgExportProfile.FULL -> full
                AsgExportProfile.TCK -> withoutUnreferencedGeneratedIds(full)
            }
            return json.encodeToString(JsonElement.serializer(), exported)
        } finally {
            sectionIds = null
            generatedIds.clear()
            idsByTitle.clear()
        }
    }

    /**
     * A cross-reference may name a section by its title (`<<Section Title>>`).
     * Where the target is not an id in the document but is the title of a
     * section or discrete heading, the target becomes that id.
     */
    private fun withTitleReferencesResolved(document: JsonObject): JsonObject {
        if (idsByTitle.isEmpty()) return document
        val ids = mutableSetOf<String>()
        var candidates = false
        fun collect(element: JsonElement) {
            when (element) {
                is JsonObject -> {
                    (element["id"] as? JsonPrimitive)?.content?.let { ids += it }
                    if (isXref(element) && (element["target"] as? JsonPrimitive)?.content in idsByTitle) candidates = true
                    element.values.forEach(::collect)
                }
                is JsonArray -> element.forEach(::collect)
                else -> Unit
            }
        }
        collect(document)
        if (!candidates) return document
        fun resolve(element: JsonElement): JsonElement = when (element) {
            is JsonObject -> {
                val target = (element["target"] as? JsonPrimitive)?.content
                val id = if (isXref(element) && target != null && target !in ids) idsByTitle[target] else null
                JsonObject(element.mapValues { (key, value) -> if (id != null && key == "target") JsonPrimitive(id) else resolve(value) })
            }
            is JsonArray -> JsonArray(element.map(::resolve))
            else -> element
        }
        return resolve(document) as JsonObject
    }

    private fun isXref(element: JsonObject): Boolean =
        (element["name"] as? JsonPrimitive)?.content == "ref" && (element["variant"] as? JsonPrimitive)?.content == "xref"

    /**
     * The [AsgExportProfile.TCK] projection: a generated section or heading id
     * stays only where a cross-reference in the exported document points at it.
     */
    private fun withoutUnreferencedGeneratedIds(document: JsonObject): JsonObject {
        if (generatedIds.isEmpty()) return document
        val referenced = mutableSetOf<String>()
        fun collect(element: JsonElement) {
            when (element) {
                is JsonObject -> {
                    if ((element["name"] as? JsonPrimitive)?.content == "ref" &&
                        (element["variant"] as? JsonPrimitive)?.content == "xref"
                    ) {
                        (element["target"] as? JsonPrimitive)?.content?.let { referenced += it.removePrefix("#") }
                    }
                    element.values.forEach(::collect)
                }
                is JsonArray -> element.forEach(::collect)
                else -> Unit
            }
        }
        collect(document)
        val dropped = generatedIds - referenced
        if (dropped.isEmpty()) return document
        fun prune(element: JsonElement): JsonElement = when (element) {
            is JsonObject -> {
                val name = (element["name"] as? JsonPrimitive)?.content
                val id = (element["id"] as? JsonPrimitive)?.content
                val dropId = (name == "section" || name == "heading") && id != null && id in dropped
                JsonObject(element.filterKeys { !(dropId && it == "id") }.mapValues { prune(it.value) })
            }
            is JsonArray -> JsonArray(element.map(::prune))
            else -> element
        }
        return prune(document) as JsonObject
    }

    /** The id a section or discrete heading is exported with: the declared one, else a generated one. */
    private fun headingId(metadata: BlockMetadata?, title: List<Inline>): String? {
        val declared = metadata?.id
        val text = plainText(title)
        if (declared != null) {
            sectionIds?.reserve(declared)
            if (sectionIds != null && text !in idsByTitle) idsByTitle[text] = declared
            return declared
        }
        return sectionIds?.next(text)?.also {
            generatedIds += it
            if (text !in idsByTitle) idsByTitle[text] = it
        }
    }

    fun serializeInlines(inlines: List<Inline>): String =
        json.encodeToString(
            JsonElement.serializer(),
            buildJsonArray { withReplacementsAsText(inlines).forEach { add(inlineToJson(it)) } },
        )

    /** One block as official ASG node JSON (for node-level consumers, e.g. converter plugins). */
    fun blockToJsonString(block: Block): String =
        json.encodeToString(JsonElement.serializer(), blockToJson(block))

    /** One inline as official ASG node JSON (for node-level consumers, e.g. converter plugins). */
    fun inlineToJsonString(inline: Inline): String =
        json.encodeToString(JsonElement.serializer(), inlineToJson(inline))

    private fun documentToJson(document: AsgDocument): JsonObject = buildJsonObject {
        put("name", "document")
        put("type", "block")
        val header = document.header
        // The schema requires the (possibly empty) attributes map when a header exists.
        if (header != null || document.attributes.isNotEmpty() || document.unsetAttributes.isNotEmpty()) {
            put("attributes", buildJsonObject {
                document.attributes.forEach { (key, value) -> put(key, value) }
                document.unsetAttributes.forEach { put(it, JsonNull) } // unset in the header: `:name!:`
            })
        }
        if (header != null) {
            put("header", buildJsonObject {
                putJsonArray("title") { withReplacementsAsText(header.title).forEach { add(inlineToJson(it)) } }
                if (header.authors.isNotEmpty()) {
                    putJsonArray("authors") {
                        header.authors.forEach { author ->
                            add(buildJsonObject {
                                put("firstname", author.firstname)
                                author.middlename?.let { put("middlename", it) }
                                author.lastname?.let { put("lastname", it) }
                                put("initials", author.initials)
                                author.address?.let { put("address", it) }
                            })
                        }
                    }
                }
                addLocation(header.location)
            })
        }
        if (document.blocks.withoutComments().isNotEmpty()) {
            putJsonArray("blocks") { document.blocks.withoutComments().forEach { add(blockToJson(it)) } }
        }
        addLocation(document.location)
    }

    private fun blockToJson(block: Block): JsonObject = when (block) {
        is LeafBlock -> buildJsonObject {
            put("name", block.name.asgName)
            put("type", "block")
            // A paragraph has no form; a listing, literal or verse made from a paragraph says so.
            if (block.form != LeafBlockForm.PARAGRAPH || block.name != LeafBlockName.PARAGRAPH) {
                put("form", block.form.asgName)
            }
            block.delimiter?.let { put("delimiter", it) }
            putJsonArray("inlines") {
                withReplacementsAsText(block.inlines).forEach { inline ->
                    // The content of a passthrough block is raw, not text.
                    val exported = if (block.name == LeafBlockName.PASS && inline is InlineText) {
                        InlineRaw(InlineRaw.PASSTHROUGH, inline.value, inline.location)
                    } else {
                        inline
                    }
                    add(inlineToJson(exported))
                }
            }
            addMetadata(block.metadata)
            addLocation(withMetadataLines(block.location, block.metadata))
        }
        is ParentBlock -> buildJsonObject {
            put("name", block.name.asgName)
            put("type", "block")
            block.variant?.let { put("variant", it) }
            // Paragraph-form admonitions have no delimiter; the official schema
            // only defines the delimited form, so form/delimiter are emitted
            // only when a delimiter exists.
            block.delimiter?.let {
                put("form", "delimited")
                put("delimiter", it)
            }
            if (block.blocks.withoutComments().isNotEmpty()) {
                putJsonArray("blocks") { block.blocks.withoutComments().forEach { add(blockToJson(it)) } }
            }
            addMetadata(block.metadata)
            addLocation(withMetadataLines(block.location, block.metadata))
        }
        is SectionBlock -> buildJsonObject {
            put("name", "section")
            put("type", "block")
            // Before the nested blocks, so ids are generated in document order.
            val id = headingId(block.metadata, block.title)
            putJsonArray("title") { withReplacementsAsText(block.title).forEach { add(inlineToJson(it)) } }
            put("level", block.level)
            // A block title above a section heading is not the title of the section.
            addMetadata(block.metadata?.copy(title = null), id)
            if (block.blocks.withoutComments().isNotEmpty()) {
                putJsonArray("blocks") { block.blocks.withoutComments().forEach { add(blockToJson(it)) } }
            }
            addLocation(withMetadataLines(block.location, block.metadata))
        }
        is ListBlock -> buildJsonObject {
            put("name", "list")
            put("type", "block")
            put("variant", block.variant.asgName)
            put("marker", block.marker)
            putJsonArray("items") { block.items.forEach { add(listItemToJson(it)) } }
            addMetadata(block.metadata)
            addLocation(withMetadataLines(block.location, block.metadata))
        }
        is DListBlock -> buildJsonObject {
            put("name", "dlist")
            put("type", "block")
            put("marker", block.marker)
            putJsonArray("items") { block.items.forEach { add(dlistItemToJson(it)) } }
            addMetadata(block.metadata)
            addLocation(withMetadataLines(block.location, block.metadata))
        }
        is BreakBlock -> buildJsonObject {
            put("name", "break")
            put("type", "block")
            put("variant", block.variant.asgName)
            addMetadata(block.metadata)
            addLocation(withMetadataLines(block.location, block.metadata))
        }
        is BlockMacro -> buildJsonObject {
            put("name", block.name.asgName)
            put("type", "block")
            put("form", "macro")
            block.target?.let { put("target", it) }
            addMetadata(if (block.name == BlockMacroName.VIDEO) videoMetadata(block.metadata) else block.metadata)
            addLocation(withMetadataLines(block.location, block.metadata))
        }
        is DiscreteHeading -> buildJsonObject {
            put("name", "heading")
            put("type", "block")
            putJsonArray("title") { withReplacementsAsText(block.title).forEach { add(inlineToJson(it)) } }
            put("level", block.level)
            addMetadata(block.metadata, headingId(block.metadata, block.title))
            addLocation(withMetadataLines(block.location, block.metadata))
        }
        // Extension nodes are not part of the official schema; they must be
        // resolved (by document-processing or an extension plugin) before
        // serializing. TableBlock stays here until the official schema defines
        // a table shape (asg/schema.json draft-01 has none).
        is CommentBlock, is IncludeBlock, is ConditionalBlock, is BibliographyEntryBlock, is RawBlock,
        is CustomBlockMacro, is TableBlock,
        -> throw UnsupportedAsgNodeException(
            construct = block::class.simpleName ?: "block",
            message = "${block::class.simpleName} has no official ASG serialization; " +
                "it must be resolved by document-processing or an extension before serializing",
        )
    }

    private fun dlistItemToJson(item: DListItem): JsonObject = buildJsonObject {
        put("name", "dlistItem")
        put("type", "block")
        put("marker", item.marker)
        putJsonArray("terms") {
            item.terms.forEach { term ->
                add(buildJsonArray { withReplacementsAsText(term).forEach { add(inlineToJson(it)) } })
            }
        }
        if (item.principal.isNotEmpty()) {
            putJsonArray("principal") { withReplacementsAsText(item.principal).forEach { add(inlineToJson(it)) } }
        }
        if (item.blocks.withoutComments().isNotEmpty()) {
            putJsonArray("blocks") { item.blocks.withoutComments().forEach { add(blockToJson(it)) } }
        }
        addLocation(item.location)
    }

    /**
     * Emits a block's id, reference text, title and metadata. As in the official
     * schema, `id` and `reftext` are properties of the block itself; `metadata`
     * holds the remaining attributes, the roles and the options, and is present
     * (possibly empty) whenever the block had attribute, anchor or title lines.
     */
    private fun JsonObjectBuilder.addMetadata(metadata: BlockMetadata?, id: String? = metadata?.id) {
        id?.let { put("id", it) }
        if (metadata == null) return
        metadata.named["reftext"]?.let { reftext ->
            putJsonArray("reftext") {
                add(buildJsonObject {
                    put("name", "text")
                    put("type", "string")
                    put("value", reftext)
                })
            }
        }
        metadata.title?.let { title ->
            putJsonArray("title") { withReplacementsAsText(title).forEach { add(inlineToJson(it)) } }
        }
        val style = metadata.positional.firstOrNull()?.takeIf { it.isNotEmpty() }
        // Positional attributes after the style are `$1`, `$2`, ...; an empty slot keeps its number.
        val positional = metadata.positional.drop(1).mapIndexedNotNull { index, value ->
            if (value.isEmpty()) null else "$${index + 1}" to value
        }
        val named = LinkedHashMap<String, String>()
        if (style == "source") {
            // The second and third slot of a source block are its language and `linenums`.
            metadata.positional.getOrNull(1)?.takeIf { it.isNotEmpty() }?.let { named["language"] = it }
            metadata.positional.getOrNull(2)?.takeIf { it.isNotEmpty() }?.let { named["linenums"] = it }
        }
        named.putAll(metadata.named - "reftext")
        // The `linenums` option of a source block is also its `linenums` attribute.
        if (style == "source" && "linenums" in metadata.options && "linenums" !in named) named["linenums"] = ""
        // `subs` has done its work in the parser; the TCK shape does not repeat it.
        if (profile == AsgExportProfile.TCK) named.remove("subs")
        put("metadata", buildJsonObject {
            if (named.isNotEmpty() || style != null || positional.isNotEmpty()) {
                put("attributes", buildJsonObject {
                    style?.let { put("style", it) }
                    positional.forEach { (key, value) -> put(key, value) }
                    named.forEach { (key, value) -> put(key, value) }
                })
            }
            if (metadata.roles.isNotEmpty()) {
                putJsonArray("roles") { metadata.roles.forEach { add(JsonPrimitive(it)) } }
            }
            if (metadata.options.isNotEmpty()) {
                putJsonArray("options") { metadata.options.forEach { add(JsonPrimitive(it)) } }
            }
            addLocation(metadata.location)
        })
    }

    /**
     * The positional attributes of a video macro are its poster, width and height:
     * `video::id[youtube,640,480]`. The poster takes the place of the style; width and
     * height are also named, unless the macro names them itself.
     */
    private fun videoMetadata(metadata: BlockMetadata?): BlockMetadata? {
        val positional = metadata?.positional?.takeIf { it.isNotEmpty() } ?: return metadata
        val named = LinkedHashMap<String, String>()
        positional[0].takeIf { it.isNotEmpty() }?.let { named["poster"] = it }
        positional.getOrNull(1)?.takeIf { it.isNotEmpty() }?.let { named["width"] = it }
        positional.getOrNull(2)?.takeIf { it.isNotEmpty() }?.let { named["height"] = it }
        return metadata.copy(positional = listOf("") + positional.drop(1), named = named + metadata.named)
    }

    /** A block starts at the first of its metadata lines (title, attribute and anchor lines). */
    private fun withMetadataLines(location: Location?, metadata: BlockMetadata?): Location? {
        val start = metadata?.location?.start ?: return location
        return location?.let { Location(start, it.end) }
    }

    private fun listItemToJson(item: ListItem): JsonObject = buildJsonObject {
        put("name", "listItem")
        put("type", "block")
        put("marker", item.marker)
        putJsonArray("principal") { withReplacementsAsText(item.principal).forEach { add(inlineToJson(it)) } }
        if (item.blocks.withoutComments().isNotEmpty()) {
            putJsonArray("blocks") { item.blocks.withoutComments().forEach { add(blockToJson(it)) } }
        }
        addLocation(item.location)
    }

    private fun inlineToJson(inline: Inline): JsonObject = when (inline) {
        is InlineText -> buildJsonObject {
            put("name", "text")
            put("type", "string")
            put("value", inline.value)
            addLocation(inline.location)
        }
        is InlineSpan -> buildJsonObject {
            put("name", "span")
            put("type", "inline")
            put("variant", inline.variant.asgName)
            put("form", inline.form.asgName)
            putJsonArray("inlines") { withReplacementsAsText(inline.inlines).forEach { add(inlineToJson(it)) } }
            addLocation(inline.location)
        }
        is InlineRef -> buildJsonObject {
            put("name", "ref")
            put("type", "inline")
            put("variant", inline.variant.asgName)
            put("target", inline.target)
            putJsonArray("inlines") { withReplacementsAsText(inline.inlines).forEach { add(inlineToJson(it)) } }
            addLocation(inline.location)
        }
        // Extension seam only — the official ASG schema has no generic macro node.
        is InlineMacro -> throw UnsupportedAsgNodeException(
            construct = "inline macro ${inline.name}",
            message = "Inline macro '${inline.name}:${inline.target}[…]' has no official ASG serialization; " +
                "macros must be expanded by an extension before serializing",
        )
        // Processing-phase extension nodes are not part of the official schema.
        is InlineRaw -> buildJsonObject {
            put("name", "raw")
            put("type", "string")
            put("value", inline.content)
            addLocation(inline.location)
        }
        // The schema has no node for a typographic replacement: it is text. Lists of inlines
        // go through withReplacementsAsText first, which also joins it with the text around it.
        is InlineReplacement -> inlineToJson(InlineText(inline.value, inline.location))
        is InlineAttributeRef, is InlineCallout, is InlineCitation, is InlineFootnote -> throw UnsupportedAsgNodeException(
            construct = inline::class.simpleName ?: "inline",
            message = "${inline::class.simpleName} has no official ASG serialization; " +
                "it must be resolved by document-processing before serializing",
        )
    }

    /** Comments are not part of the ASG, so they are left out instead of refused. */
    private fun List<Block>.withoutComments(): List<Block> = filterNot { it is CommentBlock }

    private fun JsonObjectBuilder.addLocation(location: Location?) {
        if (!emitLocations || location == null) return
        putJsonArray("location") {
            add(positionToJson(location.start))
            add(positionToJson(location.end))
        }
    }

    /** A location boundary; `file` is there only for a position in an included file. */
    private fun positionToJson(position: Position): JsonObject = buildJsonObject {
        put("line", position.line)
        put("col", position.col)
        position.file?.let { file -> putJsonArray("file") { file.forEach { add(it) } } }
    }
}
