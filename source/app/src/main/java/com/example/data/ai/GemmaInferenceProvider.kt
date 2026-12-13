package com.example.data.ai

import android.content.Context
import android.util.Log
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow


object GemmaInferenceProvider {
    private var engine: LiteRtLmEngine? = null
    private const val TAG = "GemmaInference"
    private val mutex = Mutex()
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    suspend fun initialize(context: Context): Boolean {
        return initializeInternal(context)
    }

    private val _isInitializing = MutableStateFlow(false)
    val isInitializing: StateFlow<Boolean> = _isInitializing.asStateFlow()

    private suspend fun initializeInternal(context: Context): Boolean = mutex.withLock {
        if (!GemmaModelManager.checkModelExists(context)) {
            Log.e(TAG, "Model file not found")
            return false
        }
        try {
            if (engine == null) {
                _isInitializing.value = true
                Log.d(TAG, "Initializing LiteRtLmEngine...")
                com.example.util.MemoryManager.checkAndOptimizeMemoryBeforeAI()
                
                val prefs = context.getSharedPreferences("crash_logs", Context.MODE_PRIVATE)
                val modelPath = GemmaModelManager.getModelPath(context)
                
                prefs.edit().putString("logs", "모델 로딩 시작함... (파일 크기: ${java.io.File(modelPath).length()})\n" + (prefs.getString("logs", "") ?: "")).commit()
                
                val t0 = System.currentTimeMillis()
                val newEngine = LiteRtLmEngine(context.applicationContext)
                newEngine.initialize(modelPath)
                engine = newEngine
                
                val elapsed = (System.currentTimeMillis() - t0) / 1000.0
                prefs.edit().putString("logs", "모델 로딩 완료 (${elapsed}초)\nLiteRtLmEngine 초기화 성공!\n" + (prefs.getString("logs", "") ?: "")).commit()
                Log.d(TAG, "LiteRtLmEngine initialized successfully")
                _isInitializing.value = false
            }
            return true
        } catch (e: kotlinx.coroutines.CancellationException) {
            _isInitializing.value = false
            throw e
        } catch (e: Throwable) {
            _isInitializing.value = false
            Log.e(TAG, "Failed to initialize LiteRtLmEngine", e)
            return false
        }
    }

    suspend fun generateResponse(context: Context, prompt: String): String = withContext(Dispatchers.IO) {
        val initialized = initializeInternal(context)
        mutex.withLock {
            if (!initialized) {
                return@withContext "Error: Gemma model is not initialized or not downloaded."
            }
            try {
                // KV Cache accumulates inside the engine conversation, but we can reset if needed
                // Reset conversation to avoid context limit OOM for short queries
                engine?.resetConversation()
                
                val formattedPrompt = "<start_of_turn>user\n$prompt<end_of_turn>\n<start_of_turn>model\n"
                
                val prefs = context.getSharedPreferences("crash_logs", Context.MODE_PRIVATE)
                prefs.edit().putString("logs", "generateResponse 호출 전...\n" + (prefs.getString("logs", "") ?: "")).commit()
                
                val response = engine?.generate(formattedPrompt) ?: "No response generated."
                 
                prefs.edit().putString("logs", "generateResponse 성공!\n" + (prefs.getString("logs", "") ?: "")).commit()
                
                return@withContext response
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Throwable) {
                Log.e(TAG, "Error generating response", e)
                return@withContext ""
            }
        }
    }


    suspend fun runAgent(
        systemInstruction: String,
        userPrompt: String,
        maxChars: Int,
        temperature: Float = 0.25f
    ): String = withContext(Dispatchers.IO) {
        mutex.withLock {
            android.util.Log.d("GemmaInference", "runAgent called - engine=${engine != null}")
            val e = engine ?: error("LiteRtLmEngine is not initialized")
            e.runAgent(systemInstruction, userPrompt, maxChars, temperature)
        }
    }

    fun isModelLoaded(): Boolean {
        return engine != null
    }

    suspend fun diagnosePipeline(context: Context): String = withContext(Dispatchers.IO) {
        val sb = StringBuilder()
        sb.append("=== Gemma Pipeline Diagnostic ===\n")
        try {
            sb.append("1. Checking initialization state...\n")
            val initialized = initializeInternal(context)
            mutex.withLock {
                sb.append("   - Initialization successful: $initialized\n")
                sb.append("   - Memory Loaded (engine != null): ${engine != null}\n")
                
                if (initialized && engine != null) {
                    sb.append("2. Testing inference pipeline with simple prompt...\n")
                    engine?.resetConversation()
                    val testPrompt = "<start_of_turn>user\nHello<end_of_turn>\n<start_of_turn>model\n"
                    val startTime = System.currentTimeMillis()
                    val response = engine?.generate(testPrompt)
                    val elapsed = System.currentTimeMillis() - startTime
                    sb.append("   - Response: ${response?.take(50)}...\n")
                    sb.append("   - Latency: ${elapsed}ms\n")
                    sb.append("   - Pipeline Status: OK\n")
                } else if (initialized && engine == null) {
                    sb.append("   - Pipeline Status: Error (engine is null but initialized is true)\n")
                } else {
                    sb.append("   - Pipeline Status: FAILED (Not initialized)\n")
                }
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Throwable) {
            sb.append("Exception during diagnosis: ${e.message}\n")
            Log.e(TAG, "Diagnostic failed", e)
        }
        sb.append("=================================")
        return@withContext sb.toString()
    }

    fun closeNow() {
        scope.launch {
            mutex.withLock {
                engine?.resetConversation()
                Log.d(TAG, "LiteRtLmEngine conversation reset immediately")
            }
        }
    }
}
