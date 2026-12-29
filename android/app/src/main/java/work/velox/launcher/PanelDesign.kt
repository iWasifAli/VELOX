package work.velox.launcher

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// The two paths share the website wordmark's 54 × 40 coordinate system.
@Composable
internal fun Brand(compact: Boolean = false) {
    val mark = remember { PathParser().parsePathString("M0 4h12L22 23 40 4h14L23 37h-6z").toPath() }
    val inset = remember { PathParser().parsePathString("M18 4h15l-10 11z").toPath() }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Canvas(Modifier.size(if (compact) 27.dp else 36.dp, if (compact) 20.dp else 27.dp)) {
            val paint = Brush.linearGradient(listOf(Color(0xFF8BD9FF), Color(0xFF3264FF)))
            scale(size.width / 54, pivot = Offset.Zero) {
                drawPath(mark, paint)
                drawPath(inset, Color(0xFFADD9FF))
            }
        }
        if (!compact) Text("VELOX", fontStyle = FontStyle.Italic, fontWeight = FontWeight.Black,
            fontSize = 19.sp, letterSpacing = 3.sp, maxLines = 1)
    }
}

internal enum class Symbol(val path: String) {
    Apps("M3 3H10V10H3ZM14 3H21V10H14ZM3 14H10V21H3ZM14 14H21V21H14Z"),
    Controls("M3 6H8M12 6H21M3 12H14M18 12H21M3 18H6M10 18H21M8 4H12V8H8ZM14 10H18V14H14ZM6 16H10V20H6Z"),
    Garage("M3 7L12 2L21 7V17L12 22L3 17ZM3 7L12 12L21 7M12 12V22"),
    Sound("M2 10V14M6 6V18M10 3V21M14 8V16M18 5V19M22 10V14"),
    Music("M9 17V5L20 3V15M9 9L20 7M9 17C9 13 2 14 2 18C2 22 9 21 9 17ZM20 15C20 11 13 12 13 16C13 20 20 19 20 15Z"),
    Theme("M12 2L22 7L12 12L2 7ZM2 12L12 17L22 12M2 17L12 22L22 17"),
    Gps("M12 2V6M12 18V22M2 12H6M18 12H22M12 4A8 8 0 1 0 12 20A8 8 0 1 0 12 4M12 10A2 2 0 1 0 12 14A2 2 0 1 0 12 10"),
    Driver("M12 3A4 4 0 1 0 12 11A4 4 0 1 0 12 3M4 21V19Q4 14 12 14Q20 14 20 19V21"),
    Maps("M3 5L9 3L15 5L21 3V19L15 21L9 19L3 21ZM9 3V19M15 5V21"),
    Phone("M6 3H9L11 8L8 10Q10 14 14 16L16 13L21 15V18Q21 22 16 21Q5 18 3 8Q2 3 6 3Z"),
    Voice("M8 6A4 4 0 0 1 16 6V11A4 4 0 0 1 8 11ZM4 11A8 8 0 0 0 20 11M12 19V22"),
    Forward("M9 6L15 12L9 18")
}

@Composable
internal fun LineIcon(pathData: String, side: Dp = 22.dp, ink: Color = MaterialTheme.colorScheme.primary) {
    val path = remember(pathData) { PathParser().parsePathString(pathData).toPath() }
    val stroke = remember { Stroke(1.8f, cap = StrokeCap.Round, join = StrokeJoin.Round) }
    Canvas(Modifier.size(side)) {
        scale(size.width / 24f, pivot = Offset.Zero) { drawPath(path, ink, style = stroke) }
    }
}

@Composable
internal fun Modifier.panelGlass(radius: Dp, selected: Boolean = false): Modifier {
    val c = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(radius)
    val top = if (selected) c.primaryContainer else c.surface
    val bottom = if (selected) lerp(top, c.primary, .11f) else lerp(top, c.background, .57f)
    return clip(shape).background(Brush.verticalGradient(listOf(top, bottom)))
        .border(1.dp, if (selected) c.primary.copy(.62f) else c.secondary.copy(.19f), shape)
}

@Composable
internal fun HeaderAction(text: String, symbol: Symbol, compact: Boolean = false, action: () -> Unit) {
    Row(Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp))
        .clickable(role = Role.Button, onClick = action).padding(horizontal = if (compact) 8.dp else 14.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (!compact) LineIcon(symbol.path, 19.dp, MaterialTheme.colorScheme.secondary)
        Text(text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
