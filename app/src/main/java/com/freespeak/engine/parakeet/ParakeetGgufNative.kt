package com.freespeak.engine.parakeet

internal object ParakeetGgufNative {
    init { System.loadLibrary("freespeak_canary_gguf") }

    external fun open(path: String, threads: Int): Long
    external fun infer(handle: Long, audio: FloatArray): ByteArray
    external fun close(handle: Long)
}
