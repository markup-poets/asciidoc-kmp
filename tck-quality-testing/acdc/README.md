# Third-party test cases from acdc

This directory runs test cases generated from **acdc** against this implementation.

| | |
|---|---|
| Source | https://github.com/nlopes/acdc |
| Author | Norberto Lopes and the acdc contributors |
| License | MIT OR Apache-2.0 |
| Commit tested | the full hash in [`acdc-pin.txt`](acdc-pin.txt) |

These cases are **not** part of the official AsciiDoc TCK, and passing or failing them says nothing official about compatibility with the AsciiDoc Language Specification. The conformance gate of this project remains `./run-official-tck.sh`.

## What is used, and how

- **Inputs:** acdc's parser fixtures, `acdc-parser/fixtures/tests/*.adoc`, unchanged.
- **Expected output:** the ASG that acdc itself exports for each input at the pinned commit, in its `draft` compatibility mode (the mode acdc's own TCK adapter uses). This is acdc's reading of the language. Where this implementation and acdc disagree, either may be wrong.
- **Two suites**, by how far acdc's export goes for a fixture:
  - `acdc-upstream-asg`: `acdc tck`, acdc's own adapter for the official TCK. Only what the official ASG schema defines, and in the shape the official TCK compares: generated section ids that nothing refers to and derived caption labels are left out, as acdc itself does to pass the official tests.
  - `acdc-asg-v1`: `acdc parse --format acdc-asg-v1`, acdc's own extension of the ASG for constructs the official schema does not define yet (tables, footnotes and others). Not official.
- **Included files:** some cases include other files of acdc's fixture directory. The image exports that directory without the expected outputs as `tests/include-files/`. The runner follows the include directives of a case and sends those files to the adapter in the request, as `additionalFiles`; the adapter never reads the tests directory. An include that points outside that directory is not resolved.
- **One comparison rule of our own:** neighbouring text nodes are joined on both sides before comparing. The ASG schema does not define how running text is cut into nodes; acdc exports one node per piece of its own tree (`don`, `’`, `t`), this implementation one node per run of text. The same holds for neighbouring `raw` nodes (passthrough content). A case that passes only with that rule is listed as passing with the note "text nodes joined", and the results page gives their number.
- **The `profile` key is not compared.** acdc marks documents in its extended format with `"profile": "urn:acdc:asg:1"`. The key names the format and says nothing about the document, so the cases of that suite are compared without it.
- Fixtures that acdc exports in neither format are not run; their number is reported.

**Nothing of acdc is stored in this repository.** [`Dockerfile`](Dockerfile) fetches acdc at the pinned commit, compiles it and generates the cases inside the image ([`convert-fixtures.sh`](convert-fixtures.sh)); `scripts/sync-acdc-fixtures.sh` copies them to `tests/` here, which is gitignored, together with acdc's `LICENSE` and an `ORIGIN` file naming source, commit and license. Every case is named `acdc: <fixture>`, so reports show where it comes from.

## Results are reported for every case

[`results.tsv`](results.tsv) is generated and committed. It has one line per case: the result when only the structure is compared, the result when source locations are compared too, and a detail (the first place where the ASG differs, or the construct the adapter refused). Results are `pass`, `differ`, `unsupported` or `crashed`. The documentation page [acdc fixture results](https://markup-poets.github.io/asciidoc-kmp/asciidoc-kmp/reference/acdc-fixture-results.html) is generated from the same run.

CI (job `acdc-fixtures`) fails when a fresh run differs from `results.tsv` in any case, better or worse.

## Commands

```bash
./scripts/sync-acdc-fixtures.sh    # needs Docker: build acdc at the pin, generate the cases
./run-acdc-fixtures.sh             # run and compare with results.tsv
./run-acdc-fixtures.sh --update    # rewrite results.tsv and the docs partial; commit both
```

Files: [`run-cases.mjs`](run-cases.mjs) loads the cases with the official TCK harness's loader, calls the adapter and compares with the harness's rules; [`report.mjs`](report.mjs) writes `results.tsv`, the docs partial and the summary.

If cases generated from acdc are ever committed here instead of being generated, acdc's copyright notice and license text must be added next to them.
