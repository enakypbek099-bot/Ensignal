package kz.ensignal.app

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*

val Accent = Color(0xFF2EA46E)
val TextMain = Color(0xFFF3F5F8)
val Muted = Color(0xFF788294)
val Line = Color.White.copy(alpha = .08f)

fun Modifier.glass(r: Dp = 15.dp, border: Color = Line, top: Color = Color(0xFF14161B), bottom: Color = Color(0xFF08090C)): Modifier {
    val s = RoundedCornerShape(r)
    return background(Brush.linearGradient(listOf(top, bottom)), s).border(1.dp, border, s)
}

@Composable
fun T(text: String, size: Float = 12f, color: Color = TextMain, bold: Boolean = true, modifier: Modifier = Modifier) =
    Text(text, modifier, color, size.sp, fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal, lineHeight = (size * 1.3f).sp)

@Composable
fun Sw(on: Boolean, change: (Boolean) -> Unit) = Switch(
    on, change,
    colors = SwitchDefaults.colors(
        checkedTrackColor = Accent, checkedThumbColor = Color.White,
        uncheckedTrackColor = Color(0xFF181B22), uncheckedThumbColor = Color(0xFFE2E8F0)
    )
)
