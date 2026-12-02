package com.rangelreale.multimed

import android.app.Application
import android.content.Context

/** Manual dependency injection: one instance of each service, reached through [appContainer]. */
class AppContainer(@Suppress("unused") private val context: Context)

class MultimedApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}

val Context.appContainer: AppContainer
    get() = (applicationContext as MultimedApp).container
