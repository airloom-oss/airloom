package com.airloom.wrapper

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Binder
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import java.util.Locale

class AirloomMeshService : Service() {
    companion object {
        const val ACTION_START = "com.airloom.wrapper.action.START_MESH"
        const val ACTION_STOP = "com.airloom.wrapper.action.STOP_MESH"
        const val EXTRA_SESSION_CODE = "session_code"

        private const val CHANNEL_ID = "airloom_mesh"
        private const val NOTIFICATION_ID = 1001
    }

    interface Listener {
        fun onMeshPacketReceived(packetBytes: ByteArray, peerId: String)
        fun onControlJsonReceived(json: String, peerId: String)
        fun onPeerCountChanged(count: Int)
        fun onTransportError(message: String)
    }

    inner class LocalBinder : Binder() {
        val service: AirloomMeshService
            get() = this@AirloomMeshService
    }

    private val binder = LocalBinder()
    @Volatile
    var listener: Listener? = null

    private lateinit var transport: AirloomTransport

    val isTransportRunning: Boolean
        get() = ::transport.isInitialized && transport.isRunning

    val connectedPeerCount: Int
        get() = if (::transport.isInitialized) transport.connectedPeerCount else 0

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        transport = AirloomTransport(
            context = this,
            onMeshPacketReceived = { packet, peer -> listener?.onMeshPacketReceived(packet, peer) },
            onControlJsonReceived = { json, peer -> listener?.onControlJsonReceived(json, peer) },
            onPeerCountChanged = { count -> listener?.onPeerCountChanged(count) },
            onTransportError = { message -> listener?.onTransportError(message) },
        )
    }

    override fun onBind(intent: Intent?): IBinder = binder

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                val code = intent.getStringExtra(EXTRA_SESSION_CODE)
                if (code.isNullOrBlank()) {
                    listener?.onTransportError("A session code is required to start mesh transport.")
                    stopSession(startId)
                } else {
                    startSession(code, startId)
                }
            }
            ACTION_STOP -> stopSession(startId)
            else -> stopSelf(startId)
        }
        return START_NOT_STICKY
    }

    fun sendMeshPacket(packetBytes: ByteArray, excludingPeerID: String?) {
        transport.sendMeshPacket(packetBytes, excludingPeerID)
    }

    fun sendControlJson(json: String) {
        transport.sendControlJson(json)
    }

    private fun startSession(rawCode: String, startId: Int) {
        val code = rawCode.trim().uppercase(Locale.US)
        if (!code.matches(Regex("[A-Z0-9]{6}"))) {
            listener?.onTransportError("Session code must contain exactly six letters or digits.")
            stopSession(startId)
            return
        }

        try {
            enterForeground()
            transport.setSession(code)
            if (transport.start()) {
                listener?.onPeerCountChanged(transport.connectedPeerCount)
            } else {
                stopSession(startId)
            }
        } catch (error: Exception) {
            listener?.onTransportError(error.message ?: "Unable to start Bluetooth mesh transport.")
            stopSession(startId)
        }
    }

    private fun stopSession(startId: Int) {
        if (::transport.isInitialized) {
            transport.stop()
            transport.setSession(null)
        }
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf(startId)
    }

    private fun enterForeground() {
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE,
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun buildNotification(): Notification {
        val openApp = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Airloom mesh active")
            .setContentText("Bluetooth session transport is running")
            .setContentIntent(openApp)
            .setOngoing(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Airloom mesh",
                NotificationManager.IMPORTANCE_LOW,
            )
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    override fun onDestroy() {
        if (::transport.isInitialized) {
            transport.stop()
            transport.setSession(null)
        }
        listener = null
        super.onDestroy()
    }
}
