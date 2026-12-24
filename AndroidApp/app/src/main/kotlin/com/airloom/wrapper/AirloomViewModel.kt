package com.airloom.wrapper

import androidx.lifecycle.ViewModel
import org.json.JSONObject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.random.Random

const val MAX_SESSION_MEMBERS = 8
private const val CODE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"

enum class AirloomRoute {
    LOGIN,
    HOME,
    HOST_SESSION,
    JOIN_SESSION,
    SESSION_LOBBY,
    ACTIVE_SESSION,
    PROFILE,
}

enum class DeviceConnectionMode(
    val label: String,
    val subtitle: String,
) {
    ALL_PLATFORMS_BLE(
        label = "All Platforms (BLE)",
        subtitle = "PC, Mac, Linux, iPhone & Android via Bluetooth LE",
    ),
    DESKTOP_BLE(
        label = "PC / Mac / Linux (BLE)",
        subtitle = "WinRT • CoreBluetooth • BlueZ mesh",
    ),
    MOBILE_BLE(
        label = "iPhone ↔ Android (BLE)",
        subtitle = "Cross-platform mobile Bluetooth LE",
    ),
}

data class FriendEntry(
    val username: String,
    val isOnline: Boolean = true,
) {
    val initial: String
        get() = username.firstOrNull()?.uppercase() ?: "A"
}

data class SessionMember(
    val username: String,
    val isYou: Boolean = false,
    val isGuest: Boolean = false,
    val isHost: Boolean = false,
    val isOnline: Boolean = true,
) {
    val displayLabel: String
        get() = buildString {
            append(username)
            if (isYou) append(" (You)")
            else if (isGuest) append(" (Guest)")
        }
}

data class ChatMessage(
    val id: Long,
    val senderName: String,
    val text: String,
    val timestamp: String,
    val isOutgoing: Boolean,
    val attachmentLabel: String? = null,
)

data class SessionConfig(
    val name: String,
    val code: String,
    val connectionMode: DeviceConnectionMode,
    val allowLateJoin: Boolean,
    val members: List<SessionMember>,
)

data class AirloomUiState(
    // Navigation & Account Setup
    val currentRoute: AirloomRoute = AirloomRoute.LOGIN,
    val accessCode: String = "",
    val username: String = "john_doe",
    val isGuest: Boolean = false,
    val loginError: String? = null,
    val friends: List<FriendEntry> = defaultFriends(),
    val activeSession: SessionConfig? = null,
    val messages: List<ChatMessage> = emptyList(),
    val isWalkieTalkieOpen: Boolean = false,
    val upgradeDialogVisible: Boolean = false,
    val infoMessage: String? = null,

    // Existing Core / Audio / PTT state
    val localNodeId: Int = 0,
    val nativeBridgeReady: Boolean = false,
    val nativeBridgeError: String? = null,
    val transportAttached: Boolean = false,
    val bleTransportRunning: Boolean = false,
    val connectedPeerCount: Int = 0,
    val hasMicPermission: Boolean = false,
    val isTransmitting: Boolean = false,
    val activeSpeakerNodeId: Int = 0,
    val txLevel: Float = 0f,
    val rxLevel: Float = 0f,
    val maxHops: Int = 3,
    val loopbackTestEnabled: Boolean = false,
    val txFrameCount: Long = 0L,
    val rxFrameCount: Long = 0L,
    val broadcastPacketCount: Long = 0L,
    val lastPacketBytes: Int = 0,
    val errorMessage: String? = null,
)

private fun defaultFriends(): List<FriendEntry> = listOf(
    FriendEntry(username = "the_goat_buffer", isOnline = true),
    FriendEntry(username = "zestygoals", isOnline = true),
)

/**
 * Coordinates [AirloomNative] (Swift mesh router bridge), [AirloomAudioEngine] (PCM PTT audio),
 * and the end-user setup/session UI state for Jetpack Compose.
 */
class AirloomViewModel : ViewModel(), AirloomListener {

    private val nodeId: Int = Random.nextInt(1, Int.MAX_VALUE)
    private val sessionCodeRandom = SecureRandom()
    private var nextMessageId = 1L

    private val _uiState = MutableStateFlow(AirloomUiState(localNodeId = nodeId))
    val uiState: StateFlow<AirloomUiState> = _uiState.asStateFlow()

    /**
     * Optional hook for `AirloomTransport` (Wi-Fi Aware / BLE) to send encoded
     * `AirloomPacket` bytes emitted by the Swift router.
     */
    @Volatile
    var onOutgoingPacket: ((packetBytes: ByteArray, excludingPeerID: String?) -> Unit)? = null
        set(value) {
            field = value
            _uiState.update { it.copy(transportAttached = value != null) }
        }

    @Volatile
    var onOutgoingControl: ((json: String) -> Unit)? = null

    /** Optional hook persisted by MainActivity when the user logs in or signs out. */
    var onAccountChanged: ((accessCode: String?, username: String?) -> Unit)? = null

    private var airloomNative: AirloomNative? = null

    private val audioEngine = AirloomAudioEngine(
        onFrameCaptured = ::handleCapturedAudioFrame,
        onTxLevelChanged = { level ->
            _uiState.update { it.copy(txLevel = level) }
        },
        onIncomingAudio = { senderNodeId, level ->
            _uiState.update {
                it.copy(
                    activeSpeakerNodeId = senderNodeId,
                    rxLevel = level,
                )
            }
        },
        onError = { message ->
            _uiState.update { it.copy(errorMessage = message) }
        },
    )

    init {
        initializeNativeBridge()
    }

    private fun initializeNativeBridge() {
        val result = runCatching {
            AirloomNative(nodeId).also { bridge ->
                bridge.addListener(this)
                bridge.start()
            }
        }
        result.onSuccess { bridge ->
            airloomNative = bridge
            _uiState.update {
                it.copy(nativeBridgeReady = true, nativeBridgeError = null)
            }
        }.onFailure { error ->
            val reason = error.message ?: error.javaClass.simpleName
            _uiState.update {
                it.copy(
                    nativeBridgeReady = false,
                    nativeBridgeError = "Native bridge unavailable: $reason",
                )
            }
        }
    }

    // ---------- Setup & Navigation ----------

    fun hydrateSavedAccount(savedCode: String?, savedUsername: String?) {
        if (savedCode.isNullOrBlank()) return
        _uiState.update {
            if (it.currentRoute == AirloomRoute.LOGIN) {
                it.copy(
                    accessCode = savedCode.uppercase(Locale.US),
                    username = savedUsername?.takeIf { name -> name.isNotBlank() } ?: "john_doe",
                    isGuest = false,
                    currentRoute = AirloomRoute.HOME,
                )
            } else {
                it
            }
        }
    }

    fun loginWithAccessCode(rawCode: String) {
        val sanitized = rawCode.trim().uppercase(Locale.US).filter { it.isLetterOrDigit() }
        if (sanitized.length != 6) {
            _uiState.update {
                it.copy(loginError = "Enter the 6-character access code from your Airloom dashboard.")
            }
            return
        }
        val resolvedName = if (sanitized == "A1BCD4") "john_doe" else "user_${sanitized.takeLast(3).lowercase(Locale.US)}"
        _uiState.update {
            it.copy(
                accessCode = sanitized,
                username = resolvedName,
                isGuest = false,
                loginError = null,
                currentRoute = AirloomRoute.HOME,
            )
        }
        onAccountChanged?.invoke(sanitized, resolvedName)
    }

    fun openGuestJoin() {
        _uiState.update {
            it.copy(
                isGuest = true,
                loginError = null,
                currentRoute = AirloomRoute.JOIN_SESSION,
            )
        }
    }

    fun clearLoginError() {
        _uiState.update { it.copy(loginError = null) }
    }

    fun navigateTo(route: AirloomRoute) {
        if (route != AirloomRoute.ACTIVE_SESSION) {
            endPushToTalk()
        }
        _uiState.update {
            it.copy(
                currentRoute = route,
                isWalkieTalkieOpen = if (route == AirloomRoute.ACTIVE_SESSION) it.isWalkieTalkieOpen else false,
            )
        }
    }

    fun goBack() {
        val state = _uiState.value
        when (state.currentRoute) {
            AirloomRoute.HOST_SESSION -> navigateTo(AirloomRoute.HOME)
            AirloomRoute.JOIN_SESSION -> navigateTo(if (state.accessCode.isBlank()) AirloomRoute.LOGIN else AirloomRoute.HOME)
            AirloomRoute.SESSION_LOBBY -> navigateTo(AirloomRoute.HOST_SESSION)
            AirloomRoute.ACTIVE_SESSION -> leaveSession()
            AirloomRoute.PROFILE -> navigateTo(AirloomRoute.HOME)
            AirloomRoute.HOME, AirloomRoute.LOGIN -> Unit
        }
    }

    fun startHostingSession(
        sessionName: String,
        connectionMode: DeviceConnectionMode,
        allowLateJoin: Boolean,
    ) {
        val state = _uiState.value
        val cleanName = sessionName.trim().ifBlank { "${state.username}'s session" }
        val code = generateSessionCode()
        val hostMember = SessionMember(
            username = state.username,
            isYou = true,
            isGuest = false,
            isHost = true,
        )
        val previewGuest = SessionMember(
            username = "Broski",
            isYou = false,
            isGuest = true,
            isHost = false,
        )
        _uiState.update {
            it.copy(
                activeSession = SessionConfig(
                    name = cleanName,
                    code = code,
                    connectionMode = connectionMode,
                    allowLateJoin = allowLateJoin,
                    members = listOf(hostMember, previewGuest),
                ),
                messages = seedSessionMessages(otherName = "Broski"),
                currentRoute = AirloomRoute.SESSION_LOBBY,
                infoMessage = null,
            )
        }
    }

    fun startSessionWithFriend(friend: FriendEntry) {
        val state = _uiState.value
        val sessionName = "${state.username} & ${friend.username}"
        val session = SessionConfig(
            name = sessionName,
            code = generateSessionCode(),
            connectionMode = DeviceConnectionMode.ALL_PLATFORMS_BLE,
            allowLateJoin = true,
            members = listOf(
                SessionMember(username = state.username, isYou = true, isHost = true),
                SessionMember(username = friend.username, isOnline = friend.isOnline),
            ),
        )
        _uiState.update {
            it.copy(
                activeSession = session,
                messages = seedSessionMessages(otherName = friend.username),
                currentRoute = AirloomRoute.ACTIVE_SESSION,
            )
        }
    }

    fun joinSessionWithCode(rawCode: String, displayName: String) {
        val cleanCode = rawCode.trim().uppercase(Locale.US).filter { it.isLetterOrDigit() }
        if (cleanCode.length != 6) {
            _uiState.update {
                it.copy(errorMessage = "Enter a valid 6-character session code (e.g. Y9QZ3X).")
            }
            return
        }
        val state = _uiState.value
        val finalName = displayName.trim().ifBlank {
            if (state.isGuest) "Guest_${cleanCode.takeLast(2)}" else state.username
        }
        val isGuestUser = state.accessCode.isBlank()
        val session = SessionConfig(
            name = "John_Doe's session",
            code = cleanCode,
            connectionMode = DeviceConnectionMode.ALL_PLATFORMS_BLE,
            allowLateJoin = true,
            members = listOf(
                SessionMember(username = "john_doe", isHost = true),
                SessionMember(username = finalName, isYou = true, isGuest = isGuestUser),
            ),
        )
        _uiState.update {
            it.copy(
                username = finalName,
                isGuest = isGuestUser,
                activeSession = session,
                messages = seedSessionMessages(otherName = "john_doe"),
                currentRoute = AirloomRoute.ACTIVE_SESSION,
                errorMessage = null,
            )
        }
    }

    fun enterActiveSession() {
        if (_uiState.value.activeSession != null) {
            _uiState.update { it.copy(currentRoute = AirloomRoute.ACTIVE_SESSION) }
        }
    }

    fun leaveSession() {
        endPushToTalk()
        val target = if (_uiState.value.accessCode.isBlank()) AirloomRoute.LOGIN else AirloomRoute.HOME
        _uiState.update {
            it.copy(
                activeSession = null,
                isWalkieTalkieOpen = false,
                currentRoute = target,
            )
        }
    }

    fun sendMessage(rawText: String) {
        val text = rawText.trim()
        if (text.isEmpty()) return
        val sender = _uiState.value.username
        val message = ChatMessage(
            id = nextMessageId++,
            senderName = sender,
            text = text,
            timestamp = currentClockLabel(),
            isOutgoing = true,
        )
        _uiState.update { it.copy(messages = it.messages + message) }
        onOutgoingControl?.invoke(
            JSONObject()
                .put("type", "chat")
                .put("sender", sender)
                .put("text", text)
                .put("timestamp", message.timestamp)
                .toString(),
        )
    }

    fun sendQuickAttachment(label: String) {
        val sender = _uiState.value.username
        val message = ChatMessage(
            id = nextMessageId++,
            senderName = sender,
            text = "",
            timestamp = currentClockLabel(),
            isOutgoing = true,
            attachmentLabel = label,
        )
        _uiState.update { it.copy(messages = it.messages + message) }
        onOutgoingControl?.invoke(
            JSONObject()
                .put("type", "attachment")
                .put("sender", sender)
                .put("label", label)
                .put("timestamp", message.timestamp)
                .toString(),
        )
    }

    fun toggleWalkieTalkie(open: Boolean) {
        if (!open) {
            endPushToTalk()
        }
        _uiState.update { it.copy(isWalkieTalkieOpen = open) }
    }

    fun setUpgradeDialogVisible(visible: Boolean) {
        _uiState.update { it.copy(upgradeDialogVisible = visible) }
    }

    fun showInfo(message: String) {
        _uiState.update { it.copy(infoMessage = message) }
    }

    fun clearInfo() {
        _uiState.update { it.copy(infoMessage = null) }
    }

    fun signOut() {
        endPushToTalk()
        onAccountChanged?.invoke(null, null)
        _uiState.update {
            it.copy(
                accessCode = "",
                username = "john_doe",
                isGuest = false,
                activeSession = null,
                isWalkieTalkieOpen = false,
                loginError = null,
                currentRoute = AirloomRoute.LOGIN,
            )
        }
    }

    // ---------- Existing Mesh & Audio Engine ----------

    /** Feed raw bytes from an external BLE / Wi-Fi Aware transport into the Swift router. */
    fun onIncomingTransportBytes(bytes: ByteArray, fromPeerID: String) {
        airloomNative?.feedIncomingBytes(bytes, fromPeerID)
    }

    fun onIncomingControlJson(json: String) {
        val payload = runCatching { JSONObject(json) }.getOrNull() ?: return
        val sender = payload.optString("sender").take(40).ifBlank { "Nearby member" }
        val timestamp = payload.optString("timestamp").take(32).ifBlank { currentClockLabel() }
        val message = when (payload.optString("type")) {
            "chat" -> {
                val text = payload.optString("text").take(2_000)
                if (text.isBlank()) return
                ChatMessage(
                    id = nextMessageId++,
                    senderName = sender,
                    text = text,
                    timestamp = timestamp,
                    isOutgoing = false,
                )
            }
            "attachment" -> {
                val label = payload.optString("label").take(120)
                if (label.isBlank()) return
                ChatMessage(
                    id = nextMessageId++,
                    senderName = sender,
                    text = "",
                    timestamp = timestamp,
                    isOutgoing = false,
                    attachmentLabel = label,
                )
            }
            else -> return
        }
        _uiState.update { it.copy(messages = it.messages + message) }
    }

    fun setBleTransportState(running: Boolean, peerCount: Int) {
        _uiState.update {
            it.copy(bleTransportRunning = running, connectedPeerCount = peerCount.coerceAtLeast(0))
        }
    }

    fun reportTransportError(message: String) {
        _uiState.update { it.copy(errorMessage = message) }
    }

    fun setMicPermissionGranted(granted: Boolean) {
        _uiState.update { it.copy(hasMicPermission = granted) }
    }

    fun setMaxHops(hops: Int) {
        _uiState.update { it.copy(maxHops = hops.coerceIn(1, 5)) }
    }

    fun setLoopbackTestEnabled(enabled: Boolean) {
        _uiState.update { it.copy(loopbackTestEnabled = enabled) }
    }

    fun clearError() {
        _uiState.update { it.copy(errorMessage = null) }
    }

    fun beginPushToTalk() {
        val state = _uiState.value
        if (!state.hasMicPermission) {
            _uiState.update {
                it.copy(errorMessage = "Grant microphone permission to use push-to-talk")
            }
            return
        }
        if (!state.loopbackTestEnabled && !state.nativeBridgeReady) {
            _uiState.update {
                it.copy(
                    errorMessage = "Swift mesh core is not loaded. Enable Loopback Test to verify audio.",
                )
            }
            return
        }
        if (!state.loopbackTestEnabled && !state.bleTransportRunning) {
            _uiState.update {
                it.copy(errorMessage = "Bluetooth mesh transport is not ready. Rejoin the session and try again.")
            }
            return
        }
        if (state.loopbackTestEnabled) {
            audioEngine.startPlayback()
        }
        val started = audioEngine.startTransmit()
        if (started) {
            _uiState.update { it.copy(isTransmitting = true, errorMessage = null) }
        }
    }

    fun endPushToTalk() {
        if (!_uiState.value.isTransmitting && !audioEngine.transmitting) return
        audioEngine.stopTransmit()
        _uiState.update { it.copy(isTransmitting = false, txLevel = 0f) }
    }

    private fun handleCapturedAudioFrame(pcmBytes: ByteArray) {
        val snapshot = _uiState.value
        if (snapshot.loopbackTestEnabled) {
            audioEngine.enqueuePlayback(pcmBytes, nodeId)
            _uiState.update {
                it.copy(
                    txFrameCount = it.txFrameCount + 1,
                    rxFrameCount = it.rxFrameCount + 1,
                )
            }
            return
        }

        val bridge = airloomNative
        if (bridge != null) {
            bridge.broadcastVoice(AirloomAudioCodec.encode(pcmBytes), snapshot.maxHops)
            _uiState.update { it.copy(txFrameCount = it.txFrameCount + 1) }
        } else {
            _uiState.update {
                it.copy(
                    errorMessage = "Swift mesh core is not loaded. Enable Loopback Test to verify audio.",
                )
            }
        }
    }

    // AirloomListener — invoked on Swift/JNI threads
    override fun onBroadcastPacket(packetBytes: ByteArray, excludingPeerID: String?) {
        _uiState.update {
            it.copy(
                broadcastPacketCount = it.broadcastPacketCount + 1,
                lastPacketBytes = packetBytes.size,
            )
        }
        onOutgoingPacket?.invoke(packetBytes, excludingPeerID)
    }

    override fun onAudioReceived(pcmBytes: ByteArray, senderNodeID: Int) {
        _uiState.update { it.copy(rxFrameCount = it.rxFrameCount + 1) }
        audioEngine.enqueuePlayback(AirloomAudioCodec.decode(pcmBytes), senderNodeID)
    }

    override fun onCleared() {
        super.onCleared()
        airloomNative?.removeListener(this)
        audioEngine.release()
    }

    private fun seedSessionMessages(otherName: String): List<ChatMessage> {
        val now = currentClockLabel()
        return listOf(
            ChatMessage(
                id = nextMessageId++,
                senderName = _uiState.value.username,
                text = "hi",
                timestamp = now,
                isOutgoing = true,
            ),
            ChatMessage(
                id = nextMessageId++,
                senderName = otherName,
                text = "hi",
                timestamp = now,
                isOutgoing = false,
            ),
            ChatMessage(
                id = nextMessageId++,
                senderName = _uiState.value.username,
                text = "LOL 😂",
                timestamp = now,
                isOutgoing = true,
            ),
        )
    }

    private fun generateSessionCode(): String {
        return buildString {
            repeat(6) {
                append(CODE_ALPHABET[sessionCodeRandom.nextInt(CODE_ALPHABET.length)])
            }
        }
    }

    private fun currentClockLabel(): String {
        return SimpleDateFormat("h:mm a", Locale.US).format(Date())
    }
}

fun formatNodeId(nodeId: Int): String {
    return "0x" + nodeId.toUInt().toString(16).uppercase().padStart(8, '0')
}
