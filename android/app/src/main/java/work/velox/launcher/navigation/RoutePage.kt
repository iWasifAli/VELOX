package work.velox.launcher.navigation

import android.view.WindowManager
import androidx.activity.compose.LocalActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.Instant
import work.velox.launcher.panelFormats
import kotlin.math.roundToInt
import kotlinx.coroutines.*
import work.velox.launcher.Cockpit
import work.velox.launcher.Page
import work.velox.launcher.Screen
import work.velox.launcher.trip.distance
import work.velox.launcher.trip.FavoriteRoute

private fun NavigationProblem.message() = when (this) {
    NavigationProblem.Coverage -> "Outside this region. Choose points within the same installed area."
    NavigationProblem.NoRoute -> "No route found. Check the stops and avoidances."
    NavigationProblem.Invalid -> "Check the search or choose distinct stops."
    NavigationProblem.Unsupported -> "This panel cannot run the offline router."
    NavigationProblem.Closed -> "Route planning ended."
    NavigationProblem.Data -> "Map data unavailable. Check the installed edition."
}

@Composable
private fun estimate(meters: Double, seconds: Double, miles: Boolean): String {
    val arrival = panelFormats().clock(Instant.now().plusSeconds(seconds.toLong()))
    return distance(meters, miles) + " · " + (seconds / 60).roundToInt().coerceAtLeast(1) + " min · ETA " + arrival
}

@Composable
private fun RegionMap(
    session: MapSession, route: RoutePlan, point: GeoPoint?, follow: Boolean,
    modifier: Modifier, onFailure: () -> Unit = {}
) {
    key(session) {
        DisposableEffect(session) {
            session.attach()
            onDispose { /* Released by OfflineRouteMap after native detachment. */ }
        }
        OfflineRouteMap(session.lease, route, point, modifier, follow, session::detach, onFailure)
    }
}

@Composable
internal fun RoutePage(cockpit: Cockpit, miles: Boolean) {
    val activity = LocalActivity.current ?: return
    if (!cockpit.routeEditorAllowed()) return
    val window = activity.window
    DisposableEffect(window) {
        val flag = WindowManager.LayoutParams.FLAG_SECURE
        val previous = window.attributes.flags and flag != 0
        window.addFlags(flag)
        onDispose { if (!previous) window.clearFlags(flag) }
    }
    var installed by remember { mutableStateOf<List<MapOffer>?>(null) }
    var opening by remember { mutableStateOf(false) }
    var current by remember { mutableStateOf<MapSession?>(null) }
    var message by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val app = activity.application
    val navigation = cockpit.navigation
    DisposableEffect(navigation) {
        onDispose { current?.takeUnless { it === navigation.active?.session }?.retire() }
    }
    LaunchedEffect(app) {
        try {
            val store = MapStore.open(app)
            installed = withContext(Dispatchers.IO) { store.offers.mapNotNull { store.installed(it.id) } }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { message = "Could not read the map catalog."; installed = emptyList() }
    }
    fun open(offer: MapOffer) {
        if (!cockpit.routeEditorAllowed() || opening) return
        opening = true
        message = ""
        scope.launch {
            var lease: Lease? = null
            try {
                val store = MapStore.open(app)
                withContext(Dispatchers.IO) { lease = store.storage.acquire(offer.id) }
                val checked = lease
                if (checked == null) message = "Could not verify this edition. Remove and download it again."
                else if (cockpit.routeEditorAllowed()) {
                    current = MapSession(checked)
                    lease = null
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { message = "Region unavailable." }
            finally {
                if (lease != null) withContext(NonCancellable + Dispatchers.IO) { lease?.close() }
                opening = false
            }
        }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Plan an offline route", style = MaterialTheme.typography.titleLarge)
        val selected = current
        if (selected == null) {
            if (message.isNotEmpty()) Text(message)
            if (opening || installed == null) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (installed?.isEmpty() == true) Text("No offline maps installed. Review available regions or choose an external navigator.")
            for (offer in installed.orEmpty()) {
                Button(enabled = !opening, onClick = { open(offer) }) {
                    Text("${offer.label} · Edition ${offer.region.edition}")
                }
            }
            OutlinedButton(onClick = { cockpit.open(Page.Regions) }) { Text("Manage offline maps") }
        } else key(selected) {
            OutlinedButton(onClick = {
                selected.retire()
                current = null
            }) { Text("Change region") }
            ItineraryEditor(cockpit, selected, miles)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ItineraryEditor(cockpit: Cockpit, session: MapSession, miles: Boolean) {
    val trips = cockpit.trips
    val trip by trips.screen.collectAsStateWithLifecycle()
    val journal = trip.journal
    LaunchedEffect(trips) { if (cockpit.routeEditorAllowed()) trips.open() }
    var startTrip by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf(emptyList<Place>()) }
    var stops by remember { mutableStateOf(emptyList<Place>()) }
    var destination by remember { mutableStateOf<Place?>(null) }
    var avoid by remember { mutableStateOf(Avoidances()) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var plans by remember { mutableStateOf(emptyList<RoutePlan>()) }
    var selection by remember { mutableIntStateOf(0) }
    val nav = cockpit.navigation
    val position = nav.position
    val scope = rememberCoroutineScope()
    fun reset() { plans = emptyList(); selection = 0; message = "" }
    fun run(action: suspend () -> Unit) {
        if (busy || !cockpit.routeEditorAllowed()) return
        busy = true
        reset()
        scope.launch {
            try { action() }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: NavigationFailure) { message = failure.problem.message() }
            catch (_: Exception) { message = "Cannot plan with this edition." }
            finally { busy = false }
        }
    }
    val panel by cockpit.screen.collectAsStateWithLifecycle()
    if (!panel.preciseLocation) {
        Text("Opening the GPS prompt clears your search, unsaved stops, destination and route preferences.")
        if (journal?.guest == false && destination != null) Text("Save a favorite route first to keep your plan.")
        OutlinedButton(enabled = !busy, onClick = { cockpit.open(Page.Location) }) {
            Text("Enable GPS for the starting point")
        }
    } else Text("Start · " + if (position == null) "Waiting for GPS" else "Current GPS position")
    if (journal != null && journal.routes.isNotEmpty()) {
        var choosing by remember { mutableStateOf(false) }
        OutlinedButton(enabled = !busy, onClick = { choosing = !choosing }) {
            Text(if (choosing) "Hide favorite routes" else "Choose a favorite route")
        }
        if (choosing) {
            Text("Load replaces your draft stops and avoidances. Active guidance stays unchanged.")
            for (favorite in journal.routes) {
                val covered = favorite.inside(session.planner.region.bounds)
                OutlinedButton(enabled = covered && !busy, onClick = {
                    if (cockpit.routeEditorAllowed()) {
                        reset()
                        query = ""
                        results = emptyList()
                        stops = favorite.waypoints.dropLast(1)
                        destination = favorite.waypoints.last()
                        avoid = favorite.avoid
                        choosing = false
                    }
                }) {
                    Text(if (covered) "Load · " + favorite.name else favorite.name + " · Outside this region")
                }
            }
        }
    }
    OutlinedTextField(value = query, onValueChange = { query = it.take(160); results = emptyList(); reset() },
        singleLine = true, enabled = !busy, label = { Text("Address or place in this region") },
        modifier = Modifier.fillMaxWidth())
    Button(enabled = query.isNotBlank() && !busy, onClick = {
        run {
            results = session.planner.search(query)
            if (results.isEmpty()) message = "No matches in this region."
        }
    }) { Text("Search offline") }
    if (journal != null && journal.places.isNotEmpty()) {
        OutlinedButton(enabled = !busy, onClick = {
            if (cockpit.routeEditorAllowed()) {
                reset()
                results = savedMatches(journal.places, query, session.planner.region.bounds)
                if (results.isEmpty()) message = "No saved destinations match in this region."
            }
        }) { Text(if (query.isBlank()) "Show saved destinations" else "Search saved destinations") }
    }
    trip.error?.let { error ->
        Text(error, color = MaterialTheme.colorScheme.error)
        OutlinedButton(onClick = { if (cockpit.routeEditorAllowed()) trips.retry() }) { Text("Retry journal") }
    }
    if (trip.pending) Text("Saving changes on this panel…")
    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    if (message.isNotEmpty()) Text(message, color = MaterialTheme.colorScheme.primary)
    for (place in results) {
        Text(listOf(place.name, place.address, place.locality).filter { it.isNotBlank() }.joinToString(" · "))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(enabled = !busy, onClick = {
                reset(); destination = place; results = emptyList(); query = ""
            }) { Text("Destination") }
            OutlinedButton(enabled = !busy && stops.size < 8, onClick = {
                reset(); stops = stops + place; results = emptyList(); query = ""
            }) { Text("Add stop") }
        }
    }
    stops.forEachIndexed { index, place ->
        Text("Stop ${index + 1} · ${place.name} · ${place.locality}")
        FlowRow {
            for (direction in listOf(-1, 1)) TextButton(enabled = !busy && index + direction in stops.indices, onClick = {
                reset()
                stops = stops.toMutableList().apply { add(index + direction, removeAt(index)) }
            }) { Text(if (direction < 0) "Earlier" else "Later") }
            TextButton(enabled = !busy, onClick = {
                reset(); stops = stops.filterIndexed { i, _ -> i != index }
            }) { Text("Remove") }
        }
    }
    destination?.let { place ->
        Text("Finish · ${place.name} · ${place.locality}")
        if (journal != null && journal.places.none { it.point.lat == place.point.lat && it.point.lon == place.point.lon }) {
            var naming by remember(place) { mutableStateOf(false) }
            if (naming) {
                var label by remember(place) { mutableStateOf(place.name.take(80)) }
                OutlinedTextField(label = { Text("Destination name") }, singleLine = true,
                    value = label, onValueChange = { label = it.take(80) })
                Text(if (journal.guest) "Remember this location only until this session ends."
                    else "Save this name and its precise coordinates to the local journal.")
                Button(enabled = !busy && !trip.pending && trip.error == null && label.isNotBlank(), onClick = {
                    if (cockpit.routeEditorAllowed()) {
                        message = if (trips.savePlace(label, place.point.lat, place.point.lon)) ""
                            else "Use a short name with letters or remove an old destination."
                    }
                }) { Text(if (journal.guest) "Keep for this session" else "Confirm save") }
                TextButton(onClick = { naming = false }) { Text("Cancel") }
            } else OutlinedButton(enabled = !busy, onClick = { naming = true }) { Text("Remember destination") }
        }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(avoid.tolls, { reset(); avoid = avoid.copy(tolls = !avoid.tolls) },
            { Text("Avoid tolls") }, enabled = !busy)
        FilterChip(avoid.highways, { reset(); avoid = avoid.copy(highways = !avoid.highways) },
            { Text("Avoid highways") }, enabled = !busy)
        FilterChip(avoid.ferries, { reset(); avoid = avoid.copy(ferries = !avoid.ferries) },
            { Text("Avoid ferries") }, enabled = !busy)
    }
    if (destination != null && journal != null && !journal.guest) {
        var namingRoute by remember(destination, stops, avoid) { mutableStateOf(false) }
        if (!namingRoute) {
            OutlinedButton(enabled = !busy, onClick = { namingRoute = true }) { Text("Add to favorite routes") }
        } else {
            var name by remember(destination, stops, avoid) { mutableStateOf("") }
            Text("Save the chosen stops, destination coordinates and avoidances on this panel. " +
                "Your starting point and driven path stay out of this favorite.")
            OutlinedTextField(value = name, singleLine = true, label = { Text("Route name") },
                onValueChange = { name = it.take(48) })
            Button(enabled = !busy && !trip.pending && trip.error == null && name.isNotBlank(), onClick = {
                if (cockpit.routeEditorAllowed()) {
                    val end = destination ?: return@Button
                    val favorite = try { FavoriteRoute.create(name, stops, end, avoid) }
                        catch (_: IllegalArgumentException) { null }
                    if (favorite != null && trips.favoriteRoute(favorite)) {
                        namingRoute = false
                        message = "Added to favorite routes"
                    } else message = "Use a unique name or remove an old favorite. Limit 32 routes."
                }
            }) { Text("Confirm favorite") }
            TextButton(onClick = { namingRoute = false }) { Text("Cancel") }
        }
    }
    Button(enabled = !busy && position != null && destination != null, onClick = {
        val here = nav.position ?: return@Button
        val end = destination ?: return@Button
        run {
            results = emptyList()
            plans = session.planner.routes(Itinerary(here, stops.map { it.point }, end.point, avoid))
        }
    }) { Text("Compare routes") }
    if (plans.isNotEmpty()) {
        if (plans.size == 1) Text(if (stops.isEmpty()) "No alternate route available." else
            "One continuous route through all stops. Separate leg alternatives unavailable.")
        Text("Offline estimates · Traffic excluded")
        plans.forEachIndexed { index, route ->
            OutlinedButton(onClick = { selection = index }) {
                Text((if (selection == index) "Selected · " else "") + estimate(route.meters, route.seconds, miles))
            }
        }
        val route = plans[selection]
        RegionMap(session, route, position, false, Modifier.fillMaxWidth().height(216.dp), cockpit::recordPerformanceFailure)
        val canStartTrip = journal != null && journal.interrupted == null && trip.active == null
        if (canStartTrip) {
            FilterChip(selected = startTrip, onClick = { startTrip = !startTrip },
                label = { Text(if (journal?.save == true) "Start trip and save summary" else "Start temporary trip") })
            if (startTrip) Text("Exact GPS recording stays off. Finish the trip separately.")
        }
        if (nav.active != null) Text("This replaces the current destination and all remaining stops.")
        key(route, cockpit, journal?.guest) {
            DepartureBrief(cockpit, session.planner.region, route) {
                if (!nav.start(session, route)) message = "Position changed. Recalculate before starting."
                else if (canStartTrip && startTrip) trips.start()
            }
        }
    }
}

@Composable
internal fun GuidanceView(s: Screen, cockpit: Cockpit, active: Directions) {
    val progress = active.progress
    val miles = s.layout.miles
    val speed = s.motion.displaySpeed(miles) + if (miles) " mph" else " km/h"
    val instruction = when {
        progress == null -> "Waiting for reliable GPS"
        progress.arrived -> "Destination reached"
        active.recalculating -> "Recalculating…"
        progress.offRoute -> "Off route · Checking position"
        else -> {
            val meters = progress.maneuverMeters
            val range = if (meters < 1000 && !miles) "${meters.roundToInt()} m" else distance(meters, miles)
            "$range · " + active.plan.steps[progress.maneuverIndex].instruction
        }
    }
    val nav = cockpit.navigation
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Text(instruction, modifier = Modifier.weight(1f), fontSize = 20.sp, maxLines = 2,
                overflow = TextOverflow.Ellipsis)
            TextButton(onClick = nav::mute) { Text(if (nav.muted) "Speak" else "Quiet") }
            TextButton(onClick = nav::end) { Text("End") }
        }
        if (progress != null && !progress.arrived && !progress.offRoute && progress.lanes.isNotEmpty()) {
            Text("Lanes · " + progress.lanes.joinToString("  ") {
                (if (it.active) "✓ " else if (it.valid) "• " else "– ") + it.indications.joinToString("/")
            }, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        RegionMap(active.session, active.plan, active.position, true, Modifier.fillMaxWidth().weight(1f), cockpit::recordPerformanceFailure)
        val eta = if (progress == null || progress.arrived || progress.offRoute) "" else
            " · " + estimate(progress.remainingMeters, progress.remainingSeconds, miles)
        Text("$speed · Offline$eta", color = MaterialTheme.colorScheme.primary, fontSize = 16.sp,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
