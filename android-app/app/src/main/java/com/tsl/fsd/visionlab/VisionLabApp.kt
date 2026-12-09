package com.tsl.fsd.visionlab

import android.app.Application
import com.tsl.fsd.visionlab.logging.AppLogManager

class VisionLabApp : Application() {
    override fun onCreate() {
        super.onCreate()
        AppLogManager.installCrashHandler(this)
        AppLogManager.i("VisionLabApp", "Application 启动完成")
    }
}
