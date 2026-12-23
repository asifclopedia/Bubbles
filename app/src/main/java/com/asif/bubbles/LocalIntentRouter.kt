package com.asif.bubbles

import android.content.Context
import android.content.Intent

/** Runs before any cloud call. Returns true when the command was handled on-device. */
class LocalIntentRouter(
    private val context: Context,
    private val vault: LocalVault,
    private val reply: (message: String, secret: Boolean, speak: Boolean) -> Unit
) {
    private val sensitive = Regex("\\b(pass ?words?|pass ?code|pin|otp|cvv|secret)\\b")

    fun route(command: String): Boolean {
        val text = command.lowercase().trim().trimEnd('.', '!', '?')
        // Anything that sounds sensitive stops here, even if nothing is found
        if (sensitive.containsMatchIn(text)) {
            val found = vault.find(text)
            val aloud = text.startsWith("say ") || text.startsWith("read ")
            if (found == null) reply("No saved password for that", false, true)
            else reply(found, true, aloud)
            return true
        }
        if (text.removePrefix("bubbles ") == "go to sleep") {
            context.startService(Intent(context, BubblesOverlayService::class.java)
                .setAction(BubblesOverlayService.ACTION_STOP))
            return true
        }
        if (text.removePrefix("bubbles ") == "turn on desk") {
            context.startActivity(Intent(context, DeskStartActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return true
        }
        if (text.removePrefix("bubbles ") == "turn off desk") {
            context.stopService(Intent(context, DeskGestureService::class.java))
            return true
        }
        val system = when {
            text.matches(Regex("lock (the |my )?(phone|screen)")) -> "lock"
            text.matches(Regex("(open |show )?(recents|recent apps)")) -> "recents"
            text == "go home" -> "home"
            text == "go back" -> "back"
            else -> null
        }
        if (system != null) {
            if (!system(system)) reply("Turn on the accessibility service", false, true)
            return true
        }
        return text.startsWith("open ") && openApp(context, text.removePrefix("open "))
    }

    companion object {
        const val ACTION_DESK_MODE = "com.asif.bubbles.DESK_MODE"

        fun system(type: String): Boolean {
            val service = BubblesAccessibilityService.instance ?: return false
            return when (type) {
                "lock" -> service.lockScreen()
                "recents" -> service.openRecents()
                "home" -> service.goHome()
                "back" -> service.goBack()
                else -> false
            }
        }

        fun openApp(context: Context, name: String): Boolean {
            val pm = context.packageManager
            val main = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            val app = pm.queryIntentActivities(main, 0)
                .firstOrNull { it.loadLabel(pm).toString().equals(name.trim(), true) } ?: return false
            val intent = pm.getLaunchIntentForPackage(app.activityInfo.packageName) ?: return false
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return true
        }
    }
}
