package nl.milzor.nzbplus.ui.status

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import nl.milzor.nzbplus.R
import nl.milzor.nzbplus.core.api.GlobalStatus
import nl.milzor.nzbplus.ui.components.Caption
import nl.milzor.nzbplus.ui.format.MB
import nl.milzor.nzbplus.core.api.UserMessage
import nl.milzor.nzbplus.ui.format.Formats
import nl.milzor.nzbplus.ui.format.rememberFormats
import nl.milzor.nzbplus.ui.text.text
import nl.milzor.nzbplus.ui.theme.NumberStyle
import nl.milzor.nzbplus.ui.theme.NzbTheme

val SpeedLimitPresets: List<Long> = listOf(0L, 1 * MB, 5 * MB, 10 * MB, 25 * MB, 50 * MB)

/** SABnzbd-style status bar: pause button, speed with limit picker, remaining size, ETA, connections, free space. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StatusHeader(
  status: GlobalStatus,
  onPauseAll: () -> Unit,
  onResumeAll: () -> Unit,
  onSetSpeedLimit: (Long) -> Unit,
  modifier: Modifier = Modifier,
  actionError: UserMessage? = null,
  onDismissError: () -> Unit = {},
  nowMillis: () -> Long = System::currentTimeMillis,
  /** Optional chip next to the controls (the premium chip when billing is on). */
  badge: (@Composable () -> Unit)? = null,
) {
  val fmt = rememberFormats()
  Surface(modifier = modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surfaceContainerLow) {
    Column(Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))) {
      BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp)) {
        val valueStyle = if (maxWidth < 600.dp) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge
        val stats: @Composable () -> Unit = {
          FlowRow(
            horizontalArrangement = Arrangement.spacedBy(if (maxWidth < 600.dp) 24.dp else 28.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            SpeedStat(speed = status.speed, limit = status.speedLimit, paused = status.paused, onSetSpeedLimit = onSetSpeedLimit, valueStyle = valueStyle)
            Stat(label = stringResource(R.string.status_remaining), value = fmt.bytes(status.remainingBytes), valueStyle = valueStyle)
            val eta = status.etaSeconds
            Stat(
              label = stringResource(R.string.status_eta),
              value = if (status.paused) Formats.NONE else fmt.eta(eta),
              sub = if (eta != null && eta > 0 && !status.paused) stringResource(R.string.status_eta_clock, fmt.clock(nowMillis() + eta * 1000)) else null,
              valueStyle = valueStyle,
            )
            Stat(label = stringResource(R.string.status_connections), value = status.activeConnections.toString(), valueStyle = valueStyle)
            Stat(label = stringResource(R.string.status_free_space), value = status.freeSpaceBytes?.let(fmt::bytes) ?: Formats.NONE, valueStyle = valueStyle)
          }
        }
        when {
          maxWidth < 600.dp ->
            Column {
              Row(verticalAlignment = Alignment.CenterVertically) {
                Brand(paused = status.paused, modifier = Modifier.weight(1f))
                if (badge != null) {
                  badge()
                  Spacer(Modifier.width(12.dp))
                }
                PauseResumeButton(paused = status.paused, onPauseAll = onPauseAll, onResumeAll = onResumeAll, compact = false)
              }
              Spacer(Modifier.height(12.dp))
              stats()
            }
          else -> {
            val wide = maxWidth >= 1000.dp
            Row(verticalAlignment = Alignment.CenterVertically) {
              if (wide) {
                Brand(paused = status.paused)
                Spacer(Modifier.width(28.dp))
              }
              PauseResumeButton(paused = status.paused, onPauseAll = onPauseAll, onResumeAll = onResumeAll, compact = !wide)
              Spacer(Modifier.width(28.dp))
              Box(Modifier.weight(1f)) { stats() }
              if (badge != null) {
                Spacer(Modifier.width(16.dp))
                badge()
              }
            }
          }
        }
      }
      val error = status.lastError ?: actionError
      if (error != null) {
        ErrorBanner(
          message = error.text(),
          onDismiss = if (status.lastError == null) onDismissError else null,
          modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
        )
      }
      HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    }
  }
}

@Composable
private fun Brand(paused: Boolean, modifier: Modifier = Modifier) {
  Row(modifier, verticalAlignment = Alignment.CenterVertically) {
    Text(
      text = stringResource(R.string.app_name),
      style = MaterialTheme.typography.headlineSmall,
      fontWeight = FontWeight.Black,
      color = MaterialTheme.colorScheme.primary,
    )
    if (paused) {
      Spacer(Modifier.width(10.dp))
      Surface(shape = RoundedCornerShape(6.dp), color = NzbTheme.statusColors.paused.copy(alpha = 0.2f)) {
        Text(
          stringResource(R.string.status_paused_all).uppercase(),
          modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
          style = MaterialTheme.typography.labelMedium,
          color = MaterialTheme.colorScheme.onSurface,
        )
      }
    }
  }
}

@Composable
private fun PauseResumeButton(paused: Boolean, onPauseAll: () -> Unit, onResumeAll: () -> Unit, compact: Boolean) {
  if (compact) {
    val label = stringResource(if (paused) R.string.action_resume_all else R.string.action_pause_all)
    val icon = if (paused) Icons.Filled.PlayArrow else Icons.Filled.Pause
    val size = Modifier.size(56.dp)
    if (paused) {
      FilledIconButton(onClick = onResumeAll, modifier = size) { Icon(icon, contentDescription = label, modifier = Modifier.size(28.dp)) }
    } else {
      FilledTonalIconButton(onClick = onPauseAll, modifier = size) { Icon(icon, contentDescription = label, modifier = Modifier.size(28.dp)) }
    }
  } else if (paused) {
    Button(onClick = onResumeAll, contentPadding = ButtonDefaults.ButtonWithIconContentPadding) {
      Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
      Spacer(Modifier.width(ButtonDefaults.IconSpacing))
      Text(stringResource(R.string.action_resume_all))
    }
  } else {
    FilledTonalButton(onClick = onPauseAll, contentPadding = ButtonDefaults.ButtonWithIconContentPadding) {
      Icon(Icons.Filled.Pause, contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
      Spacer(Modifier.width(ButtonDefaults.IconSpacing))
      Text(stringResource(R.string.action_pause_all))
    }
  }
}

@Composable
private fun Stat(label: String, value: String, valueStyle: TextStyle, sub: String? = null) {
  Column {
    Caption(label)
    Text(value, style = valueStyle.merge(NumberStyle), maxLines = 1)
    if (sub != null) {
      Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
    }
  }
}

@Composable
private fun SpeedStat(speed: Long, limit: Long, paused: Boolean, onSetSpeedLimit: (Long) -> Unit, valueStyle: TextStyle) {
  var menuOpen by rememberSaveable { mutableStateOf(false) }
  var customOpen by rememberSaveable { mutableStateOf(false) }
  val unlimited = stringResource(R.string.speed_unlimited)
  val fmt = rememberFormats()
  Column {
    Caption(stringResource(R.string.status_speed))
    Text(
      fmt.speed(if (paused) 0 else speed),
      style = valueStyle.merge(NumberStyle),
      color = if (speed > 0 && !paused) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
      maxLines = 1,
    )
    Box {
      TextButton(
        onClick = { menuOpen = true },
        modifier = Modifier.height(28.dp),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 0.dp),
      ) {
        Icon(Icons.Outlined.Speed, contentDescription = null, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(4.dp))
        Text(
          stringResource(R.string.speed_limit_label, fmt.speedLimit(limit) ?: unlimited),
          style = MaterialTheme.typography.labelMedium,
        )
      }
      DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
        SpeedLimitPresets.forEach { preset ->
          DropdownMenuItem(
            text = {
              Text(
                fmt.speedLimit(preset) ?: unlimited,
                fontWeight = if (preset == limit) FontWeight.Bold else null,
                color = if (preset == limit) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
              )
            },
            onClick = {
              menuOpen = false
              onSetSpeedLimit(preset)
            },
          )
        }
        HorizontalDivider()
        DropdownMenuItem(
          text = { Text(stringResource(R.string.speed_custom)) },
          onClick = {
            menuOpen = false
            customOpen = true
          },
        )
      }
    }
  }
  if (customOpen) {
    CustomSpeedDialog(
      initial = limit,
      onDismiss = { customOpen = false },
      onConfirm = {
        customOpen = false
        onSetSpeedLimit(it)
      },
    )
  }
}

@Composable
private fun CustomSpeedDialog(initial: Long, onDismiss: () -> Unit, onConfirm: (Long) -> Unit) {
  val fmt = rememberFormats()
  var text by rememberSaveable {
    val number = java.text.NumberFormat.getNumberInstance(fmt.locale).apply {
      maximumFractionDigits = 2
      isGroupingUsed = false
    }
    mutableStateOf(if (initial > 0) number.format(initial.toDouble() / MB) else "")
  }
  val value = text.replace(',', '.').toDoubleOrNull()
  val valid = value != null && value >= 0
  AlertDialog(
    onDismissRequest = onDismiss,
    icon = { Icon(Icons.Outlined.Speed, contentDescription = null) },
    title = { Text(stringResource(R.string.speed_custom_title)) },
    text = {
      Column {
        Text(stringResource(R.string.speed_custom_body, fmt.megabytesPerSecond), style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
          value = text,
          onValueChange = { text = it },
          label = { Text(stringResource(R.string.speed_custom_field)) },
          suffix = { Text(fmt.megabytesPerSecond) },
          singleLine = true,
          isError = text.isNotEmpty() && !valid,
          keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        )
      }
    },
    confirmButton = {
      TextButton(enabled = valid, onClick = { onConfirm(((value ?: 0.0) * MB).toLong()) }) {
        Text(stringResource(R.string.action_apply))
      }
    },
    dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
  )
}

@Composable
fun ErrorBanner(message: String, modifier: Modifier = Modifier, onDismiss: (() -> Unit)? = null) {
  Surface(
    modifier = modifier.fillMaxWidth(),
    shape = RoundedCornerShape(12.dp),
    color = MaterialTheme.colorScheme.errorContainer,
    contentColor = MaterialTheme.colorScheme.onErrorContainer,
  ) {
    Row(Modifier.padding(start = 14.dp, end = 4.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
      Icon(Icons.Outlined.ErrorOutline, contentDescription = null)
      Spacer(Modifier.width(12.dp))
      Text(message, modifier = Modifier.weight(1f).padding(vertical = 6.dp), style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
      if (onDismiss != null) {
        IconButton(onClick = onDismiss) {
          Icon(Icons.Outlined.Close, contentDescription = stringResource(R.string.action_close))
        }
      }
    }
  }
}
