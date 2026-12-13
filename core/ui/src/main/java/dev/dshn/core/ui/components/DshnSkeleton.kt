package dev.dshn.core.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.dshn.core.ui.DshnShape
import dev.dshn.core.ui.DshnSpace
import dev.dshn.core.ui.LocalDshnColors
import dev.dshn.core.ui.motion.shimmer

/**
 * Single shimmer skeleton placeholder bar (UI standard §9.3, §9.4 P2).
 * Automatically stops sweeping under reduced motion and keeps a calm muted surface.
 */
@Composable
fun DshnSkeletonBar(
    modifier: Modifier = Modifier,
    height: Dp = 14.dp,
    shape: Shape = DshnShape.XS
) {
    val semantic = LocalDshnColors.current
    val cs = MaterialTheme.colorScheme
    Box(
        modifier = modifier
            .height(height)
            .clip(shape)
            .shimmer(color = cs.onSurface.copy(alpha = if (semantic.isDark) 0.14f else 0.08f))
            .background(cs.surfaceVariant.copy(alpha = if (semantic.isDark) 0.55f else 0.78f))
    )
}

/**
 * Compact session-list loading skeleton used in the chat drawer while sessions load.
 */
@Composable
fun DshnSessionSkeletonList(
    modifier: Modifier = Modifier,
    count: Int = 4
) {
    val widthFractions = floatArrayOf(0.76f, 0.58f, 0.84f, 0.64f)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = DshnSpace.X3, vertical = DshnSpace.X2),
        verticalArrangement = Arrangement.spacedBy(DshnSpace.X4)
    ) {
        repeat(count) { i ->
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                DshnSkeletonBar(
                    modifier = Modifier.fillMaxWidth(widthFractions[i % widthFractions.size]),
                    height = 14.dp
                )
                DshnSkeletonBar(
                    modifier = Modifier.fillMaxWidth(0.42f),
                    height = 10.dp
                )
            }
        }
    }
}
