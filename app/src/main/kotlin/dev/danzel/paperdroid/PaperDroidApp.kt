package dev.danzel.paperdroid

import android.app.Application
import android.content.Context

class PaperDroidApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}

val Context.container: AppContainer get() = (applicationContext as PaperDroidApp).container
