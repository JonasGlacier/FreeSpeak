package com.freespeak.ime.model

import com.freespeak.ime.R

object BuiltinModelCatalog {
    internal const val FUN_ASR_MLT_ID = "fun-asr-mlt-nano-int8"

    private const val CANARY_REPO = "csukuangfj/sherpa-onnx-nemo-canary-180m-flash-en-es-de-fr-int8"
    private const val CANARY_REVISION = "9077164e0d3dd1d5353743e89ceaa1d3a770838c"

    private fun canaryFile(name: String, bytes: Long, hash: String, repo: String = CANARY_REPO, revision: String = CANARY_REVISION) = ModelFileEntry(
        relativePath = name,
        url = "https://huggingface.co/$repo/resolve/$revision/$name",
        sizeBytes = bytes,
        sha256 = hash,
    )

    private const val SENSE_VOICE_REPO = "csukuangfj/sherpa-onnx-sense-voice-zh-en-ja-ko-yue-2024-07-17"
    private const val SENSE_VOICE_REVISION = "2365baeacb507f821a0c8120fcee3d484dba7a07"
    private const val FUN_ASR_NANO_REPO = "csukuangfj/sherpa-onnx-funasr-nano-int8-2025-12-30"
    private const val FUN_ASR_NANO_REVISION = "6f16bd378457e13f36ccf3910df9017f96c346fb"
    private const val FUN_ASR_NANO_UPSTREAM_REPO = "FunAudioLLM/Fun-ASR-Nano-2512"
    private const val FUN_ASR_NANO_UPSTREAM_REVISION = "272c57b82523ada6fd87095e955f8e29100979ab"

    @androidx.annotation.StringRes
    fun descriptionResId(modelId: String): Int? = when (modelId) {
        "qwen3-asr-0.6b-int8" -> R.string.model_desc_qwen3_asr_0_6b
        "canary-1b-v2-q4_k" -> R.string.model_desc_canary_1b_v2_q4_k
        FUN_ASR_MLT_ID -> R.string.model_desc_fun_asr_mlt_nano
        "fun-asr-nano-int8" -> R.string.model_desc_fun_asr_nano
        "sense-voice-small-int8" -> R.string.model_desc_sense_voice_small
        "canary-180m-flash-int8" -> R.string.model_desc_canary_180m_flash
        "canary-1b-v2-int8" -> R.string.model_desc_canary_1b_v2_int8
        "rumble-2-flash-int8" -> R.string.model_desc_rumble_2_flash
        "fluid-speech-pro-int8" -> R.string.model_desc_fluid_speech_pro
        "parakeet-tdt_ctc-110m-q4_k" -> R.string.model_desc_parakeet_tdt_ctc_110m
        "parakeet-ultra-q4_k" -> R.string.model_desc_parakeet_ultra
        else -> null
    }

    val canary = ModelManifest(
        id = "canary-180m-flash-int8",
        name = "Canary 180M Flash",
        description = "NVIDIA's compact 180M FastConformer model for English, German, French, and Spanish. Offers fast offline transcription and bidirectional speech translation with English in a sub-200 MB download.",
        engineType = EngineType.CANARY_ONNX,
        version = "180m-flash-int8",
        languages = CanaryLanguages.supported,
        sizeBytes = 207_170_046L,
        quantization = "INT8",
        recommendedRamMb = 512,
        sourceRepo = CANARY_REPO,
        sourceRevision = CANARY_REVISION,
        supportsLanguageHint = true,
        optional = true,
        files = listOf(
            canaryFile("encoder.int8.onnx", 132_678_643L, "7a75b4e2a5857a6dcc0819503bbe3fad66943db4a3ccf21d3f27c633667d303f"),
            canaryFile("decoder.int8.onnx", 74_437_848L, "e41a2ab9c0c2fe81a1e8ade5a45fb02a74bc4db7d1f91b89a54a25e2cf79cba2"),
            canaryFile("tokens.txt", 53_555L, "2dae6fc7815f9640645e0c765522b278ee0cef49b482d91f6913e334628d3e77"),
        ),
        runtimeConfig = ModelRuntimeConfig(
            encoderFile = "encoder.int8.onnx",
            decoderFile = "decoder.int8.onnx",
            vocabFile = "tokens.txt",
        ),
    )

    private val canaryV2Onnx = canary.copy(
        id = "canary-1b-v2-int8",
        name = "Canary 1B v2 (ONNX INT8)",
        description = "8-bit ONNX build of NVIDIA's 1B Canary v2 covering 25 European languages and bidirectional English speech translation. Retains higher weight precision than Q4_K GGUF at the cost of a larger download and higher RAM usage.",
        version = "1b-v2-int8",
        sizeBytes = 1_416_509_464L,
        languages = CanaryLanguages.v2,
        recommendedRamMb = 2304,
        sourceRepo = "Sarphix/canary-1b-v2-sherpa-onnx-int8",
        sourceRevision = "7d513cd4f39f6c7dc75c13a284b5e345b37f6198",
        optional = true,
    ).let { model ->
        fun file(name: String, bytes: Long, hash: String) = canaryFile(name, bytes, hash, model.sourceRepo!!, model.sourceRevision!!)
        model.copy(files = listOf(
            file("encoder.int8.onnx", 857_602_351L, "0d8f349aaa015d47c81d88c4ba3a5461c19bc09ebb72bf4c61698eec9f09e968"),
            file("decoder.int8.onnx", 558_682_707L, "e68d839a8939a0c1d55d03fd5c6e6d3f113cfc97038027ffe566b8e3a4be2cd8"),
            file("tokens.txt", 224_406L, "399db68418b655f50275779cfe425c55a5ef6dda12cf38375d709566927ef513"),
        ))
    }

    private const val CANARY_GGUF_REPO = "cstr/canary-1b-v2-GGUF"
    private const val CANARY_GGUF_REVISION = "f4a12db73daa964aa56a188826682f6b11fdc960"
    private const val CANARY_GGUF_FILE = "canary-1b-v2-q4_k.gguf"
    private val canaryV2Gguf = canaryV2Onnx.copy(
        id = "canary-1b-v2-q4_k",
        name = "Canary 1B v2 (GGUF Q4_K)",
        description = "NVIDIA NeMo's 1B FastConformer model quantized to 4-bit GGUF. Transcribes 25 European languages with punctuation and supports bidirectional speech translation with English while keeping memory footprint low.",
        engineType = EngineType.CANARY_GGUF,
        version = "1b-v2-q4_k",
        sizeBytes = 610_746_016L,
        quantization = "Q4_K",
        recommendedRamMb = 1536,
        sourceRepo = CANARY_GGUF_REPO,
        sourceRevision = CANARY_GGUF_REVISION,
        optional = false,
        files = listOf(canaryFile(CANARY_GGUF_FILE, 610_746_016L,
            "5027f74ba0eb9bb707b14a11c7a68510a704748bb392e5f3af45115329ee501d", CANARY_GGUF_REPO, CANARY_GGUF_REVISION)),
        runtimeConfig = ModelRuntimeConfig(primaryModelFile = CANARY_GGUF_FILE, numMels = 128),
    )

    private const val PARAKEET_110M_REPO = "cstr/parakeet-tdt_ctc-110m-GGUF"
    private const val PARAKEET_110M_REVISION = "6432cc0f804c91dae1e8d4dacf27c02c3627a7e7"
    private const val PARAKEET_110M_FILE = "parakeet-tdt_ctc-110m-q4_k.gguf"
    private val parakeet110mGguf = ModelManifest(
        id = "parakeet-tdt_ctc-110m-q4_k",
        name = "Parakeet TDT-CTC 110M",
        description = "The lightest and fastest English-only choice. NVIDIA's compact 110M FastConformer hybrid model quantized to 4-bit GGUF (~75 MB), running single-pass CTC decoding with mixed-case output, natural punctuation, and minimal RAM usage.",
        engineType = EngineType.PARAKEET_GGUF,
        version = "110m-q4_k",
        sizeBytes = 78_143_296L,
        languages = listOf("en"),
        quantization = "Q4_K",
        recommendedRamMb = 384,
        sourceRepo = PARAKEET_110M_REPO,
        sourceRevision = PARAKEET_110M_REVISION,
        supportsLanguageHint = false,
        optional = false,
        files = listOf(
            canaryFile(
                name = PARAKEET_110M_FILE,
                bytes = 78_143_296L,
                hash = "750992a0d26614e6a0819f8e6b6cf15732d741891f8d332ea706efc27e51c0de",
                repo = PARAKEET_110M_REPO,
                revision = PARAKEET_110M_REVISION,
            ),
        ),
        runtimeConfig = ModelRuntimeConfig(primaryModelFile = PARAKEET_110M_FILE, numMels = 80),
    )

    private const val PARAKEET_ULTRA_REPO = "cstr/parakeet-ultra-GGUF"
    private const val PARAKEET_ULTRA_REVISION = "252cd632a21e98ba5edbdeb61c7274d01c54cb73"
    private const val PARAKEET_ULTRA_FILE = "parakeet-ultra-q4_k.gguf"
    private val parakeetUltraGguf = ModelManifest(
        id = "parakeet-ultra-q4_k",
        name = "Parakeet Ultra",
        description = "High-accuracy choice across 25 European languages. Moondream's post-trained 0.6B FastConformer-TDT model (CC BY 4.0) quantized to 4-bit GGUF, delivering top accuracy, automatic language detection, noise robustness, and natural punctuation.",
        engineType = EngineType.PARAKEET_GGUF,
        version = "0.6b-ultra-q4_k",
        sizeBytes = 402_226_496L,
        languages = CanaryLanguages.v2,
        quantization = "Q4_K",
        recommendedRamMb = 1024,
        sourceRepo = PARAKEET_ULTRA_REPO,
        sourceRevision = PARAKEET_ULTRA_REVISION,
        supportsLanguageHint = false,
        optional = false,
        files = listOf(
            canaryFile(
                name = PARAKEET_ULTRA_FILE,
                bytes = 402_226_496L,
                hash = "09bb4a91da4c14f158ad01829b9bb3d81eedc85156d884e9a9c483dfe09238c6",
                repo = PARAKEET_ULTRA_REPO,
                revision = PARAKEET_ULTRA_REVISION,
            ),
        ),
        runtimeConfig = ModelRuntimeConfig(primaryModelFile = PARAKEET_ULTRA_FILE, numMels = 128),
    )

    private const val RUMBLE_REPO = "TypeWhisper/Rumble-2-Flash-sherpa-onnx-int8"
    private const val RUMBLE_REVISION = "a8128305e8e8c4aa5bf6fcd0a8454347ff80d6d1"
    private fun rumbleFile(path: String, bytes: Long, hash: String) = ModelFileEntry(
        relativePath = path,
        url = "https://huggingface.co/$RUMBLE_REPO/resolve/$RUMBLE_REVISION/$path",
        sizeBytes = bytes,
        sha256 = hash,
    )

    private val rumble = ModelManifest(
        id = "rumble-2-flash-int8",
        name = "Rumble-2-Flash",
        description = "Reson8's 0.5B Qwen3-ASR model (14-layer decoder) supporting 45 languages. Features built-in formatting tokens that let you toggle digit conversion, filler-word removal, and repetition cleanup in model settings.",
        engineType = EngineType.QWEN3_ASR,
        version = "2-flash-int8",
        sizeBytes = 656_199_213L,
        languages = listOf("af", "ar", "bn", "bs", "ca", "ceb", "cs", "da", "de", "el", "en", "es", "eu",
            "fa", "fi", "fil", "fr", "hi", "hr", "hu", "id", "is", "it", "ja", "ko", "lt", "lv", "mk",
            "ms", "mt", "nb", "nl", "pl", "pt", "ro", "ru", "sq", "sr", "sv", "th", "tr", "uk", "vi", "yue", "zh"),
        quantization = "INT8",
        recommendedRamMb = 2304,
        supportsLanguageHint = true,
        optional = true,
        sourceRepo = RUMBLE_REPO,
        sourceRevision = RUMBLE_REVISION,
        files = listOf(
            rumbleFile("conv_frontend.onnx", 44_148_280L, "00c48c47db2937884636a3d99f23166390088e8c939ff7e9e803e69b8af4c0b5"),
            rumbleFile("encoder.int8.onnx", 182_491_662L, "e6b4847992553dfa57bffda161b8c62d0af79c952c73269e6a2f6dc887f3e5dd"),
            rumbleFile("decoder.int8.onnx", 426_507_858L, "e9be29023d0d52518e75cc4b77abbfc569564c7453ad1f546e50174c9a8b426c"),
            rumbleFile("tokenizer/vocab.json", 1_961_918L, "c5e356c0638515539c196bca5da724fcf35a91fceaf1a2204c2a7193adc21059"),
            rumbleFile("tokenizer/tokenizer_config.json", 13_585L, "c812aa17410d17b1b8c12f499d5359d6d9bd7395729bc7a7e1742aaa21f2b7df"),
            rumbleFile("tokenizer/merges.txt", 1_075_910L, "ca57770275b525f8766ed68bf4b2d1d66b85adc41b06d8b5686cc3ca2b808aa9"),
        ),
        runtimeConfig = ModelRuntimeConfig(
            convFrontendFile = "conv_frontend.onnx",
            encoderFile = "encoder.int8.onnx",
            decoderFile = "decoder.int8.onnx",
            vocabFile = "tokenizer/vocab.json",
            numMels = 128,
            rumbleFormatting = true,
            maxDecoderContext = 512,
        ),
    )

    private const val FLUID_REPO = "FluidVoice-Labs/fluid-speech-pro-onnx"
    private const val FLUID_REVISION = "fa588e9f87f1b9ad0ca2e2d8f7eaf84dc3803581"
    private fun fluidFile(name: String, bytes: Long, hash: String) =
        ModelFileEntry(name, "https://huggingface.co/$FLUID_REPO/resolve/$FLUID_REVISION/$name", sha256 = hash, sizeBytes = bytes)

    private val fluidFiles = listOf(
        fluidFile("encoder-model.int8.onnx", 955_592, "07ad77459bd3bb165c2c53e978ed1dfd64c6e129b18af2ec5ee38343be1d4451"),
        fluidFile("encoder-model.clean.int8.onnx", 1_293_960, "cc9ffaba4d01f3ba4ca276aa7d8b38719266522b426ee093d7f60513823f5b2b"),
        fluidFile("encoder-model.int8.onnx.data", 745_971_712, "d2f8bfbb1fa399f207cde85aa3fabee0d67f6730cb31cbf31832c10de69f9c3c"),
        fluidFile("decoder.int8.onnx", 4_797, "0bd3e225124a8a90373e500f62516270fd85fdf42237aa569489b232d21cac08"),
        fluidFile("decoder.clean.int8.onnx", 4_797, "38b69847defd184b0b4924d161b70cf9b454a2ba2cdf776226f74acc519a7d84"),
        fluidFile("decoder.int8.onnx.data", 47_251_456, "632c3cbf59d3e52d2f7f4dda3bf8e28c045f7a3bb3dbef0f44529ba63926efaa"),
        fluidFile("joiner.int8.onnx", 2_754, "c0e995b659ed5e15fc0c38408ee56cd9a03e6d3329f304c32b9d5017c8cdd381"),
        fluidFile("joiner.clean.int8.onnx", 2_760, "397e03c1de42926dc09a82ad0db3c65de92fb3600141bf5f0ab430a4161962f6"),
        fluidFile("joiner.int8.onnx.data", 6_564_352, "7473427ab99417fae8cf7025ba11507cb5dcc223194bae2f79064dde0936d0af"),
        fluidFile("vocab.txt", 93_939, "d58544679ea4bc6ac563d1f545eb7d474bd6cfa467f0a6e2c1dc1c7d37e3c35d"),
    )

    private val fluidSpeech = ModelManifest(
        id = "fluid-speech-pro-int8",
        name = "Fluid Speech Pro",
        description = "FluidVoice Labs' 0.63B FastConformer-TDT model (CC BY 4.0) for automatic recognition across 25 European languages. Ships with dual standard and Clean Mode graphs to strip spoken fillers and false starts on the fly.",
        engineType = EngineType.FLUID_TDT,
        version = "1.0-int8",
        sizeBytes = fluidFiles.sumOf { requireNotNull(it.sizeBytes) },
        languages = CanaryLanguages.v2,
        quantization = "INT8",
        recommendedRamMb = 2304,
        files = fluidFiles,
        sourceRepo = FLUID_REPO,
        sourceRevision = FLUID_REVISION,
        optional = true,
    )

    private const val FUN_ASR_MLT_REPO = "luigi000/fun-asr-mlt-nano-onnx-int8-1024"
    private const val FUN_ASR_MLT_REVISION = "39334e8a32d91f46d47f80d96d749409c86a56b1"

    private fun mltFile(path: String, bytes: Long, hash: String) =
        ModelFileEntry(path, "https://huggingface.co/$FUN_ASR_MLT_REPO/resolve/$FUN_ASR_MLT_REVISION/$path", sha256 = hash, sizeBytes = bytes)

    private val mltFiles = listOf(
        mltFile("encoder_adaptor.int8.onnx", 238_277_215, "a10c52d65ec0afbbf29070032bb69aafa2379684e5e95e24818bf29dbcc747d4"),
        mltFile("embedding.int8.onnx", 155_583_235, "168a8d20117666a804db9595b01feff5643c149af0cd324745031d261526f69d"),
        mltFile("llm.int8.onnx", 600_025_528, "1dff1090bd510c7a800771580d10e690260cfeda805c8d4a2464c521df296897"),
        mltFile("tokenizer/vocab.json", 2_776_833, "ca10d7e9fb3ed18575dd1e277a2579c16d108e32f27439684afa0e10b1440910"),
        mltFile("tokenizer/tokenizer_config.json", 9_732, "d5d09f07b48c3086c508b30d1c9114bd1189145b74e982a265350c923acd8101"),
    )

    private val funAsrMlt = ModelManifest(
        id = FUN_ASR_MLT_ID,
        name = "Fun-ASR-MLT-Nano",
        description = "FunAudioLLM's 0.8B multilingual LLM-ASR model pairing an audio encoder with a Qwen3-0.6B decoder. Covers 31 East Asian, Southeast Asian, and European languages with strong noise robustness and natural punctuation.",
        engineType = EngineType.FUN_ASR_ONNX,
        version = "2512-int8-1024",
        sizeBytes = mltFiles.sumOf { requireNotNull(it.sizeBytes) },
        languages = FunAsrMltLanguages.supported,
        recommendedRamMb = 3072,
        sourceRepo = FUN_ASR_MLT_REPO,
        sourceRevision = FUN_ASR_MLT_REVISION,
        supportsLanguageHint = true,
        files = mltFiles,
        runtimeConfig = ModelRuntimeConfig(
            encoderFile = "encoder_adaptor.int8.onnx",
            embeddingFile = "embedding.int8.onnx",
            decoderFile = "llm.int8.onnx",
            vocabFile = "tokenizer/vocab.json",
            maxDecoderContext = 1024,
            maxNewTokens = 256,
        ),
    )

    val models: List<ModelManifest> = listOf(
        ModelManifest(
            id = "qwen3-asr-0.6b-int8",
            supportsLanguageHint = true,
            name = "Qwen3-ASR-0.6B",
            description = "Alibaba Qwen team's 0.6B multimodal speech model built on Qwen3-Omni. Delivers strong accuracy across Chinese, Cantonese, English, Japanese, Korean, and major European languages, with natural punctuation and seamless bilingual code-switching.",
            engineType = EngineType.QWEN3_ASR,
            version = "2026.03-int8",
            sizeBytes = 985_343_494L,
            languages = listOf("auto", "zh", "en", "yue", "ja", "ko", "fr", "de", "es", "ru"),
            quantization = "INT8",
            recommendedRamMb = 1800,
            sourceRepo = "csukuangfj2/sherpa-onnx-qwen3-asr-0.6B-int8-2026-03-25",
            files = listOf(
                ModelFileEntry(
                    relativePath = "conv_frontend.onnx",
                    url = "https://huggingface.co/csukuangfj2/sherpa-onnx-qwen3-asr-0.6B-int8-2026-03-25/resolve/main/conv_frontend.onnx",
                    modelScopeUrl = "https://modelscope.cn/models/zengshuishui/Qwen3-ASR-onnx/resolve/master/conv_frontend.onnx",
                ),
                ModelFileEntry(
                    relativePath = "encoder.int8.onnx",
                    url = "https://huggingface.co/csukuangfj2/sherpa-onnx-qwen3-asr-0.6B-int8-2026-03-25/resolve/main/encoder.int8.onnx",
                    modelScopeUrl = "https://modelscope.cn/models/zengshuishui/Qwen3-ASR-onnx/resolve/master/encoder.int8.onnx",
                ),
                ModelFileEntry(
                    relativePath = "decoder.int8.onnx",
                    url = "https://huggingface.co/csukuangfj2/sherpa-onnx-qwen3-asr-0.6B-int8-2026-03-25/resolve/main/decoder.int8.onnx",
                    modelScopeUrl = "https://modelscope.cn/models/zengshuishui/Qwen3-ASR-onnx/resolve/master/decoder.int8.onnx",
                ),
                ModelFileEntry(
                    relativePath = "tokenizer/vocab.json",
                    url = "https://huggingface.co/csukuangfj2/sherpa-onnx-qwen3-asr-0.6B-int8-2026-03-25/resolve/main/tokenizer/vocab.json",
                ),
                ModelFileEntry(
                    relativePath = "tokenizer/tokenizer_config.json",
                    url = "https://huggingface.co/csukuangfj2/sherpa-onnx-qwen3-asr-0.6B-int8-2026-03-25/resolve/main/tokenizer/tokenizer_config.json",
                ),
            ),
            runtimeConfig = ModelRuntimeConfig(
                convFrontendFile = "conv_frontend.onnx",
                encoderFile = "encoder.int8.onnx",
                decoderFile = "decoder.int8.onnx",
                vocabFile = "tokenizer/vocab.json",
                numMels = 128,
                maxNewTokens = 128,
            ),
        ),
        parakeetUltraGguf,
        parakeet110mGguf,
        canaryV2Gguf,
        funAsrMlt,
        ModelManifest(
            id = "fun-asr-nano-int8",
            supportsLanguageHint = true,
            optional = true,
            name = "Fun-ASR-Nano",
            description = "FunAudioLLM's full 0.8B LLM-ASR model (encoder + Qwen3-0.6B decoder) tailored for Chinese—including 7 major dialects and 26 regional accents—plus English and Japanese, with far-field noise robustness, lyric recognition, and natural punctuation.",
            engineType = EngineType.FUN_ASR_ONNX,
            version = "2512-llm-int8",
            sizeBytes = 996_520_286L,
            languages = listOf("auto", "zh", "en", "yue", "ja"),
            quantization = "INT8",
            recommendedRamMb = 2304,
            sourceRepo = FUN_ASR_NANO_REPO,
            sourceRevision = FUN_ASR_NANO_REVISION,
            files = listOf(
                ModelFileEntry(
                    relativePath = "encoder_adaptor.int8.onnx",
                    url = "https://huggingface.co/$FUN_ASR_NANO_REPO/resolve/$FUN_ASR_NANO_REVISION/encoder_adaptor.int8.onnx",
                    sizeBytes = 237_792_748L,
                    sha256 = "f36dea2e30fbc33b5db1d7a7265cc976c5e5586c77b042d5adb1ad27c72db422",
                ),
                ModelFileEntry(
                    relativePath = "embedding.int8.onnx",
                    url = "https://huggingface.co/$FUN_ASR_NANO_REPO/resolve/$FUN_ASR_NANO_REVISION/embedding.int8.onnx",
                    sizeBytes = 155_584_380L,
                    sha256 = "95e61cd0c9c3b9543339a4cf973c95c116815e745ccc1e0285cbd81f76d18644",
                ),
                ModelFileEntry(
                    relativePath = "llm.int8.onnx",
                    url = "https://huggingface.co/$FUN_ASR_NANO_REPO/resolve/$FUN_ASR_NANO_REVISION/llm.int8.onnx",
                    sizeBytes = 600_356_593L,
                    sha256 = "dfbf9aa3be41bccc257587f151e15c63fbe1b549f2b517f5ccd5bdce3bf4322a",
                ),
                ModelFileEntry(
                    relativePath = "tokenizer/vocab.json",
                    url = "https://huggingface.co/$FUN_ASR_NANO_REPO/resolve/$FUN_ASR_NANO_REVISION/Qwen3-0.6B/vocab.json",
                    sizeBytes = 2_776_833L,
                    sha256 = "ca10d7e9fb3ed18575dd1e277a2579c16d108e32f27439684afa0e10b1440910",
                ),
                ModelFileEntry(
                    relativePath = "tokenizer/tokenizer_config.json",
                    url = "https://huggingface.co/$FUN_ASR_NANO_UPSTREAM_REPO/resolve/$FUN_ASR_NANO_UPSTREAM_REVISION/Qwen3-0.6B/tokenizer_config.json",
                    sizeBytes = 9_732L,
                    sha256 = "d5d09f07b48c3086c508b30d1c9114bd1189145b74e982a265350c923acd8101",
                ),
            ),
            runtimeConfig = ModelRuntimeConfig(
                encoderFile = "encoder_adaptor.int8.onnx",
                embeddingFile = "embedding.int8.onnx",
                decoderFile = "llm.int8.onnx",
                vocabFile = "tokenizer/vocab.json",
                maxDecoderContext = 512,
                maxNewTokens = 256,
            ),
        ),
        ModelManifest(
            id = "sense-voice-small-int8",
            supportsLanguageHint = true,
            optional = true,
            name = "SenseVoice-Small",
            description = "FunAudioLLM's lightweight non-autoregressive single-graph CTC model for Mandarin, Cantonese, English, Japanese, and Korean. Runs in a single pass with ultra-low latency, low RAM usage, automatic language detection, and native punctuation.",
            engineType = EngineType.FUN_ASR_ONNX,
            version = "2024.07-int8",
            sizeBytes = 239_549_735L,
            languages = listOf("auto", "zh", "en", "yue", "ja", "ko"),
            quantization = "INT8",
            recommendedRamMb = 550,
            sourceRepo = SENSE_VOICE_REPO,
            sourceRevision = SENSE_VOICE_REVISION,
            files = listOf(
                ModelFileEntry(
                    relativePath = "model.int8.onnx",
                    url = "https://huggingface.co/$SENSE_VOICE_REPO/resolve/$SENSE_VOICE_REVISION/model.int8.onnx",
                    sizeBytes = 239_233_841L,
                    sha256 = "c71f0ce00bec95b07744e116345e33d8cbbe08cef896382cf907bf4b51a2cd51",
                ),
                ModelFileEntry(
                    relativePath = "tokens.txt",
                    url = "https://huggingface.co/$SENSE_VOICE_REPO/resolve/$SENSE_VOICE_REVISION/tokens.txt",
                    sizeBytes = 315_894L,
                    sha256 = "f449eb28dc567533d7fa59be34e2abca8784f771850c78a47fb731a31429a1dc",
                ),
            ),
            runtimeConfig = ModelRuntimeConfig(
                primaryModelFile = "model.int8.onnx",
                vocabFile = "tokens.txt",
                numMels = 80,
                lfrWindowSize = 7,
                lfrWindowShift = 6,
                upscaleSamples = true,
                blankId = 0,
            ),
        ),
        canary,
        canaryV2Onnx,
        rumble,
        fluidSpeech,
    )
}
