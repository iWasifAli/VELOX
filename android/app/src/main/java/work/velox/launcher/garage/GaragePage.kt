package work.velox.launcher.garage

import android.app.ActivityManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.BitmapCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import work.velox.launcher.Cockpit
import work.velox.launcher.OpeningLight
import work.velox.launcher.OpeningMark
import work.velox.launcher.StudioLight
import work.velox.launcher.vehicleLight
import work.velox.launcher.Screen
import java.io.IOException

@Composable
private fun Poster(
    model: Preview, car: Choice, small: Boolean = false, opening: OpeningLight? = null, home: Boolean = false
) {
    val app = LocalContext.current.applicationContext
    val make = car.series.make
    val badge by key(car.id, make, car.emblem) {
        produceState<Bitmap?>(null) {
            value = withContext(Dispatchers.IO) {
                try { app.brandBadgeImage(make, car.emblem)?.grilleMark() }
                catch (_: OutOfMemoryError) { null }
            }
        }
    }
    var failed by remember(model.asset, small) { mutableStateOf(false) }
    val bitmap by produceState<Bitmap?>(null, model.asset, small) {
        value = null
        value = withContext(Dispatchers.IO) {
            try {
                val manager = app.getSystemService(ActivityManager::class.java)
                val compact = small || manager.isLowRamDevice ||
                    ActivityManager.MemoryInfo().also(manager::getMemoryInfo).lowMemory
                app.assets.open("garage/models/${model.asset}.webp").use {
                    val options = BitmapFactory.Options().apply { inSampleSize = if (compact) 2 else 1 }
                    BitmapFactory.decodeStream(it, null, options)
                }
            } catch (_: IOException) { null }
            catch (_: OutOfMemoryError) { null }
        }
        failed = value == null
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        if (failed) Text("Preview unavailable")
        bitmap?.let { photo ->
            val plate = car.plate
            val image = plate?.let { posterPlate(it, home) }
            val description = if (plate != null && image != null)
                "${plate.region.title} number plate · ${plate.value}" else null
            val label = if (home && description != null) "${model.label}. $description" else model.label
            Image(photo.asImageBitmap(), label, Modifier.fillMaxSize().testTag("poster-" + model.asset)
                .posterDetails(model.asset, photo, badge, opening, if (home) image else null), contentScale = ContentScale.Fit)
            if (!home && image != null) Image(image.asImageBitmap(), description,
                Modifier.align(Alignment.BottomEnd).padding(6.dp).width(116.dp).aspectRatio(512f / 170))
        }
    }
}

// The editor keeps its enlarged proof. Home only needs a filtered bumper texture.
// Drop the previous driver's image immediately, even while the next plate decodes.
@Composable
private fun posterPlate(plate: NumberPlate, home: Boolean): Bitmap? = key(plate, home) {
    val app = LocalContext.current.applicationContext
    val image by produceState<Bitmap?>(null) {
        value = withContext(Dispatchers.Default) {
            runCatching {
                val full = app.plateImage(plate)
                if (home && full.colorSpace != null) BitmapCompat.createScaledBitmap(full, 80, 40, null, true)
                else full
            }.getOrNull()
        }
    }
    image
}

// A separate text plate, never a logo or part of the modeled vehicle.
@Composable
internal fun BoxScope.TextBadge(car: Choice) {
    val name = car.badgeText ?: return
    Text(name, Modifier.align(Alignment.TopStart).padding(8.dp).fillMaxWidth(.55f)
        .wrapContentWidth(Alignment.Start).background(Color(0xE8101723), RoundedCornerShape(6.dp))
        .padding(horizontal = 10.dp, vertical = 4.dp)
        .clearAndSetSemantics { contentDescription = "Text badge · $name" },
        maxLines = 1, overflow = TextOverflow.Ellipsis, color = Color.White,
        fontSize = 12.sp, fontWeight = FontWeight.Bold)
}

@Composable
internal fun HomeVehicle(
    car: Choice, catalog: Catalog, modifier: Modifier, live: Boolean = false,
    speedMps: Float? = null, example: Boolean = false, opening: OpeningLight? = null, onFailure: () -> Unit = {}
) {
    val model = remember(car, catalog) { catalog.preview(car) }
    val colors = MaterialTheme.colorScheme
    key(model.asset, car.series.make, car.id, car.paint, car.finish, car.wheels, car.plate, car.emblem) {
        var surface by remember(live) { mutableStateOf<HomeSurface?>(null) }
        val ready = surface != null
        BoxWithConstraints(modifier.fillMaxWidth().testTag("vehicle-" + model.asset)) {
            val detailed = maxWidth >= 360.dp && maxHeight >= 238.dp
            val showTitle = maxHeight >= 196.dp && maxWidth >= 290.dp
            val title = if (example) "Civic X  ·  Demo" else car.title
            val view = if (ready) "3D" else "Reference"
            val kind = if (model.asset != car.series.body) "Model study"
                else "Generic ${car.series.body}"
            val caption = if (!showTitle && example) "Demo  ·  $view" else "$kind  ·  $view"
            Box(Modifier.fillMaxSize().padding(top = if (showTitle) 30.dp else 0.dp, bottom = 19.dp)
                .drawBehind {
                    if (!ready) return@drawBehind
                    val center = Offset(size.width * .49f, size.height * .78f)
                    scale(1f, .22f, center) {
                        drawCircle(Brush.radialGradient(listOf(Color.Black.copy(.86f), Color.Black.copy(.34f),
                            Color.Transparent), center, size.width * .48f), size.width * .48f, center)
                    }
                }) {
                if (opening != null) opening.StudioLight()
                val reveal = if (opening == null) Modifier else Modifier.graphicsLayer {
                    alpha = opening.fraction.value.vehicleLight
                }
                Box(Modifier.fillMaxSize().then(reveal)) {
                    if (live) HomeStudio(model, car, speedMps, opening, onFailure = onFailure) { surface = it }
                    if (!ready) Poster(model, car, this@BoxWithConstraints.maxWidth < 360.dp, opening, home = true)
                    else if (opening != null) Spacer(Modifier.fillMaxSize()
                        .liveIgnition(model.asset, surface?.optics, opening))
                    TextBadge(car)
                }
                if (opening != null) OpeningMark(opening)
            }
            if (showTitle) Row(Modifier.align(Alignment.TopCenter).fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(title, Modifier.weight(1f), fontWeight = FontWeight.SemiBold, color = colors.onSurface,
                    fontSize = if (detailed) 18.sp else 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (!example && detailed) {
                    Box(Modifier.size(12.dp).background(Color(0xff000000.toInt() or car.paint.rgb), CircleShape))
                    Text(car.paint.name, fontSize = 13.sp, color = colors.onSurfaceVariant, maxLines = 1)
                }
            }
            Text(caption, Modifier.align(Alignment.BottomCenter).clearAndSetSemantics {
                contentDescription = "$view · ${model.label}. $title · ${car.appearance}"
            }, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 12.sp, lineHeight = 16.sp,
                letterSpacing = .7.sp, fontWeight = FontWeight.Medium, color = colors.onSurfaceVariant)
        }
    }
}

@Composable
private fun Picker(label: String, value: String, choices: List<String>, select: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    // A focusable popup would dismiss the page on window focus loss.
    Column {
        OutlinedButton(onClick = { open = !open }, enabled = choices.size > 1) { Text("$label · $value") }
        if (open) LazyColumn(Modifier.widthIn(min = 120.dp, max = 260.dp).heightIn(max = 192.dp)) {
            items(choices) { option ->
                TextButton(onClick = { open = false; select(option) }) {
                    Text(if (option == value) "✓ $option" else option)
                }
            }
        }
    }
}

@Composable
fun GaragePage(screen: Screen, cockpit: Cockpit) {
    val catalog = screen.catalog
    if (catalog == null || screen.catalogFailed) {
        Text(if (screen.catalogFailed) "Garage unavailable on this build" else "Opening garage…")
        return
    }
    var draft by remember { mutableStateOf<Choice?>(null) }
    var query by remember { mutableStateOf("") }
    var make by remember { mutableStateOf("") }
    var year by remember { mutableStateOf<Int?>(null) }
    val list = androidx.compose.foundation.lazy.rememberLazyListState()
    val garage = screen.garage
    val pending = cockpit.emblems.active
    if (pending?.uri != null) {
        ReviewEmblem(cockpit, pending) { draft = it }
        return
    }
    val active = draft
    if (active != null) {
        Editor(active, catalog, garage, cockpit, update = { draft = it }, close = { draft = null })
        return
    }
    val results = remember(query, make, year, catalog) { catalog.search(query, make, year) }
    val filtering = query.isNotBlank() || make.isNotEmpty() || year != null
    LaunchedEffect(query, make, year) { list.scrollToItem(0) }
    LazyColumn(Modifier.fillMaxSize(), state = list, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Text("My garage", fontSize = 24.sp, fontWeight = FontWeight.Bold)
            Text(if (cockpit.owner == null) "Guest garage · Changes last for this session."
                else "Saved for this driver on this panel.", fontSize = 13.sp)
            OutlinedTextField(
                query, { query = it.take(80) }, Modifier.fillMaxWidth(), singleLine = true,
                label = { Text("Find a car · name, year, trim or nickname") }
            )
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Picker("Make", make.ifEmpty { "All" }, listOf("All") + catalog.makes) {
                    make = if (it == "All") "" else it
                }
                Picker("Year", year?.toString() ?: "All", listOf("All") + catalog.years.map(Int::toString)) {
                    year = it.toIntOrNull()
                }
                if (filtering) TextButton(onClick = { query = ""; make = ""; year = null }) { Text("Clear") }
            }
        }
        if (!filtering) {
            items(garage.cars, key = { it.id }) { car ->
                ElevatedCard(onClick = { draft = car }, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp)) {
                        Text(if (car.id == garage.primary) "Primary · ${car.title}" else car.title, fontWeight = FontWeight.Bold)
                        Text(car.detail)
                    }
                }
            }
            item {
                Text("Quick picks", color = MaterialTheme.colorScheme.primary)
                FilledTonalButton(onClick = { draft = catalog.civic() }, Modifier.fillMaxWidth()) {
                    Text("White Honda Civic X · 2016 · 1.8 Oriel")
                }
                FilledTonalButton(onClick = { draft = catalog.corolla() }, Modifier.fillMaxWidth()) {
                    Text("White Toyota Corolla XLi · 2011 · 1.3 facelift")
                }
                FilledTonalButton(onClick = { draft = catalog.cultus() }, Modifier.fillMaxWidth()) {
                    Text("Silver Suzuki Cultus · 2007 · Trim unspecified")
                }
            }
        }
        item {
            Text(if (results.isEmpty()) "No matches. Try another year or clear the filters."
                else "${results.size} matches · Pakistan", color = MaterialTheme.colorScheme.primary)
        }
        items(results, key = { it.series.key }) { match ->
            TextButton(onClick = { draft = Choice(match.series, match.year) }, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth()) {
                    Text(match.series.title, fontSize = 17.sp)
                    Text("${match.series.years} · ${match.series.body} · ${match.series.market}",
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> Options(
    title: String, items: List<T>, selected: T, label: (T) -> String = { it.toString() },
    swatch: (T) -> Int? = { null }, select: (T) -> Unit
) {
    Text(title, style = MaterialTheme.typography.titleSmall)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for (item in items) {
            val rgb = swatch(item)
            FilterChip(
                selected = item == selected, onClick = { select(item) }, modifier = Modifier.heightIn(min = 48.dp),
                label = { Text(label(item)) }, leadingIcon = if (rgb == null) null else {
                    { Box(Modifier.size(16.dp).background(Color(0xff000000.toInt() or rgb), CircleShape)) }
                }
            )
        }
    }
}

@Composable
private fun Editor(
    car: Choice, catalog: Catalog, garage: Garage, cockpit: Cockpit,
    update: (Choice) -> Unit, close: () -> Unit
) {
    val saved = garage.cars.find { it.id == car.id }
    var reviewed by remember(car.id) { mutableStateOf(saved) }
    if (saved == car) SideEffect { reviewed = saved }
    val stale = saved != reviewed && saved != car
    val model = remember(car, catalog) { catalog.preview(car) }
    val initial = remember(car.id) { car }
    val reverted = car.appearanceOf(saved ?: initial)
    var region by remember(car.id) { mutableStateOf(car.plate?.region ?: PlateRegion.Islamabad) }
    var number by remember(car.id) { mutableStateOf(car.plate?.value.orEmpty()) }
    val invalid = number.isNotEmpty() && !validPlate(number)
    fun changePlate(text: String, style: PlateRegion) {
        number = upperPlate(text)
        region = style
        val next = if (validPlate(number)) NumberPlate(number, style) else null
        update(car.copy(plate = next))
    }
    var interactive by remember { mutableStateOf(false) }
    var remove by remember { mutableStateOf(false) }
    var pendingRemoval by remember { mutableStateOf(false) }
    LaunchedEffect(pendingRemoval, saved) { if (pendingRemoval && saved == null) close() }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= 650.dp && maxHeight >= 212.dp
        val stageHeight = if (wide) (maxHeight - 126.dp).coerceIn(130.dp, 420.dp) else 220.dp
        val preview: @Composable () -> Unit = {
            Column {
                Text(car.title, fontWeight = FontWeight.Bold, fontSize = 20.sp)
                Text(model.label, color = MaterialTheme.colorScheme.primary)
                val stage = Modifier.fillMaxWidth().height(stageHeight)
                if (interactive) key(model.asset, car.series.make, car.id, car.emblem) {
                    Studio(model, car, stage, onFailure = cockpit::recordPerformanceFailure) { interactive = false }
                }
                else {
                    Box(stage) {
                        Poster(model, car)
                        TextBadge(car)
                    }
                    Text("Reference image · Open 3D for selected paint and wheel finishes", fontSize = 13.sp)
                }
                OutlinedButton(onClick = { interactive = !interactive }) {
                    Text(if (interactive) "Use still image" else "View in 3D")
                }
            }
        }
        val controls: @Composable () -> Unit = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(car.detail, fontWeight = FontWeight.SemiBold)
                val series = car.series
                Picker("Year", car.year.toString(), (series.to downTo series.from).map(Int::toString)) {
                    update(car.copy(year = it.toInt()))
                }
                Picker("Trim", car.variant.ifEmpty { "Unspecified" }, listOf("Unspecified") + series.variants) {
                    update(car.copy(variant = if (it == "Unspecified") "" else it))
                }
                Picker("Plate design", region.title, PlateRegion.entries.map { it.title }) { title ->
                    changePlate(number, PlateRegion.entries.single { it.title == title })
                }
                OutlinedTextField(number, { if (it.length <= 12) changePlate(it, region) },
                    Modifier.fillMaxWidth(), label = { Text("Number plate") }, singleLine = true,
                    isError = invalid,
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                        capitalization = androidx.compose.ui.text.input.KeyboardCapitalization.Characters,
                        autoCorrectEnabled = false),
                    supportingText = {
                        Text(if (invalid) "Use A–Z, numbers and single spaces or hyphens between groups."
                            else "Optional · Up to 12 characters · Local to this car. Visible on Home.")
                    })
                if (number.isNotEmpty()) TextButton(onClick = { changePlate("", region) }) { Text("Clear plate") }
                Options("Paint color", Paint.entries, car.paint, swatch = { it.rgb }) {
                    update(car.copy(paint = it))
                }
                if (supportsFinishes(model.asset)) {
                    Options("Paint finish", PaintFinish.entries, car.finish) { update(car.copy(finish = it)) }
                    Options("Wheel faces", WheelFinish.entries, car.wheels, swatch = { it.rgb }) {
                        update(car.copy(wheels = it))
                    }
                } else Text("This preview supports paint color only. Saved finishes stay with the car.")
                if (cockpit.owner != null) {
                    EmblemControls(car, cockpit.emblems, saved == car && !invalid, update)
                }
                Options("Text badge", Badge.entries, car.badge, label = {
                    when (it) {
                        Badge.None -> "No label"
                        Badge.Make -> series.make
                        Badge.Model -> series.model
                    }
                }) { update(car.copy(badge = it)) }
                Text("This optional label is separate from the emblems on the car.", style = MaterialTheme.typography.bodySmall)
                if (car != reverted || invalid) TextButton(onClick = {
                    region = reverted.plate?.region ?: PlateRegion.Islamabad
                    number = reverted.plate?.value.orEmpty()
                    update(reverted)
                }) { Text("Revert appearance") }
                if (garage.cars.isEmpty()) Text("Your first saved car becomes primary.")
                if (stale) Text("Car changed. Discard this draft and review the saved car.")
                val fits = garage.canFit(car)
                if (!fits) Text("Emblem storage full. Remove a personal emblem or choose a simpler image.")
                Button(
                    onClick = { cockpit.editGarage { it.saveReviewed(car, saved) } },
                    enabled = car != saved && !invalid && fits && !stale, modifier = Modifier.fillMaxWidth()
                ) { Text(if (car == saved && !invalid) "Saved" else if (saved == null) "Add to garage" else "Save changes") }
                if (!invalid && saved != null && saved == car && garage.primary != car.id) {
                    FilledTonalButton(onClick = { cockpit.editGarage { it.select(car.id) } }) { Text("Make primary") }
                }
                OutlinedButton(onClick = close) { Text(if (saved == car) "Back to garage" else "Discard changes") }
                if (saved != null) {
                    if (remove) {
                        Text("Remove ${saved.title} from this garage?")
                        Row {
                            TextButton(onClick = { remove = false }) { Text("Keep car") }
                            Button(onClick = {
                                pendingRemoval = true
                                cockpit.editGarage { it.remove(saved.id) }
                            }) { Text("Remove car") }
                        }
                    } else TextButton(onClick = { remove = true }) { Text("Remove from garage") }
                }
            }
        }
        if (wide) {
            Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                Box(Modifier.weight(1f).verticalScroll(rememberScrollState())) { preview() }
                Box(Modifier.weight(1f).verticalScroll(rememberScrollState())) { controls() }
            }
        } else Column(Modifier.verticalScroll(rememberScrollState())) { preview(); controls() }
    }
}
