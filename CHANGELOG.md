# Changelog

All notable changes to this project are documented in this file.
The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [Unreleased]

## [0.3.0] - 2026-12-13

This release is 0.3.0, not 0.2.1: the document model has a new inline node,
and code that reads `InlineText.value` directly must handle it.

### Changed

- **A typographic replacement is a node, not text.** The inline parser
  recognises `'` between letters, `--`, `...`, `(C)`, `(R)`, `(TM)` and the
  arrows, and reports each as an `InlineReplacement` with `source` (what the
  author typed) and `value` (the character it stands for). Before, the
  character was written into the `InlineText` around it and the author's
  characters were lost. Code that reads `InlineText.value` directly must
  handle the new node: use `plainText(inlines)`, or
  `withReplacementsAsText(inlines)` to get the tree as it was. The HTML
  output and the ASG JSON are unchanged; JSON writes the node as text,
  because the official schema has no node for it.
- The AsciiDoc writers (`DefaultAsciidocRenderer`, the Antora assembler and
  the CLI pretty printer) write a replacement as the author typed it (`'`,
  `--`). Before, they wrote the typographic character.

### Added

- `authorText(inlines)`: the text with the characters the author typed for
  every typographic replacement. `plainText(inlines)` still gives the text a
  reader sees.
- `withReplacementsAsText(inlines)`.

### Fixed

- `it\'s`: an escaped apostrophe stays straight and the backslash is
  removed. Before, the backslash stayed in the text.

### Documentation

- `sourceText` returns the characters of the file for a location, markup
  included. It is not the text of a node; the how-to page says which
  function gives which text.

## [0.2.0] - 2026-12-11

This release is 0.2.0, not 0.1.7: it adds API and changes the binary
signature of `Position` and `ParseResult`. From here on a patch version has
fixes only; new or changed API raises the minor version.

### Added

- **Read a document with includes in one call.**
  `DefaultAsciidocParser().parse(source, ParseOptions(path, attributes, readFile))`
  runs the preprocessor and parses its output. The document has no include
  or conditional node left; only an include from a URL stays, with a warning.
  See the new how-to page "Resolve includes and conditionals".
- **Real source locations.** With `ParseOptions`, every location names the
  line in the file the text comes from. A position in an included file has
  that file in the new `Position.file`, the form the ASG schema has for a
  location boundary. The JSON serializer writes `file`, the deserializer
  reads it.
- **Attributes from outside the document.** `ParseOptions.attributes` are
  document attributes: they win over the header, `null` keeps a name unset,
  and a value that ends with `@` is a default the document may change.
- **`ParseResult.diagnostics`**: what the preprocessor reported, each with
  file, line and severity.
- **`ParseResult.sourceText(location)` and `sourceText(inlines)`**: the text
  as the author wrote it, before any substitution. For a title this is the
  source line, where the inlines have typographic characters and spans.
- **`DefaultAsciidocParser.parse(lines)`** takes the output of `Preprocessor`
  directly.
- **`TckCompatibility`** in `asciidoc-parser` says which official TCK commit
  the build was tested against and the result (`COMMIT`, `VERSION`, `TOTAL`,
  `PASSING`). The JVM jar has the commit in its manifest as
  `AsciiDoc-TCK-Commit`. The coverage page lists the TCK commit of each
  release.
- Preprocessor diagnostics: a warning for an include from a URL, an info for
  an `encoding` attribute on an include.

### Changed

- `Position` has a third parameter `file` and `ParseResult` has `diagnostics`
  and `sources`, all with defaults. Source code compiles unchanged; code
  compiled against 0.1.6 must be compiled again.
- `name::target[]` in a line of text is text, not an inline macro. This is
  the form of a block macro or a directive.
- The docs name the preprocessor as the way to resolve includes and
  conditionals. The tree-based resolvers in `document-processing` stay.

### Fixed

- **Escaped directives.** `\include::x[]` and `\ifdef::a[]` lost the backslash
  in the preprocessor and were then parsed as directives. They are text now.
- **Attribute names given to `Preprocessor`** are not case-sensitive, like
  the names in the document. `mapOf("MyAttr" to "x")` never matched before.
- A column in a line that the `indent` attribute of an include changed is
  the column in the source file.

- **Graphviz export: table footer and custom block macros.** The footer row
  of a table was missing from the graph; it is exported now, and the table
  label says whether it has a header and a footer. A cell that spans columns
  or rows shows its span. A custom block macro shows its name and target; it
  used to be labelled `Node: CustomBlockMacro`.

## [0.1.6] - 2026-12-11

### Added

- **Timing comparison script.** `./scripts/compare-timing.sh` runs the same
  generated documents through this project's TCK adapter and through the
  adapter of acdc (third-party, github.com/nlopes/acdc, in its pinned Docker
  image), checks that both give the same tree, and prints a table. One
  measurement is on the new docs page "Timing next to acdc (third-party)".
- **Line numbers marked in HTML.** A source block with `linenums`
  (`[source,ruby,linenums]`, `[source%linenums,ruby]`) gets the class
  `linenums` on its `<pre>`, and `data-start` when `start` is a number. The
  renderer does not number the lines itself; a stylesheet or highlighter can.
- **`float` heading style** is the older name of `discrete`: `[float]` above
  a heading makes it a discrete heading.
- **`style=` attribute.** `[style=normal]` names the block style like the
  first positional attribute does; in the same list it wins over that one.
- **Single-quoted attribute values.** `[title='A _title_']` has the value
  without the quotes. Before, the quotes were part of the value.

- **Source blocks named by their language.** `[,ruby]` above a `----` block
  makes it a source block with that language, as `[source,ruby]` does.
- **`comment` style.** `[comment]` above an open block or a paragraph makes
  the content a comment: it is kept as a `CommentBlock` and not parsed.
- **`mailto:` macro.** `mailto:address[text,subject,body]` is a link to
  `mailto:address`; subject and body become the query of the target. Without
  text the address is the text.

- **Built-in attributes.** `{empty}`, `{blank}`, `{sp}`, `{nbsp}`, `{zwsp}`,
  `{wj}`, `{apos}`, `{quot}`, the curly quotes, `{deg}`, `{brvbar}`, `{amp}`,
  `{lt}`, `{gt}`, `{plus}`, `{pp}`, `{cpp}`, `{vbar}`, `{startsb}`,
  `{endsb}`, `{caret}`, `{asterisk}`, `{tilde}`, `{backslash}`,
  `{backtick}`, `{two-colons}` and `{two-semicolons}` are replaced without
  being defined, as in Asciidoctor. Markup characters come out as written
  and are not parsed as markup. `{authorcount}` is `0` in a document without
  an author line. A document attribute of the same name wins.
- **Export profiles for the ASG JSON.** `AsgDocumentJsonSerializer` takes an
  `AsgExportProfile`. `FULL` writes an `id` for every section and discrete
  heading, generated the way Asciidoctor does (`== Section 1` gets
  `_section_1`, repeated titles `_title_2`; `idprefix`, `idseparator` and
  `:sectids!:` are honoured). `TCK`, the default, leaves generated ids out
  unless a cross-reference points at them, because the official TCK expects
  none. The parser output is the same for both; the new
  `SectionIdGenerator` is available on its own.
- **Typographic replacements.** In running text, titles and inline spans the
  parser now replaces `(C)`, `(R)`, `(TM)`, `...`, the arrows `->`, `=>`,
  `<-`, `<=`, ` -- ` (em dash between thin spaces), `word--word` (em dash)
  and an apostrophe between letters (`don't` becomes `don’t`), with
  Asciidoctor's rules. A backslash in front keeps the source characters.
  Listing and literal blocks are not touched. This changes rendered output:
  HTML output now shows the typographic characters.
- **Line-based preprocessor.** New `Preprocessor` in `asciidoc-parser`
  (`org.markup.poet.asciidoc.preprocessor`). It evaluates `ifdef`, `ifndef`,
  `ifeval` and `endif` and resolves `include` (with `leveloffset`, `lines`,
  `tag`/`tags`, `indent` and `opts=optional`) on lines, before parsing, and
  keeps for every output line the file and line number it comes from.
  Problems in directives are returned as diagnostics. The rules follow
  Asciidoctor. The parser and `document-processing` do not use it yet; they
  still handle these directives on the parsed tree.
- **TCK adapter: test type `preprocessor`.** The official TCK added tests
  that check the preprocessor output directly. The adapter answers them with
  the new preprocessor, reads `options.attributes` from the request, and
  accepts the announced `additionalFiles` key for includes.
- **Inline passthroughs.** `pass:[...]` and `+++...+++` become a raw node
  whose content reaches the output unchanged (`InlineRaw` with the new format
  `InlineRaw.PASSTHROUGH`; `raw` in the ASG JSON, which the serializer now
  writes and the deserializer reads). `++...++` and `+...+` become literal
  text: no markup, no replacements, special characters escaped on output.
  `pass:q[...]`, `pass:c,a[...]` and so on apply the named substitutions to
  the content. Marks inside a passthrough close no span (`*a +*+ b*`), and a
  backslash in front keeps the marks as text. This changes how existing
  documents read: text such as `C++ and C++` is now a passthrough, as in
  Asciidoctor. `pass:[...]` used to be a generic inline macro node; the HTML
  renderer now writes its content.
- **Styled and literal paragraphs.** `[source]`, `[listing]` or `[literal]`
  above a paragraph makes it a listing or literal block whose text is kept
  as written (`form` `paragraph`). A paragraph whose first line is indented
  is a literal block (`form` `indented`); the indentation all its lines
  share is removed. `[verse]` makes a verse block, on a paragraph and on a
  `____` block, with inline markup applied. These used to be ordinary
  paragraphs (or a quote block) that only carried the style.
- **Markdown-style code fences.** Three backticks, optionally followed by a
  language, open a source listing that ends at the next line of three
  backticks.
- **Block metadata in the ASG JSON.** Positional attributes after the style
  are written as `$1`, `$2`, ... (an empty slot keeps its number), a source
  block gets `language` and `linenums` from its slots, and `metadata` has a
  `location` covering the title, attribute and anchor lines. A block's own
  location now starts at the first of these lines. `BlockMetadata` has a new
  `location` property. The official TCK has no test with block metadata yet;
  the shape follows acdc's TCK adapter.
- **Block anchors.** A line `[[id]]` or `[[id,reference text]]` above a block
  sets its id; it used to be read as paragraph text.
- **Nested description lists.** `:::`, `::::` and `;;` are description list
  markers of their own: an item with another marker than the current list
  starts a list nested in the current item, and a marker of an enclosing
  list returns to it (`Root:: … Child::: …`). Before, only `::` was known
  and the extra colons ended up in the term.
- **Lists in description list items and the other way round.** A bullet or
  numbered list that follows a description, with or without blank lines in
  between, belongs to that item, and a description list after a list item
  belongs to that list item, as in Asciidoctor. A `+` line attaches a block
  to a description list item; `DListItem.blocks` is now filled.
- **The `subs` block attribute.** `[subs=...]` on a paragraph, a listing or
  literal block or a code fence selects the substitutions for its text: a
  list of names replaces the default (`subs="attributes,quotes"`), `+name`
  or `name+` adds one and `-name` removes one. Known names are `none`,
  `normal`, `verbatim`, `specialchars`, `quotes`, `attributes`,
  `replacements`, `macros` and their one-letter forms; `callouts` and
  `post_replacements` are accepted without effect. A listing with
  `subs="+quotes"` has span nodes in it; text without `specialchars` is a
  `raw` node. The new `InlineSubstitutions` resolves a `subs` value. In the
  `TCK` export profile `subs` is not repeated in `metadata.attributes`.
- **Manpage attributes.** With `:doctype: manpage` the parser derives
  `mantitle` and `manvolnum` from a title `name(volume)`, and `manname`,
  `manpurpose` and `manname-title` from the first section when it directly
  follows the header and starts with `name - purpose`, as Asciidoctor does.
  `manname` and `manpurpose` set in the header win; without a name the
  fallback is `command`. With `:backend: manpage`, `docname` and
  `outfilesuffix` are set too.
- **Block tests with preprocessor directives.** For a `block` request whose
  input has `ifdef`, `ifndef`, `ifeval`, `endif` or `include` lines,
  `tck-adapter` runs the preprocessor first, with the request's
  `additionalFiles` as the files that can be included, and parses the
  result. Locations are mapped back: the line number is the one in the file
  the line comes from, and a position in an included file names it in
  `file`. `BlockTreeParser.parseDocument(source, lineLevelOffsets)` takes
  the level offset of each line (`leveloffset=+1` on an include) and adds it
  to section titles. A document without directives is parsed as before.
- **Markdown-style headings.** `# Title` to `###### Title` are headings like
  `= Title` to `====== Title`.

### Changed

- **Stricter official TCK gate.** `./run-official-tck.sh` (and with it the
  `official-tck` CI job) now fails unless every case of the pinned TCK ran
  and passed, the checkout is at the pinned commit, and the TCK commit and
  numbers in `docs/antora.yml` are the same as the result. Before, only the
  exit code of the harness counted.
- **ASG export of a passthrough block.** The content of a `++++` block is
  exported as a `raw` node, not as `text`.
- **Several attribute lines above one block** are merged slot by slot:
  `[source,rust]` followed by `[source,options=linenums]` keeps `rust`.
  Before, the positional attributes of the last line replaced all earlier ones.
- **Ids with a space are no ids.** `[[my id]]` and `[#my id]` are attribute
  lines whose text is the style, as in Asciidoctor. Before, the text became
  the id.
- **Link text holds no link of its own.** In `https://a.example[https://a.example]`
  the text is plain text. Before, it was a second link inside the first.
- **`linenums` option of a source block** is also exported as the `linenums`
  attribute.

- **Description-list terms without a description** share the description of
  the next term: `One::` followed by `Two:: text` is one item with two terms,
  as in Asciidoctor. Before, `One` was an item of its own.
- **Official TCK pin moved to `641f7ccd`** (`0.1.0-42-g641f7cc`): 48 tests.
  Upstream removed one strong span test and changed how the harness treats
  ASG defaults and unspecified document attributes. 48 of 48 pass, with
  source locations compared.
- **Breaks.** `BreakBlock` has `metadata`: attribute, anchor and title lines
  above a thematic or page break are kept and exported. The Markdown forms
  `---`, `- - -`, `***`, `* * *`, `___` and `_ _ _` are thematic breaks, and a
  line of more than three `<` is a page break, as in Asciidoctor. `- - -` was
  a list item before.
- **Video macro attributes in the ASG export.** The positional attributes of
  `video::` are written as `poster`, `width` and `height`
  (`video::id[youtube]` has `poster: youtube`, not `style`). The parsed tree
  is unchanged.
- **`toc` attribute split as in Asciidoctor.** A position named in `:toc:` is
  moved out of it: `:toc: macro` gives `toc` empty, `toc-placement: macro`
  and `toc-position: content`; `preamble` likewise; `left` and `right` give
  `toc-placement: auto`, `toc-position` and `toc-class: toc2`. `:toc:`
  without a value is unchanged. `document-processing` and the HTML renderer
  read the new attributes; code that compared `toc` with `macro` or
  `preamble` must read `toc-placement`.
- **Long forms in block attribute lines.** `role=` adds to the roles,
  `options=` and `opts=` add to the options, and `title=` sets the block
  title; none of them stays in the named attributes. `{name}` in a block
  attribute value is replaced when the document attribute is defined.
- **Block macros with empty brackets** and no attribute lines above them have
  no metadata (before: an empty one).
- **Verbatim blocks.** A listing or literal block without a closing delimiter
  ends at the last line with text, not at the blank lines before the end of
  the input. A block whose only content is one empty line has no text node.
- **`xref:` macro is a cross-reference node.** `xref:target[text]` now parses
  to the same `InlineRef` (variant `xref`) as `<<target,text>>`, with the text
  parsed as inline content, instead of a generic `InlineMacro`. The HTML
  renderer and the Antora assembler already handle that node. Code
  that looked for an `InlineMacro` named `xref` must look for the `InlineRef`.
- **Escaped references and macros.** `\<<id>>` and `\name:target[...]` stay as
  written, without the backslash, and are no longer parsed.
- **Block attributes attach across blank lines.** An anchor, attribute or
  title line followed by blank lines belongs to the next block, as in
  Asciidoctor; before, a blank line dropped it. Attribute lines above a
  section that follows a nested section are no longer lost either.
- **`[id=name]`** sets the block id like `[#name]` and is no longer kept as a
  named attribute.
- **References by section title.** In the ASG export, `<<Section Title>>`
  points at the id of the first section or discrete heading with that title,
  when no block has the text as its id.

- **Official TCK pin moved to `3445dfca`** (`0.1.0-38-g3445dfc`): 49 tests
  instead of 13 (5 preprocessor, 27 more strong span and 4 more paragraph tests).
  49 of 49 pass, with source locations compared.
- **A paragraph is no longer ended by a line that looks like a list item, a
  heading, a callout item or a thematic or page break.** Without a blank
  line in front, such a line is text of the paragraph, as in Asciidoctor and
  as the TCK now tests. A block delimiter still ends a paragraph, and inside
  a list the next item still does. Documents that relied on the old
  behaviour need a blank line before the list or heading.
- **List continuations**: line comments and comment blocks between a `+`
  line and the block do not break the attachment, a blank line before `+`
  in a nested list attaches the block to the enclosing item, and a code
  fence can be attached. The text of a description wraps onto the following
  lines also when it starts on the term line, and a description list item
  ends the text of a list item and of a paragraph attached in a list.
  `DListBlock.marker` is the marker of its items, no longer always `::`.
- **`\{name}` in an attribute entry value** is kept as the reference
  `{name}`, without the backslash; it used to be resolved.
- **Empty positional attribute slots are kept**: `[source,rust,,linenums]`
  has four positional attributes, the third empty. A discrete heading keeps
  `discrete` as its style.
- **A constrained span may contain an unconstrained one of the same kind**:
  `*very **s**trong*` is one strong span with a nested one, as the TCK tests.
- **ASG JSON: `id` and `reftext` are properties of the block**, as in the
  official schema, no longer entries of `metadata.attributes`. A block that
  had attribute, anchor or title lines always has a `metadata` object, empty
  if nothing else is set. Sections now carry their metadata (roles, id).
  `AsgDocumentJsonDeserializer` reads both the new and the old place of `id`.
- **Third-party acdc cases are generated with acdc's own TCK adapter**
  (`acdc tck`) instead of its regular ASG export, so the expected output has
  the shape the official TCK compares. 302 instead of 255 cases are in the
  official-schema suite; 217 of them pass (136 with locations).
- **The acdc runner sends included files to the adapter** as
  `additionalFiles`. The acdc image now also exports the files that acdc's
  fixtures include (`tests/include-files/`, not committed like the cases).
- **The acdc comparison joins neighbouring text nodes** on both sides, because
  the ASG schema does not define how running text is cut into nodes (acdc
  exports `don`, `’`, `t` as three nodes, this implementation one). Cases
  that pass only with that rule are marked "text nodes joined" in the
  results; there are 20. Neighbouring `raw` nodes are joined the same way.
- **The acdc comparison ignores the `profile` key** with which acdc marks
  its extended format (`urn:acdc:asg:1`). Before, every case of that suite
  differed on that key alone; 10 of its 357 cases now pass.

### Removed

- **`mordant-asciidoc` is no longer published from this repository;**
  `org.markup-poet:mordant-asciidoc:0.1.5` is its last version.

### Fixed

- **`ifeval` in `document-processing`.** `DefaultConditionalProcessor`
  accepted only `{attr} op "value"` and compared the name of the attribute,
  not its value. It now evaluates the full syntax with the values, through
  the new `IfevalExpression`, which the preprocessor uses too.
  `ConditionalConfig` has `attributeValues` for that.
- **Conditionals in `DefaultDocumentProcessor` ignored the attributes of the
  document.** Only `ProcessingConfig.attributeDefaults` counted, so
  `ifdef::cloud[]` was false in a document that sets `:cloud:`. The
  attributes of the document now count and win over the defaults.
- **HTML command line tool: conditionals and includes.** The tool left out
  everything between `ifdef`, `ifndef` or `ifeval` and `endif`, whatever the
  condition, and every `include`. It now runs the preprocessor before
  parsing: conditions are evaluated with the attributes of the document, and
  included files are read from the directory of the input file and below
  it. A missing file is reported as a warning. `DefaultAsciidocParser` has a
  second `parse` that takes the level offsets of preprocessed lines.
- **Location of the document.** It starts at the first line with text and
  ends at the last one. Before, it started at line 1 and ended with the last
  block, so leading blank lines were included and a trailing comment,
  attribute line or anchor line was not.
- **Location of a block without its closing delimiter.** The block ends at
  the last line with text. Before, input ending in a line break gave an end
  column of 0 on the empty last line.
- **Paragraph attached to a list item, followed by another `+` line.** The
  `+` line became the last line of the paragraph, and the block after it was
  not attached. The paragraph now ends at the `+`.
- **`ifeval` with an operator inside a quoted operand.**
  `ifeval::["a < b" != "a > b"]` was split at the first `<`. A quoted left
  operand is now taken whole.
- **HTML: a cross-reference without text shows the title of its target.**
  `xref:install[]` and `<<install>>` showed the id `install`; they now show
  the title of the section with that id, as Asciidoctor does. An id no
  heading has is still shown as it is.
- **HTML: a cross-reference to another document links to its page.**
  `xref:other.adoc#part[Other]` was rendered as `href="#other.adoc#part"`;
  it is now `href="other.html#part"`.
- **HTML: id and roles of a break.** `[#cut.fancy]` above `'''` or `<<<` is
  written to the `<hr>` or the page-break `<div>`.
- **ASG export of a section with a block title above its heading.** The
  section was exported with the block title in place of its own title.
- **Tests no longer move the official TCK checkout off the pinned commit.**
  `OfficialTckTest` in `tck-quality-testing` pulled the checkout to upstream
  `main` on every `./gradlew jvmTest`, so a later local `./run-official-tck.sh`
  ran against a newer TCK than the one in `tck-pin.txt`. An existing checkout
  is now used as it is; `sync.autoSync` in `tck-config.json` turns pulling
  back on.

## [0.1.5] - 2026-12-08

Version 0.1.4 was tagged but never published: Maven Central rejected the
upload (see the first entry under Fixed). 0.1.5 is the first published
release with the changes below.

### Added

- **Document header: several authors, attributes anywhere in the header.**
  The author line takes several authors separated by `;`, each with an
  optional `<address>`; they are available as `Header.authors` and as the
  attributes `author`, `author_2`, `authorcount`, `authors` and so on. An
  `author` attribute counts as one author. Attribute entries may come before
  the title, and they set document attributes when there is no title at all.
  Values may refer to earlier attributes (`{name}`), continue on the next
  line (` \`), and attributes can be unset (`:name!:`, `:!name:`; see
  `AsgDocument.unsetAttributes`). Comment blocks are allowed in the header.
  With this, 78 instead of 58 of the third-party acdc cases in the official
  ASG schema pass.
- **Third-party test cases from acdc, reported case by case.** CI now also
  runs test cases generated from [acdc](https://github.com/nlopes/acdc) (by
  Norberto Lopes, MIT or Apache-2.0) at a pinned commit: acdc's parser
  fixtures as input, the ASG acdc exports for them as expected output. They
  are not part of the official TCK and are reported separately. The result of
  every case, passing or not, is committed in
  `tck-quality-testing/acdc/results.tsv` and published on the documentation
  page "acdc fixture results"; CI fails when any case changes. First run: 58
  of 255 cases in the official ASG schema pass (45 with source locations
  compared); 404 further cases need acdc's own extension of the ASG, which
  this implementation does not emit yet. Nothing of acdc is stored in the
  repository; the cases are generated in a Docker image.
- **`mordant-asciidoc`: AsciiDoc in the terminal.** A new module, published as
  `org.markup-poet:mordant-asciidoc`, renders a document with
  [Mordant](https://github.com/ajalt/mordant): `terminal.println(AsciiDoc(text))`.
  It covers headings, paragraphs, lists and checklists, description lists,
  admonitions, listings, quotes, sidebars, tables (column and row spans,
  cell alignment and styles, header and footer) and inline styles and links.
  Styling follows the terminal's Mordant theme; AsciiDoc-only parts have
  their own keys in `AsciiDocStyles`. Targets: JVM (Java 8+), JS, wasmJs,
  Linux x64 and arm64, Windows x64, macOS arm64, iOS arm64 and simulator
  arm64. Includes are not resolved and conditionals are not evaluated. The
  module adapts code from Mordant's `mordant-markdown` (Copyright AJ Alt,
  Apache License 2.0; see `mordant-asciidoc/NOTICE`) and is not affiliated
  with the Mordant project.
- **Standard plugins for icons, math and video embeds.** The core renderer
  stays neutral and loads nothing from third parties; three WASM plugins add
  the usual web presentation and are off until enabled:
  `icons` (Font Awesome for `icon:` under `:icons: font`, honoring
  `:iconfont-cdn:` and `:iconfont-remote: false`), `math` (MathJax for
  `stem:` / `latexmath:` / `asciimath:` and `[stem]` blocks under `:stem:`)
  and `video` (YouTube and Vimeo players for `video::`). Enable them with
  `html-renderer --with icons,math,video` or load `StandardPlugin.*.wasm()`
  from the new `standard-plugins` module.
- **Plugins run in the browser.** `BrowserPluginEngine` (`plugin-engine`,
  `wasmJs`) runs plugins on the browser's own WebAssembly engine with the
  same ABI, limits and import rule. The browser module (`wasm-bridge`) gained
  `enableStandardPlugins(keys, baseUrl)`, `loadPluginFromUrl(url)`,
  `loadPlugin(bytes, name)`, `unloadPlugins()`, `loadedPlugins()` and
  `convert(source)`, which returns `{ html, head, warnings }`. The standard
  plugins are not embedded in the bundle; the distribution ships them in
  `plugins/` and they are fetched on demand. `plugin-api`, `plugin-engine`,
  `plugin-integration`, `asciidoc-asg` and `standard-plugins` now build for
  `wasmJs`.
- **Plugins can be written in Kotlin.** The new `plugin-sdk` module
  (`wasmWasi`) provides the guest side of the plugin ABI; `plugin-api` gained
  a `wasmWasi` target so plugins share the request and response types with
  the host. The standard plugins under `plugins/` are built this way.
- **Plugin ABI additions** (optional fields, still ABI v1): the request
  carries the output format (`backend`, `html5` for the HTML renderer) and,
  for blocks, the block's `id`, `role`, `options` and `title`; a response may
  list `assets` (for example a stylesheet link for `<head>`), collected once
  per key into `PluginProcessingResult.assets`. A plugin can claim names the
  host handles itself (`icon`, `stem`, the `video` / `audio` / `image` block
  macros, built-in block styles) and can decline a single construct by
  answering `ok` without a replacement.
- **`OutputOptions.headContent`**: markup the host wants at the end of
  `<head>` in standalone output.
- **Android target** for `plugin-api`, `plugin-engine` and
  `plugin-integration` (the docs already listed Android; the modules did not
  build for it).

- **More targets for `asciidoc-parser`** (#154): `js` (browser and Node.js),
  `mingwX64`, `linuxArm64`, and Node.js for the existing `wasmJs` target.
  Multiplatform libraries that depend on the parser can only offer the
  targets the parser has. The other modules keep their target lists.

- **Performance report** (#138): `./gradlew :tck-quality-testing:perfReport`
  measures parse and parse + HTML render time (median, p95, MB/s) over the
  official TCK inputs, a kitchen-sink document, and generated documents, and
  writes Markdown and JSON reports. The Docs workflow publishes the table on
  the `/tck/` page; it is informational and not a CI gate.

### Changed

- **The line below the document title is always the author line**, as in
  Asciidoctor. Before, a line that did not look like a name stayed a
  paragraph. A name of more than three words is not split into first, middle
  and last name. Structural lines (a section title, a block delimiter, a
  block attribute line) still end the header.
- **A resolved attribute reference is part of the surrounding text.**
  `use {product} here` now gives one text node instead of three; an attribute
  set without a value resolves to nothing.
- **`asciidoc-parser` is published as Java 8 bytecode** (#154). The JVM jar
  was Java 17 bytecode, so libraries that support older JVMs could compile
  against it but failed at runtime. The parser has no dependencies and uses no
  newer JVM API. The build still runs on JDK 17.

- **Plugin sandbox rule**: instead of rejecting every import, the engine now
  provides inert `wasi_snapshot_preview1` stubs (no file, network, clock,
  environment or randomness) so modules built by WASI toolchains such as
  Kotlin/Wasm can load. A module importing any other function is still
  rejected.

- **TCK results are now reported in the format suggested by the AsciiDoc
  Working Group**: TCK version (tag-relative version and commit), passing and
  failing counts, skipped or unsupported tests with reasons, and intentionally
  unsupported features. Tested against TCK `0.1.0-36-gb2fcd09` (commit
  `b2fcd096`): 13 of 13 published tests pass, 0 fail, none skipped.
- **The tested TCK commit is pinned** in
  `tck-quality-testing/official-tck/tck-pin.txt`. CI and local runs check out
  that pin instead of upstream HEAD; `./scripts/sync-official-tck.sh --latest`
  moves it. The pin is at `b2fcd096`, upstream `main`, which has the same 13
  tests as the `0.0.0-test.2` release test and the newer input envelope
  (TCK version, test id and context, processor options, virtual path). CI
  uses the Node.js version the TCK names in its `.node-version` file.
- **Compatibility wording**: the project "aims to be compatible with" the
  AsciiDoc Language Specification. All "certification" language was removed
  from generated reports, since no official certification program exists.
  Added an AsciiDoc trademark notice.

### Fixed

- **The `standard-plugins` module can be published.** Its publications had
  no project name in their POM, which Maven Central requires; this stopped
  the publication of 0.1.4.

- **A block attribute line after a list continuation no longer makes the
  parser fail.** `* item`, `+`, `[source]` and a block threw
  `NoSuchElementException`; the attributes now belong to the attached block.
- **The TCK adapter tells "unsupported" apart from a failure.** For a document
  with a construct the official ASG schema does not define, it exits with code
  2 and prints `tck-adapter unsupported: <construct>`; the serializer throws
  `UnsupportedAsgNodeException` instead of a plain `IllegalStateException`.
- **Lists nest by marker, and markers may be indented** (#154). Only a
  longer run of the same character nested (`*` then `**`); any other marker
  started a separate top-level list, and an indented marker line became a
  paragraph. Now an item whose marker differs from the current list's and from
  every enclosing list's starts a list nested in the current item (`-` then
  `*`, `*` then `.`), an item with an enclosing list's marker continues that
  list, and leading whitespace before a marker is allowed and has no meaning.
  **Behaviour change:** a blank line no longer separates an unordered list
  from a following ordered list (or any two lists with different markers);
  the second list nests in the last item of the first, as in Asciidoctor and
  in acdc's fixtures. Put a `//` line between blank lines to keep adjacent
  lists apart.
- **Table cell specs are parsed** (#154). Only the column span `N+|` was
  recognised. A row span (`.2+|`) or a style letter (`a|`) ended up as text
  in the neighbouring cell, and a line starting with an alignment spec (`^|`)
  dropped its whole row. The parser now reads the full cell spec: column and
  row spans (`2+`, `.2+`, `2.3+`), repeated cells (`3*`), horizontal alignment
  (`<`, `^`, `>`; vertical alignment is accepted and ignored) and the style
  letter. `TableCell` gained `alignment` and `style`, `TableColumn` gained
  `style` (from `cols="1a,2m"`), and `rowSpan` is now set. Rows below a
  spanning cell hold only the cells that start in them. With `%footer` the
  last row is `TableBlock.footer` instead of a body row. The HTML renderer
  emits `rowspan`, `<tfoot>`, per-cell alignment, `<th>` for header-style
  cells and `<strong>` / `<em>` / `<code>` / `<pre>` for the text styles.
  The content of an AsciiDoc-style cell (`a|`) is still parsed as inline
  text, not as blocks.
- **Wrapped list-item text stays in the item** (#154). The text of a list
  item used to end at the first line break: `* item one` followed by a line
  `wrapped text` produced a one-item list, a paragraph, and a second list for
  the next item. The item text now continues until a blank line, a `+`
  continuation, another list item, or the start of a block. Leading
  indentation of a wrapped line is not part of the text.
- **Comments are no longer content** (#154). `// line comments` and `////`
  delimited comment blocks used to become paragraphs. The parser now emits a
  `CommentBlock` for a run of comment lines and for a comment block, which the
  HTML renderer already renders as nothing. A comment line inside a paragraph
  or between list items is dropped without splitting the paragraph or list,
  comment lines in the document header (and above the title) are skipped, and
  a comment between a block attribute line or block title and its block no
  longer detaches them. The ASG JSON serializer leaves comments out, since
  the ASG has no comment node.
- **The revision line below the author line is recognised.** A line such as
  `v1.0, 2026-01-05: First draft` used to end the document header: it became
  a paragraph, and attribute entries after it (`:icons:`, `:stem:`, `:toc:`)
  were not document attributes. It now sets `revnumber`, `revdate` and
  `revremark`, the header continues after it, and the HTML page header shows
  the version, date and remark. The line counts only directly below an author
  line and only when it starts with a digit or `v` and a digit.
- **Published Gradle module metadata no longer records stale artifact file
  names** (#117). Every module hardcoded `version = "0.1.1"` while the
  publication coordinates came from `VERSION_NAME`, so the `.module` files on
  Maven Central named `…-0.1.1.jar` for later releases. The project version
  now comes from `VERSION_NAME` in all 13 modules. Already-published metadata
  cannot be amended; the fix applies from the next release.
- **A typical "kitchen sink" document now renders without placeholders**
  (#139). The HTML renderer gained: the document title and author line as a
  page header; `toc::[]` filled in under `:toc: macro`; section numbers under
  `:sectnums:`; `footnote:` macros with a footnote list; block titles on
  `video::`; `[%collapsible]` example blocks as `<details>`; and `cols`
  widths as a `<colgroup>`. `icon:`, `stem:` / `latexmath:` / `asciimath:`,
  `[stem]` blocks and YouTube/Vimeo `video::` targets render as neutral
  markup (icon name, formula source, a link to the video page): the core
  renderer loads nothing from third parties, and icon fonts, math typesetting
  and embedded players are left to extension plugins. The parser now applies
  inline formatting to attribute values (`:x: *bold*`), honors `\]` inside
  inline macro brackets, and accepts percentage widths in `cols`.

- **`include::` directives inside verbatim blocks (listings, literal blocks)
  are now resolved** (#119). Includes are preprocessor-level in AsciiDoc, so
  `include::Snippet.kt[lines=1..20]` between `----` fences — the canonical way
  to pull source snippets into a listing — now splices in the raw,
  line-filtered file content during include resolution, with the same
  depth/cycle guards as block-level includes. Verbatim content is never parsed
  as AsciiDoc; on a read error the directive line is kept verbatim and a
  processing error is recorded.
- **wasmJs browser tests work with Kotlin >= 2.4.20** (#110). The compiler's
  generated wasm loader now uses `import.meta.resolve`, which is only legal in
  ES modules, so the Karma bundle died with "Cannot use 'import.meta' outside
  a module" before any test ran. A shared `karma.config.d` snippet in the three
  wasmJs-browser modules now includes the bundled scripts as ES modules and
  pins webpack's `publicPath` to the Karma-served output directory (the "auto"
  default resolves via `document.currentScript`, which is null in module
  scripts, 404-ing the .wasm asset).

### Removed

- **Dropped the `iosX64` (Intel-Mac iOS simulator) target** from all published
  modules. Apple-silicon simulators (`iosSimulatorArm64`) and device builds
  (`iosArm64`) remain. Chasm 2.x no longer ships an `ios_x64` variant, which
  blocked the WASM plugin engine's dependency update; the target is obsolete on
  current toolchains anyway.

## [0.1.3] - 2026-09-07

### Fixed

- **Inline macro-shaped text inside code spans is no longer expanded as a
  live macro** (#98). Text like `` `include::foo.adoc[]` `` quoted in
  backticks as a literal syntax example now stays literal, matching how
  Asciidoctor recognizes block macros only as the sole content of a line.
- **Natural cross-references (`<<Section Title>>`) now resolve to the
  target heading's real generated anchor id** instead of the raw,
  unnormalized title text (#99), matching Asciidoctor's title-text-to-id
  ref resolution. A pre-pass (`buildXrefIndex`) walks the document once
  before rendering to build the title -> id lookup, using its own
  independent id generator so the real render pass's heading-id counters
  are unaffected.

## [0.1.2] - 2026-09-06

### Fixed

- **`include::` now honors the `leveloffset` attribute**, and an included
  document's own title is folded into a section instead of being silently
  dropped (#97). The parser already captured `leveloffset` correctly;
  `DefaultIncludeResolver` never read it. Relative offsets (`+N`/`-N`)
  compound correctly through nested includes; the bare absolute form is
  treated as relative for now (documented limitation, not full Asciidoctor
  "absolute levels aren't context-aware" semantics).
- Docs migrated to Antora, GitHub Pages deploy clobbering fixed, and a native
  (iOS/Linux) TCK fixture-loading issue fixed (#86).

### Changed

- Toolchain/dependency bumps: Kotlin 2.4.10, Gradle wrapper 9.7.1, AGP/KMP
  library plugin 9.3.1, Kotest 6.2.4, `com.gradleup.shadow` 9.6.1,
  `io.github.charlietap.chasm` 1.4.8, `org.eclipse.jgit` 7.7.1, and CI-only
  `actions/setup-java`/`actions/setup-node` bumps.

## [0.1.1] - 2026-07-07

Hotfix: browser support via Kotlin/Wasm.

### Added

- **Kotlin/Wasm browser target** (`wasmJs`) for `asciidoc-parser` and
  `html-renderer`, so the parser and HTML renderer run in the browser as a
  WebAssembly module.
- **`wasm-bridge` module**: browser entry point exporting `convertToHtml()`
  and `version()` to JavaScript via `@JsExport`; builds an ES module +
  `.wasm` pair (`asciidoc-kmp.mjs` / `asciidoc-kmp.wasm`) with
  `:wasm-bridge:wasmJsBrowserDistribution`. Powers the live demo on the
  Markup Poets website.
- `wasmJs` actuals for `PlatformFileReader`/`PlatformFileWriter` in
  `html-renderer` (file I/O is unavailable in the browser; both return
  failed `Result`s — use inline CSS content or built-in themes).

## [0.1.0] - 2026-07-07

First public release. Published to Maven Central under the `org.markup-poet`
namespace for JVM, Android (API 24+), iOS (x64, arm64, simulator arm64),
Linux x64, and macOS arm64.

### Added

- **ASG-native parser** (`asciidoc-parser`, zero dependencies): the Abstract
  Semantic Graph mirroring the official AsciiDoc schema is the only document
  model. Passes all 13 currently published tests of the official AsciiDoc
  Language TCK (commit `3490153d`) via the official Node.js harness —
  compatibility is a work in progress, not an official certification.
- **Syntax coverage**: sections, paragraphs, ordered/unordered/description/
  callout lists with nesting and continuation, tables (`|===`, `cols`
  alignment/widths, colspans, header rows), admonitions, sidebar/example/
  quote/open containers, listing/literal/pass/stem/verse verbatim blocks,
  block macros, breaks, `include::`/`ifdef::`/`ifndef::`/`ifeval::`
  directives, document header with author line, block metadata
  (`[#id.role%option]`, `.Title`), and rich inlines (strong/emphasis/code/
  mark/subscript/superscript spans, links, autolinks, xref shorthand and
  macro forms, attribute references, generic inline macros).
- **Document processing** (`document-processing`): include resolution,
  conditional evaluation, attribute substitution, cross-reference indexing,
  table-of-contents generation and insertion (`:toc:` auto/preamble/macro),
  callout pairing, footnotes, bibliography, validation.
- **HTML renderer** (`html-renderer`): themed HTML output (Default, Dark,
  Kotlin, Minimal themes), CSS variables and custom-CSS seams, custom
  renderer SPI.
- **WASM plugin system** (`plugin-api`, `plugin-engine`,
  `plugin-integration`; Chasm runtime): sandboxed, language-agnostic
  extension plugins with four capability types — custom blocks, block
  macros, inline macros, and converters — plus structured ASG splicing
  (`contentType: "asg"`). ABI v1; Rust example plugin included.
- **Official ASG JSON** (`asciidoc-asg`): serializer and deserializer for
  the official ASG interchange format; TCK adapter (`tck-adapter`).
- **Tooling**: Graphviz DOT export of the ASG (`asg-graphviz-export`),
  AsciiDoc → HTML CLI (`html-cli`, JVM + native), document-processing CLI
  (`cli-app`), multi-file assembly (`antora-resolution`,
  `antora-assembler`).

[0.1.1]: https://github.com/markup-poets/asciidoc-kmp/releases/tag/v0.1.1
[0.1.0]: https://github.com/markup-poets/asciidoc-kmp/releases/tag/v0.1.0
