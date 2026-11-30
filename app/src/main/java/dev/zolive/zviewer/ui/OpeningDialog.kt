package dev.zolive.zviewer.ui

import android.graphics.Matrix
import android.view.animation.Animation
import android.view.animation.AnimationUtils
import android.view.animation.Transformation
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.AlertDialogDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.content.res.use
import dev.zolive.zviewer.R
import dev.zolive.zviewer.data.AnimationEffect
import dev.zolive.zviewer.data.AnimationSpeed
import kotlin.math.roundToLong

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
internal fun OpeningDialog(
    message: String,
    onDismiss: () -> Unit,
    animation: Animation,
    shown: Boolean,
    visibleInFrame: () -> Boolean,
    modifier: Modifier = Modifier,
) {
    val title = stringResource(R.string.opening_reader)
    val view = LocalView.current
    val motionScale = rememberCoroutineScope().coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f
    val duration = animation.computeDurationHint()
    val elapsed = remember(animation, shown) {
        val frameTime = 1_000f / (view.display?.refreshRate ?: 60f)
        Animatable(if (motionScale > 0f) (frameTime / motionScale).coerceAtMost(duration.toFloat()) else duration.toFloat())
    }
    LaunchedEffect(elapsed, shown) {
        if (shown) elapsed.animateTo(duration.toFloat(), tween((duration - elapsed.value).toInt(), easing = LinearEasing))
    }
    val transformation = remember { Transformation() }
    val matrixValues = remember { FloatArray(9) }

    Box(modifier.fillMaxSize().drawBehind {
        if (shown && visibleInFrame()) drawRect(Color.Black.copy(alpha = .6f * (elapsed.value / duration)))
    }, contentAlignment = Alignment.Center) {
        Box(Modifier.matchParentSize().clickable(enabled = shown, interactionSource = null, indication = null, onClick = onDismiss)
            .clearAndSetSemantics {})
        Box(Modifier.safeDrawingPadding().padding(horizontal = 24.dp)) {
            Surface(
                modifier = Modifier.widthIn(min = 280.dp, max = 360.dp)
                    .onSizeChanged { size ->
                        animation.initialize(size.width, size.height, size.width, size.height)
                        animation.startTime = 0
                    }
                    .graphicsLayer {
                        transformation.clear()
                        animation.getTransformation(elapsed.value.roundToLong(), transformation)
                        transformation.matrix.getValues(matrixValues)
                        transformOrigin = TransformOrigin(0f, 0f)
                        scaleX = matrixValues[Matrix.MSCALE_X]
                        scaleY = matrixValues[Matrix.MSCALE_Y]
                        translationX = matrixValues[Matrix.MTRANS_X]
                        translationY = matrixValues[Matrix.MTRANS_Y]
                        alpha = if (shown && visibleInFrame()) transformation.alpha else 0f
                    }
                    .then(if (shown) Modifier.testTag("reader-opening-dialog").semantics { paneTitle = title }
                    else Modifier.clearAndSetSemantics {})
                    .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } },
                shape = AlertDialogDefaults.shape,
                color = AlertDialogDefaults.containerColor,
                tonalElevation = AlertDialogDefaults.TonalElevation,
            ) {
                Column(Modifier.padding(24.dp)) {
                    Box(Modifier.align(Alignment.CenterHorizontally)) {
                        AppCircularProgressIndicator(Modifier.size(36.dp), color = AlertDialogDefaults.iconContentColor)
                    }
                    Text(title, Modifier.align(Alignment.CenterHorizontally).padding(top = 16.dp),
                        color = AlertDialogDefaults.titleContentColor, style = MaterialTheme.typography.headlineSmall)
                    Text(message, Modifier.padding(top = 16.dp), color = AlertDialogDefaults.textContentColor,
                        style = MaterialTheme.typography.bodyMedium)
                    TextButton(onClick = onDismiss, enabled = shown,
                        modifier = Modifier.align(Alignment.End).padding(top = 24.dp)) {
                        Text(stringResource(R.string.cancel))
                    }
                }
            }
        }
    }
}

@Composable
internal fun rememberOpeningDialogAnimation(): Animation {
    val context = LocalContext.current
    val speed = animationSpeed(AnimationEffect.Dialog)
    return remember(context, speed) {
        val style = if (speed == AnimationSpeed.Enhanced) R.style.FastDialogAnimation else android.R.style.Animation_Dialog
        val resource = context.obtainStyledAttributes(style, intArrayOf(android.R.attr.windowEnterAnimation)).use {
            it.getResourceId(0, 0)
        }
        AnimationUtils.loadAnimation(context, resource)
    }
}
