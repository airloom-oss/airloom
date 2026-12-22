package com.airloom.wrapper

import java.util.concurrent.CopyOnWriteArrayList

interface AirloomListener {
    fun onBroadcastPacket(packetBytes: ByteArray, excludingPeerID: String?)
    fun onAudioReceived(pcmBytes: ByteArray, senderNodeID: Int)
}

class AirloomNative(val localNodeID: Int) {
    private val listeners = CopyOnWriteArrayList<AirloomListener>()
    private var isInitialized = false

    companion object {
        init {
            // Load Swift runtime dependencies in order before libAirloomCore.so
            val libs = listOf(
                "BlocksRuntime",
                "dispatch",
                "swiftCore",
                "swift_Concurrency",
                "swift_StringProcessing",
                "swift_RegexParser",
                "swiftDispatch",
                "FoundationEssentials",
                "FoundationInternationalization",
                "Foundation",
                "swiftAndroid",
                "AirloomCore",
                "airloom_jni"
            )
            libs.forEach { System.loadLibrary(it) }
        }
    }

    fun addListener(listener: AirloomListener) {
        listeners.add(listener)
    }

    fun removeListener(listener: AirloomListener) {
        listeners.remove(listener)
    }

    fun start() {
        if (!isInitialized) {
            nativeInit(localNodeID)
            isInitialized = true
        }
    }

    /** Feed raw bytes received from Wi-Fi Aware or Bluetooth LE into the Swift mesh router */
    fun feedIncomingBytes(bytes: ByteArray, fromPeerID: String) {
        if (!isInitialized) return
        nativeReceiveBytes(bytes, fromPeerID)
    }

    /** Send a local voice audio frame across the mesh (defaults to 3 hops) */
    fun broadcastVoice(pcmBytes: ByteArray, maxHops: Int = 3) {
        if (!isInitialized) return
        nativeSendVoice(pcmBytes, maxHops)
    }

    // Invoked automatically by airloom_jni.c when Swift wants to relay or play audio
    @Suppress("unused")
    private fun onSwiftBroadcast(data: ByteArray, excludingPeerID: String?) {
        listeners.forEach { it.onBroadcastPacket(data, excludingPeerID) }
    }

    @Suppress("unused")
    private fun onSwiftAudioReceived(audioBytes: ByteArray, senderID: Int) {
        listeners.forEach { it.onAudioReceived(audioBytes, senderID) }
    }

    private external fun nativeInit(nodeID: Int)
    private external fun nativeReceiveBytes(data: ByteArray, peerID: String)
    private external fun nativeSendVoice(audio: ByteArray, maxHops: Int)
}
