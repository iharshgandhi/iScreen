package io.github.seancheung.airplayer

import android.content.ComponentName
import android.content.Intent
import android.content.ServiceConnection
import android.os.Bundle
import android.os.IBinder
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import io.github.seancheung.airplayer.security.ReceiverAccess
import io.github.seancheung.airplayer.service.AirPlayService
import io.github.seancheung.airplayer.ui.AccessApprovalOverlay
import io.github.seancheung.airplayer.ui.FirstRunConsentOverlay
import io.github.seancheung.airplayer.ui.MainScreen
import io.github.seancheung.airplayer.ui.theme.AirPlayTheme
import io.github.seancheung.airplayer.viewmodel.MainViewModel
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()
    private var service: AirPlayService? = null
    private val visible = mutableStateOf(false)
    private val lanConsentAccepted = mutableStateOf(false)
    private var bound = false
    private val logCallback: (String) -> Unit = { viewModel.addLog(it) }
    private val pinCallback: (String?) -> Unit = { viewModel.showPin(it) }

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            if (!bound) return
            val svc = (binder as? AirPlayService.LocalBinder)?.service ?: return
            service = svc
            svc.logCallback = logCallback
            svc.pinCallback = pinCallback
            viewModel.bindService(svc)
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                viewModel.onActivityStart()
            }
        }
        override fun onServiceDisconnected(name: ComponentName?) {
            service = null
            viewModel.unbindService()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        lanConsentAccepted.value = getSharedPreferences(CONSENT_PREFS, MODE_PRIVATE)
            .getBoolean(KEY_LAN_CONSENT, false)


        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    while (true) {
                        viewModel.updateFromService()
                        delay(200)
                    }
                }
                // Keep the display awake only while media is actively showing/playing;
                // a partial wake lock alone lets the TV screensaver/standby kick in.
                // Paused sessions (music with no audio packets, HLS with player paused)
                // let the TV sleep normally.
                combine(
                    viewModel.connectionCount,
                    viewModel.audioOnly,
                    viewModel.videoCasting,
                    viewModel.audioStreaming,
                    viewModel.hlsPlaying
                ) { conns, audioOnly, casting, streaming, hlsPlaying ->
                    when {
                        hlsPlaying -> true
                        audioOnly -> streaming // music: sleep once packets stop (pause)
                        conns == 0 -> false
                        casting -> false       // video cast idle/paused
                        else -> true           // mirroring / photos: screen is the content
                    }
                }.distinctUntilChanged().collect { active ->
                    if (active) {
                        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    } else {
                        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    }
                }
            }
        }

        setContent {
            if (visible.value) AirPlayTheme {
                if (lanConsentAccepted.value) {
                    val pendingPrompt by ReceiverAccess.pending.collectAsStateWithLifecycle()
                    MainScreen(
                        viewModel = viewModel,
                        onSurfaceAvailable = { viewModel.onSurfaceAvailable(it) },
                        onSurfaceDestroyed = { viewModel.onSurfaceDestroyed() },
                    )
                    pendingPrompt?.let { prompt ->
                        AccessApprovalOverlay(
                            promptId = prompt.id,
                            peer = prompt.peer,
                            onAllowOnce = { id -> ReceiverAccess.respond(id, allow = true) },
                            onDecline = { id -> ReceiverAccess.respond(id, allow = false) },
                        )
                    }
                } else {
                    FirstRunConsentOverlay(
                        onEnableReceiver = ::acceptLanConsent,
                        onExit = ::finish,
                    )
                }
            }
        }
    }

    private fun acceptLanConsent() {
        getSharedPreferences(CONSENT_PREFS, MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_LAN_CONSENT, true)
            .apply()
        lanConsentAccepted.value = true
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            bindAirPlayService()
        }
    }

    private fun bindAirPlayService() {
        if (bound) return
        bound = bindService(Intent(this, AirPlayService::class.java), connection, BIND_AUTO_CREATE)
    }

    override fun onStart() {
        super.onStart()
        visible.value = true
        if (lanConsentAccepted.value) {
            bindAirPlayService()
        }
    }

    override fun onStop() {
        ReceiverAccess.cancelAll()
        visible.value = false
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (isChangingConfigurations) viewModel.onConfigChangeDestroy()
        viewModel.onActivityStop(isChangingConfigurations)
        service?.let {
            it.logCallback = null
            it.pinCallback = null
        }
        viewModel.unbindService()
        service = null
        if (bound) {
            bound = false
            unbindService(connection)
        }
        super.onStop()
    }

    private companion object {
        const val CONSENT_PREFS = "receiver_consent"
        const val KEY_LAN_CONSENT = "lan_consent_accepted"
    }
}
