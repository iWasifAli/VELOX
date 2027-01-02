package work.velox.launcher

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewTreeObserver
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.ReportDrawnWhen
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.currentStateAsState
import androidx.lifecycle.lifecycleScope
import java.io.FileDescriptor
import java.io.PrintWriter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import work.velox.launcher.diagnostics.DiagnosticStorage
import work.velox.launcher.updates.PanelUpdater

class MainActivity : ComponentActivity() {
    // One opportunity per process. Rotation, unlocking and returning from another app never replay it.
    private companion object { var cold = true }
    private var openingAt by mutableLongStateOf(-1L)
    private val openingTouch = if (BuildConfig.PARKED_PREVIEW || BuildConfig.DEBUG) OpeningTouch() else null
    internal var focusEpoch = 0L
        private set
    private var touchEpoch = -1L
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
        enableEdgeToEdge()
        setContent {
            val selected = drivers.cockpit
            val state by lifecycle.currentStateAsState()
            val windowInfo = LocalWindowInfo.current
            val ready = androidx.compose.runtime.key(selected) {
                androidx.compose.runtime.LaunchedEffect(selected) {
                    if (hasWindowFocus() && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) activate()
                }
                val screen = selected.screen.collectAsStateWithLifecycle().value
                val online = selected.assistant.state.collectAsStateWithLifecycle().value.active
                BackHandler(enabled = screen.page != Page.Drive || screen.listening || online || selected.appReview != null) { selected.drive() }
                Dashboard(
                    screen, selected,
                    // Keep the same dashboard call when a DOWN interrupts startup.
                    // Replacing its Compose group also cancels the pressed button.
                    opening = openingLight(openingAt, screen, selected, online, openingTouch) { openingAt = -1L },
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
                screen.homeReady(windowInfo.isWindowFocused, state)
            }
            // Keep one reporter across driver changes. The guest dock works before profile setup.
            val homeReady by rememberUpdatedState(ready)
            ReportDrawnWhen { homeReady }
        }
        // Startup may go straight to another page. Updates must not wait for Home.
        window.decorView.afterFirstDraw { PanelUpdater.start(application) }
    }

    private fun handleVoiceKey(event: KeyEvent) =
        event.keyCode == KeyEvent.KEYCODE_VOICE_ASSIST && hasWindowFocus() &&
            lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) && !isFinishing && !isDestroyed &&
            cockpit.voiceButton(event)

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean =
        handleVoiceKey(event) || super.onKeyDown(keyCode, event)

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean =
        handleVoiceKey(event) || super.onKeyUp(keyCode, event)

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        val action = event.actionMasked
        if (action != MotionEvent.ACTION_DOWN) {
            // Focus can return before a release arrives. Even when the
            // original Guest is still visible, that tap has expired.
            if (action != MotionEvent.ACTION_CANCEL && touchEpoch != focusEpoch) {
                val cancel = MotionEvent.obtain(event)
                cancel.action = MotionEvent.ACTION_CANCEL
                try { return super.dispatchTouchEvent(cancel) } finally { cancel.recycle() }
            }
            val handled = super.dispatchTouchEvent(event)
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) drivers.endGuestPress()
            return handled
        }
        val probe = openingTouch?.takeIf { openingAt >= 0L }
        val now = if (probe != null) SystemClock.uptimeMillis() else 0L
        val focused = hasWindowFocus()
        touchEpoch = if (focused) focusEpoch else -1L
        val handled = super.dispatchTouchEvent(event)
        if (handled && touchEpoch == focusEpoch) drivers.beginGuestPress()
        probe?.down(event.eventTime, now, focused && handled && openingAt < 0L)
        return handled
    }

    override fun dump(prefix: String, fd: FileDescriptor?, writer: PrintWriter, args: Array<out String>?) {
        if (openingTouch != null && args?.singleOrNull() == "velox-opening") {
            val active = openingAt >= 0L && hasWindowFocus()
            writer.println(prefix + "VELOX_OPENING_V1 " + openingTouch.status(active, SystemClock.uptimeMillis()))
            return
        }
        super.dump(prefix, fd, writer, args)
    }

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
            focusEpoch++
            openingAt = -1L
            drivers.pause()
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
        focusEpoch++
        openingAt = -1L
        drivers.pause()
        super.onPause()
    }
}

internal fun Screen.homeReady(focused: Boolean, state: Lifecycle.State) =
    page == Page.Drive && unlocked && focused && state == Lifecycle.State.RESUMED

internal fun View.afterFirstDraw(action: () -> Unit) {
    viewTreeObserver.addOnDrawListener(object : ViewTreeObserver.OnDrawListener {
        private var posted = false

        override fun onDraw() {
            if (posted) return
            posted = true
            // Neither listener removal nor update scheduling belongs inside draw dispatch.
            Handler(Looper.getMainLooper()).post {
                val tree = viewTreeObserver
                if (tree.isAlive) tree.removeOnDrawListener(this)
                action()
            }
        }
    })
}
