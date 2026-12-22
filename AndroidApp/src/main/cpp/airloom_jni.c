#include <jni.h>
#include <stdint.h>
#include <stddef.h>

typedef void (*BroadcastCallback)(const uint8_t*, size_t, const char*);
typedef void (*AudioCallback)(const uint8_t*, size_t, uint32_t);

extern void airloom_init(uint32_t nodeID, BroadcastCallback onBroadcast, AudioCallback onAudio);
extern void airloom_receive_bytes(const uint8_t* bytesPtr, size_t length, const char* peerIDPtr);
extern void airloom_send_voice(const uint8_t* bytesPtr, size_t length, uint8_t maxHops);

static JavaVM* g_vm = NULL;
static jobject g_wrapperObj = NULL;
static jmethodID g_onBroadcastMethod = NULL;
static jmethodID g_onAudioMethod = NULL;

static void c_on_broadcast(const uint8_t* data, size_t len, const char* excludePeer) {
    if (!g_vm || !g_wrapperObj) return;
    JNIEnv* env;
    int attached = 0;
    if ((*g_vm)->GetEnv(g_vm, (void**)&env, JNI_VERSION_1_6) != JNI_OK) {
        if ((*g_vm)->AttachCurrentThread(g_vm, &env, NULL) != JNI_OK) return;
        attached = 1;
    }

    jbyteArray arr = (*env)->NewByteArray(env, (jsize)len);
    (*env)->SetByteArrayRegion(env, arr, 0, (jsize)len, (const jbyte*)data);
    jstring jPeer = excludePeer ? (*env)->NewStringUTF(env, excludePeer) : NULL;

    (*env)->CallVoidMethod(env, g_wrapperObj, g_onBroadcastMethod, arr, jPeer);

    (*env)->DeleteLocalRef(env, arr);
    if (jPeer) (*env)->DeleteLocalRef(env, jPeer);
    if (attached) (*g_vm)->DetachCurrentThread(g_vm);
}

static void c_on_audio(const uint8_t* data, size_t len, uint32_t senderID) {
    if (!g_vm || !g_wrapperObj) return;
    JNIEnv* env;
    int attached = 0;
    if ((*g_vm)->GetEnv(g_vm, (void**)&env, JNI_VERSION_1_6) != JNI_OK) {
        if ((*g_vm)->AttachCurrentThread(g_vm, &env, NULL) != JNI_OK) return;
        attached = 1;
    }

    jbyteArray arr = (*env)->NewByteArray(env, (jsize)len);
    (*env)->SetByteArrayRegion(env, arr, 0, (jsize)len, (const jbyte*)data);

    (*env)->CallVoidMethod(env, g_wrapperObj, g_onAudioMethod, arr, (jint)senderID);

    (*env)->DeleteLocalRef(env, arr);
    if (attached) (*g_vm)->DetachCurrentThread(g_vm);
}

JNIEXPORT void JNICALL
Java_com_airloom_wrapper_AirloomNative_nativeInit(JNIEnv* env, jobject thiz, jint nodeID) {
    (*env)->GetJavaVM(env, &g_vm);
    if (g_wrapperObj) (*env)->DeleteGlobalRef(env, g_wrapperObj);
    g_wrapperObj = (*env)->NewGlobalRef(env, thiz);

    jclass cls = (*env)->GetObjectClass(env, thiz);
    g_onBroadcastMethod = (*env)->GetMethodID(env, cls, "onSwiftBroadcast", "([BLjava/lang/String;)V");
    g_onAudioMethod = (*env)->GetMethodID(env, cls, "onSwiftAudioReceived", "([BI)V");

    airloom_init((uint32_t)nodeID, c_on_broadcast, c_on_audio);
}

JNIEXPORT void JNICALL
Java_com_airloom_wrapper_AirloomNative_nativeReceiveBytes(JNIEnv* env, jobject thiz, jbyteArray data, jstring peerID) {
    jsize len = (*env)->GetArrayLength(env, data);
    jbyte* ptr = (*env)->GetByteArrayElements(env, data, NULL);
    const char* cPeer = (*env)->GetStringUTFChars(env, peerID, NULL);

    airloom_receive_bytes((const uint8_t*)ptr, (size_t)len, cPeer);

    (*env)->ReleaseByteArrayElements(env, data, ptr, JNI_ABORT);
    (*env)->ReleaseStringUTFChars(env, peerID, cPeer);
}

JNIEXPORT void JNICALL
Java_com_airloom_wrapper_AirloomNative_nativeSendVoice(JNIEnv* env, jobject thiz, jbyteArray audio, jint maxHops) {
    jsize len = (*env)->GetArrayLength(env, audio);
    jbyte* ptr = (*env)->GetByteArrayElements(env, audio, NULL);

    airloom_send_voice((const uint8_t*)ptr, (size_t)len, (uint8_t)maxHops);

    (*env)->ReleaseByteArrayElements(env, audio, ptr, JNI_ABORT);
}
