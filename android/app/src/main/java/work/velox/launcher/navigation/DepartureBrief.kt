package work.velox.launcher.navigation

import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.*
import work.velox.launcher.Cockpit
import work.velox.launcher.Page
import work.velox.launcher.scenes.DriveScene
import work.velox.launcher.link.*
import work.velox.launcher.nowMs

private val timeFormat = DateTimeFormatter.ofPattern("MMM d, HH:mm z")
private fun Instant.localTime() = atZone(ZoneId.systemDefault()).format(timeFormat)

private fun LinkProblem.description() = when (this) {
    LinkProblem.Limited -> "Service paused or allowance exhausted."
    LinkProblem.Conflict -> "Request already processed. No second charge."
    LinkProblem.NotLinked, LinkProblem.Expired -> "Link this driver account to check live conditions."
    LinkProblem.LockRequired, LinkProblem.UnlockRequired -> "Unlock the panel before checking live conditions."
    LinkProblem.Offline -> "Live service unreachable."
    else -> "No verified report available."
}

/** One parked review. Replacing the plan or leaving the editor cancels the request and discards results. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DepartureBrief(cockpit: Cockpit, region: Region, route: RoutePlan, start: () -> Unit) {
    val app = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val owner = cockpit.owner
    val api = remember(cockpit) { PanelLink.create(app, owner) }
    val trips by cockpit.trips.screen.collectAsState()
    val permitted = !region.synthetic && owner != null && trips.journal?.guest == false &&
        route.regionDigest == region.entry.digest && api != null
    var weatherAccessUntil by remember { mutableStateOf<Instant?>(null) }
    val reports = remember { mutableStateMapOf<ConditionService, Conditions>() }
    var loading by remember { mutableStateOf<ConditionService?>(null) }
    val errors = remember { mutableStateMapOf<ConditionService, String>() }
    var clock by remember { mutableStateOf(Instant.now()) }
    LaunchedEffect(reports.toMap()) {
        clock = Instant.now()
        while (reports.values.any { it.fresh(clock, nowMs()) }) {
            delay(1_000)
            clock = Instant.now()
        }
    }

    fun allowed() = scope.isActive && cockpit.routeEditorAllowed() && cockpit.owner == owner &&
        cockpit.trips.screen.value.journal?.guest == false
    fun request(service: ConditionService) {
        if (!permitted || !allowed() || loading != null ||
            service == ConditionService.Traffic && !region.traffic) return
        loading = service
        errors.remove(service)
        // Keep a fresh closure warning visible and enforce it through a failed refresh.
        if (reports[service]?.closed != true) reports.remove(service)
        scope.launch {
            try {
                val linked = api.saved() ?: throw LinkFailure(LinkProblem.NotLinked)
                val response = api.conditions(linked.deviceId, service, region.entry) {
                    withContext(Dispatchers.Main.immediate) { allowed() }
                }
                val report = withContext(Dispatchers.Default) {
                    readConditions(response, service, region.entry, region.bounds, route.shape, Instant.now(), nowMs())
                }
                if (allowed()) {
                    clock = Instant.now()
                    if (service == ConditionService.Weather) weatherAccessUntil = linked.expiresAt
                    val previous = reports[service]
                    if (previous != null && previous.retainClosure(report, clock, nowMs())) {
                        errors[service] = "No newer verified report available."
                    } else reports[service] = report
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (limit: ConditionLimit) {
                errors[service] = when {
                    limit.paused -> "Service paused."
                    limit.reset != null -> "Allowance exhausted. Resets ${limit.reset.localTime()}."
                    else -> "Allowance exhausted."
                }
            } catch (failure: LinkFailure) {
                if (failure.problem == LinkProblem.NotLinked) {
                    val warning = reports[ConditionService.Traffic]?.afterUnlink(Instant.now(), nowMs())
                    weatherAccessUntil = null
                    reports.clear()
                    errors.clear()
                    if (warning != null) reports[ConditionService.Traffic] = warning
                }
                errors[service] = failure.problem.description()
            } catch (_: Exception) {
                errors[service] = "Report could not be verified."
            } finally {
                loading = null
            }
        }
    }

    Text("Departure brief", style = MaterialTheme.typography.titleMedium)
    if (!permitted) {
        Text("Live conditions unavailable. Continue with offline estimates.")
    } else {
        Text("Each check shares the map region and edition with VELOX using your linked account. " +
            "A fresh report uses one request. Stops and GPS coordinates stay on the panel.")
        FlowRow {
            if (region.traffic) OutlinedButton(enabled = loading == null,
                onClick = { request(ConditionService.Traffic) }) { Text("Share region for traffic") }
            OutlinedButton(enabled = loading == null,
                onClick = { request(ConditionService.Weather) }) { Text("Share region for weather") }
        }
        for (service in ConditionService.entries) {
            val report = reports[service]
            val label = when {
                service == ConditionService.Traffic && !region.traffic -> "No regional coverage."
                loading == service && report?.closed != true -> "Checking…"
                report == null -> "No live estimate."
                report.observedAt == null -> report.summary
                !report.fresh(clock, nowMs()) -> "Report expired."
                report.credit.isEmpty() -> report.summary
                else -> report.summary + " · Observed " + report.observedAt.localTime() + "\n" + report.credit
            }
            Text("${service.name} · $label")
            errors[service]?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            if (report != null && report.fresh(clock, nowMs()) && !report.closed &&
                report.delaySeconds != null && report.delaySeconds > 0) {
                Text("With reported delays · ETA " +
                    clock.plusSeconds(route.seconds.toLong() + report.delaySeconds).localTime())
            }
        }
    }
    fun blocked() = reports[ConditionService.Traffic]?.let { it.closed && it.fresh(Instant.now(), nowMs()) } == true
    val weather = reports[ConditionService.Weather]
    if (weather != null && weather.fresh(clock, nowMs()) && permitted && loading == null &&
        weatherAccessUntil?.isAfter(clock) == true && !blocked() && errors.isEmpty() &&
        cockpit.suggestionAllowed(Page.Route)) {
        val controls = cockpit.scenes
        val scenes by controls.state.collectAsState()
        var offer by remember(weather, scenes.book) { mutableStateOf<DriveScene?>(null) }
        fun current() = allowed() && reports[ConditionService.Weather] === weather &&
            loading == null && errors.isEmpty() && weatherAccessUntil?.isAfter(Instant.now()) == true && !blocked()
        LaunchedEffect(weather, scenes.book) {
            if (current()) offer = controls.rainOffer(weather.currentRain(Instant.now(), nowMs()))
        }
        offer?.let { scene ->
            if (current() && weather.currentRain(clock, nowMs()) == true) {
                Text("Rain reported in this region. Apply ${scene.name}?")
                if (scene.startTrip || scene.playlist != null) Text("Trip and playlist actions stay in Scenes.")
                FlowRow {
                    FilledTonalButton(enabled = !scenes.pending, onClick = {
                        offer = null
                        controls.acceptRain(scene) { current() && weather.currentRain(Instant.now(), nowMs()) == true }
                    }) { Text("Apply scene") }
                    TextButton(onClick = {
                        offer = null
                        controls.dismissRain(scene)
                    }) { Text("Dismiss for trip") }
                }
            }
        }
    }
    Button(enabled = !blocked(), onClick = {
        if (!blocked() && cockpit.routeEditorAllowed()) start()
    }) { Text(if (cockpit.navigation.active == null) "Start guidance" else "Confirm replacement") }
}
