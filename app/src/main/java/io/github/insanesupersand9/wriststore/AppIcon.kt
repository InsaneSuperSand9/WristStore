package io.github.insanesupersand9.wriststore

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.wear.compose.material.ChipDefaults
import androidx.wear.compose.material.MaterialTheme
import androidx.wear.compose.material.Text

/** Round app icon. Shows a coloured letter while loading, or if F-Droid has no icon. */
@Composable
fun AppIcon(app: IndexApp, modifier: Modifier = Modifier, size: Dp = ChipDefaults.LargeIconSize) {
    val context = LocalContext.current
    val url = app.iconUrl

    val bitmap by produceState(initialValue = IconCache.cached(url), url, app.iconSha256) {
        if (value == null && url != null) {
            value = IconCache.load(context.applicationContext, url, app.iconSha256)
        }
    }

    val shape = modifier
        .size(size)
        .clip(CircleShape)

    val image = bitmap
    if (image != null) {
        Image(
            bitmap = image,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = shape,
        )
    } else {
        Box(
            modifier = shape.background(placeholderColor(app.packageName)),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = app.name.firstOrNull()?.uppercaseChar()?.toString() ?: "?",
                style = MaterialTheme.typography.button,
                color = Color.White,
            )
        }
    }
}

/** Same colour for the same app every time. */
private fun placeholderColor(packageName: String): Color {
    val hue = (packageName.hashCode().toUInt() % 360u).toFloat()
    return Color.hsv(hue, 0.45f, 0.6f)
}
