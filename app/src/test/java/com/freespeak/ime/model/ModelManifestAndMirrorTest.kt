package com.freespeak.ime.model

import com.freespeak.ime.data.MirrorSource
import com.freespeak.ime.data.UserSettings
import com.freespeak.ime.ui.modelSubtitleReadout
import com.freespeak.ime.ui.nativeLanguageName
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.Locale

class ModelManifestAndMirrorTest {

    @Test
    fun `builtin catalog contains curated models with descriptions and engine readouts`() {
        val featuredIds = BuiltinModelCatalog.models.filter { !it.optional }.map { it.id }
        assertEquals(
            listOf(
                "qwen3-asr-0.6b-int8",
                "parakeet-ultra-q4_k",
                "parakeet-tdt_ctc-110m-q4_k",
                "canary-1b-v2-q4_k",
                "fun-asr-mlt-nano-int8",
            ),
            featuredIds,
        )
        assertTrue(BuiltinModelCatalog.models.all { it.files.isNotEmpty() && it.description.isNotBlank() })
        for (model in BuiltinModelCatalog.models) {
            assertNotNull("Missing localized description resId for ${model.id}", BuiltinModelCatalog.descriptionResId(model.id))
            val readout = modelSubtitleReadout(ManagedModelItem(model, ModelInstallState.NotInstalled, File(".")))
            assertTrue(readout.endsWith(" · ${model.engineType.shortName}"))
            assertEquals(2, readout.split(" · ").size)
        }

        val senseVoice = BuiltinModelCatalog.models.first { it.id == "sense-voice-small-int8" }
        assertEquals("csukuangfj/sherpa-onnx-sense-voice-zh-en-ja-ko-yue-2024-07-17", senseVoice.sourceRepo)
        assertEquals("228 MB · FUN-ASR ONNX", modelSubtitleReadout(ManagedModelItem(senseVoice, ModelInstallState.NotInstalled, File("."))))
        assertTrue(senseVoice.files.all { it.sizeBytes != null && !it.sha256.isNullOrBlank() })

        val qwen = BuiltinModelCatalog.models.first { it.id == "qwen3-asr-0.6b-int8" }
        assertEquals("940 MB · QWEN3 JNI", modelSubtitleReadout(ManagedModelItem(qwen, ModelInstallState.NotInstalled, File("."))))

        val funNano = BuiltinModelCatalog.models.first { it.id == "fun-asr-nano-int8" }
        assertEquals("csukuangfj/sherpa-onnx-funasr-nano-int8-2025-12-30", funNano.sourceRepo)
        assertEquals(512, funNano.runtimeConfig.maxDecoderContext)
        assertTrue(funNano.files.all { it.sizeBytes != null && !it.sha256.isNullOrBlank() })

        val parakeet110m = BuiltinModelCatalog.models.first { it.id == "parakeet-tdt_ctc-110m-q4_k" }
        assertEquals("cstr/parakeet-tdt_ctc-110m-GGUF", parakeet110m.sourceRepo)
        assertEquals("75 MB · PARAKEET GGUF", modelSubtitleReadout(ManagedModelItem(parakeet110m, ModelInstallState.NotInstalled, File("."))))
        assertEquals(1, parakeet110m.supportedLanguageCount)
        assertFalse(parakeet110m.hasTranslation)
        assertFalse(parakeet110m.canHintLanguage)
        assertTrue(parakeet110m.files.all { it.sizeBytes != null && !it.sha256.isNullOrBlank() })

        val parakeetUltra = BuiltinModelCatalog.models.first { it.id == "parakeet-ultra-q4_k" }
        assertEquals("cstr/parakeet-ultra-GGUF", parakeetUltra.sourceRepo)
        assertEquals("384 MB · PARAKEET GGUF", modelSubtitleReadout(ManagedModelItem(parakeetUltra, ModelInstallState.NotInstalled, File("."))))
        assertEquals(25, parakeetUltra.supportedLanguageCount)
        assertFalse(parakeetUltra.hasTranslation)
        assertFalse(parakeetUltra.canHintLanguage)
        assertTrue(parakeetUltra.files.all { it.sizeBytes != null && !it.sha256.isNullOrBlank() })
    }

    @Test
    fun `system language matching and translation language count follow model capabilities`() {
        val funAsr = BuiltinModelCatalog.models.first { it.id == "fun-asr-nano-int8" }
        val canary180m = BuiltinModelCatalog.models.first { it.id == "canary-180m-flash-int8" }
        val canary1b = BuiltinModelCatalog.models.first { it.id == "canary-1b-v2-q4_k" }
        val rumble = BuiltinModelCatalog.models.first { it.id == "rumble-2-flash-int8" }

        assertEquals("zh", funAsr.matchedSystemLanguage(Locale.SIMPLIFIED_CHINESE))
        assertNull(funAsr.matchedSystemLanguage(Locale.GERMAN))
        assertFalse(funAsr.hasTranslation)

        assertNull(canary180m.matchedSystemLanguage(Locale.SIMPLIFIED_CHINESE))
        assertEquals("de", canary180m.matchedSystemLanguage(Locale.GERMAN))
        assertTrue(canary180m.hasTranslation)
        assertEquals(4, canary180m.supportedLanguageCount)

        assertTrue(canary1b.hasTranslation)
        assertEquals(25, canary1b.supportedLanguageCount)
        assertFalse(rumble.hasTranslation)
        assertEquals("id", rumble.matchedSystemLanguage(Locale.forLanguageTag("in-ID")))

        assertEquals("中文", nativeLanguageName("zh"))
        assertEquals("Deutsch", nativeLanguageName("de"))

        // Language filter: a model fits only if it supports every chosen language.
        assertTrue(funAsr.supportsAll(setOf("zh", "en")))
        assertFalse(canary180m.supportsAll(setOf("zh", "en")))
        assertTrue(canary180m.supportsAll(setOf("de")))
        assertTrue(funAsr.copy(sourceTag = "local").supportsAll(setOf("de")))
        assertEquals(setOf("zh", "en"), LanguageFilter.defaultFor(Locale.SIMPLIFIED_CHINESE))
        assertEquals(setOf("yue", "en"), LanguageFilter.defaultFor(Locale.forLanguageTag("zh-HK")))
        assertEquals(setOf("id", "en"), LanguageFilter.defaultFor(Locale.forLanguageTag("in-ID")))
        assertEquals(setOf("en"), LanguageFilter.defaultFor(Locale.US))
    }

    @Test
    fun `mirror URL resolver supports HF-Mirror, ModelScope, and Custom mirror`() {
        val hfUrl = "https://huggingface.co/csukuangfj2/sherpa-onnx-qwen3-asr-0.6B-int8-2026-03-25/resolve/main/encoder.int8.onnx"
        val msUrl = "https://modelscope.cn/models/example/model.onnx"

        val hfMirrorSettings = UserSettings(mirrorSource = MirrorSource.HF_MIRROR)
        assertEquals(
            "https://hf-mirror.com/csukuangfj2/sherpa-onnx-qwen3-asr-0.6B-int8-2026-03-25/resolve/main/encoder.int8.onnx",
            hfMirrorSettings.resolveDownloadUrl(hfUrl, msUrl)
        )

        val modelScopeSettings = UserSettings(mirrorSource = MirrorSource.MODELSCOPE)
        assertEquals(msUrl, modelScopeSettings.resolveDownloadUrl(hfUrl, msUrl))

        val customSettings = UserSettings(
            mirrorSource = MirrorSource.CUSTOM,
            customMirrorUrl = "https://my-mirror.example.org/"
        )
        assertEquals(
            "https://my-mirror.example.org/csukuangfj2/sherpa-onnx-qwen3-asr-0.6B-int8-2026-03-25/resolve/main/encoder.int8.onnx",
            customSettings.resolveDownloadUrl(hfUrl, null)
        )
    }

    @Test
    fun `inferOrLoadManifest auto-detects Qwen3-ASR, Fun-ASR ONNX, and Canary GGUF directories`() {
        val qwenDir = Files.createTempDirectory("test_qwen3").toFile()
        try {
            qwenDir.resolve("conv_frontend.onnx").writeBytes(ByteArray(16))
            qwenDir.resolve("encoder.int8.onnx").writeBytes(ByteArray(16))
            qwenDir.resolve("decoder.int8.onnx").writeBytes(ByteArray(16))
            qwenDir.resolve("vocab.json").writeText("{}")

            val qwenManifest = ModelManifestCodec.inferOrLoadManifest(qwenDir, "id-qwen", "My Qwen3")
            assertEquals(EngineType.QWEN3_ASR, qwenManifest.engineType)
            assertEquals(128, qwenManifest.runtimeConfig.numMels)
        } finally {
            qwenDir.deleteRecursively()
        }

        val ggufDir = Files.createTempDirectory("test_canary_gguf").toFile()
        try {
            ggufDir.resolve("canary-1b-v2-q4_k.gguf").writeBytes(ByteArray(2048))
            val ggufManifest = ModelManifestCodec.inferOrLoadManifest(ggufDir, "id-c", "Custom Canary")
            assertEquals(EngineType.CANARY_GGUF, ggufManifest.engineType)
            assertEquals("canary-1b-v2-q4_k.gguf", ggufManifest.runtimeConfig.primaryModelFile)
        } finally {
            ggufDir.deleteRecursively()
        }

        val parakeetDir = Files.createTempDirectory("test_parakeet_gguf").toFile()
        try {
            val header = java.io.ByteArrayOutputStream().apply {
                write("GGUF".toByteArray(Charsets.US_ASCII))
                write(byteArrayOf(3, 0, 0, 0)) // version 3
                write(ByteArray(16)) // tensor_count + kv_count
                val key = "general.architecture".toByteArray(Charsets.US_ASCII)
                write(byteArrayOf(key.size.toByte(), 0, 0, 0, 0, 0, 0, 0))
                write(key)
                write(byteArrayOf(8, 0, 0, 0)) // GGUF_TYPE_STRING
                val arch = "parakeet".toByteArray(Charsets.US_ASCII)
                write(byteArrayOf(arch.size.toByte(), 0, 0, 0, 0, 0, 0, 0))
                write(arch)
            }.toByteArray()
            // Even when renamed without "parakeet" in the filename, GGUF metadata resolves PARAKEET_GGUF.
            parakeetDir.resolve("custom_weights.gguf").writeBytes(header)
            val parakeetManifest = ModelManifestCodec.inferOrLoadManifest(parakeetDir, "id-p", "Custom Parakeet")
            assertEquals(EngineType.PARAKEET_GGUF, parakeetManifest.engineType)
            assertEquals("custom_weights.gguf", parakeetManifest.runtimeConfig.primaryModelFile)
            assertTrue(ModelManifestCodec.isModelDirectoryComplete(parakeetDir, parakeetManifest))
        } finally {
            parakeetDir.deleteRecursively()
        }
    }

    @Test
    fun `preferred languages summary and effective ASR language resolve cleanly`() {
        val bilingual = UserSettings(
            preferredLanguages = setOf("zh", "en"),
            selectedLanguage = "auto",
        )
        assertEquals("English, 中文", bilingual.formatPreferredLanguagesSummary())
        assertEquals("auto", bilingual.effectiveAsrLanguage)

        val single = UserSettings(
            preferredLanguages = setOf("ja"),
            selectedLanguage = "auto",
        )
        assertEquals("日本語", single.formatPreferredLanguagesSummary())
        assertEquals("ja", single.effectiveAsrLanguage)
    }
}
