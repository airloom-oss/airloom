# Keep JNI bridge class and callback methods invoked from airloom_jni.c
-keep class com.airloom.wrapper.AirloomNative {
    private external <methods>;
    private void onSwiftBroadcast(byte[], java.lang.String);
    private void onSwiftAudioReceived(byte[], int);
}

-keep interface com.airloom.wrapper.AirloomListener { *; }
