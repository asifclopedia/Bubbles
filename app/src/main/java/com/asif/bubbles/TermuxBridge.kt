package com.asif.bubbles

import android.app.PendingIntent
import android.content.*
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat

object TermuxBridge {
    const val PERMISSION = "com.termux.permission.RUN_COMMAND"
    private const val HOME = "/data/data/com.termux/files/home"

    fun run(context: Context, path: String, args: String, report: (String) -> Unit) {
        val app = context.applicationContext
        val script = if (path.startsWith("/")) path else "$HOME/${path.removePrefix("~/")}"
        val words = listOf(script) + args.split(" ").filter { it.isNotBlank() }
        val command = "bash " + words.joinToString(" ") { "'" + it.replace("'", "'\\''") + "'" }

        fun fallback(reason: String) {
            app.getSystemService(ClipboardManager::class.java)
                .setPrimaryClip(ClipData.newPlainText("command", command))
            app.packageManager.getLaunchIntentForPackage("com.termux")
                ?.let { app.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            report("$reason. Command copied: paste it in Termux.")
        }

        if (app.checkSelfPermission(PERMISSION) != PackageManager.PERMISSION_GRANTED) {
            return fallback("Termux permission missing")
        }
        val action = "com.asif.bubbles.TERMUX_${System.nanoTime()}"
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) {
                app.unregisterReceiver(this)
                val result = intent.getBundleExtra("result")
                if (result?.getInt("err", -1) != -1) fallback(result?.getString("errmsg") ?: "Termux refused")
                else report("Script finished, exit ${result?.getInt("exitCode")}")
            }
        }
        ContextCompat.registerReceiver(app, receiver, IntentFilter(action), ContextCompat.RECEIVER_NOT_EXPORTED)
        val mutable = if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
        val pending = PendingIntent.getBroadcast(
            app, 0, Intent(action).setPackage(app.packageName), PendingIntent.FLAG_ONE_SHOT or mutable
        )
        val intent = Intent("com.termux.RUN_COMMAND")
            .setClassName("com.termux", "com.termux.app.RunCommandService")
            .putExtra("com.termux.RUN_COMMAND_PATH", "/data/data/com.termux/files/usr/bin/bash")
            .putExtra("com.termux.RUN_COMMAND_ARGUMENTS", words.toTypedArray())
            .putExtra("com.termux.RUN_COMMAND_BACKGROUND", true)
            .putExtra("com.termux.RUN_COMMAND_PENDING_INTENT", pending)
        try {
            ContextCompat.startForegroundService(app, intent)
        } catch (e: Exception) {
            app.unregisterReceiver(receiver)
            fallback("Could not start Termux")
        }
    }
}
