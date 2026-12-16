package com.lanbox.fileshare

import android.app.Application
import com.lanbox.fileshare.data.ServerStore
import com.lanbox.fileshare.net.Transfers

class App : Application() {

    lateinit var store: ServerStore
        private set

    override fun onCreate() {
        super.onCreate()
        instance = this
        store = ServerStore(this)
        Transfers.init(this)
    }

    companion object {
        lateinit var instance: App
            private set
    }
}
