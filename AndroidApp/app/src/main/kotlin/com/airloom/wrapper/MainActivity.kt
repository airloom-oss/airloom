package com.airloom.wrapper

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationDrawerItemDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.ContextCompat.startForegroundService
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.airloom.wrapper.ui.ActiveSessionScreen
import com.airloom.wrapper.ui.AirloomColors
import com.airloom.wrapper.ui.AirloomLogoMark
import com.airloom.wrapper.ui.AirloomTheme
import com.airloom.wrapper.ui.HomeScreen
import com.airloom.wrapper.ui.HostSessionScreen
import com.airloom.wrapper.ui.JoinSessionScreen
import com.airloom.wrapper.ui.LoginScreen
import com.airloom.wrapper.ui.ProfileScreen
import com.airloom.wrapper.ui.SessionLobbyScreen
import kotlinx.coroutines.launch

private const val PREFS_NAME = "airloom_setup_prefs"
private const val KEY_ACCESS_CODE = "access_code"
private const val KEY_USERNAME = "username"

class MainActivity : ComponentActivity() {

    private val viewModel: AirloomViewModel by viewModels()
    private var meshService: AirloomMeshService? = null
    private var meshServiceBound = false

    private val meshServiceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            val localBinder = service as? AirloomMeshService.LocalBinder ?: return
            meshService = localBinder.service
            meshService?.listener = object : AirloomMeshService.Listener {
                override fun onMeshPacketReceived(packetBytes: ByteArray, peerId: String) {
                    viewModel.onIncomingTransportBytes(packetBytes, peerId)
                }

                override fun onControlJsonReceived(json: String, peerId: String) {
                    viewModel.onIncomingControlJson(json)
                }

                override fun onPeerCountChanged(count: Int) {
                    viewModel.setBleTransportState(meshService?.isTransportRunning == true, count)
                }

                override fun onTransportError(message: String) {
                    viewModel.reportTransportError(message)
                }
            }
            viewModel.onOutgoingPacket = { packet, excludedPeer ->
                meshService?.sendMeshPacket(packet, excludedPeer)
            }
            viewModel.onOutgoingControl = { json -> meshService?.sendControlJson(json) }
            viewModel.setBleTransportState(
                running = meshService?.isTransportRunning == true,
                peerCount = meshService?.connectedPeerCount ?: 0,
            )
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            meshService?.listener = null
            meshService = null
            viewModel.onOutgoingPacket = null
            viewModel.onOutgoingControl = null
            viewModel.setBleTransportState(running = false, peerCount = 0)
        }
    }

    private fun requiredRuntimePermissions(): Array<String> = buildList {
        add(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            add(Manifest.permission.BLUETOOTH_SCAN)
            add(Manifest.permission.BLUETOOTH_ADVERTISE)
            add(Manifest.permission.BLUETOOTH_CONNECT)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            add(Manifest.permission.NEARBY_WIFI_DEVICES)
        } else {
            add(Manifest.permission.ACCESS_FINE_LOCATION)
        }
    }.toTypedArray()

    private fun hasMicPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED
    }

    private fun hasBluetoothPermissions(): Boolean {
        val required = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            listOf(
                Manifest.permission.BLUETOOTH_SCAN,
                Manifest.permission.BLUETOOTH_ADVERTISE,
                Manifest.permission.BLUETOOTH_CONNECT,
            )
        } else {
            listOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }
        return required.all { permission ->
            ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED
        }
    }

    private fun startMeshService(sessionCode: String) {
        val intent = Intent(this, AirloomMeshService::class.java).apply {
            action = AirloomMeshService.ACTION_START
            putExtra(AirloomMeshService.EXTRA_SESSION_CODE, sessionCode)
        }
        startForegroundService(this, intent)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AirloomColors.Background.toArgb()),
            navigationBarStyle = SystemBarStyle.dark(AirloomColors.Background.toArgb()),
        )

        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        viewModel.onAccountChanged = { code, name ->
            prefs.edit().apply {
                if (code == null) {
                    remove(KEY_ACCESS_CODE)
                    remove(KEY_USERNAME)
                } else {
                    putString(KEY_ACCESS_CODE, code)
                    putString(KEY_USERNAME, name)
                }
            }.apply()
        }
        viewModel.hydrateSavedAccount(
            savedCode = prefs.getString(KEY_ACCESS_CODE, null),
            savedUsername = prefs.getString(KEY_USERNAME, null),
        )
        viewModel.setMicPermissionGranted(hasMicPermission())

        setContent {
            val state by viewModel.uiState.collectAsStateWithLifecycle()
            val drawerState = rememberDrawerState(DrawerValue.Closed)
            val snackbarHostState = remember { SnackbarHostState() }
            val scope = rememberCoroutineScope()

            val permissionLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.RequestMultiplePermissions(),
            ) { results ->
                val micGranted = results[Manifest.permission.RECORD_AUDIO] ?: hasMicPermission()
                viewModel.setMicPermissionGranted(micGranted)
                val activeCode = viewModel.uiState.value.activeSession?.code
                if (activeCode != null && hasBluetoothPermissions()) {
                    startMeshService(activeCode)
                }
            }

            LaunchedEffect(Unit) {
                if (!hasMicPermission()) {
                    permissionLauncher.launch(requiredRuntimePermissions())
                }
            }

            LaunchedEffect(state.activeSession?.code) {
                val sessionCode = state.activeSession?.code
                if (sessionCode == null) {
                    startService(
                        Intent(this@MainActivity, AirloomMeshService::class.java).apply {
                            action = AirloomMeshService.ACTION_STOP
                        },
                    )
                } else if (hasBluetoothPermissions()) {
                    startMeshService(sessionCode)
                } else {
                    viewModel.reportTransportError("Bluetooth permissions are required to join a mesh session.")
                    permissionLauncher.launch(requiredRuntimePermissions())
                }
            }

            LaunchedEffect(state.infoMessage) {
                val msg = state.infoMessage ?: return@LaunchedEffect
                snackbarHostState.showSnackbar(msg)
                viewModel.clearInfo()
            }

            BackHandler(enabled = state.currentRoute != AirloomRoute.LOGIN && state.currentRoute != AirloomRoute.HOME) {
                viewModel.goBack()
            }

            AirloomTheme {
                ModalNavigationDrawer(
                    drawerState = drawerState,
                    gesturesEnabled = state.currentRoute == AirloomRoute.HOME,
                    drawerContent = {
                        ModalDrawerSheet(
                            drawerContainerColor = AirloomColors.Surface,
                            drawerContentColor = AirloomColors.TextPrimary,
                        ) {
                            Column(modifier = Modifier.padding(20.dp)) {
                                AirloomLogoMark(size = 48.dp, showContainer = true)
                                Spacer(modifier = Modifier.height(10.dp))
                                Text(
                                    text = "Airloom",
                                    style = MaterialTheme.typography.headlineMedium,
                                    color = AirloomColors.TextPrimary,
                                )
                                Text(
                                    text = state.username,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = AirloomColors.MeshCyan,
                                )
                            }
                            HorizontalDivider(color = AirloomColors.Border)
                            Spacer(modifier = Modifier.height(8.dp))

                            val itemColors = NavigationDrawerItemDefaults.colors(
                                selectedContainerColor = AirloomColors.SignalOrangeDim,
                                selectedTextColor = AirloomColors.SignalOrange,
                                unselectedTextColor = AirloomColors.TextPrimary,
                            )

                            NavigationDrawerItem(
                                label = { Text("Home") },
                                selected = state.currentRoute == AirloomRoute.HOME,
                                onClick = {
                                    scope.launch { drawerState.close() }
                                    viewModel.navigateTo(AirloomRoute.HOME)
                                },
                                colors = itemColors,
                                modifier = Modifier.padding(horizontal = 12.dp),
                            )
                            NavigationDrawerItem(
                                label = { Text("Host a session") },
                                selected = state.currentRoute == AirloomRoute.HOST_SESSION,
                                onClick = {
                                    scope.launch { drawerState.close() }
                                    viewModel.navigateTo(AirloomRoute.HOST_SESSION)
                                },
                                colors = itemColors,
                                modifier = Modifier.padding(horizontal = 12.dp),
                            )
                            NavigationDrawerItem(
                                label = { Text("Join a session") },
                                selected = state.currentRoute == AirloomRoute.JOIN_SESSION,
                                onClick = {
                                    scope.launch { drawerState.close() }
                                    viewModel.navigateTo(AirloomRoute.JOIN_SESSION)
                                },
                                colors = itemColors,
                                modifier = Modifier.padding(horizontal = 12.dp),
                            )
                            NavigationDrawerItem(
                                label = { Text("Profile & Mesh Diagnostics") },
                                selected = state.currentRoute == AirloomRoute.PROFILE,
                                onClick = {
                                    scope.launch { drawerState.close() }
                                    viewModel.navigateTo(AirloomRoute.PROFILE)
                                },
                                colors = itemColors,
                                modifier = Modifier.padding(horizontal = 12.dp),
                            )
                            NavigationDrawerItem(
                                label = { Text("Sign out") },
                                selected = false,
                                onClick = {
                                    scope.launch { drawerState.close() }
                                    viewModel.signOut()
                                },
                                colors = itemColors,
                                modifier = Modifier.padding(horizontal = 12.dp),
                            )
                        }
                    },
                ) {
                    Box(modifier = Modifier.fillMaxSize()) {
                        when (state.currentRoute) {
                            AirloomRoute.LOGIN -> LoginScreen(
                                errorMessage = state.loginError,
                                onSubmitAccessCode = viewModel::loginWithAccessCode,
                                onJoinAsGuest = viewModel::openGuestJoin,
                                onClearError = viewModel::clearLoginError,
                            )

                            AirloomRoute.HOME -> HomeScreen(
                                username = state.username,
                                friends = state.friends,
                                currentRoute = state.currentRoute,
                                onOpenMenu = { scope.launch { drawerState.open() } },
                                onHostSession = { viewModel.navigateTo(AirloomRoute.HOST_SESSION) },
                                onJoinSession = { viewModel.navigateTo(AirloomRoute.JOIN_SESSION) },
                                onStartWithFriend = viewModel::startSessionWithFriend,
                                onUpgradeClick = { viewModel.setUpgradeDialogVisible(true) },
                                onNavigate = viewModel::navigateTo,
                            )

                            AirloomRoute.HOST_SESSION -> HostSessionScreen(
                                defaultUsername = state.username,
                                onBack = viewModel::goBack,
                                onStartHosting = viewModel::startHostingSession,
                            )

                            AirloomRoute.JOIN_SESSION -> JoinSessionScreen(
                                isGuest = state.accessCode.isBlank(),
                                defaultDisplayName = state.username,
                                errorMessage = state.errorMessage,
                                onBack = viewModel::goBack,
                                onJoin = viewModel::joinSessionWithCode,
                                onClearError = viewModel::clearError,
                            )

                            AirloomRoute.SESSION_LOBBY -> {
                                val session = state.activeSession
                                if (session != null) {
                                    SessionLobbyScreen(
                                        session = session,
                                        onBack = viewModel::goBack,
                                        onStartSession = viewModel::enterActiveSession,
                                        onCodeCopied = viewModel::showInfo,
                                    )
                                } else {
                                    LaunchedEffect(Unit) { viewModel.navigateTo(AirloomRoute.HOME) }
                                }
                            }

                            AirloomRoute.ACTIVE_SESSION -> {
                                val session = state.activeSession
                                if (session != null) {
                                    ActiveSessionScreen(
                                        session = session,
                                        state = state,
                                        onSendMessage = viewModel::sendMessage,
                                        onSendAttachment = viewModel::sendQuickAttachment,
                                        onToggleWalkieTalkie = viewModel::toggleWalkieTalkie,
                                        onPttPressed = viewModel::beginPushToTalk,
                                        onPttReleased = viewModel::endPushToTalk,
                                        onMaxHopsSelected = viewModel::setMaxHops,
                                        onLoopbackToggled = viewModel::setLoopbackTestEnabled,
                                        onRequestPermissions = {
                                            permissionLauncher.launch(requiredRuntimePermissions())
                                        },
                                        onDismissError = viewModel::clearError,
                                        onLeaveSession = viewModel::leaveSession,
                                    )
                                } else {
                                    LaunchedEffect(Unit) { viewModel.navigateTo(AirloomRoute.HOME) }
                                }
                            }

                            AirloomRoute.PROFILE -> ProfileScreen(
                                state = state,
                                onBack = viewModel::goBack,
                                onHostSession = { viewModel.navigateTo(AirloomRoute.HOST_SESSION) },
                                onNavigate = viewModel::navigateTo,
                                onMaxHopsSelected = viewModel::setMaxHops,
                                onLoopbackToggled = viewModel::setLoopbackTestEnabled,
                                onCodeCopied = viewModel::showInfo,
                                onSignOut = viewModel::signOut,
                            )
                        }

                        SnackbarHost(
                            hostState = snackbarHostState,
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(bottom = 72.dp),
                        )
                    }
                }

                if (state.upgradeDialogVisible) {
                    AlertDialog(
                        onDismissRequest = { viewModel.setUpgradeDialogVisible(false) },
                        containerColor = AirloomColors.Surface,
                        titleContentColor = AirloomColors.TextPrimary,
                        textContentColor = AirloomColors.TextSecondary,
                        title = { Text("Airloom Pro (Preview)") },
                        text = {
                            Text(
                                "Up to 8 members per off-grid session, push-to-talk audio, and local messaging are included free. Billing and Pro features are planned for a future release.",
                            )
                        },
                        confirmButton = {
                            TextButton(onClick = { viewModel.setUpgradeDialogVisible(false) }) {
                                Text("Got it", color = AirloomColors.SignalOrange)
                            }
                        },
                    )
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        meshServiceBound = bindService(
            Intent(this, AirloomMeshService::class.java),
            meshServiceConnection,
            Context.BIND_AUTO_CREATE,
        )
    }

    override fun onStop() {
        if (meshServiceBound) {
            meshService?.listener = null
            viewModel.onOutgoingPacket = null
            viewModel.onOutgoingControl = null
            unbindService(meshServiceConnection)
            meshServiceBound = false
            meshService = null
        }
        super.onStop()
    }

    override fun onPause() {
        super.onPause()
        // Never leave the microphone stuck open when backgrounding the app.
        viewModel.endPushToTalk()
    }
}
