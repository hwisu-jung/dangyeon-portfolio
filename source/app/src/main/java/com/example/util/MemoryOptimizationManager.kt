package com.example.util

import android.app.ActivityManager
import android.content.Context
import android.util.Log

object MemoryOptimizationManager {
    private const val TAG = "MemoryOptimization"
    // Minimum memory required to safely load models (e.g., 1.5GB)
    private const val MIN_REQUIRED_MEMORY_MB = 1536L

    fun checkAndOptimizeMemory(context: Context) {
        val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memoryInfo = ActivityManager.MemoryInfo()
        activityManager.getMemoryInfo(memoryInfo)

        val availableMemMB = memoryInfo.availMem / (1024 * 1024)
        val totalMemMB = memoryInfo.totalMem / (1024 * 1024)
        val isLowMemory = memoryInfo.lowMemory

        Log.d(TAG, "Current Memory: Available = ${availableMemMB}MB / Total = ${totalMemMB}MB (LowMemory flag: $isLowMemory)")

        if (availableMemMB < MIN_REQUIRED_MEMORY_MB || isLowMemory) {
            Log.w(TAG, "Memory is low! Attempting to free up resources before AI task.")
            
            // 1. Force Garbage Collection
            System.gc()
            System.runFinalization()

            // 2. Clear App Cache Directory (Temporary files)
            try {
                val cacheDir = context.cacheDir
                if (cacheDir != null && cacheDir.isDirectory) {
                    val deleted = deleteDir(cacheDir)
                    Log.d(TAG, "Cleared cache directory. Success: $deleted")
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to clear cache", e)
            }
            
            // Re-check memory after optimization
            activityManager.getMemoryInfo(memoryInfo)
            val newAvailableMemMB = memoryInfo.availMem / (1024 * 1024)
            Log.d(TAG, "Memory after optimization: Available = ${newAvailableMemMB}MB")
        } else {
            Log.d(TAG, "Memory is sufficient for AI operations.")
        }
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
