package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.R

/**
 * Minimalist North Star (Polaris) brand mark rendered from the vector drawable
 * with an optional warm radial amber aura for hero headers.
 */
@Composable
fun PolarisMark(
    modifier: Modifier = Modifier,
    size: Dp = 28.dp,
    showGlow: Boolean = false
) {
    val glowColor = MaterialTheme.colorScheme.primary
    Box(
        modifier = modifier.size(if (showGlow) size * 1.65f else size),
        contentAlignment = Alignment.Center
    ) {
        if (showGlow) {
            Canvas(modifier = Modifier.matchParentSize()) {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            glowColor.copy(alpha = 0.24f),
                            glowColor.copy(alpha = 0.08f),
                            Color.Transparent
                        )
                    )
                )
            }
        }
        Image(
            painter = painterResource(id = R.drawable.ic_polaris_star),
            contentDescription = stringResource(id = R.string.polaris_icon_description),
            modifier = Modifier.size(size)
        )
    }
}
