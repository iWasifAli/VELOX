package work.velox.launcher

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import work.velox.launcher.greeting.GreetingChoice
import work.velox.launcher.greeting.GreetingPlayer
import work.velox.launcher.navigation.FuelCommand
import work.velox.launcher.navigation.fuelCommand
import android.app.KeyguardManager
import work.velox.launcher.trip.Position
import work.velox.launcher.trip.RoomJournal
import work.velox.launcher.trip.Trips
import android.content.Intent
import android.location.Location
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.speech.SpeechRecognizer
import android.view.KeyEvent
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import org.json.JSONException
import work.velox.launcher.diagnostics.DiagnosticKind
import work.velox.launcher.diagnostics.DiagnosticReport
import work.velox.launcher.diagnostics.DiagnosticStorage
import work.velox.launcher.garage.Catalog
import work.velox.launcher.garage.Garage
import work.velox.launcher.garage.Choice
import work.velox.launcher.garage.EmblemImport
import work.velox.launcher.garage.homePreview
import work.velox.launcher.audio.SoundTuning
import work.velox.launcher.calls.*
import work.velox.launcher.voice.OpenAiVoice
import work.velox.launcher.voice.QuickVoice
import work.velox.launcher.voice.QuickReview
import work.velox.launcher.voice.quickVoice
import work.velox.launcher.voice.resolveQuickVoice
import work.velox.launcher.voice.homeDestination
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import work.velox.launcher.voice.VoiceButton
import work.velox.launcher.voice.VoiceKeyAction
import work.velox.launcher.voice.WakePhrase
import work.velox.launcher.voice.wakeAllowed
import work.velox.launcher.link.PanelLink
import work.velox.launcher.sync.BackupClient
import work.velox.launcher.sync.Category
import work.velox.launcher.sync.captureWindow
import work.velox.launcher.sync.retryWindow
import work.velox.launcher.sync.PortableSettings
import work.velox.launcher.sync.RemoteRecord
import work.velox.launcher.voice.Target
import work.velox.launcher.voice.afterActivation
import work.velox.launcher.scenes.SceneControls
import work.velox.launcher.media.Music
import work.velox.launcher.media.Transport
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class Screen(
    val layout: Layout = Layout(),
    val catalog: Catalog? = null,
    val catalogFailed: Boolean = false,
    val garage: Garage = Garage(),
    val page: Page = Page.Drive,
    val motion: Motion = Motion(),
    val volume: Int = 0,
    val maximum: Int = 0,
    val muted: Boolean = false,
    val playing: Boolean = false,
    val unlocked: Boolean = false,
    val audioBusy: Boolean = false,
    val listening: Boolean = false,
    val preciseLocation: Boolean = false,
    val applications: List<AppLink> = emptyList(),
    val status: String? = null,
    val phone: PhoneState = PhoneState(),
    val callIndicator: Boolean = false,
    val wheelVoice: Boolean? = null,
    val wheelSaveFailed: Boolean = false,
    val liveHome: Boolean = false,
    val offerSetup: Boolean = false,
    val reviewedFavorite: String? = null,
    val layoutLoaded: Boolean = false
) {
    val preferredMaps get() = applications.singleOrNull {
        it.navigator && !it.home && it.component == layout.navigator
    }
    val systemHome get() = applications.singleOrNull { it.home && it.system }
}

class Cockpit internal constructor(
    app: Application,
    internal val drivers: work.velox.launcher.profile.DriverHost,
    internal val driver: work.velox.launcher.profile.Driver?,
    initialPage: Page? = null
) : AndroidViewModel(app) {
    private val startup = InitialPage(initialPage?.takeIf { driver?.protected == false })
    internal val owner = driver?.id
    internal val requiresSelection get() = driver != null && (driver.protected || drivers.choices.size != 1)
    internal val backupLink = PanelLink.create(app, owner)
    internal val backups = backupLink?.let { link ->
        BackupClient(app, requireNotNull(owner)) { device, path, body ->
            link.sync(device, path, body) {
                withContext(Dispatchers.Main.immediate) { backupsAllowed() }
            }
        }
    }
    private val panel = Panel(app)
    private val calls = PhoneBridge(app)
    val music = Music.get(app, owner)
    val trips = Trips(owner?.let { RoomJournal(app, it) }, viewModelScope)
    private val keyguard = app.getSystemService(KeyguardManager::class.java)
    val tuning = SoundTuning.get(app, owner)
    private val preferences = Preferences(app, owner)
    internal val greetingPlayer = GreetingPlayer(app)
    internal var greeting by mutableStateOf<GreetingChoice?>(null)
        private set
    internal var greetingMessage by mutableStateOf<String?>(null)
        private set
    private var lastGreeting: Int? = null
    private val window = MotionWindow()
    private val state = MutableStateFlow(Screen())
    val screen = state.asStateFlow()
    private var now: Screen
        get() = state.value
        set(value) { state.value = value }

    internal val diagnostics: DiagnosticStorage? = owner?.let { DiagnosticStorage.forDriver(app, it) }
    internal var diagnosticReport by mutableStateOf<DiagnosticReport?>(null)
        private set
    internal var diagnosticDestination by mutableStateOf<Uri?>(null)
        private set
    internal var diagnosticBusy by mutableStateOf(false)
        private set
    internal var diagnosticMessage by mutableStateOf<String?>(null)
        private set
    @Volatile private var pendingExportUri: Uri? = null
    @Volatile private var diagnosticGeneration = 0L

    @Volatile private var foreground = false
    private val welcome = Welcome()
    private var origin: Location? = null
    private var stopGps: (() -> Unit)? = null
    private var refresh: Job? = null
    private var message: Job? = null
    internal val offline = work.velox.launcher.voice.OfflineSpeech(app, viewModelScope)
    private val wheel = VoiceButton()
    internal var pulse = work.velox.launcher.voice.VoicePulse()
        private set
    private var voice: SpeechRecognizer? = null
    private var voiceTimeout: Job? = null
    private var request = 0
    private var wakeDriver: String? = null
    internal var appReview by mutableStateOf<QuickReview?>(null)
        private set
    private var launch: ((Intent) -> Unit)? = null

    internal val navigation = work.velox.launcher.navigation.Navigation(app, this, viewModelScope)
    val assistant = OpenAiVoice(app, this, viewModelScope)
    val scenes = SceneControls(this, preferences, viewModelScope)

    init {
        if (owner != null) viewModelScope.launch(Dispatchers.IO) {
            runCatching { diagnostics?.prune() }
        }
        if (owner != null && Build.VERSION.SDK_INT >= 29) viewModelScope.launch {
            try {
                val (choice, last) = preferences.greeting()
                lastGreeting = last
                greeting = choice
            } catch (_: IOException) {
                greetingMessage = "Cannot load greetings. Check panel storage."
            }
        }
        if (owner != null) viewModelScope.launch {
            val enabled = preferences.voiceButton()
            now = now.copy(wheelVoice = enabled)
        }
        if (owner != null) viewModelScope.launch {
            welcome.loaded(preferences.needsWelcome())
            now = now.copy(offerSetup = welcome.visible)
        }
        if (owner != null) viewModelScope.launch {
            preferences.callIndicator.collect { now = now.copy(callIndicator = it) }
        }
        viewModelScope.launch {
            preferences.layouts.collect { now = now.copy(layout = it, layoutLoaded = true) }
        }
        viewModelScope.launch {
            try {
                val catalog = drivers.vehicleCatalog()
                preferences.garage(catalog).collect { now = now.copy(catalog = catalog, garage = it) }
            } catch (_: IOException) {
                now = now.copy(catalogFailed = true)
            } catch (_: JSONException) {
                now = now.copy(catalogFailed = true)
            }
        }
    }

    internal fun saveGreeting(choice: GreetingChoice) {
        if (!speechSettingsAllowed() || greetingPlayer.active) return
        val clean = choice.normalized() ?: return
        viewModelScope.launch {
            try {
                if (preferences.saveGreeting(clean) { withContext(Dispatchers.Main.immediate) { speechSettingsAllowed() } }) {
                    greeting = clean
                    greetingMessage = if (clean.enabled) "Startup greeting saved." else "Startup greeting off."
                }
            } catch (_: IOException) {
                greetingMessage = "Could not save. Check panel storage."
            }
        }
    }

    internal fun playGreeting(choice: GreetingChoice, preview: Boolean = true) {
        if (!choice.enabled || greetingPlayer.active) return
        fun allowed(): Boolean {
            val player = music.screen.value
            return foreground && drivers.cockpit === this && !drivers.busy && voiceProfile() != null &&
                !panel.busy && !calls.sample(panel.audioMode, phoneAccess()).busy &&
                !now.listening && appReview == null && !assistant.state.value.active &&
                navigation.active == null && !navigation.speaking &&
                !player.playRequested && !player.connecting && !music.resumePending && !trips.running &&
                if (preview) speechSettingsAllowed() else now.page == Page.Drive && choice == greeting &&
                    // An audio welcome can precede GPS. Stop at the first evidence of motion.
                    window.current(nowMs()).speedMps?.let { it > .2f } != true
        }
        if (!allowed()) {
            if (preview) greetingMessage = "Pause playback and finish guidance before previewing."
            return
        }
        greetingMessage = null
        greetingPlayer.start(choice, ::allowed, lastGreeting, onSpoken = { line ->
            lastGreeting = line
            viewModelScope.launch {
                try { preferences.rememberGreeting(line) }
                catch (_: IOException) { greetingMessage = "Could not remember the last greeting." }
            }
        }) { result ->
            if (preview && greetingMessage == null) greetingMessage = result.message
        }
    }

    fun resume(start: (Intent) -> Unit) {
        if (foreground) return
        wheel.reset(SystemClock.uptimeMillis())
        foreground = true
        launch = start
        startup.take()?.let(::open)
        stopGps = panel.observeGps { fix ->
            if (!foreground) return@observeGps
            val sample = fix?.sample(origin?.distanceTo(fix) ?: 0f)
            val at = nowMs()
            if (sample == null || !panel.locationGranted) window.reset() else window.accept(sample, at)
            val speed = window.current(at).speedMps
            if (navigation.active != null || now.page == Page.Route) {
                val point = if (sample != null && speed != null && unlocked())
                    work.velox.launcher.navigation.GeoPoint(fix.latitude, fix.longitude) else null
                navigation.fix(point, sample?.elapsedMs ?: at, sample?.accuracyMeters ?: 0f, at)
            }
            val parking = journalAllowed()
            val track = trips.recording && canTrack()
            val position = if (sample != null && speed != null && (parking || track))
                Position(fix.latitude, fix.longitude, sample.elapsedMs) else null
            trips.fix(sample?.elapsedMs ?: at, speed, at, position.takeIf { parking }, position.takeIf { track })
            if (!window.observing) origin = null else if (origin == null) origin = fix
            tick()
        }
        refresh = viewModelScope.launch {
            launch {
                val apps = panel.applications()
                now = now.copy(applications = apps)
            }
            while (true) {
                tick()
                delay(250L)
            }
        }
    }

    fun pause() {
        foreground = false
        backups?.detach()
        cancelDiagnostics(clearDestination = true)
        music.cancelResume()
        launch = null
        refresh?.cancel()
        stopGps?.invoke()
        stopGps = null
        window.reset()
        origin = null
        navigation.pause()
        trips.lost(nowMs())
        message?.cancel()
        drive()
        panel.managedCall = false
        now = now.copy(motion = Motion(), unlocked = false, status = null, phone = PhoneState(), audioBusy = false)
    }

    private fun tick() {
        val accessible = unlocked()
        if (!accessible && drivers.resetForLockOrWake(this)) return
        if (!panel.locationGranted) {
            window.reset()
            trips.fix(nowMs(), null, nowMs())
        }
        val access = phoneAccess()
        val phone = calls.sample(panel.audioMode, access)
        panel.managedCall = phone.managed
        if (wheel.held && (phone.busy || !wheelAllowed())) wheel.reset(SystemClock.uptimeMillis())
        if (trips.recording && !canTrack()) trips.record(false)
        trips.tick(nowMs())
        if (navigation.active != null || now.page == Page.Route) {
            if (!panel.locationGranted || !unlocked()) {
                navigation.pause()
            } else navigation.tick(nowMs())
        }
        if (!accessible && (now.unlocked || now.page != Page.Drive || diagnosticReport != null || diagnosticDestination != null)) {
            cancelDiagnostics(clearDestination = true)
            drive()
            now = now.copy(status = null, unlocked = false)
        }
        if (phone.startsAfter(now.phone)) {
            cancelDiagnostics(clearDestination = true)
            navigation.silence()
            stopListening()
            message?.cancel()
            now = now.copy(status = null)
        }
        if (phone.busy && (diagnosticReport != null || diagnosticDestination != null)) {
            cancelDiagnostics(clearDestination = true)
        }
        if (phone.busy && music.screen.value.connecting) music.cancelPendingPlay()
        music.callState(phone, access.driver?.takeIf { access.observe && drivers.cockpit === this },
            !now.listening && !assistant.state.value.active && !navigation.speaking, nowMs())
        if (now.page == Page.Phone && !phoneAllowed()) drive()
        if (now.page == Page.Welcome && !welcomeAllowed()) drive()
        if (now.listening && (!panel.microphoneGranted || !unlocked())) stopListening()
        wakeDriver?.let { if (!wakeReady(it, phone)) stopListening() }
        appReview?.let { if (!canSend(it)) appReview = null }
        assistant.tick()
        val motion = window.current(nowMs())
        if (!window.observing) origin = null
        val busy = phone.busy
        if (now.page.mustReturnToDrive(busy)) drive()
        if (busy && now.listening) stopListening()
        scenes.tick()
        now = now.copy(
            motion = motion, preciseLocation = panel.locationGranted, unlocked = accessible,
            liveHome = now.page == Page.Drive && previewAllowed(busy),
            // Keep Pause accessible for cancelling a pending return. The track
            // strip separately reports whether any music is actually playing.
            playing = if (music.screen.value.local) music.screen.value.playRequested || music.resumePending
                else panel.playing,
            audioBusy = busy, phone = phone, volume = panel.volume, maximum = panel.maximum, muted = panel.muted
        )
        greeting?.let { if (drivers.takeGreeting(this)) playGreeting(it, preview = false) }
    }

    fun notify(text: String) {
        message?.cancel()
        now = now.copy(status = text)
        message = viewModelScope.launch {
            delay(3800)
            now = now.copy(status = null)
        }
    }

    private fun previewAllowed(busy: Boolean) = homePreview(
        foreground && drivers.cockpit === this, unlocked(), busy, now.listening,
        navigation.active != null, now.layout.reducedMotion
    )

    fun drive() {
        startup.cancel()
        greetingPlayer.stop()
        offline.cancelSetup()
        cancelDiagnostics(clearDestination = true)
        if (navigation.active == null) navigation.pause()
        scenes.cancelRequests()
        if (now.page == Page.Sound) tuning.cancelPreview()
        trips.clearPosition()
        stopListening()
        now = now.copy(page = Page.Drive, liveHome = previewAllowed(panel.busy), reviewedFavorite = null)
    }

    internal fun recordPerformanceFailure() {
        val storage = diagnostics ?: return
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { storage.record(DiagnosticKind.PerformanceFailure) }
        }
    }

    internal fun diagnosticsAllowed() = owner != null && now.page == Page.Settings && canEdit() && voiceProfile() == owner

    private fun diagnosticsEligible(uri: Uri) =
        owner != null && foreground && drivers.cockpit === this && now.page == Page.Settings &&
            !now.listening && unlocked() && voiceProfile() == owner &&
            pendingExportUri == uri &&
            editorAudioFree(panel.managedCall) { calls.sample(panel.audioMode, phoneAccess()) }

    internal fun cancelDiagnostics(clearDestination: Boolean = true, message: String? = null) {
        diagnosticGeneration++
        diagnostics?.cancel()
        diagnosticReport = null
        diagnosticBusy = false
        if (clearDestination) {
            val stale = diagnosticDestination ?: pendingExportUri
            diagnosticDestination = null
            pendingExportUri = null
            if (stale != null) {
                val app = getApplication<Application>()
                viewModelScope.launch(Dispatchers.IO + NonCancellable) {
                    DiagnosticStorage.deleteExport(app, stale)
                }
            }
        }
        if (message != null) diagnosticMessage = message
    }

    internal fun reviewDiagnostics() {
        val storage = diagnostics ?: return
        if (!diagnosticsAllowed() || diagnosticBusy) return
        val generation = ++diagnosticGeneration
        diagnosticBusy = true
        diagnosticMessage = null
        diagnosticReport = null
        viewModelScope.launch {
            try {
                val report = withContext(Dispatchers.IO) { storage.review() }
                if (diagnosticGeneration != generation) return@launch
                if (diagnosticsAllowed()) {
                    diagnosticReport = report
                } else {
                    cancelDiagnostics(clearDestination = true)
                }
            } catch (_: CancellationException) {
                if (diagnosticGeneration == generation) diagnosticReport = null
            } catch (_: IOException) {
                if (diagnosticGeneration == generation) {
                    diagnosticReport = null
                    diagnosticMessage = "Cannot read local diagnostics. Check panel storage."
                }
            } finally {
                if (diagnosticGeneration == generation) diagnosticBusy = false
            }
        }
    }

    internal fun receiveDiagnosticDestination(uri: Uri?) {
        val app = getApplication<Application>()
        if (owner == null || drivers.cockpit !== this) {
            if (uri != null && uri.scheme == "content") {
                drivers.viewModelScope.launch(Dispatchers.IO + NonCancellable) {
                    DiagnosticStorage.deleteExport(app, uri)
                }
            }
            return
        }
        if (uri == null || uri.scheme != "content") {
            cancelDiagnostics(clearDestination = true, message = "Diagnostic export cancelled.")
            return
        }
        val audioFree = editorAudioFree(panel.managedCall) { calls.sample(panel.audioMode, phoneAccess()) }
        if (!unlocked() || voiceProfile() != owner || !audioFree) {
            viewModelScope.launch(Dispatchers.IO + NonCancellable) {
                DiagnosticStorage.deleteExport(app, uri)
            }
            cancelDiagnostics(clearDestination = true, message = "Diagnostic export cancelled.")
            return
        }
        // Picking a document paused the session; clear any pre-picker review and require reconfirmation.
        cancelDiagnostics(clearDestination = true)
        diagnosticGeneration++
        diagnosticDestination = uri
        pendingExportUri = uri
        diagnosticMessage = null
        notify("Return to Settings to confirm diagnostic export")
    }

    internal fun confirmDiagnosticExport(report: DiagnosticReport) {
        val storage = diagnostics ?: return
        val uri = diagnosticDestination ?: return
        if (!diagnosticsAllowed() || diagnosticBusy || diagnosticReport !== report) return
        val generation = ++diagnosticGeneration
        diagnosticBusy = true
        diagnosticMessage = null
        val app = getApplication<Application>()
        viewModelScope.launch {
            var exported = false
            try {
                exported = withContext(Dispatchers.IO) {
                    storage.export(report, { diagnosticGeneration == generation && diagnosticsEligible(uri) }) { bytes ->
                        DiagnosticStorage.writeExport(app, uri, bytes)
                    }
                }
                if (diagnosticGeneration != generation) {
                    if (exported) {
                        withContext(Dispatchers.IO + NonCancellable) {
                            DiagnosticStorage.deleteExport(app, uri)
                        }
                    }
                    return@launch
                }
                if (exported) {
                    diagnosticDestination = null
                    pendingExportUri = null
                    diagnosticReport = null
                    diagnosticMessage = "Redacted diagnostics saved."
                } else {
                    cancelDiagnostics(clearDestination = true, message = "Diagnostic export cancelled.")
                }
            } catch (_: CancellationException) {
                if (exported || diagnosticGeneration != generation) {
                    withContext(Dispatchers.IO + NonCancellable) {
                        DiagnosticStorage.deleteExport(app, uri)
                    }
                }
            } catch (_: IOException) {
                if (diagnosticGeneration == generation) {
                    cancelDiagnostics(clearDestination = true, message = "Could not save diagnostics. Incomplete file removed.")
                }
            } catch (_: SecurityException) {
                if (diagnosticGeneration == generation) {
                    cancelDiagnostics(clearDestination = true, message = "Export destination denied. Incomplete file removed.")
                }
            } finally {
                if (diagnosticGeneration == generation) diagnosticBusy = false
            }
        }
    }

    // Access follows the current foreground session. GPS is only an input to
    // location features and can disappear without discarding someone's edits.
    private fun canEdit() = foreground && unlocked() && drivers.cockpit === this && !now.listening &&
        editorAudioFree(panel.managedCall) { calls.sample(panel.audioMode, phoneAccess()) }

    internal fun initialPage() = now.page.takeIf { driver == null && canEdit() }

    internal fun driversAllowed() = now.page == Page.Profiles && canEdit()

    internal fun routeEditorAllowed() = now.page == Page.Route && canEdit()

    private fun routeAvailable() = now.page == Page.Drive && foreground && !panel.busy &&
        !assistant.state.value.active && panel.locationGranted && unlocked() &&
        !calls.sample(panel.audioMode, phoneAccess()).busy

    internal fun routeVoiceAllowed() = !now.listening && routeAvailable()

    internal fun fuelAllowed() = drivers.cockpit === this && panel.microphoneGranted && routeAvailable()

    fun musicAllowed() = now.page == Page.Library && canEdit()

    internal fun regionsAllowed() = now.page == Page.Regions && canEdit()

    internal fun sceneEditorAllowed() = now.page == Page.Scenes && canEdit()

    internal fun suggestionAllowed(origin: Page): Boolean {
        val editor = when (origin) {
            Page.Route -> routeEditorAllowed()
            Page.Scenes -> sceneEditorAllowed() && sceneTripAllowed()
            else -> false
        }
        return editor && owner != null && trips.screen.value.journal?.guest == false &&
            navigation.active == null && !assistant.state.value.active && now.status == null
    }

    internal fun canUseScene() = (now.page == Page.Drive || now.page == Page.Scenes) &&
        !assistant.state.value.active && canEdit()

    private fun soundAllowed() = owner != null && SoundTuning.active(owner) === tuning &&
        trips.screen.value.journal?.guest != true && !assistant.state.value.active && canEdit()

    internal fun soundPinEditorAllowed(origin: Page) = (origin == Page.Sound || origin == Page.Scenes) &&
        now.page == origin && soundAllowed()

    internal fun recallPinnedSound(id: String, revision: Int) {
        if (now.page != Page.Drive || navigation.active != null || !soundAllowed()) return
        if (!scenes.state.value.currentSoundPin(id, revision, tuning.state.value)) {
            notify("Check the VELOX music session")
            return
        }
        notify(recallPreset(id))
    }

    fun recallPreset(id: String): String = when {
        !soundAllowed() -> "Sound changes unavailable right now."
        !music.localOutput() || !tuning.state.value.attached -> "Play VELOX music to use sound presets."
        else -> tuning.recall(id)
    }

    fun openFactorySound() = edit {
        tuning.cancelPreview()
        launch?.invoke(Intent(android.provider.Settings.ACTION_SOUND_SETTINGS))
    }

    fun transport(command: Transport) {
        greetingPlayer.stop()
        if (!foreground) return
        if (music.screen.value.local) {
            val cancel = music.resumePending && (command == Transport.Pause || command == Transport.Toggle)
            val pause = cancel || command == Transport.Toggle && now.playing
            val result = music.transport(if (pause) Transport.Pause else command, panel.busy)
            if (result != null) notify(result) else if (cancel) notify("Music will stay paused")
        } else if (panel.busy) notify("Use call or factory controls")
        else notify(panel.sendMedia(when (command) {
            Transport.Toggle -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
            Transport.Pause -> KeyEvent.KEYCODE_MEDIA_PAUSE
            Transport.Play -> KeyEvent.KEYCODE_MEDIA_PLAY
            Transport.Next -> KeyEvent.KEYCODE_MEDIA_NEXT
            Transport.Previous -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
        }))
    }

    val passengers = work.velox.launcher.passenger.PassengerHost(
        getApplication(), owner, music, viewModelScope, { trips.running }, ::passengersAllowed,
        { !panel.busy }
    )

    fun passengersAllowed() = now.page == Page.Passengers && canEdit()

    fun endPassengers() = passengers.stop()

    fun linkAllowed() = now.page == Page.Account && canEdit()

    fun updateAllowed() = now.page == Page.Updates && canEdit()

    fun edit(action: () -> Unit) {
        if (now.page != Page.Drive && now.page != Page.Location && canEdit()) action() else {
            drive()
            notify("Reopen this control to try again")
        }
    }

    internal fun welcomeAllowed() = now.page == Page.Welcome && canEdit() && voiceProfile() != null

    private fun showPage(page: Page) {
        val allowed = if (page == Page.Sound) soundAllowed() else canEdit()
        if (!allowed) return drive()
        val target = welcome.destination(page, voiceProfile() != null)
        if (target == Page.Drive) {
            drive()
            notify("Select and unlock a driver to use setup")
        } else {
            if (target != Page.Settings && (diagnosticReport != null || diagnosticDestination != null || diagnosticBusy)) {
                cancelDiagnostics(clearDestination = true)
            }
            if (target == Page.Garage) garageVisit++
            now = now.copy(page = target, liveHome = false)
        }
    }

    internal fun finishWelcome(settings: Boolean) {
        if (!welcomeAllowed()) return drive()
        saveSetupDismissal()
        if (settings) showPage(Page.Settings) else drive()
    }

    internal fun dismissSetup() {
        if (now.page == Page.Settings && canEdit() && voiceProfile() != null) saveSetupDismissal()
    }

    private fun saveSetupDismissal() {
        welcome.dismiss()
        now = now.copy(offerSetup = false)
        viewModelScope.launch {
            if (!preferences.dismissWelcome() && drivers.cockpit === this@Cockpit && foreground) {
                notify("Could not save this choice. Setup may appear again.")
            }
        }
    }

    fun open(page: Page) {
        greetingPlayer.stop()
        if (!unlocked() || drivers.cockpit !== this) return drive()
        if (now.reviewedFavorite != null) now = now.copy(reviewedFavorite = null)
        if (now.page == Page.Welcome && !welcomeAllowed()) return drive()
        if (owner == null && page in listOf(Page.Library, Page.Sound, Page.Passengers, Page.Account, Page.Assistant, Page.Backups, Page.Phone)) {
            notify("Select a driver to use personal controls")
            return
        }
        if (page == Page.Phone && voiceProfile() == null) {
            notify("Select and unlock a driver to use phone tools")
            return
        }
        if (page == Page.Drive) return drive()
        if (!foreground) return
        navigation.silence()
        stopListening()
        if (page.mustReturnToDrive(panel.busy)) {
            drive()
            notify("Available after the call")
            return
        }
        showPage(page)
    }

    internal val hasLocation get() = panel.locationGranted

    fun requestLocation(launchPermission: () -> Unit) {
        if (!foreground || !unlocked() || now.page != Page.Location) return
        drive()
        if (canEdit() && !panel.locationGranted) launchPermission()
    }

    internal var pendingLayoutSaves by mutableIntStateOf(0)
        private set

    fun save(update: (Layout) -> Layout) = edit {
        viewModelScope.launch {
            pendingLayoutSaves++
            try {
                saveLayout(update)
            } finally {
                pendingLayoutSaves--
            }
        }
    }

    private suspend fun saveLayout(update: (Layout) -> Layout) {
        val change = try {
            preferences.save { update(it) }
        } catch (_: IOException) {
            notify("Could not save. Check panel storage")
            return
        }
        scenes.manual(change)
        val link = backupLink ?: return
        fun allowed() = owner != null && !drivers.busy && now.captureWindow() && canEdit()
        try {
            backups?.capture(change) {
                link.backupDevice { withContext(Dispatchers.Main.immediate) { allowed() } }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            if (allowed()) notify("Saved on this panel. Check Cloud backup before syncing.")
        }
    }

    // The system picker can return before focus. Reading and saving both
    // require the driver to come back to the unlocked garage separately.
    internal val emblems = EmblemImport({ car ->
        owner != null && drivers.cockpit === this && !drivers.busy && unlocked() &&
            now.garage.cars.singleOrNull { it.id == car.id } == car
    }, ::garageAllowed)
    private var garageVisit = 0L

    private fun garageAllowed() = now.page == Page.Garage && canEdit()

    fun editGarage(change: (Garage) -> Garage) = edit {
        val catalog = now.catalog ?: return@edit
        if (!garageAllowed()) return@edit
        val visit = garageVisit
        viewModelScope.launch {
            try {
                preferences.editGarage(catalog, change) {
                    withContext(Dispatchers.Main.immediate) { garageVisit == visit && garageAllowed() }
                }
                if (garageVisit == visit && garageAllowed()) {
                    notify(if (owner == null) "Guest garage · Temporary changes" else "Garage saved on this panel")
                }
            } catch (_: IllegalArgumentException) {
                if (garageVisit == visit && garageAllowed()) notify("Garage changed. Review this car again.")
            } catch (_: IOException) {
                if (garageVisit == visit && garageAllowed()) notify("Could not save. Check panel storage")
            }
        }
    }

    // Keep the factory interface reachable even when this launcher has no GPS fix.
    fun systemHome() {
        val target = now.systemHome
        if (foreground && target != null) panel.app(target)?.let { launch?.invoke(it) }
    }

    internal fun backupsAllowed() = owner != null && drivers.cockpit === this &&
        unlocked() && journalAccess(Page.Backups)

    internal fun retryAllowed() = owner != null && !drivers.busy && now.retryWindow() && canEdit()

    private class LayoutChanged : Exception()

    // A passive update belongs only on the Settings overview. In particular, never
    // move a driver's controls during guidance or replace a temporary scene.
    internal fun receiveAllowed(): Boolean {
        val trip = trips.screen.value
        val scene = scenes.state.value
        return now.page == Page.Settings && now.layoutLoaded && pendingLayoutSaves == 0 &&
            !trip.pending && trip.error == null && trip.active == null && trip.journal?.interrupted == null &&
            scene.book != null && !scene.pending && !scene.canUndo && navigation.active == null &&
            !assistant.state.value.active && !greetingPlayer.active && appReview == null &&
            retryAllowed() && voiceProfile() == owner
    }

    internal suspend fun applyIncoming(
        allowed: suspend () -> Boolean, transform: (Layout) -> Layout?
    ): Boolean {
        return try {
            preferences.save { local ->
                if (!allowed()) throw LayoutChanged()
                transform(local) ?: throw LayoutChanged()
            }
            // Don't call saveLayout. A received copy must never enqueue an upload.
            true
        } catch (_: LayoutChanged) {
            false
        }
    }

    internal suspend fun restoreBackup(category: Category, records: List<RemoteRecord>, reviewed: Layout): String {
        require(backupsAllowed() && records.isNotEmpty() && records.none { it.alternatives.isNotEmpty() })
        return when (category) {
            Category.Appearance, Category.Controls -> {
                val record = records.single()
                require(record.id == "default")
                if (pendingLayoutSaves != 0) return "Wait for this panel to finish saving, then review the copy again."
                val change = try {
                    preferences.save { current ->
                        if (!PortableSettings.unchanged(category, reviewed, current)) throw LayoutChanged()
                        PortableSettings.restoreLayout(category, current, record.value)
                    }
                } catch (_: LayoutChanged) {
                    return "Settings changed on this panel. Review the copy again before restoring."
                }
                scenes.manual(change)
                if (backupsAllowed() && backups?.recordRestore(category, record.revision, change.after) == true)
                    "Settings restored on this panel."
                else "Settings restored locally. Review cloud copies again before syncing."
            }
            Category.Scenes -> {
                scenes.restore { PortableSettings.restoreScenes(it, records) }
                "Scenes restored. No scene was started."
            }
            Category.Summaries, Category.Places, Category.Tracks -> {
                trips.restore(category, records, ::backupsAllowed)
                "Restoring ${category.label.lowercase()}. Check the journal for any storage errors."
            }
        }
    }

    private fun canTrack() = foreground && owner != null && drivers.cockpit === this &&
        panel.locationGranted && unlocked()

    fun journalAllowed() = journalAccess(Page.Trips)
    internal fun sceneTripAllowed() = journalAccess(Page.Scenes)

    private fun journalAccess(expected: Page) = now.page.journalAccess(
        expected, canEdit(), !unlocked()
    )

    fun finishTrip() {
        if (journalAllowed()) {
            endPassengers()
            trips.finish()
        }
    }

    fun shareTrip(chooser: Intent) {
        if (journalAllowed()) launch?.invoke(chooser)
    }

    internal fun phoneAccess() = calls.access(
        owner?.takeUnless { trips.screen.value.journal?.guest == true }, unlocked(), foreground, now.callIndicator
    )

    internal fun phoneAllowed() = phoneAccess().configure(
        now.page == Page.Phone && canEdit(), panel.busy
    )

    internal fun phoneSetup(action: () -> Unit) {
        if (phoneAllowed()) action()
        else {
            drive()
            notify("Unlock your driver profile after the call to use phone settings")
        }
    }

    internal fun setCallIndicator(enabled: Boolean) = phoneSetup {
        val access = phoneAccess()
        if (enabled && !(access.telecom && access.granted)) return@phoneSetup
        viewModelScope.launch {
            try { preferences.setCallIndicator(enabled) }
            catch (_: IOException) { notify("Could not save phone settings") }
        }
    }

    internal fun phoneDestination(destination: PhoneDestination) = phoneSetup {
        launch?.invoke(destination.intent(getApplication()))
    }

    internal fun dialFavorite(review: DialReview, book: PhoneBook) = phoneSetup {
        val driverId = phoneAccess().driver.takeIf { driver?.protected == true }
        val intent = getApplication<Application>().confirmDialer(review, driverId, book)
        if (intent == null) notify("Review expired or dialer changed. Choose the recipient again.")
        else phoneSetup {
            drive()
            launch?.invoke(intent)
        }
    }

    internal fun callControls() {
        val requested = calls.handoff(phoneAccess(), now.page == Page.Drive && now.phone.managed)
        notify(if (requested) "Call controls requested" else "Use the factory phone controls")
    }

    fun homeSettings(requestRole: ((Intent) -> Unit)? = null) = edit {
        if (requestRole != null) {
            try {
                requestRole(panel.homeSettings(request = true))
                return@edit
            } catch (_: RuntimeException) {
                // A customized Android build can expose roles but block their confirmation UI.
            }
        }
        launch?.invoke(panel.homeSettings())
    }

    internal fun favoritesVisible() = foreground && drivers.cockpit === this && now.page == Page.Drive &&
        navigation.active == null && !now.listening && !assistant.state.value.active && unlocked()

    internal fun reviewFavorite(component: String) {
        if (!favoritesVisible() || component !in now.layout.pins) return
        // Review the latest installed target before dispatching a favorite.
        open(Page.Apps)
        if (now.page == Page.Apps) now = now.copy(reviewedFavorite = component)
    }

    fun select(link: AppLink) {
        if (!mayLaunchApp(now.page, canEdit(), unlocked(), drivers.cockpit === this, now.listening))
            return drive()
        if (link !in now.applications) return notify("App unavailable")
        val intent = panel.installedApp(link)
        if (intent != null) {
            if (!mayLaunchApp(now.page, canEdit(), unlocked(), drivers.cockpit === this, now.listening)) return drive()
            launch?.invoke(intent)
        } else {
            now = now.copy(applications = now.applications - link)
            notify("App unavailable. Choose another app.")
        }
    }

    fun press(key: Dock) {
        greetingPlayer.stop()
        if (!foreground) return
        if (appReview != null || assistant.state.value.active) {
            cancelVoice()
            if (key == Dock.Voice) return
        }
        if (key == Dock.Home) return drive()
        if (key == Dock.Maps) {
            if (navigation.active != null) {
                drive()
                return notify("Offline guidance active. End it before opening another navigator")
            }
            if (now.layout.navigator == null) launch?.invoke(panel.maps())
            else {
                val selected = now.preferredMaps
                val intent = selected?.let(panel::app)
                if (intent == null) notify("Map app unavailable. Choose one")
                else launch?.invoke(intent)
            }
            return
        }
        if (key == Dock.Play) return transport(Transport.Toggle)
        if (key == Dock.Next) return transport(Transport.Next)
        if (key == Dock.Voice && now.listening) return stopListening()
        if (panel.busy) return notify("Use call or factory controls")
        when (key) {
            Dock.Voice -> listen()
            Dock.Louder -> adjust(AudioManager.ADJUST_RAISE)
            Dock.Softer -> adjust(AudioManager.ADJUST_LOWER)
            Dock.Mute -> adjust(AudioManager.ADJUST_TOGGLE_MUTE)
            else -> Unit
        }
    }

    private fun adjust(direction: Int) {
        notify(panel.adjust(direction))
        tick()
    }

    internal fun unlocked() = runCatching {
        keyguard?.isKeyguardLocked == false && !keyguard.isDeviceLocked
    }.getOrDefault(false)

    // A profile switch cancels voice before recreating this cockpit with its new owner.
    internal fun voiceProfile(): String? =
        if (!unlocked() || trips.screen.value.journal?.guest == true) null else owner

    internal fun voiceSettingsAllowed(owner: String) = now.page == Page.Assistant &&
        canEdit() && voiceProfile() == owner

    internal fun onlineAllowed(owner: String, requireLock: Boolean) =
        now.page == Page.Drive && drivers.cockpit === this && foreground && !now.listening &&
            !panel.busy && panel.microphoneGranted && (!requireLock || keyguard?.isDeviceSecure == true) &&
            voiceProfile() == owner && !calls.sample(panel.audioMode, phoneAccess()).busy

    internal fun voiceTarget(): Target {
        val local = music.screen.value
        return Target(local.local, local.cursor.track, local.playRequested,
            now.preferredMaps?.component, panel.volume, panel.muted, local.book.queue)
    }

    internal fun performVoice(command: LocalCommand) {
        if (!foreground || panel.busy || !panel.microphoneGranted || !unlocked() ||
            drivers.cockpit !== this || calls.sample(panel.audioMode, phoneAccess()).busy) return
        when (command) {
            LocalCommand.Louder -> press(Dock.Louder)
            LocalCommand.Quieter -> press(Dock.Softer)
            LocalCommand.Mute -> adjust(AudioManager.ADJUST_MUTE)
            LocalCommand.Unmute -> adjust(AudioManager.ADJUST_UNMUTE)
            LocalCommand.Play -> transport(Transport.Play)
            LocalCommand.Pause -> transport(Transport.Pause)
            LocalCommand.Next -> press(Dock.Next)
            LocalCommand.Home -> drive()
            LocalCommand.Maps -> press(Dock.Maps)
        }
    }

    fun cancelVoice() {
        stopListening()
        notify("Voice cancelled")
    }

    private fun stopListening(keepFuel: Boolean = false) {
        appReview = null
        wheel.disarm()
        wakeDriver = null
        offline.stop()
        if (!keepFuel) navigation.cancelFuel()
        assistant.close()
        request++
        voiceTimeout?.cancel()
        voice?.cancel()
        voice?.destroy()
        voice = null
        now = now.copy(listening = false)
    }

    internal fun speechSettingsAllowed() = now.page == Page.Settings && canEdit() && voiceProfile() != null

    internal fun speechArchive() {
        if (speechSettingsAllowed()) launch?.invoke(Intent(Intent.ACTION_VIEW,
            android.net.Uri.parse(work.velox.launcher.voice.EnglishModel.ARCHIVE)).addCategory(Intent.CATEGORY_BROWSABLE))
    }

    private fun systemSpeech() =
        Build.VERSION.SDK_INT >= 31 && runCatching { panel.voiceAvailable }.getOrDefault(false)

    internal fun wheelProblem(): String? = when {
        !panel.microphoneGranted -> "Allow microphone access first."
        !offline.installed && !systemSpeech() -> "Install offline English first."
        else -> null
    }

    internal fun changeWheelVoice(enable: Boolean) {
        if (now.wheelVoice == null || !speechSettingsAllowed() || enable && wheelProblem() != null) return
        wheel.reset(SystemClock.uptimeMillis())
        now = now.copy(wheelVoice = null, wheelSaveFailed = false)
        viewModelScope.launch {
            try {
                preferences.setVoiceButton(enable)
                now = now.copy(wheelVoice = enable)
            } catch (_: IOException) {
                now = now.copy(wheelVoice = false, wheelSaveFailed = true)
            }
        }
    }

    private fun wheelAllowed() = now.wheelVoice == true && foreground && now.page == Page.Drive &&
        drivers.cockpit === this && voiceProfile() != null && !panel.busy && panel.microphoneGranted

    internal fun voiceButton(event: KeyEvent): Boolean {
        val physical = event.hasNoModifiers() && runCatching { event.device?.isVirtual == false }.getOrDefault(false) &&
            event.flags and (KeyEvent.FLAG_SOFT_KEYBOARD or
            KeyEvent.FLAG_FALLBACK or KeyEvent.FLAG_VIRTUAL_HARD_KEY) == 0
        val eligible = physical && wheelAllowed() && !calls.sample(panel.audioMode, phoneAccess()).busy &&
            wheelProblem() == null
        val action = wheel.handle(event.keyCode, event.action, event.deviceId, event.downTime, event.eventTime,
            SystemClock.uptimeMillis(), event.repeatCount != 0 || event.isLongPress,
            event.isCanceled || event.flags and KeyEvent.FLAG_CANCELED_LONG_PRESS != 0,
            eligible, now.listening || assistant.state.value.active)
        return when (action) {
            VoiceKeyAction.Pass -> false
            VoiceKeyAction.Hold -> true
            VoiceKeyAction.Cancel -> { cancelVoice(); true }
            VoiceKeyAction.Listen -> { press(Dock.Voice); true }
        }
    }

    internal fun tapVoiceOrb() {
        if (offline.waiting == null) return press(Dock.Voice)
        val driver = wakeDriver
        if (driver == null || !wakeReady(driver)) return cancelVoice()
        offline.tapWake()
    }

    private fun canSend(review: QuickReview): Boolean =
        appReview === review && review.current(nowMs()) && owner != null && onlineAllowed(owner, false) &&
            !drivers.busy && navigation.active == null && !assistant.state.value.active

    private fun reviewApp(command: QuickVoice) {
        if (owner == null || !onlineAllowed(owner, false)) return notify("Select and unlock your driver profile")
        if (navigation.active != null) return notify("End guidance before opening another app")
        // Only resolve the handler here. No saved place is opened or shared before confirmation.
        val preview = resolveQuickVoice(getApplication(), command, "Home", canEdit(), preview = true)
        if (preview.intent == null) return notify(preview.message)
        appReview = QuickReview(command, preview, nowMs())
    }

    internal fun sendApp(review: QuickReview) {
        if (!canSend(review) || !review.accept(nowMs())) return
        viewModelScope.launch {
            val command = review.command
            val home = if (command is QuickVoice.Navigate && command.destination == null) {
                trips.open()
                val state = withTimeoutOrNull(3000) {
                    trips.screen.first { it.journal != null || it.error != null }
                }
                if (state == null || state.error != null || state.pending) null else homeDestination(state.journal)
            } else null
            if (!canSend(review)) return@launch
            val result = resolveQuickVoice(getApplication(), command, home, canEdit())
            if (!canSend(review)) return@launch
            appReview = null
            val target = result.intent ?: return@launch notify(result.message)
            if (!review.matches(target)) return@launch notify("App changed. Ask again")
            launch?.invoke(target)
        }
    }

    internal val savedWake = preferences.wakePhrase
    internal fun saveWake(phrase: WakePhrase?) {
        if (!speechSettingsAllowed()) return
        viewModelScope.launch {
            try {
                preferences.setWakePhrase(phrase)
            } catch (_: IOException) {
                offline.status = "Could not save the wake phrase."
            }
        }
    }

    private fun wakeReady(profile: String, phone: PhoneState): Boolean =
        Build.VERSION.SDK_INT >= 29 && foreground && panel.microphoneGranted && offline.installed &&
            !offline.importing && now.page == Page.Drive && drivers.cockpit === this &&
            // The journal opens on demand. voiceProfile already excludes guest and temporary sessions.
            wakeAllowed(phone, calls.idle(phoneAccess()), profile == voiceProfile(), navigation.active != null)

    private fun wakeReady(profile: String) = wakeReady(profile, calls.sample(panel.audioMode, phoneAccess()))

    internal fun startWake(phrase: WakePhrase, extended: Boolean) {
        val profile = voiceProfile() ?: return
        if (!speechSettingsAllowed() || offline.importing || !offline.installed) return
        drive()
        if (!wakeReady(profile)) return notify("Wake off · Check phone and microphone access")
        val started = ++request
        val deadline = nowMs() + 5 * 60_000L
        pulse = work.velox.launcher.voice.VoicePulse()
        wakeDriver = profile
        now = now.copy(listening = true, liveHome = false)
        fun allowed() = request == started && wakeDriver == profile && nowMs() < deadline && wakeReady(profile)
        voiceTimeout = viewModelScope.launch {
            delay(5 * 60_000L)
            if (request == started) {
                stopListening()
                notify("Wake off · Time limit")
            }
        }
        offline.listen(pulse, ::allowed, ::cancelVoice, { text ->
            if (started != request) return@listen
            val valid = allowed()
            stopListening()
            // Only the fresh command can reach this point. A wake phrase never grants consent.
            val query = text?.takeIf { extended }?.let(::afterActivation)
            val command = (query?.text ?: text)?.let(::localCommand)
            val direct = text?.let(::quickVoice)
            when {
                !valid || !wakeReady(profile) || text == "cancel" -> notify("Wake off")
                direct != null -> reviewApp(direct)
                command == LocalCommand.Maps -> notify("Wake off · Use the dock")
                command != null -> performVoice(command)
                query != null -> assistant.ask(query)
                else -> notify("Wake off · Use the dock")
            }
        }, wake = phrase, extended = extended)
    }

    private fun listen() {
        wheel.disarm()
        val pending = navigation.fuel?.takeIf { it.heard }
        val route = navigation.active?.plan
        if (pending == null) navigation.cancelFuel()
        navigation.silence()
        if (!unlocked()) return notify("Unlock this panel to use voice")
        val profile = voiceProfile()
        val system = systemSpeech()
        if (!system && !offline.installed) {
            notify("Install offline English in Settings or use the dock")
            return
        }
        if (!panel.microphoneGranted) {
            notify("Allow voice in Settings")
            return
        }
        val started = ++request
        val deadline = nowMs() + 10_000
        pulse = work.velox.launcher.voice.VoicePulse()
        now = now.copy(listening = true)
        try {
            fun allowed() = request == started && nowMs() < deadline && foreground && !panel.busy && panel.microphoneGranted &&
                unlocked() && drivers.cockpit === this && profile == voiceProfile() &&
                !calls.sample(panel.audioMode, phoneAccess()).busy
            val finish: (String?) -> Unit = result@{ phrase ->
                if (started != request || !foreground) return@result
                stopListening(keepFuel = true)
                if (nowMs() >= deadline || panel.busy || !panel.microphoneGranted || !unlocked() || profile != voiceProfile() ||
                    drivers.cockpit !== this || calls.sample(panel.audioMode, phoneAccess()).busy)
                    return@result navigation.cancelFuel()
                if (!system && phrase == null) {
                    navigation.cancelFuel()
                    return@result notify("No clear offline command. Use the dock")
                }
                val direct = phrase?.let(::quickVoice)
                val query = phrase?.let(::afterActivation)
                val local = query?.text ?: phrase
                val phone = local?.let(::phoneRequest)
                val command = local?.let(::localCommand)
                val fuel = local?.let(::fuelCommand)
                if (fuel == null) navigation.cancelFuel()
                when {
                    local?.trim()?.lowercase()?.trimEnd('.', '?', '!') in listOf("cancel", "never mind") ->
                        notify("Voice cancelled")
                    direct != null -> reviewApp(direct)
                    fuel != null -> {
                        if (now.page != Page.Drive || calls.sample(panel.audioMode, phoneAccess()).busy)
                            return@result navigation.cancelFuel()
                        val volume = if (fuel == FuelCommand.FindQuieter)
                            panel.adjust(AudioManager.ADJUST_LOWER) else null
                        if (volume != null) tick()
                        navigation.handleFuel(fuel, pending, route, volume)
                    }
                    command != null -> performVoice(command)
                    phone == PhoneRequest.Tools -> open(Page.Phone)
                    phone == PhoneRequest.NoDial -> notify("Choose a recipient in the phone app")
                    profile != null && local != null && scenes.hear(local) -> Unit
                    query != null -> assistant.ask(query)
                    else -> notify("Try “mute”, “next song” or “scene Night drive”")
                }
            }
            if (Build.VERSION.SDK_INT >= 31 && system) voice = panel.listen(pulse, finish)
            else offline.listen(pulse, ::allowed, ::cancelVoice, finish)
            voiceTimeout = viewModelScope.launch {
                delay(10_000)
                if (request == started) stopListening()
            }
        } catch (_: RuntimeException) {
            stopListening()
            notify("On-device speech unavailable")
        }
    }
}
