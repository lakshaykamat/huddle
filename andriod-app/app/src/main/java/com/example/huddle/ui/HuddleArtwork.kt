package com.example.huddle.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp
import com.example.huddle.data.User

private fun path(data: String): Path = PathParser().parsePathString(data).toPath()
private fun DrawScope.fill(data: String, color: Color) = drawPath(path(data), color)
private fun DrawScope.line(data: String, color: Color, width: Float) =
    drawPath(path(data), color, style = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round))

private val outline = Color(0xFF211C28)

@Composable
internal fun HuddleLogo(modifier: Modifier = Modifier.size(36.dp)) {
    Canvas(modifier) {
        scale(size.width / 48, size.height / 48, pivot = Offset.Zero) {
            val silhouette = "M8 17 C2 12 5 4 11 4 C15 4 17 6 18 8 C22 6 28 6 32 8 C34 4 38 3 42 6 C46 9 46 14 42 18 C47 29 40 41 24 42 C19 43 16 42 13 41 L6 45 Q5 43 8 36 C3 30 3 23 8 17Z"
            fill(silhouette, Color(0xFFF8F5FC))
            line(silhouette, outline, 2.8f)
            fill("M9 14 C6 10 10 6 13 8 Q16 9 16 11 Q12 11 9 14Z", Color(0xFF8C7BAE))
            fill("M34 11 Q36 6 40 9 Q44 12 40 15 Q37 12 34 11Z", Color(0xFF8C7BAE))
            drawOval(Color(0xFFE1D9F0), Offset(15f, 21f), Size(18f, 15f))
            line("M12 22 Q15 18 18 22 M30 22 Q33 18 36 22", outline, 2.1f)
            fill("M20 25 Q24 22 28 25 Q27 28 24 29 Q21 28 20 25Z", outline)
            line("M24 28 V30 Q21 34 18 31 M24 30 Q27 34 30 31", outline, 1.8f)
        }
    }
}

private data class PortraitPalette(val bg: Long, val skin: Long, val shade: Long, val hair: Long, val shirt: Long)
private val portraits = listOf(
    PortraitPalette(0xFFECD2A2, 0xFFD99A71, 0xFFB87754, 0xFF63402D, 0xFF51726D),
    PortraitPalette(0xFFBFDCD0, 0xFFB97751, 0xFF935135, 0xFF302723, 0xFF72564D),
    PortraitPalette(0xFFF0C1CE, 0xFFE5A27C, 0xFFC27A59, 0xFF45302B, 0xFF785269),
    PortraitPalette(0xFFDBCEEB, 0xFFF0B793, 0xFFCA886A, 0xFF70412C, 0xFF66587D),
    PortraitPalette(0xFFBDD3EA, 0xFFC68A62, 0xFFA86A47, 0xFF292627, 0xFF435D78)
)

@Composable
internal fun Portrait(user: User?, modifier: Modifier, preset: Int? = user?.avatarPreset) {
    val index = preset?.takeIf { it in portraits.indices } ?: ((user?.id?.hashCode() ?: 0).ushr(1) % portraits.size)
    val p = portraits[index]
    val bg = Color(p.bg)
    val skin = Color(p.skin)
    val shade = Color(p.shade)
    val hair = Color(p.hair)
    val shirt = Color(p.shirt)
    Canvas(modifier.clip(CircleShape)) {
        scale(size.width / 48, size.height / 48, pivot = Offset.Zero) {
            drawCircle(bg, 24f, Offset(24f, 24f))
            val longHair = index == 1 || index == 2 || index == 3
            if (longHair) fill("M12 21 C10 6 20 4 25 5 C39 5 39 18 37 26 L39 37 Q24 43 9 36Z", hair)
            fill("M4 49 Q6 37 18 34 L30 34 Q43 37 45 49Z", shirt)
            fill("M19 29 L19 36 Q24 41 29 36 L29 29Z", shade)
            drawOval(shade, Offset(12f, 19f), Size(5f, 8f))
            drawOval(shade, Offset(31f, 19f), Size(5f, 8f))
            fill("M15 17 Q15 9 24 9 Q34 9 33 19 L32 26 Q30 33 24 35 Q18 33 16 26Z", skin)
            if (longHair) {
                fill("M13 21 Q10 8 21 6 Q32 3 36 15 L34 22 Q30 16 28 12 Q24 18 15 20Z", hair)
                line("M16 15 Q19 9 24 9", Color(0x55FFFFFF), 1f)
            } else {
                fill("M14 20 Q11 10 17 8 Q21 3 29 7 Q36 8 35 17 L32 20 L30 13 Q23 16 17 13Z", hair)
                line("M17 10 Q21 7 27 9", Color(0x55FFFFFF), 1.2f)
            }
            line("M17.5 20 Q19.5 18.5 21 20 M27 20 Q29 18.5 31 20", hair, 1.1f)
            drawOval(outline, Offset(19f, 21f), Size(1.7f, 2.6f))
            drawOval(outline, Offset(27.5f, 21f), Size(1.7f, 2.6f))
            line("M24 22 L23 26 L25 26", shade, 0.9f)
            line("M20.5 28 Q24 32 27.5 28", Color(0xFF874B43), 1.2f)
            drawOval(Color(0x55C96962), Offset(16f, 25f), Size(4f, 2f))
            drawOval(Color(0x55C96962), Offset(28f, 25f), Size(4f, 2f))
            line("M17 36 Q24 43 31 36", Color(0x66FFFFFF), 1.1f)
        }
    }
}
