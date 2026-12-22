package com.example.huddle.ui.chat

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

@Composable
internal fun DeliveryTicks(read: Boolean, delivery: String?, onImage: Boolean = false) {
    val failed = delivery == "Failed"
    val pending = delivery == "Pending"
    val description = when {
        failed -> "Send failed"
        pending -> "Sending"
        read -> "Read"
        else -> "Sent"
    }
    val color = when {
        failed -> MaterialTheme.colorScheme.error
        read && !pending -> Color(0xFF53BDEB)
        onImage -> Color.White
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Canvas(Modifier.size(18.dp, 14.dp).semantics { contentDescription = description }) {
        val sx = size.width / 18f
        val sy = size.height / 14f
        fun point(x: Float, y: Float) = Offset(x * sx, y * sy)
        val stroke = 1.6.dp.toPx()
        fun line(a: Offset, b: Offset) = drawLine(color, a, b, stroke, cap = StrokeCap.Round)
        when {
            failed -> {
                line(point(9f, 2f), point(9f, 8f))
                line(point(9f, 11f), point(9f, 11.5f))
            }
            pending -> {
                drawCircle(color, radius = 5f * sy, center = point(9f, 7f),
                    style = androidx.compose.ui.graphics.drawscope.Stroke(stroke))
                line(point(9f, 4f), point(9f, 7f))
                line(point(9f, 7f), point(11.5f, 8.5f))
            }
            else -> {
                fun tick(x: Float) {
                    line(point(x, 7f), point(x + 3f, 10f))
                    line(point(x + 3f, 10f), point(x + 9f, 3f))
                }
                if (read) tick(1f)
                tick(7f)
            }
        }
    }
}
