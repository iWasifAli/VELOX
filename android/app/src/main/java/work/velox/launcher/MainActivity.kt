package work.velox.launcher

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.setValue
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import work.velox.launcher.diagnostics.DiagnosticStorage
import work.velox.launcher.updates.PanelUpdater
import androidx.lifecycle.compose.collectAsStateWithLifecycle

class MainActivity : ComponentActivity() {
    // One opportunity per process. Rotation, unlocking and returning from another app never replay it.
    private companion object { var cold = true }
    private var openingAt by mutableLongStateOf(-1L)
    private val drivers by viewModels<work.velox.launcher.profile.DriverHost>()
    private val cockpit get() = drivers.cockpit
    private var diagnosticExportCockpit: Cockpit? = null
    private val musicFolder = registerForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        cockpit.music.receivedFolder(uri)
        if (uri != null) cockpit.notify("Return to Music to confirm access")
    }
    private val diagnosticExport = registerForActivityResult(
        object : ActivityResultContracts.CreateDocument("application/json") {
            override fun createIntent(context: android.content.Context, input: String) =
                super.createIntent(context, input).putExtra(Intent.EXTRA_LOCAL_ONLY, true)
        }
    ) { uri ->
        val launching = diagnosticExportCockpit
        diagnosticExportCockpit = null
        if (launching == null || drivers.cockpit !== launching) {
            if (uri != null && uri.scheme == "content") {
                val app = application
                lifecycleScope.launch(Dispatchers.IO + NonCancellable) {
                    DiagnosticStorage.deleteExport(app, uri)
                }
            }
            return@registerForActivityResult
        }
        launching.receiveDiagnosticDestination(uri)
    }
    private val location = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        if (result[Manifest.permission.ACCESS_FINE_LOCATION] != true) {
            cockpit.notify("Precise GPS unavailable. Driving controls still work")
        }
    }
    private val microphone = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { allowed ->
        cockpit.notify(if (allowed) "Tap Voice to speak" else "Microphone off. Use the dock")
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (cold && savedInstanceState == null) openingAt = SystemClock.elapsedRealtime()
        cold = false
        DiagnosticStorage.installCrashHandler(application)
        PanelUpdater.start(application)
        enableEdgeToEdge()
        setContent {
            val selected = drivers.cockpit
            androidx.compose.runtime.key(selected) {
                androidx.compose.runtime.LaunchedEffect(selected) {
                    if (hasWindowFocus() && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) activate()
                }
                val screen = selected.screen.collectAsStateWithLifecycle().value
                val online = selected.assistant.state.collectAsStateWithLifecycle().value.active
                BackHandler(enabled = screen.page != Page.Drive || screen.listening || online || selected.appReview != null) { selected.drive() }
                Dashboard(
                    screen, selected,
                    opening = if (openingAt < 0L) null else
                        openingLight(openingAt, screen, selected, online) { openingAt = -1L },
                    requestLocation = {
                        selected.requestLocation {
                            location.launch(arrayOf(
                                Manifest.permission.ACCESS_COARSE_LOCATION,
                                Manifest.permission.ACCESS_FINE_LOCATION
                            ))
                        }
                    },
                    pickMusic = {
                        selected.edit {
                            selected.music.requestingFolder()
                            try {
                                musicFolder.launch(null)
                            } catch (_: ActivityNotFoundException) {
                                selected.music.receivedFolder(null)
                                selected.notify("No folder picker on this panel")
                            } catch (_: SecurityException) {
                                selected.music.receivedFolder(null)
                                selected.notify("Folder picker blocked by this panel")
                            }
                        }
                    },
                    requestVoice = {
                        selected.edit { microphone.launch(Manifest.permission.RECORD_AUDIO) }
                    },
                    pickDiagnosticExport = {
                        if (selected.diagnosticsAllowed() && selected.diagnosticReport != null && !selected.diagnosticBusy) {
                            diagnosticExportCockpit = selected
                            try {
                                diagnosticExport.launch("velox-diagnostics.json")
                            } catch (_: RuntimeException) {
                                diagnosticExportCockpit = null
                                selected.cancelDiagnostics(clearDestination = true, message = "File picker unavailable.")
                            }
                        }
                    }
                )
            }
        }
    }

    private fun handleVoiceKey(event: KeyEvent) =
        event.keyCode == KeyEvent.KEYCODE_VOICE_ASSIST && hasWindowFocus() &&
            lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) && !isFinishing && !isDestroyed &&
            cockpit.voiceButton(event)

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean =
        handleVoiceKey(event) || super.onKeyDown(keyCode, event)

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean =
        handleVoiceKey(event) || super.onKeyUp(keyCode, event)

    override fun onUserInteraction() {
        openingAt = -1L
        super.onUserInteraction()
    }

    override fun onNewIntent(intent: Intent) {
        openingAt = -1L
        super.onNewIntent(intent)
        cockpit.drive()
    }

    override fun onResume() {
        super.onResume()
        if (hasWindowFocus()) activate()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus) {
            openingAt = -1L
            cockpit.pause()
        } else if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) activate()
    }

    private fun activate() {
        cockpit.resume { intent ->
            try {
                startActivity(intent)
            } catch (_: ActivityNotFoundException) {
                cockpit.notify("No compatible app installed")
            } catch (_: SecurityException) {
                cockpit.notify("Access restricted by this panel")
            } catch (_: RuntimeException) {
                cockpit.notify("Could not open the requested app")
            }
        }
    }

    override fun onPause() {
        openingAt = -1L
        cockpit.pause()
        super.onPause()
    }
}
