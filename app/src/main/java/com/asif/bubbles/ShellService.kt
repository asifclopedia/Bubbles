package com.asif.bubbles

import kotlin.system.exitProcess

/** Runs inside a Shizuku process with shell (ADB) identity. */
class ShellService : IShellService.Stub() {
    override fun destroy() { exitProcess(0) }

    /** First line of the result is the exit code, the rest is output. */
    override fun exec(command: Array<out String>): String = try {
        val process = ProcessBuilder(*command).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().use { it.readText() }
        "${process.waitFor()}\n$output"
    } catch (e: Exception) {
        "-1\n${e.message}"
    }
}
