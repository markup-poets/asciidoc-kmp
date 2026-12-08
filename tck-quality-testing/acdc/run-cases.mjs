#!/usr/bin/env node
// Runs test cases in the official AsciiDoc TCK layout against a TCK adapter and
// records the result of EVERY case, not only a pass/fail total.
//
// The cases are loaded with the official harness's own loader and compared with its
// own defaults handling (test-loader.js, input.js, test-framework.js), so a case is
// judged exactly as `asciidoc-tck cli` would judge it. What this runner adds is the
// per-case record, the distinction between three kinds of "not passing" (below), and
// one comparison rule of its own: neighbouring text nodes are joined on both sides
// before comparing (see joinAdjacentText). A case that passes only with that rule
// is recorded as passing with the detail "text nodes joined". The `profile` key that
// marks acdc's extended format is not compared.
//
//   differ       the adapter answered, the ASG is not the expected one
//   unsupported  the adapter refused: the document uses a construct the official ASG
//                schema does not define (adapter exit code 2)
//   crashed      the adapter failed in any other way
//
// Usage:
//   node run-cases.mjs --harness <asciidoc-tck checkout> --tests <dir> \
//        --adapter-command "<cmd>" --results <file.tsv> [--concurrency N] [--details <file.json>]

import { exec } from 'node:child_process'
import { isDeepStrictEqual, parseArgs } from 'node:util'
import fs from 'node:fs'
import os from 'node:os'
import ospath from 'node:path'
import { pathToFileURL } from 'node:url'

const { values: args } = parseArgs({
  options: {
    harness: { type: 'string' },
    tests: { type: 'string' },
    'adapter-command': { type: 'string' },
    results: { type: 'string' },
    details: { type: 'string' },
    concurrency: { type: 'string' },
  },
})
for (const required of ['harness', 'tests', 'adapter-command', 'results']) {
  if (!args[required]) {
    console.error(`Missing --${required}`)
    process.exit(64)
  }
}

const harnessLib = (name) => pathToFileURL(ospath.resolve(args.harness, 'harness/lib', name)).href
const { default: loadTests, resolveTestSuites } = await import(harnessLib('test-loader.js'))
const { createInput } = await import(harnessLib('input.js'))
const { populateASGDefaults } = await import(harnessLib('test-framework.js'))

const testsDir = ospath.resolve(args.tests)
const suites = resolveTestSuites(await loadTests(testsDir), testsDir)

const cases = []
const collect = (type, entries) => {
  for (const entry of entries) {
    if (entry.type === 'dir') collect(type, entry.entries)
    else if (entry.condition !== 'skip') cases.push({ type, name: entry.name, data: entry.data })
  }
}
for (const { type, entries } of suites) collect(type, entries)
// A case is identified by its suite directory and file name, e.g. acdc-upstream-asg/basic-header
const caseId = ({ data }) => `${data.context.split('/').pop()}/${data.basename}`
cases.sort((a, b) => caseId(a).localeCompare(caseId(b)))

function callAdapter(input) {
  return new Promise((resolve) => {
    const child = exec(args['adapter-command'], { maxBuffer: 64 * 1024 * 1024 }, (error, stdout, stderr) => {
      resolve({ code: error ? (error.code ?? 1) : 0, stdout, stderr })
    })
    child.stdin.on('error', () => undefined).end(JSON.stringify(input))
  })
}

// Path of the first place where two JSON values differ, e.g. blocks[2].inlines[0].name
function firstDifference(actual, expected, path = '') {
  if (isDeepStrictEqual(actual, expected)) return undefined
  const bothObjects = actual && expected && typeof actual === 'object' && typeof expected === 'object'
  if (!bothObjects || Array.isArray(actual) !== Array.isArray(expected)) return path || '(root)'
  if (Array.isArray(actual)) {
    for (let i = 0; i < Math.max(actual.length, expected.length); i++) {
      if (i >= actual.length || i >= expected.length) return `${path}[${i}]`
      const found = firstDifference(actual[i], expected[i], `${path}[${i}]`)
      if (found) return found
    }
    return path || '(root)'
  }
  for (const key of [...new Set([...Object.keys(expected), ...Object.keys(actual)])]) {
    const child = path ? `${path}.${key}` : key
    if (!(key in actual) || !(key in expected)) return child
    const found = firstDifference(actual[key], expected[key], child)
    if (found) return found
  }
  return path || '(root)'
}

// Joins neighbouring text nodes into one, on a copy. How a parser cuts running text
// into text nodes is not defined by the ASG schema: acdc exports one node per piece
// of its own tree ("don", "’", "t"), this implementation one node per run of text.
// The joined node spans from the start of the first piece to the end of the last.
function joinAdjacentText(value) {
  if (Array.isArray(value)) {
    const joined = []
    for (const item of value.map(joinAdjacentText)) {
      const previous = joined.at(-1)
      // `raw` nodes (passthrough content) are joined the same way, with each other only.
      const isText = (node) => node && typeof node === 'object' && (node.name === 'text' || node.name === 'raw') && node.type === 'string'
      if (isText(item) && isText(previous) && item.name === previous.name) {
        previous.value += item.value
        if (previous.location && item.location) previous.location = [previous.location[0], item.location[1]]
      } else {
        joined.push(item)
      }
    }
    return joined
  }
  if (value && typeof value === 'object') {
    return Object.fromEntries(Object.entries(value).map(([key, child]) => [key, joinAdjacentText(child)]))
  }
  return value
}

// The files a case includes, as the `additionalFiles` of the request (the way the official
// harness hands files to an adapter, which never sees the tests directory). They are read
// from <tests>/include-files, a copy of the directory the case inputs come from, and found
// by following the include directives, also inside included files.
const includeFilesDir = ospath.join(testsDir, 'include-files')
function additionalFilesFor(contents) {
  const files = new Map()
  const visit = (text, dir) => {
    for (const [, target] of text.matchAll(/^include::([^\[\s]+)\[/gm)) {
      const path = ospath.posix.normalize(ospath.posix.join(dir, target))
      if (path.startsWith('..') || ospath.posix.isAbsolute(path) || files.has(path)) continue
      const file = ospath.join(includeFilesDir, path)
      if (!fs.existsSync(file) || !fs.statSync(file).isFile()) continue
      const included = fs.readFileSync(file, 'utf8')
      files.set(path, included)
      visit(included, ospath.posix.dirname(path))
    }
  }
  visit(contents, '.')
  return [...files].map(([path, fileContents]) => ({ path, contents: fileContents }))
}

const oneLine = (text) => text.replace(/\s+/g, ' ').trim().slice(0, 200)

async function runCase({ type, data }) {
  const input = createInput(type, data)
  const additionalFiles = additionalFilesFor(data.input)
  if (additionalFiles.length) input.additionalFiles = additionalFiles
  const { code, stdout, stderr } = await callAdapter(input)
  if (code === 2) {
    const construct = /^tck-adapter unsupported: (.*)$/m.exec(stderr)?.[1] ?? 'unknown'
    return { status: 'unsupported', detail: construct }
  }
  if (code !== 0) {
    return { status: 'crashed', detail: oneLine(stderr.split('\n').find((line) => line.trim()) ?? `exit code ${code}`) }
  }
  let actual
  try {
    actual = JSON.parse(stdout)
  } catch {
    return { status: 'crashed', detail: 'output is not JSON' }
  }
  // Same rule as the official harness: compare locations only if the adapter sends them.
  let expected
  if (type === 'inline') {
    expected = !actual.length || 'location' in actual[0] ? data.expected : data.expectedWithoutLocations
  } else {
    expected = populateASGDefaults(structuredClone('location' in actual ? data.expected : data.expectedWithoutLocations))
    actual = populateASGDefaults(actual)
    // `profile` only names acdc's extended format ("urn:acdc:asg:1"); it says nothing about the document.
    if (!('profile' in actual)) delete expected.profile
  }
  const difference = firstDifference(joinAdjacentText(actual), joinAdjacentText(expected))
  if (difference) return { status: 'differ', detail: `first difference at ${difference}` }
  // Passing only because neighbouring text nodes were joined is said so, case by case.
  return { status: 'pass', detail: isDeepStrictEqual(actual, expected) ? '' : 'text nodes joined' }
}

const concurrency = Number(args.concurrency) || Math.max(1, Math.min(8, os.availableParallelism()))
const results = new Array(cases.length)
let next = 0
await Promise.all(
  Array.from({ length: concurrency }, async () => {
    while (next < cases.length) {
      const index = next++
      let outcome
      try {
        outcome = await runCase(cases[index])
      } catch (error) {
        // The official defaults handling throws on ASG it does not expect (e.g. a list without items).
        outcome = { status: 'differ', detail: oneLine(`not comparable: ${error.message}`) }
      }
      results[index] = { case: caseId(cases[index]), name: cases[index].name, ...outcome }
    }
  }),
)

const counts = { pass: 0, differ: 0, unsupported: 0, crashed: 0 }
for (const result of results) counts[result.status]++

fs.writeFileSync(
  args.results,
  results.map((r) => [r.case, r.status, r.detail].join('\t')).join('\n') + '\n',
)
if (args.details) fs.writeFileSync(args.details, JSON.stringify({ total: results.length, counts, results }, null, 2) + '\n')

console.log(
  `${results.length} cases: ${counts.pass} pass, ${counts.differ} differ, ` +
    `${counts.unsupported} unsupported, ${counts.crashed} crashed`,
)
