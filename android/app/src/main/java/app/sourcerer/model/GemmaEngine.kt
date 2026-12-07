package app.sourcerer.model

import android.content.Context
import android.graphics.Bitmap
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.SamplerConfig
import com.google.ai.edge.litertlm.ThinkingConfig
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext

class GemmaEngine(context: Context) : AutoCloseable {
    private val cachePath = context.cacheDir.absolutePath
    private val executor = Executors.newSingleThreadExecutor()
    private val dispatcher = executor.asCoroutineDispatcher()
    private val closed = AtomicBoolean(false)
    private var engine: Engine? = null

    suspend fun load(modelFile: File, useGpu: Boolean = false) = withContext(dispatcher) {
        check(!closed.get()) { "Engine is closed." }
        require(modelFile.isFile && modelFile.length() > 0) { "Import a model file first." }
        engine?.close()
        engine = null
        val next = Engine(
            EngineConfig(
                modelPath = modelFile.absolutePath,
                backend = if (useGpu) Backend.GPU() else Backend.CPU(),
                visionBackend = Backend.GPU(),
                maxNumTokens = 4096,
                maxNumImages = 1,
                cacheDir = cachePath,
            ),
        )
        next.initialize()
        engine = next
    }

    suspend fun generate(system: String, prompt: String, image: Bitmap?): String =
        withContext(dispatcher) {
            check(!closed.get()) { "Engine is closed." }
            val loaded = checkNotNull(engine) { "Load the model first." }
            val contents = buildList {
                if (image != null) {
                    val bytes = ByteArrayOutputStream().use { stream ->
                        check(image.compress(Bitmap.CompressFormat.JPEG, 90, stream))
                        stream.toByteArray()
                    }
                    add(Content.ImageBytes(bytes))
                }
                add(Content.Text(prompt))
            }
            loaded.createConversation(
                ConversationConfig(
                    systemInstruction = Contents.of(system),
                    samplerConfig = SamplerConfig(topK = 1, topP = 1.0, temperature = 0.0),
                    maxOutputToken = 512,
                    thinkingConfig = ThinkingConfig(enableThinking = false),
                ),
            ).use { conversation ->
                conversation.sendMessage(Contents.of(contents)).toString()
            }
        }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        // Native teardown must wait for in-flight inference and stay off the UI thread.
        executor.execute {
            try {
                engine?.close()
                engine = null
            } finally {
                dispatcher.close()
            }
        }
    }
}
