#!/usr/bin/env python3
"""Writes the documents for scripts/compare-timing.sh as TCK adapter requests.

The text is generated here, so nothing from another project is measured or
stored. It only uses syntax the official ASG schema can express (sections,
paragraphs with inline markup, lists, description lists, delimited blocks,
admonition blocks, links), because both adapters refuse the rest.

Usage: generate-documents.py <output directory>
"""
import json
import os
import sys

WORDS = ("parser document block inline section paragraph list item title text "
         "attribute reference source listing example sidebar quote line column "
         "value marker delimiter content location schema output input").split()


def words(seed, count):
    return " ".join(WORDS[(seed * 7 + i * 3) % len(WORDS)] for i in range(count))


def section(n):
    return f"""== Section {n} about {words(n, 3)}

This is paragraph {n} with *strong {words(n, 2)}*, _emphasis_, `code {n}` and #marked# text.
It continues on a second line with a link to https://example.org/page/{n}[page {n}]
and a third line of plain words: {words(n + 1, 12)}.

=== Lists in section {n}

* First item about {words(n, 4)}
* Second item with *markup* and `code`
** Nested item {n}
** Another nested item
* Third item

. Step one of {n}
. Step two with _emphasis_
. Step three

Term {n}:: Description of {words(n + 2, 6)}.
Other term:: Second description with `code`.

=== Blocks in section {n}

[source,kotlin]
----
fun section{n}(): Int {{
    val value = {n} * 2 // {words(n, 3)}
    return value
}}
----

[NOTE]
====
A note in section {n} about {words(n + 3, 5)}.
====

====
An example block with a paragraph about {words(n + 4, 8)}.

* and a list
* inside it
====

****
A sidebar with {words(n + 5, 10)}.
****

____
A quote of {words(n + 6, 9)}.
____

"""


def document(sections):
    return "= Timing document\n\n" + "".join(section(n) for n in range(1, sections + 1))


def main():
    out = sys.argv[1]
    os.makedirs(out, exist_ok=True)
    one = len(section(1).encode())
    documents = {"0-minimal": "Hello.\n"}
    for label, size in (("1-10kB", 10_000), ("2-100kB", 100_000), ("3-1MB", 1_000_000)):
        documents[label] = document(max(1, size // one))
    for label, contents in documents.items():
        request = {"contents": contents, "path": "/timing/document.adoc", "type": "block"}
        with open(os.path.join(out, label + ".json"), "w") as file:
            json.dump(request, file)
        print(f"{label} {len(contents.encode())}")


if __name__ == "__main__":
    main()
