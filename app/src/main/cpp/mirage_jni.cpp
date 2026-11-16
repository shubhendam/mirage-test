// JNI bridge between CactusNative.kt and the Cactus C API (cactus.h).

#include <jni.h>
#include <android/bitmap.h>

#include <cstring>
#include <string>
#include <vector>

#include "cactus.h"

namespace {

// Large enough for every section without masks; the browser sandbox uses 16 MB because it requests polygons.
constexpr int kOutputCapacity = 2 * 1024 * 1024;

void throwException(JNIEnv* env, const char* className, const char* message) {
    jclass type = env->FindClass(className);
    if (type != nullptr) env->ThrowNew(type, message);
}

void throwCactusError(JNIEnv* env, const char* call, int code) {
    const char* detail = cactus_last_error();
    std::string message = std::string(call) + " failed (" + std::to_string(code) + ")";
    if (detail != nullptr && detail[0] != '\0') message += ": " + std::string(detail);
    throwException(env, "java/lang/IllegalStateException", message.c_str());
}

}  // namespace

extern "C" JNIEXPORT jint JNICALL
Java_com_example_mirage_1app_CactusNative_nativeLoad(JNIEnv* env, jobject, jobject archive) {
    auto* data = static_cast<const unsigned char*>(env->GetDirectBufferAddress(archive));
    jlong size = env->GetDirectBufferCapacity(archive);
    if (data == nullptr || size <= 0) {
        throwException(env, "java/lang/IllegalArgumentException", "archive must be a non-empty direct ByteBuffer");
        return -1;
    }
    int code = cactus_load(data, static_cast<unsigned long long>(size));
    if (code < 0) throwCactusError(env, "cactus_load", code);
    return code;
}

extern "C" JNIEXPORT jint JNICALL
Java_com_example_mirage_1app_CactusNative_models(JNIEnv*, jobject) {
    return cactus_models();
}

extern "C" JNIEXPORT jbyteArray JNICALL
Java_com_example_mirage_1app_CactusNative_nativeDescribe(JNIEnv* env, jobject, jobject bitmap, jstring options) {
    AndroidBitmapInfo info;
    if (AndroidBitmap_getInfo(env, bitmap, &info) != ANDROID_BITMAP_RESULT_SUCCESS ||
        info.format != ANDROID_BITMAP_FORMAT_RGBA_8888) {
        throwException(env, "java/lang/IllegalArgumentException", "bitmap must be ARGB_8888");
        return nullptr;
    }

    // cactus_describe takes packed RGB rows; ARGB_8888 is stored as R, G, B, A bytes.
    const int width = static_cast<int>(info.width);
    const int height = static_cast<int>(info.height);
    std::vector<unsigned char> rgb(static_cast<size_t>(width) * height * 3);
    void* pixels = nullptr;
    if (AndroidBitmap_lockPixels(env, bitmap, &pixels) != ANDROID_BITMAP_RESULT_SUCCESS) {
        throwException(env, "java/lang/IllegalStateException", "could not lock bitmap pixels");
        return nullptr;
    }
    unsigned char* out = rgb.data();
    for (int y = 0; y < height; ++y) {
        const auto* row = static_cast<const unsigned char*>(pixels) + static_cast<size_t>(y) * info.stride;
        for (int x = 0; x < width; ++x) {
            *out++ = row[4 * x];
            *out++ = row[4 * x + 1];
            *out++ = row[4 * x + 2];
        }
    }
    AndroidBitmap_unlockPixels(env, bitmap);

    std::vector<char> result(kOutputCapacity, '\0');
    const char* optionsJson = env->GetStringUTFChars(options, nullptr);
    // Null language and keywords leave the engine defaults, as the web sandbox does.
    int code = cactus_describe(rgb.data(), width, height, optionsJson, nullptr, nullptr, result.data(), kOutputCapacity);
    env->ReleaseStringUTFChars(options, optionsJson);
    if (code < 0) {
        throwCactusError(env, "cactus_describe", code);
        return nullptr;
    }

    // Return raw bytes: NewStringUTF expects modified UTF-8, the engine writes standard UTF-8.
    const jsize length = static_cast<jsize>(strnlen(result.data(), kOutputCapacity));
    jbyteArray bytes = env->NewByteArray(length);
    if (bytes != nullptr) env->SetByteArrayRegion(bytes, 0, length, reinterpret_cast<const jbyte*>(result.data()));
    return bytes;
}
