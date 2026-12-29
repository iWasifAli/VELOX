package work.velox.launcher

import android.content.ComponentName
import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun HomeFavorites(screen: Screen, cockpit: Cockpit) {
    val pins = screen.layout.pins
    val visible = if (screen.layout.rightDriver) pins.asReversed() else pins
    Row(Modifier.fillMaxWidth().padding(bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        visible.forEach { component ->
            val app = screen.applications.find { it.component == component }
            key(component) {
                FilledTonalButton(
                    onClick = { cockpit.reviewFavorite(component) },
                    modifier = Modifier.weight(1f).height(52.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp)
                ) {
                    if (app != null) AppIcon(component)
                    Text(app?.title ?: "Missing · Replace", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

// Load only visible tiles and pinned apps. Keep no full-resolution icon cache or cross-driver state.
@Composable
internal fun AppIcon(component: String, side: androidx.compose.ui.unit.Dp = 24.dp) {
    val app = LocalContext.current.applicationContext
    val image by produceState<Bitmap?>(null, component, app) {
        value = withContext(Dispatchers.IO) {
            try {
                val name = ComponentName.unflattenFromString(component) ?: return@withContext null
                val icon = app.packageManager.getActivityIcon(name)
                Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).also {
                    icon.setBounds(0, 0, it.width, it.height)
                    icon.draw(android.graphics.Canvas(it))
                }
            } catch (_: Exception) { null }
        }
    }
    image?.let {
        Image(it.asImageBitmap(), contentDescription = null, modifier = Modifier.size(side))
        Spacer(Modifier.width(6.dp))
    }
}
