package dev.danzel.paperdroid

import android.app.Application
import android.content.Context
import androidx.annotation.StringRes

class PaperDroidApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        instance = this
        dev.danzel.paperdroid.data.AppLog.init(java.io.File(filesDir, "logs"))
        container = AppContainer(this)
        container.startSync()
        dev.danzel.paperdroid.sync.SyncWorker.schedule(this)
    }

    companion object {
        lateinit var instance: PaperDroidApp
            private set
    }
}

val Context.container: AppContainer get() = (applicationContext as PaperDroidApp).container

/** Localized text outside of Compose (view models, messages); follows the app's current locale. */
fun str(@StringRes id: Int, vararg args: Any): String = PaperDroidApp.instance.getString(id, *args)

/** Localized quantity text outside of Compose. */
fun plural(@androidx.annotation.PluralsRes id: Int, n: Int): String = PaperDroidApp.instance.resources.getQuantityString(id, n, n)
