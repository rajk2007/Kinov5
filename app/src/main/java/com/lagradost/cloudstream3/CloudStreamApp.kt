package com.lagradost.cloudstream3

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.os.Build
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentActivity
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import com.lagradost.api.setContext
import com.lagradost.cloudstream3.BuildConfig
import com.lagradost.cloudstream3.mvvm.safe
import com.lagradost.cloudstream3.mvvm.safeAsync
import com.lagradost.cloudstream3.utils.downloader.DirectDownloadManager
import com.lagradost.cloudstream3.plugins.PluginManager
import com.lagradost.cloudstream3.ui.settings.Globals.EMULATOR
import com.lagradost.cloudstream3.ui.settings.Globals.TV
import com.lagradost.cloudstream3.ui.settings.Globals.isLayout
import com.lagradost.cloudstream3.utils.AppContextUtils.openBrowser
import com.lagradost.cloudstream3.utils.AppDebug
import com.lagradost.cloudstream3.utils.Coroutines.runOnMainThread
import com.lagradost.cloudstream3.utils.DataStore.getKey
import com.lagradost.cloudstream3.utils.DataStore.getKeys
import com.lagradost.cloudstream3.utils.DataStore.removeKey
import com.lagradost.cloudstream3.utils.DataStore.removeKeys
import com.lagradost.cloudstream3.utils.DataStore.setKey
import com.lagradost.cloudstream3.utils.ImageLoader.buildImageLoader
import com.rajk2007.kino.debug.KinoLifecycleLog
import kotlinx.coroutines.runBlocking
import java.io.File
import java.io.FileNotFoundException
import java.io.PrintStream
import java.lang.ref.WeakReference
import java.util.Locale
import kotlin.concurrent.thread
import kotlin.system.exitProcess

class ExceptionHandler(
    val errorFile: File,
    val onError: (() -> Unit)
) : Thread.UncaughtExceptionHandler {

    override fun uncaughtException(thread: Thread, error: Throwable) {
        val now = System.currentTimeMillis()
        try {
            val threadId = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
                thread.threadId()
            } else {
                @Suppress("DEPRECATION")
                thread.id
            }

            PrintStream(errorFile).use { ps ->
                ps.println("Currently loading extension: ${PluginManager.currentlyLoading ?: "none"}")
                ps.println("Fatal exception on thread ${thread.name} ($threadId)")
                error.printStackTrace(ps)
            }
        } catch (_: FileNotFoundException) {
        }
        // V92 (Raj: "when I open the app [and] don't touch any poster for 2
        // to 3 seconds then it relaunches KINO from start or splash screen
        // and it keeps happening until I tap any poster in that 2 to 3
        // seconds"): the V90 guard read the previous crash's time from
        // last_error, but MainActivity DELETES that file on every normal
        // startup, so each crash of the loop saw "no previous crash" and
        // restarted — the guard never had a chance. The rapid-restart
        // counter now lives in its own SharedPreferences file and is
        // synchronously committed before the process can exit:
        //   kino_crash_last_at — when the last crash restart happened;
        //   kino_crash_rapid_starts — how many restarts in a row landed
        //     within CRASH_LOOP_GAP_MS of each other.
        // Three rapid restarts in a row means the app cannot stand up: the
        // handler logs, clears the counter and ends the process WITHOUT
        // relaunching — the loop is broken. A start that survives 60
        // seconds clears the counter, so a normal session never builds one
        // up.
        val guardPreferences = CloudStreamApp.context!!.getSharedPreferences(
            CRASH_GUARD_PREFERENCES,
            Context.MODE_PRIVATE
        )
        val lastAt = guardPreferences.getLong(KINO_CRASH_LAST_AT, 0L)
        val rapid = guardPreferences.getInt(KINO_CRASH_RAPID_STARTS, 0)
        val inLoop = lastAt > 0L && now - lastAt < CRASH_LOOP_GAP_MS
        val nextRapid = if (inLoop) rapid + 1 else 1
        val committed = runCatching {
            guardPreferences.edit()
                .putLong(KINO_CRASH_LAST_AT, now)
                .putInt(KINO_CRASH_RAPID_STARTS, nextRapid)
                .commit()
        }.getOrDefault(false)
        val committedLastAt = guardPreferences.getLong(KINO_CRASH_LAST_AT, 0L)
        val committedRapid = guardPreferences.getInt(KINO_CRASH_RAPID_STARTS, 0)
        val loopCount = if (committed) committedRapid else nextRapid
        val guardWriteFailed = !committed || committedLastAt != now || committedRapid != nextRapid
        if (guardWriteFailed) {
            android.util.Log.e("KinoMerge", "KinoCrashHandler: guard commit failed; will stop rather than relaunch")
        }
        val mainThread = thread === android.os.Looper.getMainLooper().thread
        val fatal = error is Error
        if (!mainThread && !fatal) {
            android.util.Log.e("ExceptionHandler", "Background thread ${thread.name} died; the app keeps running", error)
            return
        }
        val stop = guardWriteFailed || loopCount >= 3
        android.util.Log.e("KinoMerge", "KinoCrashHandler: committed rapid=$loopCount -> ${if (stop) "stop" else "relaunch"}")
        if (stop) {
            android.util.Log.e(
                "ExceptionHandler",
                "Crash loop: restart $loopCount within ${CRASH_LOOP_GAP_MS / 1000}s; not relaunching (Raj's 2-3s splash loop)",
                error,
            )
            exitProcess(1)
        }
        try {
            onError()
        } catch (_: Exception) {
        }
        exitProcess(1)
    }

    /** V92: called once an app start has stood up for a minute — a real
     *  session is never a crash loop, so the next crash counts from zero.
     *  Called by MainActivity through CloudStreamApp.exceptionHandler. */
    fun clearRapidRestarts() {
        runCatching {
            CloudStreamApp.Companion.removeKey(KINO_CRASH_LAST_AT)
            CloudStreamApp.Companion.removeKey(KINO_CRASH_RAPID_STARTS)
            CloudStreamApp.context?.getSharedPreferences(
                CRASH_GUARD_PREFERENCES,
                Context.MODE_PRIVATE
            )?.edit()?.clear()?.commit()
        }
    }

    private companion object {
        // V92: the crash-loop counter. Two rapid restarts are tolerated
        // (a flaky link, a one-off provider crash); the third is a loop
        // and gets no relaunch.
        private const val CRASH_LOOP_GAP_MS = 45_000L
        private const val CRASH_GUARD_PREFERENCES = "kino_crash_guard"
        private const val KINO_CRASH_LAST_AT = "kino_crash_last_at"
        private const val KINO_CRASH_RAPID_STARTS = "kino_crash_rapid_starts"
    }
}

class CloudStreamApp : Application(), SingletonImageLoader.Factory {

    override fun onCreate() {
        super.onCreate()
        applicationOnCreateWallMs = System.currentTimeMillis()
        KinoLifecycleLog.log("Application.onCreate", "wallMs=$applicationOnCreateWallMs")
        context = applicationContext // Strong, long-lived reference
        DirectDownloadManager.initialize(this)
        // If we want to initialize Coil as early as possible, maybe when
        // loading an image or GIF in a splash screen activity.
        // buildImageLoader(applicationContext)

        // V67: the crash you cannot see. The old code installed
        // KinoCrashHandler first and ExceptionHandler SECOND — the second
        // install OVERWROTE the first, so kino_crash.txt was never written
        // and every crash silently relaunch-ed the app from the splash with
        // no trace anywhere. Now the order is reversed: ExceptionHandler is
        // created and stored (it keeps writing last_error and holding the
        // relaunch), and KinoCrashHandler wraps it — records the crash to
        // kino_crash.txt and the KinoMerge log, then chains to the stored
        // handler so the splash relaunch behavior is preserved.
        ExceptionHandler(filesDir.resolve("last_error")) {
            val intent = context!!.packageManager.getLaunchIntentForPackage(context!!.packageName)
            startActivity(Intent.makeRestartActivityTask(intent!!.component))
        }.also {
            exceptionHandler = it
            Thread.setDefaultUncaughtExceptionHandler(it)
        }

        KinoCrashHandler(this, chained = exceptionHandler).also {
            Thread.setDefaultUncaughtExceptionHandler(it)
        }

        AppDebug.isDebug = BuildConfig.DEBUG
    }

    override fun attachBaseContext(base: Context?) {
        super.attachBaseContext(base)
        context = base
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader {
        // Coil module will be initialized globally when first loadImage() is invoked.
        return buildImageLoader(applicationContext)
    }

    companion object {
        @Volatile var applicationOnCreateWallMs: Long = 0L
        var exceptionHandler: ExceptionHandler? = null

        /** Use to get Activity from Context. */
        tailrec fun Context.getActivity(): Activity? {
            return when (this) {
                is Activity -> this
                is ContextWrapper -> baseContext.getActivity()
                else -> null
            }
        }

        private var _context: Context? = null
        var context
            get() = _context
            private set(value) {
                _context = value
                value?.let { setContext(WeakReference(it)) }
            }

        fun <T : Any> getKeyClass(path: String, valueType: Class<T>): T? {
            return context?.getKey(path, valueType)
        }

        fun <T : Any> setKeyClass(path: String, value: T) {
            context?.setKey(path, value)
        }

        fun removeKeys(folder: String): Int? {
            return context?.removeKeys(folder)
        }

        fun <T> setKey(path: String, value: T) {
            context?.setKey(path, value)
        }

        fun <T> setKey(folder: String, path: String, value: T) {
            context?.setKey(folder, path, value)
        }

        inline fun <reified T : Any> getKey(path: String, defVal: T?): T? {
            return context?.getKey(path, defVal)
        }

        inline fun <reified T : Any> getKey(path: String): T? {
            return context?.getKey(path)
        }

        inline fun <reified T : Any> getKey(folder: String, path: String): T? {
            return context?.getKey(folder, path)
        }

        inline fun <reified T : Any> getKey(folder: String, path: String, defVal: T?): T? {
            return context?.getKey(folder, path, defVal)
        }

        fun getKeys(folder: String): List<String>? {
            return context?.getKeys(folder)
        }

        fun removeKey(folder: String, path: String) {
            context?.removeKey(folder, path)
        }

        fun removeKey(path: String) {
            context?.removeKey(path)
        }

        /** If fallbackWebView is true and a fragment is supplied then it will open a WebView with the URL if the browser fails. */
        fun openBrowser(url: String, fallbackWebView: Boolean = false, fragment: Fragment? = null) {
            context?.openBrowser(url, fallbackWebView, fragment)
        }

        /** Will fall back to WebView if in TV or emulator layout. */
        fun openBrowser(url: String, activity: FragmentActivity?) {
            openBrowser(
                url,
                isLayout(TV or EMULATOR),
                activity?.supportFragmentManager?.fragments?.lastOrNull()
            )
        }
    }
}
