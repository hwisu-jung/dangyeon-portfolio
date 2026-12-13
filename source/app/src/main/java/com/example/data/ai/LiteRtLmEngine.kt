package com.example.data.ai

import android.content.Context
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.SamplerConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Gemma 3 270M IT (.litertlm) 온디바이스 러너.
 */
class OutputCapReached : Exception("length cap")
class LiteRtLmEngine(private val context: Context) : AutoCloseable {

    private var engine: Engine? = null
    private var conversation: Conversation? = null

    private val defaultConversationConfig = ConversationConfig(
        samplerConfig = SamplerConfig(topK = 40, topP = 0.95, temperature = 0.7)
    )

    suspend fun initialize(modelPath: String) = withContext(Dispatchers.IO) {
        val file = File(modelPath)
        require(file.exists() && file.canRead()) { "모델 파일에 접근할 수 없습니다" }
        require(file.length() > 200L * 1024 * 1024) { "모델 파일이 손상되었습니다 (${file.length()} bytes)" }
        require(file.name.endsWith(".litertlm")) { "지원하지 않는 모델 포맷입니다" }

        val engineConfig = EngineConfig(
            modelPath = modelPath,
            backend = Backend.CPU(),
            cacheDir = context.cacheDir.path,
        )

        val e = Engine(engineConfig)
        e.initialize()
        engine = e

        conversation = e.createConversation(defaultConversationConfig)
    }

    fun generateStream(prompt: String): Flow<String> {
        val c = conversation ?: error("initialize() 를 먼저 호출하세요")
        return c.sendMessageAsync(prompt)
            .map { it.toString() }
            .catch { throw it }
    }

    suspend fun generate(prompt: String): String = withContext(Dispatchers.IO) {
        val c = conversation ?: error("initialize() 를 먼저 호출하세요")
        c.sendMessage(prompt).toString()
    }

    suspend fun resetConversation() = withContext(Dispatchers.IO) {
        conversation?.close()
        conversation = engine?.createConversation(defaultConversationConfig)
    }


    suspend fun runAgent(
        systemInstruction: String,
        userPrompt: String,
        maxChars: Int,
        temperature: Float = 0.25f
    ): String = withContext(Dispatchers.IO) {
        val e = engine ?: error("initialize() 를 먼저 호출하세요")
        e.createConversation(
            ConversationConfig(
                systemInstruction = com.google.ai.edge.litertlm.Contents.of(systemInstruction),
                samplerConfig = SamplerConfig(topK = 20, topP = 0.9, temperature = temperature.toDouble()),
            )
        ).use { c ->
            val sb = StringBuilder()
            kotlinx.coroutines.withTimeoutOrNull(60_000) {
                try {
                    c.sendMessageAsync(userPrompt).collect { chunk ->
                        sb.append(chunk.toString())
                        if (sb.length >= maxChars) throw OutputCapReached()
                    }
                } catch (_: OutputCapReached) {
                    // Normal length cap reached
                }
            }
            sb.toString().trim()
        }
    }

    override fun close() {
        conversation?.close()
        conversation = null
        engine?.close()
        engine = null
    }
}
