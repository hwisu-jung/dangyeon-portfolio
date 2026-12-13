package com.example.data.ai

import android.content.Context
import android.os.Environment
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import kotlinx.coroutines.launch
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

object GemmaModelManager {
    private const val TAG = "GemmaModelManager"
    
    const val MODEL_URL = "https://github.com/hwisu-jung/gemma3-270m-it-weights/releases/download/v1.0/gemma3-270m-it-q8.litertlm"
    
    
    const val MODEL_FILE_NAME = "gemma3-270m-it-q8.litertlm"
    
    
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _downloadProgress = MutableStateFlow<Float?>(null)
    val downloadProgress: StateFlow<Float?> = _downloadProgress.asStateFlow()
    
    private val _downloadedBytes = MutableStateFlow<Long?>(null)
    val downloadedBytes: StateFlow<Long?> = _downloadedBytes.asStateFlow()
    private val _totalBytes = MutableStateFlow<Long?>(null)
    val totalBytes: StateFlow<Long?> = _totalBytes.asStateFlow()
    
    
    

    private val _isModelReady = MutableStateFlow(false)
    val isModelReady: StateFlow<Boolean> = _isModelReady.asStateFlow()

    data class DeviceSpecs(
        val totalRamGb: Double,
        val availableStorageGb: Double,
        val totalStorageGb: Double,
        val appStorageGb: Double,
        val recommendedModel: String
    )

    private fun getFolderSize(file: File?): Long {
        if (file == null || !file.exists()) return 0
        if (!file.isDirectory) return file.length()
        var size: Long = 0
        val files = file.listFiles()
        if (files != null) {
            for (f in files) {
                size += getFolderSize(f)
            }
        }
        return size
    }

    fun getDeviceSpecs(context: Context): DeviceSpecs {
        val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager
        val memoryInfo = android.app.ActivityManager.MemoryInfo()
        activityManager.getMemoryInfo(memoryInfo)
        val totalRamGb = memoryInfo.totalMem.toDouble() / (1024 * 1024 * 1024)

        var availableStorageGb = 0.0
        var totalStorageGb = 0.0
        var appStorageGb = 0.0

        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            try {
                val storageStatsManager = context.getSystemService(Context.STORAGE_STATS_SERVICE) as android.app.usage.StorageStatsManager
                val uuid = android.os.storage.StorageManager.UUID_DEFAULT
                totalStorageGb = storageStatsManager.getTotalBytes(uuid).toDouble() / (1024 * 1024 * 1024)
                availableStorageGb = storageStatsManager.getFreeBytes(uuid).toDouble() / (1024 * 1024 * 1024)
                
                val appStats = storageStatsManager.queryStatsForUid(uuid, android.os.Process.myUid())
                appStorageGb = (appStats.appBytes + appStats.dataBytes + appStats.cacheBytes).toDouble() / (1024 * 1024 * 1024)
            } catch (e: Exception) {
                val stat = android.os.StatFs(Environment.getDataDirectory().path)
                availableStorageGb = stat.availableBlocksLong * stat.blockSizeLong.toDouble() / (1024 * 1024 * 1024)
                totalStorageGb = stat.blockCountLong * stat.blockSizeLong.toDouble() / (1024 * 1024 * 1024)
                appStorageGb = getFolderSize(context.filesDir.parentFile).toDouble() / (1024 * 1024 * 1024)
            }
        } else {
            val stat = android.os.StatFs(Environment.getDataDirectory().path)
            availableStorageGb = stat.availableBlocksLong * stat.blockSizeLong.toDouble() / (1024 * 1024 * 1024)
            totalStorageGb = stat.blockCountLong * stat.blockSizeLong.toDouble() / (1024 * 1024 * 1024)
            appStorageGb = getFolderSize(context.filesDir.parentFile).toDouble() / (1024 * 1024 * 1024)
        }

        // Recommend 4-bit for devices with < 6GB RAM or < 4GB available storage
        val recommendedModel = "4bit"

        return DeviceSpecs(totalRamGb, availableStorageGb, totalStorageGb, appStorageGb, recommendedModel)
    }

    private fun getModelFileName(): String {
        return MODEL_FILE_NAME
    }

    private fun getModelUrl(): String {
        return MODEL_URL
    }

    fun checkModelExists(context: Context): Boolean {
        val extDir = context.getExternalFilesDir(null) ?: context.filesDir
        
        // 1. Delete legacy task files
        val legacyFiles = extDir.listFiles { _, name -> name.endsWith(".task") }
        legacyFiles?.forEach { it.delete() }
        
        // 2. Check current model file
        val fileName = getModelFileName()
        val modelFile = File(extDir, fileName)
        
        // Real Gemma model should be > 200MB (209715200L)
        val exists = modelFile.exists() && modelFile.length() > 200L * 1024 * 1024 && modelFile.name.endsWith(".litertlm")
        
        if (modelFile.exists() && !exists) {
            // Delete corrupt/partial old files
            modelFile.delete()
        }
        
        _isModelReady.value = exists
        return exists
    }

    // Checking if any model exists (useful for report generation check)
    fun checkAnyModelExists(context: Context): Boolean {
        return checkModelExists(context)
    }

    fun getModelPath(context: Context): String {
        return File(context.getExternalFilesDir(null), getModelFileName()).absolutePath
    }

    fun deleteModel(context: Context): Boolean {
        val fileName = getModelFileName()
        val modelFile = File(context.getExternalFilesDir(null), fileName)
        if (modelFile.exists()) {
            val deleted = modelFile.delete()
            if (deleted) {
                _isModelReady.value = false
                _downloadProgress.value = null
            }
            return deleted
        } else {
            _isModelReady.value = false
            _downloadProgress.value = null
            return true
        }
    }
    
    fun deleteAllModels(context: Context) {
        deleteModel(context)
    }

    fun clearAppCache(context: Context): Boolean {
        return try {
            val cacheDir = context.cacheDir
            if (cacheDir != null && cacheDir.isDirectory) {
                deleteDir(cacheDir)
            } else {
                false
            }
        } catch (e: Exception) {
            false
        }
    }

    private fun deleteDir(dir: java.io.File?): Boolean {
        if (dir != null && dir.isDirectory) {
            val children = dir.list()
            if (children != null) {
                for (i in children.indices) {
                    val success = deleteDir(java.io.File(dir, children[i]))
                    if (!success) {
                        return false
                    }
                }
            }
            return dir.delete()
        } else if (dir != null && dir.isFile) {
            return dir.delete()
        } else {
            return false
        }
    }

    fun startDownload(context: Context) {
        if (checkModelExists(context)) {
            _downloadProgress.value = 1f
            return
        }
        
        val urlString = getModelUrl()
        val fileName = getModelFileName()
        val extDir = context.getExternalFilesDir(null) ?: context.filesDir
        val destFile = File(extDir, fileName)
        val tmpFile = File(extDir, "$fileName.part")
        
        if (_downloadProgress.value != null && _downloadProgress.value!! < 1f) {
            // Already downloading
            return
        }

        _downloadProgress.value = 0.0f

        scope.launch(Dispatchers.IO) {
            try {
                var url = java.net.URL(urlString)
                var connection = url.openConnection() as java.net.HttpURLConnection
                connection.instanceFollowRedirects = true
                connection.setRequestProperty("Accept-Encoding", "identity")
                        connection.setRequestProperty("User-Agent", "Mozilla/5.0")

                var redirectCount = 0
                while (true) {
                    connection.connect()
                    val responseCode = connection.responseCode
                    if (responseCode == java.net.HttpURLConnection.HTTP_MOVED_PERM || 
                        responseCode == java.net.HttpURLConnection.HTTP_MOVED_TEMP || 
                        responseCode == java.net.HttpURLConnection.HTTP_SEE_OTHER ||
                        responseCode == 307 || responseCode == 308) {
                        val newUrl = connection.getHeaderField("Location")
                        url = java.net.URL(newUrl)
                        connection = url.openConnection() as java.net.HttpURLConnection
                        connection.setRequestProperty("Accept-Encoding", "identity")
                        connection.setRequestProperty("User-Agent", "Mozilla/5.0")

                        redirectCount++
                        if (redirectCount > 5) break
                    } else {
                        break
                    }
                }
                
                if (connection.responseCode != java.net.HttpURLConnection.HTTP_OK) {
                    Log.e(TAG, "Server returned HTTP ${connection.responseCode}")
                    _downloadProgress.value = null
                    
                    return@launch
                }
                
                val fileLength = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.N) connection.contentLengthLong else connection.contentLength.toLong()
                val input = java.io.BufferedInputStream(connection.inputStream)
                val output = java.io.BufferedOutputStream(java.io.FileOutputStream(tmpFile))
                
                val data = ByteArray(65536) // 64KB buffer for faster download
                var total: Long = 0
                var count: Int
                
                var lastUpdateTime = System.currentTimeMillis()
                var lastEtaUpdateTime = System.currentTimeMillis()
                var lastTotalForEta = 0L
                var currentSpeed = 0f
                val startTime = System.currentTimeMillis()
                
                
                
                _totalBytes.value = if (fileLength > 0) fileLength else null
                
                while (input.read(data).also { count = it } != -1) {
                    total += count.toLong()
                    val currentTime = System.currentTimeMillis()
                    
                    if (fileLength > 0) {
                        val progress = (total.toFloat() / fileLength.toFloat()).coerceAtLeast(0.0f)
                        if (currentTime - lastUpdateTime > 200 || progress >= 1f) {
                            _downloadProgress.value = progress
                            _downloadedBytes.value = total
                            lastUpdateTime = currentTime
                        }
                    } else {
                        if (currentTime - lastUpdateTime > 200) {
                            val fakeProgress = (total.toFloat() / 290000000f).coerceIn(0.0f, 0.99f)
                            _downloadProgress.value = fakeProgress
                            _downloadedBytes.value = total
                            lastUpdateTime = currentTime
                        }
                    }
                    output.write(data, 0, count)
                }
                output.flush()
                output.close()
                input.close()
                
                // 파일 다운로드 완료 후 검증
                if (tmpFile.exists() && tmpFile.length() == fileLength.toLong() && fileLength > 0) {
                    tmpFile.renameTo(destFile)
                    _downloadProgress.value = 1f
                    _isModelReady.value = true
                    Log.d(TAG, "Download complete and verified")
                } else if (fileLength <= 0 && tmpFile.exists() && tmpFile.length() > 250000000L) {
                    tmpFile.renameTo(destFile)
                    _downloadProgress.value = 1f
                    _isModelReady.value = true
                    Log.d(TAG, "Download complete (unknown length)")
                } else {
                    Log.e(TAG, "Download verification failed")
                    tmpFile.delete()
                    _downloadProgress.value = null
                }
            } catch (e: Exception) {
                
                Log.e(TAG, "Download failed", e)
                tmpFile.delete()
                launch(Dispatchers.Main) {
                    _downloadProgress.value = null
                    android.widget.Toast.makeText(context, "다운로드 실패: " + e.message, android.widget.Toast.LENGTH_LONG).show()
                }
            }
        }
    }
}
