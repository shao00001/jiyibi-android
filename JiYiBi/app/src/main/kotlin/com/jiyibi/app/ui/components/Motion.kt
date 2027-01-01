package com.jiyibi.app.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.jiyibi.app.ui.theme.Ds
import io.github.morozione.rollingtext.RollingAnimatedText
import kotlinx.coroutines.launch

/**
 * Motion tokens for the DeepSeek visual language: quiet, quick and decisive.
 * No overshoot on surfaces; springs are soft (dampingRatio >= 0.86) so the pale
 * sky / glass world never feels bouncy or playful.
 */
object DsMotion {
  /** Material emphasized decelerate curve (0.2, 0, 0, 1) for entering elements. */
  val Emphasized = CubicBezierEasing(0.2f, 0f, 0f, 1f)

  /** Fast accelerate curve for exits. */
  val Exit = CubicBezierEasing(0.3f, 0f, 1f, 1f)

  const val FAST_MS = 180
  const val MEDIUM_MS = 260
  const val SLOW_MS = 420
}

/** Subtle tactile press feedback: 1 → 0.97 scale, no ripple over glass. */
@Composable
fun Modifier.pressScale(interaction: MutableInteractionSource, pressedScale: Float = 0.97f): Modifier {
  val pressed by interaction.collectIsPressedAsState()
  val scale by animateFloatAsState(
    targetValue = if (pressed) pressedScale else 1f,
    animationSpec = spring(dampingRatio = 0.55f, stiffness = 700f),
    label = "pressScale",
  )
  return this.graphicsLayer {
    scaleX = scale
    scaleY = scale
  }
}

/**
 * Amount text with a quiet odometer roll when the value changes.
 * Uses morozione/compose-rolling-text (Apache-2.0) with a 420ms emphasized tween,
 * so digits settle instead of bouncing.
 */
@Composable
fun RollingAmount(
  text: String,
  style: TextStyle,
  color: Color,
  modifier: Modifier = Modifier,
  animateChanges: Boolean = true,
) {
  RollingAnimatedText(
    text = text,
    modifier = modifier,
    style = style,
    color = color,
    animateChanges = animateChanges,
    autoSize = false,
    animationSpec = tween(durationMillis = DsMotion.SLOW_MS, easing = DsMotion.Emphasized),
  )
}

/**
 * Hold-to-confirm destructive pill, ported from Stringers' "Hold-to-Confirm Fill Button"
 * (stringers.io/motion, MIT) and restyled to the DeepSeek token set: instead of its red
 * wave/tick demo, a quiet danger-tint fill sweeps left → right over [HOLD_MS]; releasing
 * early springs back to zero. Used for delete / clear-ledger actions so a stray tap
 * can never destroy data.
 */
@Composable
fun HoldToConfirmPill(
  text: String,
  holdingText: String,
  onConfirm: () -> Unit,
  modifier: Modifier = Modifier,
  height: Dp = 48.dp,
  holdMs: Int = 1000,
) {
  val progress = remember { Animatable(0f) }
  val scope = rememberCoroutineScope()
  var holding by remember { mutableStateOf(false) }
  val squeeze by animateFloatAsState(
    targetValue = if (holding) 0.97f else 1f,
    animationSpec = spring(dampingRatio = 0.6f, stiffness = 600f),
    label = "holdSqueeze",
  )
  val shape = RoundedCornerShape(100.dp)
  Box(
    modifier = modifier
      .height(height)
      .graphicsLayer {
        scaleX = squeeze
        scaleY = squeeze
      }
      .clip(shape)
      .background(Color.White.copy(alpha = 0.55f))
      .border(1.dp, if (holding) Ds.danger.copy(alpha = 0.42f) else Ds.pillBorder, shape)
      .pointerInput(holdMs) {
        awaitEachGesture {
          val down = awaitFirstDown(requireUnconsumed = false)
          down.consume()
          holding = true
          val hold = scope.launch {
            progress.snapTo(0f)
            progress.animateTo(1f, tween(holdMs, easing = LinearEasing))
            holding = false
            onConfirm()
          }
          val up = waitForUpOrCancellation()
          up?.consume()
          if (hold.isActive) {
            hold.cancel()
            holding = false
            scope.launch { progress.animateTo(0f, tween(DsMotion.FAST_MS, easing = DsMotion.Exit)) }
          }
        }
      },
    contentAlignment = Alignment.Center,
  ) {
    Box(
      Modifier
        .align(Alignment.CenterStart)
        .fillMaxHeight()
        .fillMaxWidth(progress.value)
        .background(Ds.dangerTint),
    )
    Text(
      text = if (holding) holdingText else text,
      style = Ds.navLink,
      color = Ds.danger,
    )
  }
}
