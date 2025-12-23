#include <jni.h>
#include <string>
#include <cstring>
#include <cerrno>
#include <cstdio>
#include <android/log.h>
#include "supercall.h"

#define TAG "KPM_JNI"
#define LOGD(...) __android_log_print(ANDROID_LOG_DEBUG, TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, TAG, __VA_ARGS__)

// Helper function to convert jstring to const char*
static const char* jstring_to_cstr(JNIEnv* env, jstring jstr) {
    return jstr ? env->GetStringUTFChars(jstr, nullptr) : nullptr;
}

// Helper function to release jstring
static void release_cstr(JNIEnv* env, jstring jstr, const char* cstr) {
    if (cstr) env->ReleaseStringUTFChars(jstr, cstr);
}

extern "C" {

/**
 * Check if KernelPatch is ready
 */
JNIEXPORT jboolean JNICALL
Java_com_example_myapplication_ComposeKpmManager_isKernelPatchReady(
        JNIEnv* env,
        jobject /* this */,
        jstring key) {
    const char* superkey = jstring_to_cstr(env, key);
    if (!superkey) return JNI_FALSE;

    bool ready = sc_ready(superkey);
    release_cstr(env, key, superkey);
    return ready ? JNI_TRUE : JNI_FALSE;
}

/**
 * Get KernelPatch version
 */
JNIEXPORT jstring JNICALL
Java_com_example_myapplication_ComposeKpmManager_getKernelPatchVersion(
        JNIEnv* env,
        jobject /* this */,
        jstring key) {
    const char* superkey = jstring_to_cstr(env, key);
    if (!superkey) return env->NewStringUTF("Error: Invalid key");

    uint32_t version = sc_kp_ver(superkey);
    release_cstr(env, key, superkey);

    if (version == (uint32_t)-EINVAL) {
        return env->NewStringUTF("Error: Invalid key");
    }

    // Parse version: MAJOR.MINOR.PATCH
    int major = (version >> 16) & 0xFF;
    int minor = (version >> 8) & 0xFF;
    int patch = version & 0xFF;

    char version_str[32];
    snprintf(version_str, sizeof(version_str), "%d.%d.%d", major, minor, patch);

    return env->NewStringUTF(version_str);
}

/**
 * Get number of loaded modules
 */
JNIEXPORT jint JNICALL
Java_com_example_myapplication_ComposeKpmManager_getModuleCount(
        JNIEnv* env,
        jobject /* this */,
        jstring key) {
    const char* superkey = jstring_to_cstr(env, key);
    if (!superkey) return -1;

    long count = sc_kpm_nums(superkey);
    release_cstr(env, key, superkey);
    return (jint)count;
}

/**
 * List all loaded modules
 * Returns a string with module names separated by newlines
 */
JNIEXPORT jstring JNICALL
Java_com_example_myapplication_ComposeKpmManager_listModules(
        JNIEnv* env,
        jobject /* this */,
        jstring key) {
    const char* superkey = jstring_to_cstr(env, key);
    if (!superkey) return env->NewStringUTF("");

    char buffer[4096] = {0};
    sc_kpm_list(superkey, buffer, sizeof(buffer));
    release_cstr(env, key, superkey);
    return env->NewStringUTF(buffer);
}

/**
 * Load a kernel module
 */
JNIEXPORT jint JNICALL
Java_com_example_myapplication_ComposeKpmManager_loadModule(
        JNIEnv* env,
        jobject /* this */,
        jstring key,
        jstring path,
        jstring args) {
    const char* superkey = jstring_to_cstr(env, key);
    const char* module_path = jstring_to_cstr(env, path);
    const char* module_args = jstring_to_cstr(env, args);

    if (!superkey || !module_path) {
        release_cstr(env, key, superkey);
        release_cstr(env, path, module_path);
        release_cstr(env, args, module_args);
        return -EINVAL;
    }

    long result = sc_kpm_load(superkey, module_path, module_args, nullptr);

    release_cstr(env, key, superkey);
    release_cstr(env, path, module_path);
    release_cstr(env, args, module_args);
    return (jint)result;
}

/**
 * Unload a kernel module
 */
JNIEXPORT jint JNICALL
Java_com_example_myapplication_ComposeKpmManager_unloadModule(
        JNIEnv* env,
        jobject /* this */,
        jstring key,
        jstring name) {
    const char* superkey = jstring_to_cstr(env, key);
    const char* module_name = jstring_to_cstr(env, name);

    if (!superkey || !module_name) {
        release_cstr(env, key, superkey);
        release_cstr(env, name, module_name);
        return -EINVAL;
    }

    long result = sc_kpm_unload(superkey, module_name, nullptr);

    release_cstr(env, key, superkey);
    release_cstr(env, name, module_name);
    return (jint)result;
}

/**
 * Get module information
 */
JNIEXPORT jstring JNICALL
Java_com_example_myapplication_ComposeKpmManager_getModuleInfo(
        JNIEnv* env,
        jobject /* this */,
        jstring key,
        jstring name) {
    const char* superkey = jstring_to_cstr(env, key);
    const char* module_name = jstring_to_cstr(env, name);

    if (!superkey || !module_name) {
        release_cstr(env, key, superkey);
        release_cstr(env, name, module_name);
        return env->NewStringUTF("Error: Invalid parameters");
    }

    char buffer[4096] = {0};
    sc_kpm_info(superkey, module_name, buffer, sizeof(buffer));

    release_cstr(env, key, superkey);
    release_cstr(env, name, module_name);
    return env->NewStringUTF(buffer);
}

/**
 * Control a kernel module
 */
JNIEXPORT jstring JNICALL
Java_com_example_myapplication_ComposeKpmManager_controlModule(
        JNIEnv* env,
        jobject /* this */,
        jstring key,
        jstring name,
        jstring ctl_args) {
    const char* superkey = jstring_to_cstr(env, key);
    const char* module_name = jstring_to_cstr(env, name);
    const char* control_args = jstring_to_cstr(env, ctl_args);

    if (!superkey || !module_name || !control_args) {
        release_cstr(env, key, superkey);
        release_cstr(env, name, module_name);
        release_cstr(env, ctl_args, control_args);
        return env->NewStringUTF("Error: Invalid parameters");
    }

    char out_msg[4096] = {0};
    sc_kpm_control(superkey, module_name, control_args, out_msg, sizeof(out_msg));

    release_cstr(env, key, superkey);
    release_cstr(env, name, module_name);
    release_cstr(env, ctl_args, control_args);
    return env->NewStringUTF(out_msg);
}

/**
 * Send log message to kernel
 */
JNIEXPORT jint JNICALL
Java_com_example_myapplication_ComposeKpmManager_kernelLog(
        JNIEnv* env,
        jobject /* this */,
        jstring key,
        jstring message) {
    const char* superkey = jstring_to_cstr(env, key);
    const char* msg = jstring_to_cstr(env, message);

    if (!superkey || !msg) {
        release_cstr(env, key, superkey);
        release_cstr(env, message, msg);
        return -EINVAL;
    }

    long result = sc_klog(superkey, msg);
    release_cstr(env, key, superkey);
    release_cstr(env, message, msg);
    return (jint)result;
}

/**
 * Get the current superkey from KernelPatch
 */
JNIEXPORT jstring JNICALL
Java_com_example_myapplication_ComposeKpmManager_getSuperKey(
        JNIEnv* env,
        jobject /* this */,
        jstring currentKey) {
    const char* key = jstring_to_cstr(env, currentKey);
    if (!key) return env->NewStringUTF("Error: Invalid key");

    char buffer[128] = {0};
    long result = sc_skey_get(key, buffer, sizeof(buffer));
    release_cstr(env, currentKey, key);

    if (result < 0) {
        return env->NewStringUTF(result == -1 ? "Error: Wrong key" : "Error: Failed");
    }
    return env->NewStringUTF(buffer);
}

} // extern "C"
