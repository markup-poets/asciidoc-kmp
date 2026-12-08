package org.markup.poet.tck.adapter

import org.markup.poet.asciidoc.asg.serialization.AsgExportProfile
import org.markup.poet.asciidoc.asg.serialization.UnsupportedAsgNodeException
import kotlin.system.exitProcess

/**
 * Official AsciiDoc TCK adapter entry point.
 *
 * The harness spawns one process per test, writes a JSON request to stdin,
 * and parses the entire stdout as the ASG JSON. Therefore stdout must contain
 * nothing but the response; all diagnostics go to stderr.
 *
 * Exit codes: 0 success, 1 failure, 2 the document contains a construct that the
 * official ASG schema does not define (stderr starts with `tck-adapter unsupported: <construct>`).
 */
fun main() {
    try {
        val requestJson = System.`in`.readBytes().decodeToString()
        val emitLocations = System.getenv("TCK_ADAPTER_LOCATIONS") != "false"
        // TCK_ADAPTER_PROFILE=full keeps every generated section id; the default is what the TCK compares.
        val profile = if (System.getenv("TCK_ADAPTER_PROFILE") == "full") AsgExportProfile.FULL else AsgExportProfile.TCK
        print(Adapter(emitLocations, profile).handle(requestJson))
        System.out.flush()
        exitProcess(0)
    } catch (e: UnsupportedAsgNodeException) {
        // Not a failure of the parser: the document uses something the official ASG
        // schema does not define. Exit code 2 and the marker line let test runners
        // tell this apart from a crash.
        System.err.println("tck-adapter unsupported: ${e.construct}")
        System.err.println(e.message)
        exitProcess(2)
    } catch (e: Throwable) {
        System.err.println("tck-adapter failed: ${e.message}")
        e.printStackTrace()
        exitProcess(1)
    }
}
