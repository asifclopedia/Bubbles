package com.asif.bubbles

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import rikka.shizuku.Shizuku

object ShizukuBridge {
    const val REQUEST_CODE = 42
    private var shell: IShellService? = null
    private var pending: CompletableDeferred<IShellService>? = null

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder) {
            val service = IShellService.Stub.asInterface(binder)
            shell = service
            pending?.complete(service)
            pending = null
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            shell = null
        }
    }

    fun isRunning() = Shizuku.pingBinder()

    fun hasPermission() = isRunning() && !Shizuku.isPreV11() &&
        Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED

    /** Returns false if Shizuku is not running or too old to ask. */
    fun requestPermission(): Boolean {
        if (!isRunning() || Shizuku.isPreV11()) return false
        Shizuku.requestPermission(REQUEST_CODE)
        return true
    }

    private suspend fun service(context: Context): IShellService = withContext(Dispatchers.Main) {
        check(hasPermission()) { "Shizuku is not running or not authorised" }
        shell?.takeIf { it.asBinder().pingBinder() } ?: run {
            val wait = pending ?: CompletableDeferred<IShellService>().also {
                pending = it
                val args = Shizuku.UserServiceArgs(
                    ComponentName(context.packageName, ShellService::class.java.name)
                ).daemon(false).processNameSuffix("shell").version(1)
                Shizuku.bindUserService(args, connection)
            }
            try {
                withTimeout(8000) { wait.await() }
            } catch (e: Exception) {
                pending = null
                throw e
            }
        }
    }

    private suspend fun shellRun(context: Context, vararg command: String): Result<String> = runCatching {
        val service = service(context.applicationContext)
        val reply = withContext(Dispatchers.IO) { service.exec(command) }
        val code = reply.substringBefore('\n')
        val output = reply.substringAfter('\n')
        check(code == "0" && !output.startsWith("Error")) { "Exit $code: $output" }
        output
    }

    suspend fun launchApp(context: Context, packageName: String): Result<String> {
        val component = context.packageManager.getLaunchIntentForPackage(packageName)?.component
            ?: return Result.failure(IllegalArgumentException("No launcher activity: $packageName"))
        return shellRun(context, "am", "start", "-n", component.flattenToString())
    }

    suspend fun tap(context: Context, x: Int, y: Int) =
        shellRun(context, "input", "tap", "$x", "$y")

    suspend fun swipe(context: Context, x1: Int, y1: Int, x2: Int, y2: Int, millis: Int = 300) =
        shellRun(context, "input", "swipe", "$x1", "$y1", "$x2", "$y2", "$millis")

    suspend fun keyDelete(context: Context) = shellRun(context, "input", "keyevent", "67")

    /** Success value is the saved file path. */
    suspend fun screenshot(context: Context): Result<String> {
        val path = "/sdcard/Pictures/bubbles_${System.currentTimeMillis()}.png"
        return shellRun(context, "screencap", "-p", path).map { path }
    }
}
