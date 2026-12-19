package io.couchwire.app

import android.app.Application
import io.couchwire.app.model.AppModel

/** Holds the one AppModel (the store, the TV, what's playing) for every screen, as the iPhone app does. */
class CouchwireApplication : Application() {
    lateinit var model: AppModel
        private set

    override fun onCreate() {
        super.onCreate()
        model = AppModel(this)
    }
}
