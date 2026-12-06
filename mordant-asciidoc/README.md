# mordant-asciidoc

Renders AsciiDoc in the terminal. Parsing is done by `asciidoc-parser`, output by
[Mordant](https://github.com/ajalt/mordant).

```kotlin
dependencies {
    implementation("org.markup-poet:mordant-asciidoc:<version>")
}
```

```kotlin
val terminal = Terminal()
terminal.println(AsciiDoc(File("README.adoc").readText()))
```

`AsciiDoc` is a Mordant `Widget`, so it can be placed in panels, tables and layouts like any other.

## Try it

```bash
./gradlew -q :mordant-asciidoc-sample:jvmRun --args="$PWD/mordant-asciidoc/sample/demo.adoc"
```

## Styling

Headings, emphasis, code, links, tables and block quotes use the `markdown.*` keys of the
terminal's Mordant theme. AsciiDoc-only parts have their own keys with defaults in
`AsciiDocStyles`: `asciidoc.admonition.note|tip|important|warning|caution`, `asciidoc.mark` and
`asciidoc.block.title`. Set a key in your theme to override it. Plain themes (`Theme.Plain`,
`Theme.PlainAscii`) get no styles.

## Limits

- The document is rendered as written: `include::` directives are not resolved and the content
  of `ifdef::`-style conditionals is always shown.
- It can only show what the parser recognises. Unsupported syntax appears as plain text.
- Images, audio and video are shown as a placeholder line.

## Platforms

JVM (Java 8+), JS, wasmJs, Linux x64 and arm64, Windows x64, macOS arm64, iOS arm64 and
simulator arm64: the targets that both Mordant and `asciidoc-parser` publish.

## License and attribution

Apache License 2.0, like the rest of this repository. This module builds on Mordant
(Copyright AJ Alt, Apache License 2.0) and adapts code from its `mordant-markdown` module; see
[NOTICE](NOTICE). It is not part of, affiliated with, or endorsed by the Mordant project.
