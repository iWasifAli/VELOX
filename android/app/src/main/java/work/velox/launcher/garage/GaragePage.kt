package work.velox.launcher.garage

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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import work.velox.launcher.Cockpit
import work.velox.launcher.Screen
import java.io.IOException

@Composable
private fun Poster(model: Preview, modifier: Modifier, small: Boolean = false) {
    val assets = LocalContext.current.assets
    val bitmap by produceState<android.graphics.Bitmap?>(null, model.asset, small) {
        value = null
        value = withContext(Dispatchers.IO) {
            try {
                assets.open("garage/models/${model.asset}.webp").use {
                    val options = BitmapFactory.Options().apply { inSampleSize = if (small) 4 else 2 }
                    BitmapFactory.decodeStream(it, null, options)
                }
            } catch (_: IOException) { null }
        }
    }
    Box(modifier.clip(RoundedCornerShape(18.dp)).background(Color(0xFF101723)), contentAlignment = Alignment.Center) {
        bitmap?.let {
            Image(it.asImageBitmap(), model.label, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
        } ?: Text("Preview unavailable", color = Color.White, fontSize = 12.sp)
    }
}

@Composable
fun HomeVehicle(car: Choice, catalog: Catalog, modifier: Modifier, live: Boolean = false) {
    val model = remember(car, catalog) { catalog.preview(car) }
    Column(modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(car.title, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Bold)
            Box(Modifier.size(14.dp).background(Color(0xFF000000 or car.paint.rgb.toLong()), CircleShape))
            Text(" ${car.paint}", maxLines = 1, fontSize = 12.sp)
        }
        key(model.asset, car.paint) {
            var ready by remember(live) { mutableStateOf(false) }
            Box(Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(18.dp))) {
                if (live) HomeStudio(model, car.paint) { ready = it }
                if (!ready) Poster(model, Modifier.fillMaxSize(), small = true)
            }
            Text(model.label + if (ready) " · 3D" else " · Reference image",
                maxLines = 1, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun Picker(label: String, value: String, choices: List<String>, select: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    // A focusable popup would dismiss the parked page on window focus loss.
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
            Text("Saved on this panel. Other people using this panel can see these cars.", fontSize = 13.sp)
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

@Composable
private fun Editor(
    car: Choice, catalog: Catalog, garage: Garage, cockpit: Cockpit,
    update: (Choice) -> Unit, close: () -> Unit
) {
    val saved = garage.cars.find { it.id == car.id }
    val model = remember(car, catalog) { catalog.preview(car) }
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
                if (interactive) key(model.asset) { Studio(model, car.paint, stage) { interactive = false } }
                else {
                    Poster(model, stage)
                    Text("Reference image · Open 3D to preview paint", fontSize = 13.sp)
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
                Paint.entries.chunked(2).forEach { colors ->
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        colors.forEach { color ->
                            FilterChip(
                                selected = car.paint == color, onClick = { update(car.copy(paint = color)) },
                                label = { Text(color.name, fontSize = 13.sp) },
                                leadingIcon = {
                                    Box(Modifier.size(14.dp).background(Color(0xFF000000.toInt() or color.rgb), CircleShape))
                                }, modifier = Modifier.heightIn(min = 48.dp)
                            )
                        }
                    }
                }
                if (garage.cars.isEmpty()) Text("Your first saved car becomes primary.")
                Button(
                    onClick = { cockpit.editGarage { it.save(car) } },
                    enabled = car != saved, modifier = Modifier.fillMaxWidth()
                ) { Text(if (car == saved) "Saved" else if (saved == null) "Add to garage" else "Save changes") }
                if (saved != null && saved == car && garage.primary != car.id) {
                    FilledTonalButton(onClick = { cockpit.editGarage { it.select(car.id) } }) { Text("Make primary") }
                }
                OutlinedButton(onClick = close) { Text(if (saved == car) "Back to garage" else "Discard changes") }
                if (saved != null) {
                    if (remove) {
                        Text("Remove ${saved.title} from this panel?")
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
