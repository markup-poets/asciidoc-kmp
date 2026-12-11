package org.markup.poet.tck.adapter

import java.io.File

/**
 * Times [Adapter.handle] inside one running JVM, for `scripts/compare-timing.sh`:
 * the adapter as a command pays JVM start-up and cold code on every call, which
 * says little about the parser used as a library.
 *
 * Arguments: warm-up runs, timed runs, then request files. Prints one line per
 * file: `<file name> <median milliseconds>`.
 */
fun main(args: Array<String>) {
    val warmUp = args[0].toInt()
    val runs = args[1].toInt()
    val adapter = Adapter(emitLocations = true)
    for (path in args.drop(2)) {
        val request = File(path).readText()
        var sink = 0
        repeat(warmUp) { sink += adapter.handle(request).length }
        val millis = (1..runs).map {
            val start = System.nanoTime()
            sink += adapter.handle(request).length
            (System.nanoTime() - start) / 1_000_000.0
        }.sorted()
        check(sink > 0)
        println("${File(path).name} ${millis[millis.size / 2]}")
    }
}
