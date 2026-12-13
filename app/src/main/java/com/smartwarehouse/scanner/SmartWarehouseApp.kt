package com.smartwarehouse.scanner

import android.app.Application
import com.smartwarehouse.scanner.search.AppAiMonitor
import dagger.hilt.android.HiltAndroidApp

@HiltAndroidApp
class SmartWarehouseApp : Application() {
    override fun onCreate() {
        super.onCreate()
        AppAiMonitor.installCrashHandler(this)
    }
}
