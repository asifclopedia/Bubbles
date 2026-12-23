package com.asif.bubbles

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.SystemClock
import kotlinx.coroutines.*
import org.json.JSONObject
import java.io.File

class CommandCenter(private val context: Context, private val onIdle: () -> Unit) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val vault by lazy { LocalVault(context) }
    private val pill = PillOverlay(context) { if (!busy) onIdle() }
    private var job: Job? = null
    private val speaker = VoiceSpeaker(context)
    private val history = mutableListOf<Pair<String, String>>()
    private var followUpUntil = 0L
    private val screenWords = Regex("(?i)on (my |the )?screen|this (error|page|screen)|explain this")

    fun bargeIn(heard: String) {
        if (heard.isNotBlank() && speaker.speaking && !speaker.isEcho(heard)) speaker.stop()
    }
    val busy: Boolean get() = job?.isActive == true || pill.showing

    private fun say(message: String, secret: Boolean = false, speak: Boolean = true) {
        pill.show(message, secret)
        followUpUntil = SystemClock.uptimeMillis() + 20_000
        if (speak) speaker.speak(message)
    }

    /** Returns true if the speech contained a command. */
    fun hear(speech: String, awake: Boolean): Boolean {
        val text = speech.trim()
        val lower = text.lowercase()
        val named = lower.startsWith("bubble") || "wake up bubble" in lower || "wakeup bubble" in lower
        val followUp = SystemClock.uptimeMillis() < followUpUntil
        if (job?.isActive == true || pill.confirming || "go to sleep" in lower ||
            speaker.isEcho(text) || (!named && !awake && !followUp)) return false
        val command = if (named) text.replaceFirst(Regex("(?i)^.*?bubbles?[,. ]*"), "") else text
        if (command.isBlank() || command.lowercase() in setOf("wake up", "wake up bubbles")) return false
        handle(command)
        return true
    }

    fun handle(command: String) {
        if (job?.isActive == true) return
        speaker.stop()
        if (LocalIntentRouter(context, vault, ::say).route(command)) {
            if (!busy) onIdle()
            return
        }
        val key = vault.apiKey
        if (key.isEmpty()) return say("Add your Gemini API key in Bubbles")
        job = scope.launch {
            try {
                pill.remove() // keep our own pill out of the screenshot
                val image = if (screenWords.containsMatchIn(command)) {
                    ScreenCaptureHelper.capture(context) ?: return@launch say("Screen capture cancelled")
                } else null
                val reply = GeminiBrain.ask(key, command, image, history.toList())
                if (reply.tool == null) {
                    history.add(command to reply.text.ifBlank { "No answer" })
                    if (history.size > 3) history.removeAt(0)
                    say(reply.text.ifBlank { "No answer" })
                }
                else execute(reply.tool, reply.args)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                say(e.message ?: "Request failed")
            }
        }
    }

    private fun execute(tool: String, args: JSONObject) {
        fun arg(name: String) = args.optString(name)
        when (tool) {
            "insert_code_at_cursor" ->
                if (BubblesAccessibilityService.instance?.insertTextAtCursor(arg("code")) != true) say("Could not insert the code")
            "open_app" -> if (!LocalIntentRouter.openApp(context, arg("name"))) say("App not found")
            "system_action" -> if (!LocalIntentRouter.system(arg("type"))) say("Action unavailable")
            "send_message" -> pill.show("Draft message to ${arg("recipient")}?\n${arg("body")}") {
                draft(arg("recipient"), arg("body"))
            }
            "run_termux_script" -> pill.show("Run in Termux?\n${arg("path")} ${arg("args")}") {
                TermuxBridge.run(context, arg("path"), arg("args")) { say(it) }
            }
            "manage_file" -> file(arg("action"), arg("path"), arg("content"))
            else -> say("Unknown action")
        }
    }

    private fun draft(recipient: String, body: String) {
        val intent = if (recipient.matches(Regex("[+0-9 -]{5,}"))) {
            Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:$recipient")).putExtra("sms_body", body)
        } else {
            Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, body), "Send to $recipient")
        }
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private fun file(action: String, path: String, content: String) {
        if (Build.VERSION.SDK_INT >= 30 && !Environment.isExternalStorageManager()) return say("Allow all files access first")
        try {
            val root = Environment.getExternalStorageDirectory().canonicalFile
            val file = (if (path.startsWith("/")) File(path) else File(root, path)).canonicalFile
            if (!file.path.startsWith(root.path + "/")) return say("Path is outside shared storage")
            val write = { file.parentFile?.mkdirs(); file.writeText(content); say("Saved ${file.name}") }
            fun guarded(block: () -> Unit) = try { block() } catch (e: Exception) { say("File action failed") }
            when (action) {
                "read" -> say(file.bufferedReader().use { r -> CharArray(400).let { String(it, 0, maxOf(r.read(it), 0)) } }, speak = false)
                "write" -> if (file.exists()) pill.show("Overwrite ${file.path}?") { guarded(write) } else write()
                "delete" -> if (!file.isFile) say("File not found")
                    else pill.show("Delete ${file.path}?") { guarded { say(if (file.delete()) "Deleted" else "Delete failed") } }
                else -> say("Unknown file action")
            }
        } catch (e: Exception) {
            say("File action failed")
        }
    }

    fun destroy() {
        scope.cancel()
        pill.remove()
        speaker.shutdown()
    }
}
