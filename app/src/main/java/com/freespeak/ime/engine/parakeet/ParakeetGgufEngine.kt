package com.freespeak.ime.engine.parakeet

import android.os.SystemClock
import com.freespeak.engine.parakeet.ParakeetGgufNative
import com.freespeak.ime.engine.AsrEngine
import com.freespeak.ime.engine.AsrInferenceOptions
import com.freespeak.ime.engine.AsrTranscriptionResult
import com.freespeak.ime.model.EngineType
import com.freespeak.ime.model.ModelManifest
import java.io.File
import java.util.Locale

internal class ParakeetGgufEngine : AsrEngine {
    override val engineType = EngineType.PARAKEET_GGUF
    private var handle = 0L
    private var manifest: ModelManifest? = null
    override val isLoaded get() = handle != 0L

    override suspend fun load(modelDir: File, manifest: ModelManifest, numThreads: Int): Result<Unit> = runCatching {
        release()
        val root = modelDir.canonicalFile
        val weights = manifest.runtimeConfig.primaryModelFile?.let { File(root, it).canonicalFile }
        require(weights != null && weights.toPath().startsWith(root.toPath()) && weights.isFile) {
            "Missing Parakeet GGUF weights"
        }
        handle = ParakeetGgufNative.open(weights.path, numThreads)
        check(isLoaded) { "Could not load Parakeet GGUF model" }
        this.manifest = manifest
    }

    override suspend fun transcribe(pcm16k: FloatArray, options: AsrInferenceOptions): Result<AsrTranscriptionResult> = runCatching {
        val model = checkNotNull(manifest) { "Parakeet GGUF model is not loaded" }
        if (pcm16k.isEmpty()) return@runCatching AsrTranscriptionResult("")
        val start = SystemClock.elapsedRealtime()
        val singleLang = model.languages
            .map { it.lowercase(Locale.ROOT) }
            .filter { it != "auto" }
            .distinct()
            .singleOrNull()
        AsrTranscriptionResult(
            text = ParakeetGgufNative.infer(handle, pcm16k).decodeToString().trim(),
            detectedLanguage = singleLang,
            inferenceTimeMs = SystemClock.elapsedRealtime() - start,
        )
    }

    override fun release() {
        if (isLoaded) ParakeetGgufNative.close(handle)
        handle = 0L
        manifest = null
    }
}
