package nl.milzor.nzbplus.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

// NZB+ house style: navy background, amber accent, white text.
val Navy = Color(0xFF0F1B2D)
val NavyDeep = Color(0xFF0A1422)
val NavyRaised1 = Color(0xFF14243A)
val NavyRaised2 = Color(0xFF192C46)
val NavyRaised3 = Color(0xFF1F3552)
val NavyRaised4 = Color(0xFF263F60)
val Amber = Color(0xFFFFB300)
val AmberDark = Color(0xFF8A5F00)
val AmberContainer = Color(0xFF4A3500)
val OnAmberContainer = Color(0xFFFFE08A)
val White = Color(0xFFFFFFFF)
val Mist = Color(0xFFB4C2D6)
val Slate = Color(0xFF5A6E8A)
val SlateDark = Color(0xFF2E4260)
val SteelBlue = Color(0xFF9EC3FF)
val SteelBlueContainer = Color(0xFF1E3A63)

/** Status colours that Material 3 has no slot for (completed, warning, post-processing, ...). */
@Immutable
data class NzbStatusColors(
  val downloading: Color,
  val queued: Color,
  val paused: Color,
  val processing: Color,
  val completed: Color,
  val failed: Color,
  val warning: Color,
)

val DarkStatusColors =
  NzbStatusColors(
    downloading = Amber,
    queued = Color(0xFF8FA6C4),
    paused = Color(0xFF9AA3AF),
    processing = Color(0xFF7FB8FF),
    completed = Color(0xFF5DD39E),
    failed = Color(0xFFFF6B6B),
    warning = Color(0xFFFFCA28),
  )

val LightStatusColors =
  NzbStatusColors(
    downloading = AmberDark,
    queued = Color(0xFF4A6182),
    paused = Color(0xFF5F6670),
    processing = Color(0xFF1F5FB8),
    completed = Color(0xFF1B7F4F),
    failed = Color(0xFFC62828),
    warning = Color(0xFF8A5F00),
  )
