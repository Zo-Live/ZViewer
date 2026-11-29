package dev.zolive.zviewer.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.res.painterResource
import dev.zolive.zviewer.R

@Composable
internal fun ThemePaletteIcon(progress: State<Float>, description: String) {
    val filledPainter = painterResource(R.drawable.ic_symbol_palette_filled)
    val tint = ColorFilter.tint(LocalContentColor.current)
    // 取自 Rounded 调色盘的内轮廓，保留原矢量的坐标。
    val innerContour = remember {
        PathParser().parsePathString(
            "M480-160q9 0 14.5-5t5.5-13q0-14-15-33t-15-57q0-42 29-67t71-25h70" +
                "q66 0 113-38.5T800-518q0-121-92.5-201.5T488-800q-136 0-232 93t-96 227q0 133 93.5 226.5T480-160Z",
        ).toPath()
    }
    Icon(painterResource(R.drawable.ic_symbol_palette), description, Modifier.drawWithCache {
        val unit = size.width / 960f
        val tip = Offset(470f, 692f) * unit
        val contour = Path().apply {
            addPath(innerContour, Offset(0f, 960f))
            transform(Matrix().apply { scale(unit, unit) })
        }
        val transform = Matrix()
        val outlineArea = Path()
        onDrawWithContent {
            val fill = progress.value
            when {
                fill <= 0f -> drawContent()
                fill >= 1f -> with(filledPainter) { draw(size, colorFilter = tint) }
                else -> {
                    // 每个轮廓点都走完它到尖角的相同比例，开合共用同一条路径。
                    transform.reset()
                    transform.translate(tip.x * fill, tip.y * fill)
                    transform.scale(1f - fill, 1f - fill)
                    outlineArea.rewind()
                    outlineArea.addPath(contour)
                    outlineArea.transform(transform)
                    clipPath(outlineArea) { this@onDrawWithContent.drawContent() }
                    clipPath(outlineArea, ClipOp.Difference) { with(filledPainter) { draw(size, colorFilter = tint) } }
                }
            }
        }
    })
}

@Composable
internal fun ResetSettingsIcon(rotation: State<Float>, description: String, modifier: Modifier = Modifier) {
    Box(modifier, propagateMinConstraints = true) {
        Icon(painterResource(R.drawable.ic_symbol_reset_settings_arrow), description, Modifier.drawWithCache {
            val unit = size.width / 960f
            // 遮罩沿右下角两根调节杠各留 40 个矢量坐标单位的间隙。
            val slidersMask = Path().apply {
                moveTo(480f * unit, 530f * unit)
                lineTo(680f * unit, 530f * unit)
                lineTo(680f * unit, 480f * unit)
                lineTo(size.width, 480f * unit)
                lineTo(size.width, size.height)
                lineTo(480f * unit, size.height)
                close()
            }
            onDrawWithContent {
                clipPath(slidersMask, ClipOp.Difference) {
                    rotate(rotation.value) { this@onDrawWithContent.drawContent() }
                }
            }
        })
        Icon(painterResource(R.drawable.ic_symbol_reset_settings_sliders), null, Modifier.matchParentSize())
    }
}
