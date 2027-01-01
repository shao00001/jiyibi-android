package com.jiyibi.app.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * Design tokens taken from design-md/deepseek/DESIGN.md (Awesome DESIGN.md).
 * One cobalt accent, pale sky glass, thin display numerals, neutral interface text.
 * Fonts fall back to the system sans family (MiSans / Roboto) since Montserrat / DM Sans
 * are not bundled with the app.
 */
object Ds {
  // Brand & accent
  val primary = Color(0xFF4176E6)
  val primaryTint = Color(0xFFC0D0EE)
  val headlineNavy = Color(0xFF152443)
  val skyHaze = Color(0xFFBECFEA)

  // Surface
  val canvas = Color(0xFFF9F8F8)
  val surface = Color(0xFFFFFFFF)
  val glass = Color(0xFFEBF2F9)
  val pillFill = Color(0xFFE9EEF7)
  val buttonDark = Color(0xFF17181C)
  val harnessCard = Color(0xFF0F0F0F)
  val onDarkMuted = Color(0xFF858585)

  // Text
  val ink = Color(0xFF1E232C)
  val inkStrong = Color(0xFF121C31)
  val inkMuted = Color(0xFF575757)
  val inkSoft = Color(0xFF81858C)

  // Lines
  val hairline = Color(0xFFEAE9E9)
  val pillBorder = Color(0xFFC3CCD9)
  val chipBorder = Color(0xFFBAC5D6)
  val track = Color(0xFFE3E9F2)

  // Controls
  val fieldFill = Color(0xFFF1F5FA)
  val trackBar = Color(0xFFD7E1EF)
  val danger = Color(0xFFB4534B)
  val dangerTint = Color(0xFFF7E9E7)

  // Chart ladder (monochrome blue ramp, cobalt first)
  val chart1 = Color(0xFF4176E6)
  val chart2 = Color(0xFF152443)
  val chart3 = Color(0xFF8FA9DE)
  val chart4 = Color(0xFFBECFEA)
  val chart5 = Color(0xFFDCE3EE)
  val chart6 = Color(0xFF6B8FE8)
  val chart7 = Color(0xFF2E4C7E)
  val chart8 = Color(0xFFA9C0E8)
  val chart9 = Color(0xFFCBD7EA)

  /** Stable colour per category so the same category keeps its hue everywhere. */
  fun categoryColor(category: String): Color = when (category) {
    "餐饮 · 食堂" -> chart1
    "餐饮 · 外卖" -> chart2
    "餐饮 · 饮品" -> chart3
    "网购" -> chart4
    "交通" -> chart5
    "学习" -> chart6
    "日用" -> chart7
    "娱乐" -> chart8
    "转账" -> chart9
    "生活费" -> chart1
    "工资" -> chart2
    "兼职" -> chart6
    "奖学金" -> chart3
    "红包" -> chart7
    "转账收入" -> chart8
    else -> chart9
  }

  private val sans = FontFamily.Default

  // Typography scale (DESIGN.md type tokens, mapped to sp for phones)
  val display = TextStyle(fontFamily = sans, fontSize = 48.sp, fontWeight = FontWeight.Normal, lineHeight = 54.sp, letterSpacing = (-1.0).sp)
  val displayMid = TextStyle(fontFamily = sans, fontSize = 38.sp, fontWeight = FontWeight.Normal, lineHeight = 44.sp, letterSpacing = (-0.8).sp)
  val heading = TextStyle(fontFamily = sans, fontSize = 28.sp, fontWeight = FontWeight.Medium, lineHeight = 36.sp, letterSpacing = (-0.5).sp)
  val cardTitle = TextStyle(fontFamily = sans, fontSize = 20.sp, fontWeight = FontWeight.Normal, lineHeight = 28.sp, letterSpacing = (-0.2).sp)
  val title = TextStyle(fontFamily = sans, fontSize = 18.sp, fontWeight = FontWeight.Medium, lineHeight = 26.sp, letterSpacing = (-0.18).sp)
  val body = TextStyle(fontFamily = sans, fontSize = 16.sp, fontWeight = FontWeight.Normal, lineHeight = 25.sp)
  val bodyStrong = TextStyle(fontFamily = sans, fontSize = 16.sp, fontWeight = FontWeight.Medium, lineHeight = 23.sp)
  val button = TextStyle(fontFamily = sans, fontSize = 15.sp, fontWeight = FontWeight.Medium, lineHeight = 19.sp)
  val navLink = TextStyle(fontFamily = sans, fontSize = 15.sp, fontWeight = FontWeight.Normal, lineHeight = 19.sp)
  val caption = TextStyle(fontFamily = sans, fontSize = 14.sp, fontWeight = FontWeight.Normal, lineHeight = 21.sp)
  val captionStrong = TextStyle(fontFamily = sans, fontSize = 14.sp, fontWeight = FontWeight.Medium, lineHeight = 21.sp)
  val small = TextStyle(fontFamily = sans, fontSize = 13.sp, fontWeight = FontWeight.Normal, lineHeight = 19.5.sp)
  val chip = TextStyle(fontFamily = sans, fontSize = 13.sp, fontWeight = FontWeight.Medium, lineHeight = 19.sp)
  val micro = TextStyle(fontFamily = sans, fontSize = 12.sp, fontWeight = FontWeight.Medium, lineHeight = 17.sp)
  val eyebrow = TextStyle(fontFamily = sans, fontSize = 13.sp, fontWeight = FontWeight.Medium, lineHeight = 18.sp, letterSpacing = 0.4.sp)
}
