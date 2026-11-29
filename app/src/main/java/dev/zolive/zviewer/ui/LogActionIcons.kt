package dev.zolive.zviewer.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.zolive.zviewer.R

// Material Symbols Rounded 的 960 × 960 视口坐标。
private const val SymbolViewport = 960f
private val ShareDotCenters = listOf(Offset(720f, 200f), Offset(240f, 480f), Offset(720f, 760f))
private const val CopyFadeInMillis = 90
private const val CopyCheckHoldMillis = 195
private const val CopyFadeOutMillis = 105
internal const val LogCopyAnimationMillis = CopyFadeInMillis + CopyCheckHoldMillis + CopyFadeOutMillis

@Composable
internal fun LogShareIcon(progress: State<Float>) {
    val color = LocalContentColor.current
    Icon(
        painterResource(R.drawable.ic_symbol_share),
        stringResource(R.string.share_log),
        Modifier.drawWithContent {
            drawContent()
            val dotCount = ShareDotCenters.size
            val phase = progress.value * (2 * dotCount)
            val scale = size.width / SymbolViewport
            ShareDotCenters.forEachIndexed { index, dot ->
                val expansion = phase - index
                val contraction = 1f - (phase - dotCount - index)
                val fraction = minOf(expansion, contraction).coerceIn(0f, 1f)
                if (fraction > 0f) {
                    // 略盖过半径 40 的内孔边缘，填满矢量描边的抗锯齿像素。
                    val radius = 56f * scale * FastOutSlowInEasing.transform(fraction)
                    drawCircle(color, radius, dot * scale)
                }
            }
        },
    )
}

@Composable
internal fun LogCopyIcon(progress: State<Float>) {
    val copy = painterResource(R.drawable.ic_symbol_content_copy)
    val check = painterResource(R.drawable.ic_symbol_check)
    val description = stringResource(R.string.copy_log)
    val tint = ColorFilter.tint(LocalContentColor.current)
    Canvas(Modifier.size(24.dp).semantics { contentDescription = description }) {
        val elapsed = progress.value * LogCopyAnimationMillis
        val fadeIn = elapsed / CopyFadeInMillis
        val fadeOut = (LogCopyAnimationMillis - elapsed) / CopyFadeOutMillis
        val checkAlpha = FastOutSlowInEasing.transform(minOf(fadeIn, 1f, fadeOut))
        with(copy) { draw(size, alpha = 1f - checkAlpha, colorFilter = tint) }
        with(check) { draw(size, alpha = checkAlpha, colorFilter = tint) }
    }
}
