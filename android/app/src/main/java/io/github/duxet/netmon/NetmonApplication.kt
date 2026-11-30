package io.github.duxet.netmon

import android.app.Application
import io.github.duxet.netmon.notifications.AlertNotifications

class NetmonApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        AlertNotifications.createChannel(this)
    }
}

val android.content.Context.container: AppContainer
    get() = (applicationContext as NetmonApplication).container
