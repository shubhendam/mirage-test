package com.example.mirage_app

import android.graphics.Bitmap
import java.nio.ByteBuffer

/**
 * JNI bindings for the Cactus engine (third_party/cactus, bridged by src/main/cpp/mirage_jni.cpp).
 * The engine is process-global and not thread-safe: call it from one thread only.
 */
internal object CactusNative {

    /** Bit set in [models] when a vision (Mirage) archive is loaded. Mirrors CACTUS_VISION. */
    const val VISION = 4

    init {
        System.loadLibrary("mirage_jni")
    }

    // Nothing documents whether cactus_load copies the archive, so keep it alive for the life of the process.
    private var archive: ByteBuffer? = null

    /** [archive] must be a direct buffer holding a whole `.cact` file. Throws if the engine rejects it. */
    fun load(archive: ByteBuffer) {
        nativeLoad(archive)
        this.archive = archive
    }

    /** Returns the JSON record from `cactus_describe`. [frame] must be ARGB_8888. Throws on engine errors. */
    fun describe(frame: Bitmap, optionsJson: String): String =
        nativeDescribe(frame, optionsJson).toString(Charsets.UTF_8)

    /** Bitmask of the loaded model kinds (1 text, 2 speech, 4 vision). */
    external fun models(): Int

    private external fun nativeLoad(archive: ByteBuffer): Int
    private external fun nativeDescribe(frame: Bitmap, optionsJson: String): ByteArray
}
