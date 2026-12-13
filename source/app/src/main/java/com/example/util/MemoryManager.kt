package com.example.util

import android.app.ActivityManager
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.res.Configuration
import android.util.Log
import coil.imageLoader

class MemoryManager(private val context: Context) : ComponentCallbacks2 {

    companion object {
        private const val TAG = "MemoryManager"
        private const val MIN_REQUIRED_MEMORY_MB = 1536L
        
        @Volatile
        private var instance: MemoryManager? = null

        fun init(context: Context) {
            if (instance == null) {
                synchronized(this) {
                    if (instance == null) {
                        val appContext = context.applicationContext
                        instance = MemoryManager(appContext)
                        appContext.registerComponentCallbacks(instance)
                        Log.d(TAG, "MemoryManager initialized and ComponentCallbacks2 registered.")
                    }
                }
            }
        }

        fun getInstance(): MemoryManager? = instance

        fun checkAndOptimizeMemoryBeforeAI() {
            instance?.optimizeMemoryIfLow()
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        // No-op
    }

    override fun onLowMemory() {
        Log.w(TAG, "onLowMemory triggered! System memory is critically low.")
        clearCaches()
    }

    override fun onTrimMemory(level: Int) {
        Log.w(TAG, "onTrimMemory triggered with level: $level")
        when (level) {
            ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL,
            ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW,
            ComponentCallbacks2.TRIM_MEMORY_BACKGROUND,
            ComponentCallbacks2.TRIM_MEMORY_MODERATE,
            ComponentCallbacks2.TRIM_MEMORY_COMPLETE -> {
                clearCaches()
            }
        }
    }

    private fun optimizeMemoryIfLow() {
        val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memoryInfo = ActivityManager.MemoryInfo()
        activityManager.getMemoryInfo(memoryInfo)

        val availableMemMB = memoryInfo.availMem / (1024 * 1024)
        val totalMemMB = memoryInfo.totalMem / (1024 * 1024)
        val isLowMemory = memoryInfo.lowMemory

        Log.d(TAG, "Current Memory Check: Available = ${availableMemMB}MB / Total = ${totalMemMB}MB (LowMemory flag: $isLowMemory)")

        if (availableMemMB < MIN_REQUIRED_MEMORY_MB || isLowMemory) {
            Log.w(TAG, "Memory is low before AI operation! Attempting to free up resources.")
            clearCaches()
            
            // Force Garbage Collection as a last resort
            System.gc()
            System.runFinalization()
        } else {
            Log.d(TAG, "Memory is sufficient for AI operations.")
        }
    }

    private fun clearCaches() {
        Log.d(TAG, "Clearing image and animation caches to free memory...")
        
        // 1. Clear Coil Image Cache
        try {
            context.imageLoader.memoryCache?.clear()
            Log.d(TAG, "Coil memory cache cleared.")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to clear Coil cache", e)
        }

        // 2. Clear App Cache Directory (Temporary files, if safe)
        try {
            val cacheDir = context.cacheDir
            if (cacheDir != null && cacheDir.isDirectory) {
                val deleted = deleteDirContents(cacheDir)
                Log.d(TAG, "Cleared application cache directory. Success: $deleted")
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to clear app cache directory", e)
        }
    }

    private fun deleteDirContents(dir: java.io.File?): Boolean {
        var success = true
        if (dir != null && dir.isDirectory) {
            val children = dir.list()
            if (children != null) {
                for (child in children) {
                    val childFile = java.io.File(dir, child)
                    success = success && deleteDir(childFile)
                }
            }
        }
        return success
    }

    private fun deleteDir(dir: java.io.File?): Boolean {
        if (dir != null && dir.isDirectory) {
            val children = dir.list()
            if (children != null) {
                for (child in children) {
                    val success = deleteDir(java.io.File(dir, child))
                    if (!success) {
                        return false
                    }
                }
            }
        }
        return dir?.delete() ?: false
    }
}
