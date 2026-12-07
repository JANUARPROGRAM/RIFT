package com.rift.core

import android.app.Application

/** Titik masuk aplikasi; memegang [AppContainer] selama proses hidup. */
class RiftApplication : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(applicationContext)
    }
}
