package app.deepvideo.studio

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

object Dv {
    val Ink = Color(0xFF07080D)
    val Panel = Color(0xFF10121B)
    val Line = Color(0xFF232738)
    val Accent = Color(0xFF6C7BFF)
    val Text = Color(0xFFE8EAF3)
    val Muted = Color(0xFF8B90A8)
    val Ok = Color(0xFF3DDC97)
    val Warn = Color(0xFFF5B84B)
    val Bad = Color(0xFFFF5D73)
    val Shape = RoundedCornerShape(14.dp)
}

object DvType {
    val display = TextStyle(fontSize = 52.sp, fontWeight = FontWeight.Bold, color = Dv.Text)
    val h1 = TextStyle(fontSize = 30.sp, fontWeight = FontWeight.Bold, color = Dv.Text)
    val h2 = TextStyle(fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = Dv.Text)
    val body = TextStyle(fontSize = 15.sp, color = Dv.Text)
    val caption = TextStyle(fontSize = 13.sp, color = Dv.Muted)
    val label = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = Dv.Muted, letterSpacing = 1.2.sp)
}

@Composable
fun DvTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Dv.Accent,
            onPrimary = Color.White,
            background = Dv.Ink,
            surface = Dv.Panel,
            onSurface = Dv.Text,
            onBackground = Dv.Text,
            outline = Dv.Line
        ),
        content = content
    )
}

@Composable
fun DvCard(modifier: Modifier = Modifier, border: Color = Dv.Line, content: @Composable ColumnScope.() -> Unit) {
    Surface(modifier = modifier, shape = Dv.Shape, color = Dv.Panel, border = BorderStroke(1.dp, border)) {
        Column(content = content)
    }
}

@Composable
fun PrimaryButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        modifier = modifier.height(54.dp),
        enabled = enabled,
        shape = Dv.Shape,
        colors = ButtonDefaults.buttonColors(
            containerColor = Dv.Accent,
            contentColor = Color.White,
            disabledContainerColor = Dv.Accent.copy(alpha = 0.35f),
            disabledContentColor = Color.White.copy(alpha = 0.6f)
        )
    ) { Text(text, fontSize = 16.sp, fontWeight = FontWeight.Medium) }
}

@Composable
fun GhostButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick,
        modifier = modifier.height(46.dp),
        enabled = enabled,
        shape = Dv.Shape,
        border = BorderStroke(1.dp, Dv.Line)
    ) { Text(text, color = if (enabled) Dv.Text else Dv.Muted, fontSize = 14.sp) }
}

@Composable
fun Logo(size: Dp) {
    Box(Modifier.size(size).clip(RoundedCornerShape(size / 3.4f)).background(Dv.Accent), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(size)) {
            val p = Path().apply {
                moveTo(this@Canvas.size.width * 0.40f, this@Canvas.size.height * 0.30f)
                lineTo(this@Canvas.size.width * 0.72f, this@Canvas.size.height * 0.50f)
                lineTo(this@Canvas.size.width * 0.40f, this@Canvas.size.height * 0.70f)
                close()
            }
            drawPath(p, Color.White)
        }
    }
}

@Composable
fun MenuIcon() {
    Column(verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(5.dp)) {
        repeat(3) { Box(Modifier.size(width = 20.dp, height = 2.dp).background(Dv.Text, RoundedCornerShape(1.dp))) }
    }
}
