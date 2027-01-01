package com.jiyibi.app.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.jiyibi.app.ui.theme.Ds
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.glass.GlassStyle
import dev.chrisbanes.haze.glass.hazeGlass
import kotlin.math.cos
import kotlin.math.sin

/** Haze 2 liquid glass surface: frosted fill over the haze-captured backdrop. */
fun Modifier.dsGlass(
  state: HazeState,
  shape: RoundedCornerShape,
  fill: Color = Color.White.copy(alpha = 0.62f),
  tintColor: Color = Ds.glass.copy(alpha = 0.22f),
): Modifier = hazeGlass(
  input = HazeInput.Sources(state),
  style = GlassStyle.regular.then {
    backgroundColor(fill)
    tint(tintColor)
    shape(shape)
    chromaticAberrationStrength(0.18f)
    edgeOutline(Ds.pillBorder.copy(alpha = 0.62f), 0.8.dp)
    rimHighlight(0.55f, 1.dp, 0f)
  },
)

enum class DsIconKind { Book, Chart, Bolt, Shield, Plus, Check, Sparkle, ChevronRight, ChevronLeft, Close, Flip }

/** Small hand-drawn line icons so the app needs no icon font dependency. */
@Composable
fun DsIcon(kind: DsIconKind, tint: Color, modifier: Modifier = Modifier, strokeWidth: Dp = 1.8.dp) {
  Canvas(modifier) {
    val s = size.minDimension
    val sw = strokeWidth.toPx()
    val stroke = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round)
    when (kind) {
      DsIconKind.Book -> {
        drawRoundRect(color = tint, topLeft = Offset(s * 0.24f, s * 0.14f), size = Size(s * 0.52f, s * 0.72f), cornerRadius = CornerRadius(s * 0.12f), style = stroke)
        drawLine(tint, Offset(s * 0.37f, s * 0.4f), Offset(s * 0.63f, s * 0.4f), sw, StrokeCap.Round)
        drawLine(tint, Offset(s * 0.37f, s * 0.6f), Offset(s * 0.55f, s * 0.6f), sw, StrokeCap.Round)
      }
      DsIconKind.Chart -> {
        val w = s * 0.1f
        drawRoundRect(tint, Offset(s * 0.25f, s * 0.56f), Size(w, s * 0.28f), CornerRadius(w / 2f))
        drawRoundRect(tint, Offset(s * 0.45f, s * 0.28f), Size(w, s * 0.56f), CornerRadius(w / 2f))
        drawRoundRect(tint, Offset(s * 0.65f, s * 0.44f), Size(w, s * 0.4f), CornerRadius(w / 2f))
      }
      DsIconKind.Bolt -> {
        val p = Path().apply {
          moveTo(s * 0.56f, s * 0.1f); lineTo(s * 0.26f, s * 0.55f); lineTo(s * 0.46f, s * 0.55f)
          lineTo(s * 0.4f, s * 0.9f); lineTo(s * 0.74f, s * 0.44f); lineTo(s * 0.52f, s * 0.44f); close()
        }
        drawPath(p, tint)
      }
      DsIconKind.Shield -> {
        val p = Path().apply {
          moveTo(s * 0.5f, s * 0.1f); lineTo(s * 0.78f, s * 0.2f); lineTo(s * 0.78f, s * 0.46f)
          cubicTo(s * 0.78f, s * 0.68f, s * 0.62f, s * 0.82f, s * 0.5f, s * 0.9f)
          cubicTo(s * 0.38f, s * 0.82f, s * 0.22f, s * 0.68f, s * 0.22f, s * 0.46f)
          lineTo(s * 0.22f, s * 0.2f); close()
        }
        drawPath(p, tint, style = stroke)
        drawLine(tint, Offset(s * 0.38f, s * 0.48f), Offset(s * 0.47f, s * 0.58f), sw, StrokeCap.Round)
        drawLine(tint, Offset(s * 0.47f, s * 0.58f), Offset(s * 0.63f, s * 0.38f), sw, StrokeCap.Round)
      }
      DsIconKind.Plus -> {
        drawLine(tint, Offset(s * 0.25f, s * 0.5f), Offset(s * 0.75f, s * 0.5f), sw, StrokeCap.Round)
        drawLine(tint, Offset(s * 0.5f, s * 0.25f), Offset(s * 0.5f, s * 0.75f), sw, StrokeCap.Round)
      }
      DsIconKind.Check -> {
        drawLine(tint, Offset(s * 0.22f, s * 0.52f), Offset(s * 0.42f, s * 0.72f), sw, StrokeCap.Round)
        drawLine(tint, Offset(s * 0.42f, s * 0.72f), Offset(s * 0.78f, s * 0.3f), sw, StrokeCap.Round)
      }
      DsIconKind.Sparkle -> {
        val p = Path().apply {
          moveTo(s * 0.5f, s * 0.06f); lineTo(s * 0.58f, s * 0.4f); lineTo(s * 0.92f, s * 0.5f); lineTo(s * 0.58f, s * 0.6f)
          lineTo(s * 0.5f, s * 0.94f); lineTo(s * 0.42f, s * 0.6f); lineTo(s * 0.08f, s * 0.5f); lineTo(s * 0.42f, s * 0.4f); close()
        }
        drawPath(p, tint)
      }
      DsIconKind.ChevronRight -> {
        drawLine(tint, Offset(s * 0.38f, s * 0.24f), Offset(s * 0.64f, s * 0.5f), sw, StrokeCap.Round)
        drawLine(tint, Offset(s * 0.64f, s * 0.5f), Offset(s * 0.38f, s * 0.76f), sw, StrokeCap.Round)
      }
      DsIconKind.ChevronLeft -> {
        drawLine(tint, Offset(s * 0.62f, s * 0.24f), Offset(s * 0.36f, s * 0.5f), sw, StrokeCap.Round)
        drawLine(tint, Offset(s * 0.36f, s * 0.5f), Offset(s * 0.62f, s * 0.76f), sw, StrokeCap.Round)
      }
      DsIconKind.Close -> {
        drawLine(tint, Offset(s * 0.28f, s * 0.28f), Offset(s * 0.72f, s * 0.72f), sw, StrokeCap.Round)
        drawLine(tint, Offset(s * 0.72f, s * 0.28f), Offset(s * 0.28f, s * 0.72f), sw, StrokeCap.Round)
      }
      DsIconKind.Flip -> {
        // Clockwise open arc + arrow head: the quiet "this card can be turned over" cue.
        val cx = s * 0.5f
        val cy = s * 0.5f
        val r = s * 0.27f
        drawArc(
          color = tint,
          startAngle = -40f,
          sweepAngle = 270f,
          useCenter = false,
          topLeft = Offset(cx - r, cy - r),
          size = Size(r * 2f, r * 2f),
          style = stroke,
        )
        val endRad = Math.toRadians((-40f + 270f).toDouble())
        val ex = cx + (r * cos(endRad)).toFloat()
        val ey = cy + (r * sin(endRad)).toFloat()
        val tx = (-sin(endRad)).toFloat()
        val ty = cos(endRad).toFloat()
        val nx = cos(endRad).toFloat()
        val ny = sin(endRad).toFloat()
        val tip = Offset(ex + tx * s * 0.12f, ey + ty * s * 0.12f)
        val b1 = Offset(ex + nx * s * 0.09f, ey + ny * s * 0.09f)
        val b2 = Offset(ex - nx * s * 0.09f, ey - ny * s * 0.09f)
        val head = Path().apply {
          moveTo(tip.x, tip.y); lineTo(b1.x, b1.y); lineTo(b2.x, b2.y); close()
        }
        drawPath(head, tint)
      }
    }
  }
}

/** Pale blue sky with soft clouds, a faint square grid and a cobalt glow. Painted once per frame. */
@Composable
fun SkyBackdrop(modifier: Modifier = Modifier) {
  Canvas(modifier.fillMaxSize()) {
    val w = size.width
    val h = size.height
    drawRect(
      brush = Brush.verticalGradient(
        0f to Color(0xFFA7BDE6),
        0.2f to Ds.skyHaze,
        0.45f to Color(0xFFDCE6F4),
        0.68f to Color(0xFFF3F5F9),
        1f to Ds.canvas,
      ),
    )
    drawCircle(
      brush = Brush.radialGradient(
        colors = listOf(Ds.primary.copy(alpha = 0.16f), Color.Transparent),
        center = Offset(w * 0.5f, h * 0.16f),
        radius = w * 0.72f,
      ),
      radius = w * 0.72f,
      center = Offset(w * 0.5f, h * 0.16f),
    )
    fun cloud(cx: Float, cy: Float, rx: Float, ry: Float, a: Float) {
      drawOval(
        brush = Brush.radialGradient(
          colors = listOf(Color.White.copy(alpha = a), Color.White.copy(alpha = a * 0.45f), Color.Transparent),
          center = Offset(cx, cy),
          radius = rx,
        ),
        topLeft = Offset(cx - rx, cy - ry),
        size = Size(rx * 2, ry * 2),
      )
    }
    cloud(w * 0.15f, h * 0.07f, w * 0.62f, h * 0.11f, 0.85f)
    cloud(w * 0.9f, h * 0.05f, w * 0.55f, h * 0.1f, 0.7f)
    cloud(w * 0.35f, h * 0.13f, w * 0.5f, h * 0.08f, 0.55f)
    cloud(w * 0.75f, h * 0.2f, w * 0.6f, h * 0.12f, 0.5f)

    val step = 28.dp.toPx()
    val grid = Ds.headlineNavy.copy(alpha = 0.035f)
    var x = step
    while (x < w) {
      drawLine(grid, Offset(x, 0f), Offset(x, h), 1f)
      x += step
    }
    var y = step
    while (y < h) {
      drawLine(grid, Offset(0f, y), Offset(w, y), 1f)
      y += step
    }
  }
}

@Composable
fun DarkPill(
  text: String,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
  height: Dp = 48.dp,
  compact: Boolean = false,
  enabled: Boolean = true,
) {
  val interaction = remember { MutableInteractionSource() }
  Box(
    modifier = modifier
      .height(height)
      .pressScale(interaction)
      .clip(RoundedCornerShape(100.dp))
      .background(if (enabled) Ds.buttonDark else Ds.buttonDark.copy(alpha = 0.32f))
      .clickable(interactionSource = interaction, indication = null, enabled = enabled) { onClick() }
      .padding(horizontal = 18.dp),
    contentAlignment = Alignment.Center,
  ) {
    Text(text = text, style = if (compact) Ds.micro else Ds.button, color = Color.White)
  }
}

@Composable
fun GhostPill(
  text: String,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
  height: Dp = 44.dp,
  textColor: Color = Ds.inkStrong,
) {
  val interaction = remember { MutableInteractionSource() }
  Box(
    modifier = modifier
      .height(height)
      .pressScale(interaction)
      .clip(RoundedCornerShape(100.dp))
      .background(Color.White.copy(alpha = 0.55f))
      .border(1.dp, Ds.pillBorder, RoundedCornerShape(100.dp))
      .clickable(interactionSource = interaction, indication = null) { onClick() }
      .padding(horizontal = 18.dp),
    contentAlignment = Alignment.Center,
  ) {
    Text(text = text, style = Ds.navLink, color = textColor)
  }
}

/** DeepSeek toggle chip: inactive glass outline, active cobalt tint with cobalt label. */
@Composable
fun DsChip(
  text: String,
  selected: Boolean,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val interaction = remember { MutableInteractionSource() }
  val bg by androidx.compose.animation.animateColorAsState(
    targetValue = if (selected) Ds.primaryTint else Ds.glass.copy(alpha = 0.9f),
    animationSpec = androidx.compose.animation.core.tween(DsMotion.FAST_MS),
    label = "chipBg",
  )
  val border = if (selected) Ds.primary.copy(alpha = 0.32f) else Ds.chipBorder
  val fg by androidx.compose.animation.animateColorAsState(
    targetValue = if (selected) Ds.primary else Ds.ink,
    animationSpec = androidx.compose.animation.core.tween(DsMotion.FAST_MS),
    label = "chipFg",
  )
  Box(
    modifier = modifier
      .height(40.dp)
      .pressScale(interaction, pressedScale = 0.96f)
      .clip(RoundedCornerShape(18.dp))
      .background(bg)
      .border(1.dp, border, RoundedCornerShape(18.dp))
      .clickable(interactionSource = interaction, indication = null) { onClick() }
      .padding(horizontal = 10.dp),
    contentAlignment = Alignment.Center,
  ) {
    androidx.compose.foundation.layout.Row(verticalAlignment = Alignment.CenterVertically) {
      if (selected) {
        DsIcon(DsIconKind.Check, fg, Modifier.size(12.dp), strokeWidth = 2.4.dp)
        androidx.compose.foundation.layout.Spacer(Modifier.size(5.dp))
      }
      Text(text = text, style = Ds.chip, color = fg, maxLines = 1)
    }
  }
}

/** Pill switch; the on state is the only cobalt fill outside the send button. */
@Composable
fun DsSwitch(
  checked: Boolean,
  onCheckedChange: (Boolean) -> Unit,
  modifier: Modifier = Modifier,
) {
  val progress by animateFloatAsState(
    targetValue = if (checked) 1f else 0f,
    animationSpec = androidx.compose.animation.core.spring(dampingRatio = 0.72f, stiffness = 520f),
    label = "dsSwitch",
  )
  val track = lerp(Color(0xFFD5DDE9), Ds.primary, progress)
  val knobTravel = 18.dp
  Box(
    modifier = modifier
      .size(44.dp, 26.dp)
      .clip(RoundedCornerShape(100.dp))
      .background(track)
      .clickable(
        interactionSource = remember { MutableInteractionSource() },
        indication = null,
      ) { onCheckedChange(!checked) }
      .padding(3.dp),
    contentAlignment = Alignment.CenterStart,
  ) {
    Box(
      Modifier
        .size(20.dp)
        .graphicsLayer { translationX = knobTravel.toPx() * progress }
        .clip(CircleShape)
        .background(Color.White),
    )
  }
}

@Composable
fun Hairline(modifier: Modifier = Modifier) {
  Box(modifier.fillMaxWidth().height(1.dp).background(Ds.hairline))
}

/** Soft translucent card used where a Haze node cannot sit inside the sampled source layer. */
@Composable
fun FauxGlassCard(
  modifier: Modifier = Modifier,
  shape: RoundedCornerShape = RoundedCornerShape(24.dp),
  content: @Composable () -> Unit,
) {
  Box(
    modifier = modifier
      .clip(shape)
      .background(Color.White.copy(alpha = 0.58f))
      .border(1.dp, Color.White.copy(alpha = 0.85f), shape),
  ) {
    content()
  }
}

/** DeepSeek-style input: pale fill, hairline outline, cobalt border while focused. */
@Composable
fun DsTextField(
  value: String,
  onValueChange: (String) -> Unit,
  placeholder: String,
  modifier: Modifier = Modifier,
  textStyle: TextStyle = Ds.bodyStrong,
  keyboardType: KeyboardType = KeyboardType.Text,
  singleLine: Boolean = true,
  leading: (@Composable () -> Unit)? = null,
  trailing: (@Composable () -> Unit)? = null,
) {
  val interaction = remember { MutableInteractionSource() }
  val focused by interaction.collectIsFocusedAsState()
  val shape = RoundedCornerShape(16.dp)
  BasicTextField(
    value = value,
    onValueChange = onValueChange,
    modifier = modifier,
    textStyle = textStyle.copy(color = Ds.ink),
    cursorBrush = SolidColor(Ds.primary),
    singleLine = singleLine,
    keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
    interactionSource = interaction,
    decorationBox = { inner ->
      androidx.compose.foundation.layout.Row(
        modifier = Modifier
          .fillMaxWidth()
          .clip(shape)
          .background(Ds.fieldFill)
          .border(1.dp, if (focused) Ds.primary.copy(alpha = 0.45f) else Ds.hairline, shape)
          .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        if (leading != null) {
          leading()
          androidx.compose.foundation.layout.Spacer(Modifier.size(8.dp))
        }
        Box(Modifier.weight(1f)) {
          if (value.isEmpty()) {
            Text(text = placeholder, style = textStyle, color = Ds.inkSoft)
          }
          inner()
        }
        if (trailing != null) {
          androidx.compose.foundation.layout.Spacer(Modifier.size(8.dp))
          trailing()
        }
      }
    },
  )
}
