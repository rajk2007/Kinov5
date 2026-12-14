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
        // V90: when the PREVIOUS crash happened. last_error is rewritten on
        // every crash, so its modification time is that moment. Read before
        // this crash overwrites the file.
        val now = System.currentTimeMillis()
        val previousCrashAt = runCatching { errorFile.lastModified() }.getOrDefault(0L)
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
        // V90: the app "kept reopening from the splash" (Raj). This handler
        // is the ONLY code that reopens the app, and it used to do so for
        // every uncaught exception on EVERY thread. A crash on a background
        // thread (a download, a probe, a plugin's own worker) does not take
        // the screen down, so it is now logged and the app keeps running;
        // the trace is still written to kino_crash.txt by the Kino crash
        // handler before it chains here. A crash on the MAIN thread, or a
        // fatal error such as OutOfMemoryError on any thread, still
        // restarts the app — but never twice within MIN_RESTART_GAP_MS, so
        // a crash that repeats on every start can no longer bounce between
        // the splash and the app: the second one ends the process instead.
        val mainThread = thread === android.os.Looper.getMainLooper().thread
        val fatal = error is Error
        val crashedJustNow = previousCrashAt > 0L && now - previousCrashAt < MIN_RESTART_GAP_MS
        if (!mainThread && !fatal) {
            android.util.Log.e("ExceptionHandler", "Background thread ${thread.name} died; the app keeps running", error)
            return
        }
        if (crashedJustNow) {
            android.util.Log.e("ExceptionHandler", "Crashed again ${now - previousCrashAt}ms after the previous crash; not restarting", error)
            exitProcess(1)
        }
        try {
            onError()
        } catch (_: Exception) {
        }
        exitProcess(1)
    }

    private companion object {
        // two crashes closer together than this are one crash loop
        const val MIN_RESTART_GAP_MS = 30_000L
    }
}

class CloudStreamApp : Application(), SingletonImageLoader.Factory {

    override fun onCreate() {
        super.onCreate()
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
