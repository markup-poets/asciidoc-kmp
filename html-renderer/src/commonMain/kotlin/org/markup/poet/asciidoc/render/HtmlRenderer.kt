package org.markup.poet.asciidoc.render

import org.markup.poet.asciidoc.asg.AsgDocument
import org.markup.poet.asciidoc.asg.plainText

/**
 * Main entry point for rendering an AsciiDoc ASG document to HTML.
 */
interface HtmlRenderer {
    /**
     * Renders an AsciiDoc ASG document to HTML.
     *
     * @param document The root document node
     * @param config Rendering configuration
     * @return Result containing HTML string or error
     */
    fun render(document: AsgDocument, config: RenderConfig = RenderConfig.default()): Result<String>
}

/**
 * Configuration for rendering behavior.
 *
 * Controls how the HTML renderer processes ASG nodes and generates output,
 * including output format, CSS inclusion, theming, and extensibility options.
 *
 * @param outputOptions Controls standalone vs fragment mode and CSS inclusion
 * @param theme Theme for CSS class generation and styling
 * @param cssOptions Configuration for custom CSS styling (Validates: Requirements 1.5, 2.5, 3.5)
 * @param customRenderers Custom renderers keyed by node class simple name or block style
 * @param attributeHandlers Custom attribute handlers for processing node attributes
 * @param documentTemplate Custom template for document structure (standalone mode only)
 */
data class RenderConfig(
    val outputOptions: OutputOptions = OutputOptions.default(),
    val theme: Theme = Theme.default(),
    val cssOptions: CssOptions = CssOptions.default(),
    val customRenderers: Map<String, CustomRenderer> = emptyMap(),
    val attributeHandlers: Map<String, AttributeHandler> = emptyMap(),
    val documentTemplate: DocumentTemplate? = null
) {
    companion object {
        fun default() = RenderConfig()
    }
}

/**
 * Output options controlling document structure and CSS inclusion.
 *
 * These options determine whether to generate a complete HTML document or just
 * a fragment, how to include CSS styles, and various metadata settings.
 *
 * @param standalone If true, generates complete HTML with <html>, <head>, <body>; if false, generates only body content
 * @param cssMode Controls how CSS is included in the output (NONE, INLINE, or EXTERNAL)
 * @param cssPath Path to external CSS file (required when cssMode is EXTERNAL)
 * @param includeMetadata If true, includes meta tags for author, description, keywords
 * @param includeToc If true, generates and includes a table of contents at the beginning of the document
 * @param documentTitle Optional document title for <title> tag (overrides the document header title if provided)
 * @param language Language code for the lang attribute on <html> element
 * @param customAttributes Custom HTML attributes to apply to the root element
 * @param headContent Markup the host wants at the end of `<head>` in standalone output, emitted verbatim
 *   (stylesheet links, scripts). The renderer adds nothing of its own here; extension plugins
 *   are the usual source. Not escaped: the host vouches for it.
 */
data class OutputOptions(
    val standalone: Boolean = true,
    val cssMode: CssMode = CssMode.INLINE,
    val cssPath: String? = null,
    val includeMetadata: Boolean = true,
    val includeToc: Boolean = false,
    val documentTitle: String? = null,
    val language: String = "en",
    val customAttributes: Map<String, String> = emptyMap(),
    val headContent: List<String> = emptyList()
) {
    companion object {
        fun default() = OutputOptions()
    }
}

/**
 * CSS inclusion mode for rendered HTML output.
 *
 * Determines how CSS styles are included in the generated HTML:
 * - NONE: No CSS included, produces unstyled semantic HTML
 * - INLINE: CSS included in a <style> tag within the document
 * - EXTERNAL: CSS referenced via <link> tag (requires cssPath in OutputOptions)
 */
enum class CssMode {
    /** No CSS included in output */
    NONE,

    /** CSS included in <style> tag */
    INLINE,

    /** CSS referenced via <link> tag */
    EXTERNAL
}

/**
 * Default implementation of HtmlRenderer.
 *
 * This implementation orchestrates the complete rendering process:
 * 1. Validates configuration
 * 2. Creates rendering context
 * 3. Uses AstVisitor to traverse and render the ASG
 * 4. Wraps content in document structure (standalone mode) or returns fragment
 * 5. Includes metadata, CSS, and custom attributes as configured
 *
 * The renderer produces semantic HTML5 output with proper escaping for security.
 * It supports both standalone documents (complete HTML with head/body) and
 * fragments (body content only).
 *
 * @param blockRenderer The renderer for block nodes
 * @param inlineRenderer The renderer for inline nodes
 * @param cssProvider The CSS provider for loading and merging CSS (defaults to DefaultCssProvider with PlatformFileReader)
 * @param fileWriter The file writer for writing external CSS files (defaults to PlatformFileWriter)
 * @param escaper The HTML escaper for security (defaults to DefaultHtmlEscaper)
 */
class DefaultHtmlRenderer(
    private val blockRenderer: BlockRenderer,
    private val inlineRenderer: InlineRenderer,
    private val cssProvider: CssProvider = DefaultCssProvider(PlatformFileReader()),
    private val fileWriter: FileWriter = PlatformFileWriter(),
    private val escaper: HtmlEscaper = DefaultHtmlEscaper()
) : HtmlRenderer {

    override fun render(document: AsgDocument, config: RenderConfig): Result<String> {
        // Validate configuration
        val validationError = validateConfig(config)
        if (validationError != null) {
            return Result.failure(RenderException.InvalidConfiguration(validationError.first, validationError.second))
        }

        return try {
            // Create rendering context
            val context = RenderContext(config, xrefIndex = buildXrefIndex(document), documentAttributes = document.attributes)

            // Create visitor and render document body
            val visitor = AstVisitor(blockRenderer, inlineRenderer, context)
            val bodyHtml = fillTocMacro(visitor.visit(document), context) + renderFootnotes(context)

            // Wrap in document structure or return fragment
            val html = if (config.outputOptions.standalone) {
                // Use custom template if provided, otherwise use default
                if (config.documentTemplate != null) {
                    config.documentTemplate.generateDocument(bodyHtml, document, config, context)
                } else {
                    wrapInDocument(bodyHtml, document, config, context)
                }
            } else {
                bodyHtml
            }

            Result.success(html)
        } catch (e: RenderException) {
            Result.failure(e)
        } catch (e: Exception) {
            Result.failure(RenderException.RenderingFailure("Unexpected error during rendering: ${e.message}"))
        }
    }

    /**
     * Fills the `toc::[]` placeholder left by the block renderer. The TOC can
     * only be generated once every heading has been rendered, hence the
     * post-pass. The macro is only live under `:toc: macro`; otherwise the
     * empty placeholder stays. A document processor that already replaced the
     * macro with a TOC list leaves no placeholder, so nothing happens then.
     */
    private fun fillTocMacro(bodyHtml: String, context: RenderContext): String {
        val attributes = context.documentAttributes
        val macroPlacement = attributes["toc"] == "macro" || ("toc" in attributes && attributes["toc-placement"] == "macro")
        if (!macroPlacement || TOC_PLACEHOLDER !in bodyHtml) return bodyHtml
        val toc = context.generateToc(escaper)
        if (toc.isEmpty()) return bodyHtml
        return bodyHtml.replace(TOC_PLACEHOLDER, "<div id=\"toc\" class=\"toc\">\n$toc\n</div>")
    }

    /** The footnotes collected during rendering as a trailing `#footnotes` block. */
    private fun renderFootnotes(context: RenderContext): String {
        val footnotes = context.getFootnotes()
        if (footnotes.isEmpty()) return ""
        return footnotes.joinToString("\n", prefix = "\n<div id=\"footnotes\">\n<hr>\n", postfix = "\n</div>") {
            "<div class=\"footnote\" id=\"_footnotedef_${it.number}\">${it.number}. ${it.html}</div>"
        }
    }

    /**
     * The document title, author and revision lines as a `<header>`, the way a standalone
     * page shows them. Empty when the document has no title or sets `:notitle:`.
     */
    private fun renderDocumentHeader(document: AsgDocument, context: RenderContext): String {
        val titleInlines = document.header?.title ?: return ""
        if (titleInlines.isEmpty() || "notitle" in document.attributes) return ""
        val title = titleInlines.joinToString("") { inlineRenderer.render(it, context) }
        val details = buildString {
            document.attributes["author"]?.takeIf { it.isNotBlank() }?.let {
                append("<span id=\"author\" class=\"author\">${escaper.escapeHtml(it)}</span>")
            }
            document.attributes["email"]?.takeIf { it.isNotBlank() }?.let {
                if (isNotEmpty()) append("<br>")
                append("<span id=\"email\" class=\"email\"><a href=\"mailto:${escaper.escapeAttribute(it)}\">${escaper.escapeHtml(it)}</a></span>")
            }
            val revnumber = document.attributes["revnumber"]?.takeIf { it.isNotBlank() }
            val revdate = document.attributes["revdate"]?.takeIf { it.isNotBlank() }
            if (revnumber != null) {
                if (isNotEmpty()) append("<br>")
                val separator = if (revdate != null) "," else ""
                append("<span id=\"revnumber\">version ${escaper.escapeHtml(revnumber)}$separator</span>")
            }
            if (revdate != null) {
                if (isNotEmpty()) append(if (revnumber != null) " " else "<br>")
                append("<span id=\"revdate\">${escaper.escapeHtml(revdate)}</span>")
            }
            document.attributes["revremark"]?.takeIf { it.isNotBlank() }?.let {
                if (isNotEmpty()) append("<br>")
                append("<span id=\"revremark\">${escaper.escapeHtml(it)}</span>")
            }
        }
        val detailsHtml = if (details.isEmpty()) "" else "\n<div class=\"details\">$details</div>"
        return "<header id=\"header\">\n<h1>$title</h1>$detailsHtml\n</header>\n"
    }

    /**
     * Validates the rendering configuration.
     *
     * Checks for invalid settings such as:
     * - EXTERNAL CSS mode without cssPath
     * - Invalid language codes
     * - Other configuration inconsistencies
     *
     * @param config The configuration to validate
     * @return Pair of (setting name, reason) if invalid, null if valid
     */
    private fun validateConfig(config: RenderConfig): Pair<String, String>? {
        val options = config.outputOptions

        // Validate CSS configuration
        if (options.cssMode == CssMode.EXTERNAL && options.cssPath.isNullOrBlank()) {
            return Pair("cssPath", "cssPath is required when cssMode is EXTERNAL")
        }

        // Validate language code (basic check)
        if (options.language.isBlank()) {
            return Pair("language", "language code cannot be blank")
        }

        return null
    }

    /**
     * Wraps the rendered body content in a complete HTML document structure.
     *
     * Generates:
     * - <!DOCTYPE html> declaration
     * - <html> element with lang attribute and custom attributes
     * - <head> section with metadata, title, and CSS
     * - <body> section with rendered content
     *
     * @param bodyContent The rendered body HTML
     * @param document The source document for metadata
     * @param config The rendering configuration
     * @param context The rendering context
     * @return Complete HTML document string
     */
    private fun wrapInDocument(
        bodyContent: String,
        document: AsgDocument,
        config: RenderConfig,
        context: RenderContext
    ): String {
        val options = config.outputOptions
        val builder = StringBuilder()

        // DOCTYPE
        builder.append("<!DOCTYPE html>\n")

        // HTML opening tag with lang attribute and custom attributes
        builder.append("<html lang=\"${escaper.escapeAttribute(options.language)}\"")
        options.customAttributes.forEach { (key, value) ->
            builder.append(" $key=\"${escaper.escapeAttribute(value)}\"")
        }
        builder.append(">\n")

        // HEAD section
        builder.append("<head>\n")
        builder.append("  <meta charset=\"UTF-8\">\n")
        builder.append("  <meta name=\"viewport\" content=\"width=device-width, initial-scale=1.0\">\n")

        // Title: explicit config title, then the document header title
        val headerTitle = document.header?.title?.let { plainText(it) }?.takeIf { it.isNotBlank() }
        val title = options.documentTitle ?: headerTitle ?: "Document"
        builder.append("  <title>${escaper.escapeHtml(title)}</title>\n")

        // Metadata tags (if enabled)
        if (options.includeMetadata) {
            // Author
            document.attributes["author"]?.let { author ->
                builder.append("  <meta name=\"author\" content=\"${escaper.escapeAttribute(author)}\">\n")
            }

            // Description
            document.attributes["description"]?.let { description ->
                builder.append("  <meta name=\"description\" content=\"${escaper.escapeAttribute(description)}\">\n")
            }

            // Keywords
            document.attributes["keywords"]?.let { keywords ->
                builder.append("  <meta name=\"keywords\" content=\"${escaper.escapeAttribute(keywords)}\">\n")
            }
        }

        // CSS inclusion (Validates: Requirements 1.2, 1.3, 1.4)
        when (options.cssMode) {
            CssMode.INLINE -> {
                // INLINE mode: Include CSS in <style> tag
                // Use CssProvider to get CSS content (handles custom CSS, themes, variables, etc.)
                val cssResult = cssProvider.provideCss(config.cssOptions, config.theme)
                cssResult.fold(
                    onSuccess = { css ->
                        if (css.isNotBlank()) {
                            builder.append("  <style>\n")
                            builder.append(css)
                            builder.append("\n  </style>\n")
                        }
                    },
                    onFailure = { error ->
                        // Log warning but continue rendering (CSS errors shouldn't break rendering)
                        // In a production system, this would use a proper logging framework
                        println("Warning: CSS loading failed: ${error.message}")
                    }
                )
            }
            CssMode.EXTERNAL -> {
                // EXTERNAL mode: Write CSS to file and add <link> tag
                // First, get the CSS content
                val cssResult = cssProvider.provideCss(config.cssOptions, config.theme)
                cssResult.fold(
                    onSuccess = { css ->
                        options.cssPath?.let { path ->
                            // Write CSS to the external file
                            val writeResult = fileWriter.writeFile(path, css)
                            writeResult.fold(
                                onSuccess = {
                                    // Add link tag to reference the external CSS file
                                    builder.append("  <link rel=\"stylesheet\" href=\"${escaper.escapeAttribute(path)}\">\n")
                                },
                                onFailure = { error ->
                                    // Log warning but continue rendering
                                    println("Warning: Failed to write CSS file '$path': ${error.message}")
                                }
                            )
                        }
                    },
                    onFailure = { error ->
                        // Log warning but continue rendering
                        println("Warning: CSS loading failed: ${error.message}")
                    }
                )
            }
            CssMode.NONE -> {
                // NONE mode: Skip CSS entirely
                // No CSS included in output
            }
        }

        config.outputOptions.headContent.forEach { builder.append("  ").append(it).append("\n") }

        builder.append("</head>\n")

        // BODY section
        builder.append("<body>\n")
        builder.append(renderDocumentHeader(document, context))

        // Include table of contents if requested
        if (options.includeToc) {
            val toc = context.generateToc(escaper)
            if (toc.isNotEmpty()) {
                builder.append(toc)
                builder.append("\n")
            }
        }

        builder.append(bodyContent)
        builder.append("\n</body>\n")

        // Close HTML
        builder.append("</html>")

        return builder.toString()
    }
}

/** What the block renderer emits for `toc::[]`; filled in by [DefaultHtmlRenderer]. */
internal const val TOC_PLACEHOLDER = "<div id=\"toc\" class=\"toc\"></div>"

/**
 * Exception types for rendering errors.
 *
 * These exceptions provide specific error information for different failure modes
 * during the rendering process.
 */
sealed class RenderException(message: String) : Exception(message) {
    /**
     * Thrown when the ASG structure is invalid or malformed.
     *
     * @param nodeName The name of the problematic node type
     * @param reason Description of why the ASG is invalid
     */
    data class InvalidAst(val nodeName: String, val reason: String) :
        RenderException("Invalid AST structure at $nodeName: $reason")

    /**
     * Thrown when the rendering configuration is invalid.
     *
     * @param setting The name of the invalid configuration setting
     * @param reason Description of why the configuration is invalid
     */
    data class InvalidConfiguration(val setting: String, val reason: String) :
        RenderException("Invalid configuration for $setting: $reason")

    /**
     * Thrown when HTML validation fails.
     *
     * @param html The generated HTML that failed validation
     * @param errors List of validation error messages
     */
    data class ValidationFailure(val html: String, val errors: List<String>) :
        RenderException("Generated HTML failed validation: ${errors.joinToString(", ")}")

    /**
     * Thrown when an unexpected error occurs during rendering.
     *
     * @param reason Description of the rendering failure
     */
    data class RenderingFailure(val reason: String) :
        RenderException("Rendering failed: $reason")
}
