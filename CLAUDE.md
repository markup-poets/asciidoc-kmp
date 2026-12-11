# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Project Overview

Markup Poet is a Kotlin Multiplatform AsciiDoc converter targeting JVM, Android (API 24+), iOS (x64, ARM64, Simulator ARM64), Linux (x64), and macOS (ARM64). The core parser has zero external dependencies. The project aims to be compatible with the official AsciiDoc Language Specification, measured with the official Eclipse AsciiDoc TCK through its Node.js harness. Compatibility is a work in progress and not a certification (no certification program exists yet) — never write "certified", "compliant", or "full compatibility" in docs or reports.

## Modules

- `asciidoc-parser` — core parser + ASG document model + line-based preprocessor (`org.markup.poet.asciidoc.{parser,asg,error,preprocessor}`); zero deps
- `asciidoc-asg` — serializes the parsed document to the official ASG JSON format (`org.markup.poet.asciidoc.asg`)
- `tck-adapter` — CLI adapter for the official TCK harness (stdin JSON request → ASG JSON on stdout)
- `tck-quality-testing` — fixture-replay harness, TCK sync, conformance reporting (`org.markup.poet.tck`)
- `document-processing` — post-parse phase: includes, attribute substitution, conditionals, TOC, cross-refs
- `html-renderer` — ASG → HTML with theming (`org.markup.poet.asciidoc.render`)
- `mordant-asciidoc` — ASG → terminal output with the third-party Mordant library (`org.markup.poet.mordant.asciidoc`); adapts code from Mordant, keep `NOTICE` and the attribution in its README current
- `html-cli` — AsciiDoc → HTML command line tool (JVM + native)
- `cli-app` — AsciiDoc → Graphviz DOT export CLI
- `asg-graphviz-export` — ASG → DOT conversion library
- `antora-resolution`, `antora-assembler` — multi-file document assembly
- `plugin-sdk`, `plugins/*`, `standard-plugins` — guest-side SDK for plugins written in Kotlin/Wasm (`wasmWasi`), the three standard plugins (icons, math, video; Gradle projects `:plugin-icons-fontawesome` etc.), and the module embedding their binaries. In the browser, `BrowserPluginEngine` (`plugin-engine` wasmJsMain) replaces the Chasm engine (`chasmMain`) and `wasm-bridge` fetches the plugin files instead of embedding them; browser tests need `CHROME_BIN` (e.g. `/snap/bin/chromium`). The core renderer must stay neutral: no third-party URLs, scripts or frames in `html-renderer`; such presentation features belong in plugins
- `plugin-api`, `plugin-engine`, `plugin-integration` — WASM extension plugins (Chasm runtime; see docs/modules/ROOT/pages/how-to/write-a-wasm-plugin.adoc and reference/plugin-abi.adoc); example plugin in `examples/plugins/shout-rust/`

## Build Commands

```bash
./gradlew build                                # Full build
./gradlew :asciidoc-parser:jvmTest             # Parser JVM tests
./gradlew :tck-quality-testing:jvmTest         # Fixture-replay inner loop (fast)
./gradlew :tck-adapter:officialTck             # OFFICIAL TCK harness run (source of truth)
./run-official-tck.sh                          # Same as officialTck, directly
./scripts/sync-official-tck.sh                 # Check out the pinned TCK commit (tck-pin.txt)
./scripts/sync-official-tck.sh --latest        # Move the pin to upstream HEAD
./run-acdc-fixtures.sh                         # Third-party acdc cases (needs Docker); --update rewrites results + docs partial
./scripts/compare-timing.sh                    # Timing next to acdc on generated documents (needs Docker); prints an AsciiDoc table
```

The official TCK harness requires Node.js >= 20. The Java toolchain is pinned to 17 via `jvmToolchain(17)` in every module.

## TCK Compatibility (the core goal)

The official Eclipse AsciiDoc TCK (`tck-quality-testing/official-tck/repository/`, gitignored, synced via script) spawns `tck-adapter` once per test, writes `{"contents", "path", "type", "options"}` JSON to stdin, and compares the ASG JSON printed to stdout against the expected output. For `type: "preprocessor"` the adapter runs only `Preprocessor` (`org.markup.poet.asciidoc.preprocessor`, line-based: conditionals and includes) and prints `{"lines": [{text, path, line, leveloffset?}], "diagnostics": [...]}` instead. Rules learned from the harness/fixtures:

- stdout must contain ONLY the ASG JSON; all logging goes to stderr
- ASG locations are 1-based with END-INCLUSIVE columns; if the output contains no `location` keys at all, the harness compares with locations stripped (escape hatch while positions are incomplete; toggle with `TCK_ADAPTER_LOCATIONS=true`)
- multi-line plain text is ONE text node with `\n` in its value
- lists use `variant` + `marker`, items are `listItem` nodes with `principal`
- fixture key order varies — compare structurally, never string-compare
- `./run-official-tck.sh` is a strict gate: all cases of the pinned TCK must run and pass, and `tck-commit`/`tck-total`/`tck-passing`/`tck-failing`/`tck-skipped` in `docs/antora.yml` must state the same values — update them in the same PR as a pin change

### Third-party cases from acdc

`./run-acdc-fixtures.sh` runs cases generated from acdc (github.com/nlopes/acdc, Norberto Lopes, MIT OR Apache-2.0) in a Docker image at the commit in `tck-quality-testing/acdc/acdc-pin.txt`. Never commit acdc code or fixtures; always name the origin where these cases or their results appear, and never present them as official TCK results. `tck-quality-testing/acdc/results.tsv` and `docs/modules/ROOT/partials/acdc-results.adoc` are generated and list every case, passing or not; when a change alters any result, regenerate both with `--update` in the same PR. The adapter exits with code 2 (`tck-adapter unsupported: <construct>`) for nodes the official ASG schema does not define. The official-schema cases are generated with acdc's own TCK adapter (`acdc tck`). Files that the cases include are in `tests/include-files/`; `run-cases.mjs` sends the ones a case needs as `additionalFiles`, and for a block request with directives the adapter runs `Preprocessor` before parsing and maps the locations back to the source files.

### Export profiles

Differences in what an export contains belong in `AsgDocumentJsonSerializer`'s `AsgExportProfile`, never in parser conditionals: the parser always builds the same tree. `TCK` (default, used by `tck-adapter`) leaves generated section ids out unless referenced; `FULL` writes them (`TCK_ADAPTER_PROFILE=full`).

## Architecture

Pipeline: Parse (`asciidoc-parser`) → Process (`document-processing`) → Render (`html-renderer`). Every phase operates on the ASG model (`org.markup.poet.asciidoc.asg`), which mirrors the official schema: node axes `name`/`variant`/`form` are fields, so new syntax mostly means parser work, not new node classes.

Parser: `DefaultAsciidocParser` facade (`parse(source): ParseResult`) → `BlockTreeParser`/`AsgInlineParser` (`parser/asg/`) → `AsgDocument` (sealed `Block`/`Inline` hierarchies). `AsgProcessingNodes.kt` adds non-schema extension nodes: the parser core emits comments, includes, conditionals, custom block macros, and tables for the corresponding syntax; the rest (callouts, footnotes, citations, raw pre-rendered output) are injected/consumed by document-processing and extension plugins. The TCK serialization path leaves comments out and refuses the others (no TCK fixture contains these constructs).

## Testing

Tests use kotlin-test and Kotest (property-based, `checkAll` with 100+ iterations). The official TCK harness (`:tck-adapter:officialTck`) is the conformance gate: parser changes must never reduce the official pass count.

## Specifications

Current design documentation lives in `docs/`. (Requirement numbers cited in some tck-quality-testing test comments refer to the project's original spec-driven design documents, which were removed; git history has them if ever needed.) The official ASG schema is in the asciidoc-lang repo (`asg/schema.json`); the synced TCK fixtures under `tck-quality-testing/official-tck/repository/tests/` are the ground truth when prose is ambiguous.
