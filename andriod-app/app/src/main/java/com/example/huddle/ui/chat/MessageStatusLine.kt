package com.example.huddle.ui.chat

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

@Composable
internal fun MessageStatusLine(
    text: String,
    mine: Boolean,
    read: Boolean,
    delivery: String?,
    modifier: Modifier = Modifier,
    onImage: Boolean = false,
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelSmall,
            color = if (onImage) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (mine) DeliveryTicks(read, delivery, onImage = onImage)
    }
}
