package com.asif.bubbles

import android.Manifest
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.text.InputType
import android.view.WindowManager
import com.google.android.material.bottomsheet.BottomSheetDialog
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.materialswitch.MaterialSwitch
import rikka.shizuku.Shizuku

class MainActivity : AppCompatActivity() {
    private val refreshers = mutableListOf<() -> Unit>()
    private val permissions =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { refresh() }

    private val binderReceived = Shizuku.OnBinderReceivedListener { refresh() }
    private val binderDead = Shizuku.OnBinderDeadListener { refresh() }
    private val shizukuResult = Shizuku.OnRequestPermissionResultListener { _, _ -> refresh() }

    override fun onStart() {
        super.onStart()
        Shizuku.addBinderReceivedListenerSticky(binderReceived)
        Shizuku.addBinderDeadListener(binderDead)
        Shizuku.addRequestPermissionResultListener(shizukuResult)
    }

    override fun onStop() {
        Shizuku.removeBinderReceivedListener(binderReceived)
        Shizuku.removeBinderDeadListener(binderDead)
        Shizuku.removeRequestPermissionResultListener(shizukuResult)
        super.onStop()
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun color(id: Int) = ContextCompat.getColor(this, id)
    private fun shape(c: Int, r: Int) = GradientDrawable().apply { setColor(c); cornerRadius = dp(r).toFloat() }
    private fun label(t: String, size: Float, c: Int = R.color.text) = TextView(this).apply {
        text = t; textSize = size; setTextColor(color(c))
    }
    private fun micGranted() =
        checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(64), dp(16), dp(24))
        }
        // One UI style: large header up top, controls within thumb reach
        page.addView(label("Bubbles", 40f).apply { typeface = Typeface.DEFAULT_BOLD; gravity = Gravity.CENTER })
        page.addView(label("Say “wake up Bubbles”", 15f, R.color.sub).apply {
            gravity = Gravity.CENTER; setPadding(0, dp(4), 0, dp(56))
        })
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = shape(color(R.color.card), 28)
            setPadding(dp(20), dp(8), dp(20), dp(8))
        }
        page.addView(card)

        row(card, "Display over apps", { Settings.canDrawOverlays(this) }) {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        }
        row(card, "Microphone", ::micGranted) {
            if (micGranted() || shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO)) openAppInfo()
            else askPermissions()
        }
        row(card, "Accessibility service", ::accessibilityOn) {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
        row(card, "Shizuku", ShizukuBridge::hasPermission) {
            if (!ShizukuBridge.hasPermission() && !ShizukuBridge.requestPermission()) {
                val hint = if (shizukuInstalled()) "Open Shizuku and start it first" else "Install Shizuku first"
                Toast.makeText(this, hint, Toast.LENGTH_SHORT).show()
            }
        }

        row(card, "All files access", { Build.VERSION.SDK_INT >= 30 && Environment.isExternalStorageManager() }) {
            if (Build.VERSION.SDK_INT >= 30) startActivity(
                Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName"))
            )
        }
        row(card, "Termux commands", { checkSelfPermission(TermuxBridge.PERMISSION) == PackageManager.PERMISSION_GRANTED }) {
            permissions.launch(arrayOf(TermuxBridge.PERMISSION))
        }
        val vault by lazy { LocalVault(this) }
        row(card, "Gemini key", { vault.apiKey.isNotEmpty() }) {
            sheet("Gemini API key", "API key" to true) { vault.apiKey = it[0] }
        }
        row(card, "Local vault", { vault.hasPasswords() }) {
            sheet("Save password", "App name" to false, "Password" to true) { vault.save(it[0], it[1]) }
        }
        row(card, "Desk gesture model", { DeskStartActivity.hasModel(this) }, false) {}
        button(page, "Battery optimization exemption") {
            startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
        }
        button(page, "Set as digital assistant") { startActivity(Intent(Settings.ACTION_VOICE_INPUT_SETTINGS)) }
        button(page, "Set Gemini API key") {
            sheet("Gemini API key", "API key" to true) { LocalVault(this).apiKey = it[0] }
        }
        button(page, "Add password to vault") {
            sheet("Save password", "App name" to false, "Password" to true) { LocalVault(this).save(it[0], it[1]) }
        }
        button(page, "Type a command") {
            sheet("Command", "e.g. open Chrome" to false) { send(BubblesOverlayService.ACTION_COMMAND, it[0]) }
        }
        button(page, "Wake up listening: start / stop") {
            if (BubblesOverlayService.listening) stopService(Intent(this, BubblesOverlayService::class.java))
            else send(BubblesOverlayService.ACTION_LISTEN)
            page.postDelayed({ refresh() }, 300)
        }
        val state = label("", 14f, R.color.sub).apply { gravity = Gravity.CENTER; setPadding(0, dp(8), 0, 0) }
        button(page, "Push to test glow") { send(BubblesOverlayService.ACTION_TEST) }
        page.addView(state)
        refreshers += { state.text = if (BubblesOverlayService.listening) "Listening" else "Not listening" }

        val scroll = ScrollView(this).apply { addView(page) }
        setContentView(scroll)
        ViewCompat.setOnApplyWindowInsetsListener(scroll) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        if (!micGranted()) askPermissions()
    }

    private fun row(parent: LinearLayout, title: String, isOn: () -> Boolean, enabled: Boolean = true, open: () -> Unit) {
        val row = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; minimumHeight = dp(68) }
        val dot = View(this)
        val toggle = MaterialSwitch(this).apply {
            isEnabled = enabled
            contentDescription = title
            setOnClickListener { open(); refresh() }
        }
        row.addView(dot, LinearLayout.LayoutParams(dp(14), dp(14)))
        row.addView(label(title, 16f).apply { setPadding(dp(14), 0, dp(8), 0) }, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(toggle)
        parent.addView(row)
        refreshers += {
            val on = isOn()
            toggle.isChecked = on
            dot.background = shape(color(if (on) R.color.accent else R.color.off), 5)
        }
    }

    private fun button(parent: LinearLayout, title: String, click: () -> Unit) {
        val b = MaterialButton(this).apply {
            text = title; isAllCaps = false; cornerRadius = dp(28)
            setOnClickListener { click() }
        }
        parent.addView(b, LinearLayout.LayoutParams(-1, dp(60)).apply { topMargin = dp(12) })
    }

    private fun sheet(title: String, vararg fields: Pair<String, Boolean>, save: (List<String>) -> Unit) {
        val dialog = BottomSheetDialog(this)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(24), dp(24), dp(32))
        }
        box.addView(label(title, 22f))
        val inputs = fields.map { (name, secret) ->
            EditText(this).apply {
                hint = name
                inputType = InputType.TYPE_CLASS_TEXT or
                    if (secret) InputType.TYPE_TEXT_VARIATION_PASSWORD else 0
                box.addView(this)
            }
        }
        button(box, "Save / run") {
            val values = inputs.map { it.text.toString().trim() }
            if (values.all { it.isNotEmpty() }) { dialog.dismiss(); save(values) }
        }
        dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        dialog.setContentView(box)
        dialog.setOnDismissListener { box.post { refresh() } }
        dialog.show()
    }

    private fun send(action: String, command: String? = null) {
        if (!Settings.canDrawOverlays(this) || !micGranted()) {
            Toast.makeText(this, "Enable overlay and microphone first", Toast.LENGTH_SHORT).show()
            return
        }
        ContextCompat.startForegroundService(this, Intent(this, BubblesOverlayService::class.java).setAction(action).putExtra(BubblesOverlayService.EXTRA_COMMAND, command))
    }

    private fun askPermissions() {
        val list = mutableListOf(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= 33) list += Manifest.permission.POST_NOTIFICATIONS
        permissions.launch(list.toTypedArray())
    }

    private fun openAppInfo() =
        startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))

    private fun accessibilityOn(): Boolean {
        val me = ComponentName(this, BubblesAccessibilityService::class.java)
        return Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
            ?.split(':')?.any { ComponentName.unflattenFromString(it) == me } == true
    }

    private fun shizukuInstalled() =
        runCatching { packageManager.getPackageInfo("moe.shizuku.privileged.api", 0) }.isSuccess

    private fun refresh() = refreshers.forEach { it() }
    override fun onResume() { super.onResume(); refresh() }
}
