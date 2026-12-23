package nl.milzor.nzbplus.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import nl.milzor.nzbplus.R
import nl.milzor.nzbplus.core.api.JobStatus
import nl.milzor.nzbplus.core.api.Priority
import nl.milzor.nzbplus.ui.theme.NzbTheme

@Composable
@ReadOnlyComposable
fun statusColor(status: JobStatus): Color {
  val c = NzbTheme.statusColors
  return when (status) {
    JobStatus.DOWNLOADING -> c.downloading
    JobStatus.QUEUED, JobStatus.FETCHING -> c.queued
    JobStatus.PAUSED -> c.paused
    JobStatus.VERIFYING, JobStatus.REPAIRING, JobStatus.EXTRACTING, JobStatus.MOVING -> c.processing
    JobStatus.COMPLETED -> c.completed
    JobStatus.FAILED -> c.failed
  }
}

fun statusLabel(status: JobStatus): Int =
  when (status) {
    JobStatus.QUEUED -> R.string.status_queued
    JobStatus.FETCHING -> R.string.status_fetching
    JobStatus.DOWNLOADING -> R.string.status_downloading
    JobStatus.PAUSED -> R.string.status_paused
    JobStatus.VERIFYING -> R.string.status_verifying
    JobStatus.REPAIRING -> R.string.status_repairing
    JobStatus.EXTRACTING -> R.string.status_extracting
    JobStatus.MOVING -> R.string.status_moving
    JobStatus.COMPLETED -> R.string.status_completed
    JobStatus.FAILED -> R.string.status_failed
  }

fun priorityLabel(priority: Priority): Int =
  when (priority) {
    Priority.FORCE -> R.string.priority_force
    Priority.HIGH -> R.string.priority_high
    Priority.NORMAL -> R.string.priority_normal
    Priority.LOW -> R.string.priority_low
  }

val JobStatus.isPostProcessing: Boolean
  get() = this == JobStatus.VERIFYING || this == JobStatus.REPAIRING || this == JobStatus.EXTRACTING || this == JobStatus.MOVING

/** Small rounded label with a tinted background, used for status, category and priority. */
@Composable
fun Tag(
  text: String,
  color: Color,
  modifier: Modifier = Modifier,
  icon: ImageVector? = null,
  dot: Boolean = false,
) {
  Surface(modifier = modifier, shape = RoundedCornerShape(6.dp), color = color.copy(alpha = 0.16f), contentColor = color) {
    Row(
      modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
      if (dot) Box(Modifier.size(7.dp).background(color, CircleShape))
      if (icon != null) Icon(icon, contentDescription = null, modifier = Modifier.size(14.dp))
      Text(text, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
  }
}

@Composable
fun StatusTag(status: JobStatus, modifier: Modifier = Modifier) {
  Tag(text = stringResource(statusLabel(status)), color = statusColor(status), modifier = modifier, dot = true)
}

@Composable
fun NzbProgressBar(
  progress: () -> Float,
  color: Color,
  modifier: Modifier = Modifier,
  height: Dp = 8.dp,
) {
  LinearProgressIndicator(
    progress = progress,
    modifier = modifier.fillMaxWidth().height(height),
    color = color,
    trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
    strokeCap = StrokeCap.Round,
    gapSize = 0.dp,
    drawStopIndicator = {},
  )
}

/** Small uppercase caption above a value, like the column headers in SABnzbd. */
@Composable
fun Caption(text: String, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.onSurfaceVariant) {
  Text(text.uppercase(), modifier = modifier, style = MaterialTheme.typography.labelSmall, color = color, maxLines = 1)
}

/** Title row above a list: screen title, a summary line and optional actions on the right. */
@Composable
fun ScreenTitle(
  title: String,
  summary: String?,
  modifier: Modifier = Modifier,
  actions: @Composable () -> Unit = {},
) {
  Row(modifier = modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
    Column(Modifier.weight(1f)) {
      Text(title, style = MaterialTheme.typography.headlineSmall)
      if (summary != null) {
        Spacer(Modifier.height(2.dp))
        Text(summary, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
      }
    }
    Spacer(Modifier.width(8.dp))
    actions()
  }
}

/** Corner shape for rows that together look like one table card. */
fun tableRowShape(index: Int, lastIndex: Int, hasHeader: Boolean, radius: Dp = 16.dp): RoundedCornerShape {
  val top = if (index == 0 && !hasHeader) radius else 0.dp
  val bottom = if (index == lastIndex) radius else 0.dp
  return RoundedCornerShape(topStart = top, topEnd = top, bottomStart = bottom, bottomEnd = bottom)
}

/**
 * Release names like "Some.Movie.2024.1080p-GROUP" have no spaces; a zero-width space after the
 * separators lets them wrap at a dot instead of in the middle of a word.
 */
fun breakableName(name: String): String =
  buildString(name.length + 16) {
    name.forEach { c ->
      append(c)
      if (c == '.' || c == '_' || c == '-') append('\u200B')
    }
  }

/** Card used for the larger dialogs; previewable on its own because it is not a window. */
@Composable
fun DialogCard(
  title: String,
  modifier: Modifier = Modifier,
  icon: ImageVector? = null,
  buttons: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit,
  content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
) {
  Surface(
    modifier = modifier.widthIn(max = 640.dp).fillMaxWidth(),
    shape = RoundedCornerShape(28.dp),
    color = MaterialTheme.colorScheme.surfaceContainerHigh,
    contentColor = MaterialTheme.colorScheme.onSurface,
  ) {
    Column(Modifier.padding(top = 24.dp, bottom = 16.dp)) {
      Row(Modifier.padding(horizontal = 24.dp), verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) {
          Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
          Spacer(Modifier.width(14.dp))
        }
        Text(title, style = MaterialTheme.typography.headlineSmall)
      }
      Column(
        Modifier.weight(1f, fill = false)
          .verticalScroll(androidx.compose.foundation.rememberScrollState())
          .padding(horizontal = 24.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        content = content,
      )
      Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically, content = buttons)
    }
  }
}
