package com.example.mirage_app

import android.content.Context
import android.graphics.Bitmap
import java.nio.ByteBuffer
import kotlin.math.roundToInt

/** Owns the Mirage model. Every call is blocking and must run on the same background thread. */
class MirageEngine(private val context: Context) {

    var isLoaded = false
        private set

    fun load() {
        if (isLoaded) return
        CactusNative.load(readModelAsset())
        check(CactusNative.models() and CactusNative.VISION != 0) { "$MODEL_ASSET is not a Mirage vision model" }
        isLoaded = true
    }

    /** Returns the raw JSON record for [frame] with every section. Does not recycle [frame]. */
    fun describe(frame: Bitmap): String {
        val input = prepareInput(frame, MAX_INPUT_SIDE)
        try {
            return describeInput(input, OPTIONS)
        } finally {
            if (input !== frame) input.recycle()
        }
    }

    /** Runs Mirage on an image already made by [prepareInput]. */
    fun describeInput(input: Bitmap, optionsJson: String): String {
        check(isLoaded) { "Model is not loaded" }
        return CactusNative.describe(input, optionsJson)
    }

    private fun readModelAsset(): ByteBuffer {
        val afd = context.assets.openFd(MODEL_ASSET)
        val buffer = ByteBuffer.allocateDirect(afd.length.toInt())
        afd.createInputStream().channel.use { channel ->
            var position = afd.startOffset
            while (buffer.hasRemaining()) {
                val read = channel.read(buffer, position)
                if (read < 0) break
                position += read
            }
        }
        check(!buffer.hasRemaining()) { "Model asset truncated: read ${buffer.position()} of ${buffer.capacity()} bytes" }
        return buffer
    }

    /** ARGB_8888 with the longest side at most [maxSide]. May return [frame] itself. */
    fun prepareInput(frame: Bitmap, maxSide: Int): Bitmap {
        val argb = if (frame.config == Bitmap.Config.ARGB_8888) frame else frame.copy(Bitmap.Config.ARGB_8888, false)
        val scale = maxSide.toFloat() / maxOf(argb.width, argb.height)
        if (scale >= 1f) return argb
        val scaled = Bitmap.createScaledBitmap(
            argb,
            (argb.width * scale).roundToInt().coerceAtLeast(1),
            (argb.height * scale).roundToInt().coerceAtLeast(1),
            true,
        )
        if (argb !== frame) argb.recycle()
        return scaled
    }

    companion object {
        const val MODEL_ASSET = "mirage/mirage.cact"

        // The encoder works on a 512 px canvas, but the text reader crops from the input image,
        // so keep more detail for OCR. 1024 is the limit the official web sandbox uses.
        private const val MAX_INPUT_SIDE = 1024

        // Every section, without masks: this app shows text only, and polygons dominate the JSON size.
        private const val OPTIONS =
            """{"sections":["scene","objects","text","relations","reasoning"],"fields":["bbox","score","description"]}"""
    }
}
