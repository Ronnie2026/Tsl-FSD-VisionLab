package com.tsl.fsd.visionlab

import com.tsl.fsd.visionlab.logging.AppLogManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class AppLogManagerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun runtimeAndCrashLogsPersistTailAndClearCorrectly() {
        val logDir = tempFolder.newFolder("logs")
        AppLogManager.initForDir(logDir)

        AppLogManager.i("OrbFeatureEngine", "OpenCV 4.9 initialized: true")
        AppLogManager.e("CommandDispatcher", "WebSocket fail", IllegalStateException("timeout"))

        val runtimeFiles = AppLogManager.listLogFiles()
        assertEquals(1, runtimeFiles.size)
        assertEquals("app_runtime.log", runtimeFiles.first().name)
        assertFalse(AppLogManager.hasCrashLogs())

        val runtimeText = AppLogManager.readTail(runtimeFiles.first(), maxLines = 50)
        assertTrue(runtimeText.contains("OpenCV 4.9 initialized: true"))
        assertTrue(runtimeText.contains("IllegalStateException: timeout"))

        val crashFile = AppLogManager.recordUncaughtException(
            Thread.currentThread(),
            RuntimeException("boom_test_crash")
        )
        assertNotNull(crashFile)
        assertTrue(crashFile!!.name.startsWith("crash_"))
        assertTrue(AppLogManager.hasCrashLogs())
        assertEquals(1, AppLogManager.crashLogCount())

        val crashText = AppLogManager.readTail(crashFile, maxLines = 200)
        assertTrue(crashText.contains("RuntimeException: boom_test_crash"))
        assertTrue(crashText.contains("Recent Runtime Log"))
        assertTrue(crashText.contains("OpenCV 4.9 initialized: true"))

        AppLogManager.clearAllLogs()
        assertFalse(AppLogManager.hasCrashLogs())
        val afterClear = AppLogManager.listLogFiles()
        assertEquals(1, afterClear.size)
        assertEquals("app_runtime.log", afterClear.first().name)
        assertTrue(AppLogManager.readTail(afterClear.first(), 10).contains("已清空历史运行与崩溃日志"))
    }
}
