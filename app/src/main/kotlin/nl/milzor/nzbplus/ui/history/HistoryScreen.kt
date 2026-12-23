package nl.milzor.nzbplus.ui.history

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Done
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Label
import androidx.compose.material.icons.outlined.Replay
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import nl.milzor.nzbplus.R
import nl.milzor.nzbplus.core.api.HistoryItem
import nl.milzor.nzbplus.core.api.JobStatus
import nl.milzor.nzbplus.core.api.StageLog
import nl.milzor.nzbplus.ui.UiDependencies
import nl.milzor.nzbplus.ui.components.Caption
import nl.milzor.nzbplus.ui.components.breakableName
import nl.milzor.nzbplus.ui.components.ScreenTitle
import nl.milzor.nzbplus.ui.components.StatusTag
import nl.milzor.nzbplus.ui.components.Tag
import nl.milzor.nzbplus.ui.components.tableRowShape
import nl.milzor.nzbplus.ui.format.displayFolder
import nl.milzor.nzbplus.ui.queue.DeleteJobDialog
import nl.milzor.nzbplus.ui.queue.PasswordDialog
import nl.milzor.nzbplus.ui.format.rememberFormats
import nl.milzor.nzbplus.ui.text.failureText
import nl.milzor.nzbplus.ui.text.message
import nl.milzor.nzbplus.ui.text.rememberStrings
import nl.milzor.nzbplus.ui.text.stageText
import nl.milzor.nzbplus.ui.text.stepLabel
import nl.milzor.nzbplus.ui.theme.MonoStyle
import nl.milzor.nzbplus.ui.theme.NumberStyle
import nl.milzor.nzbplus.ui.theme.NzbTheme

private val WideLayoutWidth = 600.dp

@Composable
fun HistoryRoute(deps: UiDependencies, modifier: Modifier = Modifier) {
  val viewModel = viewModel { HistoryViewModel(deps.downloadManager) }
  val history by viewModel.history.collectAsStateWithLifecycle()
  val snackbarHostState = remember { SnackbarHostState() }
  val resources = LocalResources.current
  val strings = rememberStrings()

  LaunchedEffect(viewModel) {
    viewModel.events.collect { event ->
      val text =
        when (event) {
          is HistoryEvent.Retried -> resources.getString(R.string.history_retried, event.name)
          is HistoryEvent.Failed -> resources.getString(R.string.action_failed, strings.message(event.error))
        }
      snackbarHostState.showSnackbar(text)
    }
  }

  HistoryScreen(
    history = history,
    onRetry = viewModel::retry,
    onRetryWithPassword = viewModel::retryWithPassword,
    onDelete = viewModel::remove,
    onClearAll = viewModel::clearAll,
    snackbarHostState = snackbarHostState,
    modifier = modifier,
  )
}

@Composable
fun HistoryScreen(
  history: List<HistoryItem>,
  onRetry: (HistoryItem) -> Unit,
  onDelete: (id: String, deleteFiles: Boolean) -> Unit,
  onClearAll: () -> Unit,
  modifier: Modifier = Modifier,
  snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
  nowMillis: Long = System.currentTimeMillis(),
  initiallyExpanded: Set<String> = emptySet(),
  onRetryWithPassword: (HistoryItem, String) -> Unit = { _, _ -> },
) {
  val fmt = rememberFormats()
  var expanded by rememberSaveable { mutableStateOf(initiallyExpanded.toList()) }
  var pendingDelete by rememberSaveable { mutableStateOf<String?>(null) }
  var passwordRetry by rememberSaveable { mutableStateOf<String?>(null) }
  var confirmClear by rememberSaveable { mutableStateOf(false) }

  Scaffold(
    modifier = modifier,
    containerColor = MaterialTheme.colorScheme.background,
    contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom),
    snackbarHost = { SnackbarHost(snackbarHostState) },
  ) { padding ->
    if (history.isEmpty()) {
      EmptyHistory(Modifier.padding(padding))
      return@Scaffold
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
      val wide = maxWidth >= WideLayoutWidth
      val completed = history.count { it.status == JobStatus.COMPLETED }
      val failed = history.size - completed
      LazyColumn(
        state = rememberLazyListState(),
        modifier = Modifier.fillMaxSize(),
        contentPadding =
          PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = padding.calculateTopPadding() + 16.dp,
            bottom = padding.calculateBottomPadding() + 24.dp,
          ),
      ) {
        item(key = "title", contentType = "title") {
          ScreenTitle(
            title = stringResource(R.string.nav_history),
            summary =
              stringResource(
                R.string.history_summary,
                pluralStringResource(R.plurals.jobs, history.size, history.size),
                fmt.bytes(history.sumOf { it.totalBytes }),
                completed,
                failed,
              ),
            modifier = Modifier.padding(start = 4.dp, bottom = 16.dp),
          ) {
            OutlinedButton(onClick = { confirmClear = true }) {
              Icon(Icons.Outlined.DeleteSweep, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(Modifier.width(8.dp))
              Text(stringResource(R.string.history_clear_all))
            }
          }
        }
        itemsIndexed(history, key = { _, item -> item.id }, contentType = { _, _ -> "history" }) { index, item ->
          val isExpanded = item.id in expanded
          HistoryRow(
            item = item,
            shape = if (wide) tableRowShape(index, history.lastIndex, hasHeader = false) else RoundedCornerShape(16.dp),
            showDivider = wide && index > 0,
            wide = wide,
            expanded = isExpanded,
            nowMillis = nowMillis,
            onToggle = { expanded = if (isExpanded) expanded - item.id else expanded + item.id },
            onRetry = { onRetry(item) },
            onDelete = { pendingDelete = item.id },
            onPasswordRetry = { passwordRetry = item.id },
            modifier = Modifier.animateItem().then(if (wide) Modifier else Modifier.padding(bottom = 12.dp)),
          )
        }
      }
    }
  }

  val deleting = pendingDelete?.let { id -> history.firstOrNull { it.id == id } }
  if (deleting != null) {
    DeleteJobDialog(
      name = deleting.name,
      title = stringResource(R.string.delete_history_title),
      defaultDeleteFiles = false,
      onDismiss = { pendingDelete = null },
      onConfirm = { deleteFiles ->
        pendingDelete = null
        onDelete(deleting.id, deleteFiles)
      },
    )
  }
  val retrying = passwordRetry?.let { id -> history.firstOrNull { it.id == id } }
  if (retrying != null) {
    PasswordDialog(
      jobName = retrying.name,
      initial = "",
      confirmLabel = stringResource(R.string.job_password_retry_confirm),
      requirePassword = true,
      onDismiss = { passwordRetry = null },
      onConfirm = { password ->
        passwordRetry = null
        onRetryWithPassword(retrying, password)
      },
    )
  }
  if (confirmClear) {
    AlertDialog(
      onDismissRequest = { confirmClear = false },
      icon = { Icon(Icons.Outlined.DeleteSweep, contentDescription = null) },
      title = { Text(stringResource(R.string.history_clear_title)) },
      text = { Text(stringResource(R.string.history_clear_body)) },
      confirmButton = {
        TextButton(onClick = {
          confirmClear = false
          onClearAll()
        }) { Text(stringResource(R.string.history_clear_all), color = MaterialTheme.colorScheme.error) }
      },
      dismissButton = { TextButton(onClick = { confirmClear = false }) { Text(stringResource(R.string.action_cancel)) } },
    )
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HistoryRow(
  item: HistoryItem,
  shape: RoundedCornerShape,
  showDivider: Boolean,
  wide: Boolean,
  expanded: Boolean,
  nowMillis: Long,
  onToggle: () -> Unit,
  onRetry: () -> Unit,
  onDelete: () -> Unit,
  onPasswordRetry: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val fmt = rememberFormats()
  val strings = rememberStrings()
  val failed = item.status == JobStatus.FAILED
  val accent = if (failed) NzbTheme.statusColors.failed else NzbTheme.statusColors.completed
  Column(modifier) {
    if (showDivider) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, shape = shape, modifier = Modifier.fillMaxWidth()) {
      Column {
        Row(
          Modifier.fillMaxWidth().clickable(onClick = onToggle).padding(start = 16.dp, end = 4.dp, top = 12.dp, bottom = 12.dp),
          verticalAlignment = Alignment.Top,
        ) {
          Box(Modifier.padding(top = 2.dp).size(36.dp).background(accent.copy(alpha = 0.16f), CircleShape), contentAlignment = Alignment.Center) {
            Icon(if (failed) Icons.Outlined.ErrorOutline else Icons.Outlined.CheckCircle, contentDescription = null, tint = accent, modifier = Modifier.size(22.dp))
          }
          Spacer(Modifier.width(14.dp))
          Column(Modifier.weight(1f)) {
            Text(breakableName(item.name), style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(6.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
              StatusTag(item.status)
              if (item.category.isNotEmpty()) Tag(item.category, MaterialTheme.colorScheme.secondary, icon = Icons.Outlined.Label)
            }
            Spacer(Modifier.height(6.dp))
            val meta =
              listOfNotNull(
                fmt.relativeDateTime(item.completedAt, nowMillis),
                if (item.downloadSeconds > 0) stringResource(R.string.history_downloaded_in, fmt.duration(item.downloadSeconds)) else null,
                if (!wide) fmt.bytes(item.totalBytes) else null,
              )
            MetaText(meta.joinToString("  ·  "))
            if (item.path.isNotEmpty()) {
              Spacer(Modifier.height(8.dp))
              Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Folder, null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.width(6.dp))
                Text(
                  if (item.path.startsWith("content://")) displayFolder(item.path) else item.path,
                  style = MonoStyle,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                  maxLines = 1,
                  overflow = TextOverflow.MiddleEllipsis,
                )
              }
            }
            val failMessage = strings.failureText(item)
            if (failMessage != null) {
              Spacer(Modifier.height(8.dp))
              Text(failMessage, style = MaterialTheme.typography.bodyMedium, color = NzbTheme.statusColors.failed)
            }
            if (failed && item.wrongPassword) {
              Spacer(Modifier.height(10.dp))
              FilledTonalButton(onClick = onPasswordRetry, contentPadding = ButtonDefaults.ButtonWithIconContentPadding) {
                Icon(Icons.Outlined.Key, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.job_password_retry))
              }
            }
          }
          if (wide) {
            Spacer(Modifier.width(16.dp))
            Text(
              fmt.bytes(item.totalBytes),
              modifier = Modifier.width(88.dp).padding(top = 10.dp),
              style = MaterialTheme.typography.bodyMedium.merge(NumberStyle),
              textAlign = TextAlign.End,
            )
            Spacer(Modifier.width(8.dp))
          }
          if (wide && failed) {
            IconButton(onClick = onRetry) {
              Icon(Icons.Outlined.Replay, contentDescription = stringResource(R.string.action_retry), tint = MaterialTheme.colorScheme.primary)
            }
          }
          if (wide) {
            IconButton(onClick = onDelete) {
              Icon(Icons.Outlined.Delete, contentDescription = stringResource(R.string.action_delete))
            }
          }
          val rotation by animateFloatAsState(if (expanded) 180f else 0f, label = "chevron")
          IconButton(onClick = onToggle) {
            Icon(
              Icons.Outlined.ExpandMore,
              contentDescription = stringResource(if (expanded) R.string.history_hide_log else R.string.history_show_log),
              modifier = Modifier.rotate(rotation),
            )
          }
        }
        if (!wide) {
          Row(Modifier.fillMaxWidth().padding(start = 58.dp, end = 8.dp, bottom = 4.dp)) {
            if (failed) {
              TextButton(onClick = onRetry) {
                Icon(Icons.Outlined.Replay, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.action_retry))
              }
            }
            TextButton(onClick = onDelete, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurfaceVariant)) {
              Icon(Icons.Outlined.Delete, null, Modifier.size(18.dp))
              Spacer(Modifier.width(6.dp))
              Text(stringResource(R.string.action_delete))
            }
          }
        }
        AnimatedVisibility(visible = expanded) {
          StageLogList(item.stages, compact = !wide, modifier = Modifier.padding(start = if (wide) 66.dp else 16.dp, end = 16.dp, bottom = 16.dp))
        }
      }
    }
  }
}

@Composable
private fun MetaText(text: String) {
  Text(
    text,
    style = MaterialTheme.typography.labelMedium.merge(NumberStyle),
    color = MaterialTheme.colorScheme.onSurfaceVariant,
    modifier = Modifier.padding(vertical = 3.dp),
  )
}

@Composable
private fun StageLogList(stages: List<StageLog>, compact: Boolean, modifier: Modifier = Modifier) {
  val fmt = rememberFormats()
  val strings = rememberStrings()
  Surface(modifier = modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surfaceContainerLowest, shape = RoundedCornerShape(12.dp)) {
    Column(Modifier.padding(vertical = 6.dp)) {
      if (stages.isEmpty()) {
        Text(
          stringResource(R.string.history_no_log),
          modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
      stages.forEach { stage ->
        val color = if (stage.ok) NzbTheme.statusColors.completed else NzbTheme.statusColors.failed
        val duration = if (stage.seconds > 0) fmt.duration(stage.seconds) else null
        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 7.dp), verticalAlignment = Alignment.Top) {
          Icon(if (stage.ok) Icons.Outlined.Done else Icons.Outlined.Close, contentDescription = null, tint = color, modifier = Modifier.size(18.dp))
          Spacer(Modifier.width(10.dp))
          if (compact) {
            Column(Modifier.weight(1f)) {
              Row {
                Text(strings.stepLabel(stage), style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
                if (duration != null) StageDuration(duration)
              }
              Text(strings.stageText(stage), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
          } else {
            Text(strings.stepLabel(stage), style = MaterialTheme.typography.labelLarge, modifier = Modifier.widthIn(min = 104.dp))
            Spacer(Modifier.width(12.dp))
            Text(strings.stageText(stage), style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (duration != null) {
              Spacer(Modifier.width(12.dp))
              StageDuration(duration)
            }
          }
        }
      }
    }
  }
}

@Composable
private fun StageDuration(text: String) {
  Text(text, style = MaterialTheme.typography.labelMedium.merge(NumberStyle), color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun EmptyHistory(modifier: Modifier = Modifier) {
  Box(modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
      Icon(Icons.Outlined.History, null, Modifier.size(64.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
      Spacer(Modifier.height(16.dp))
      Text(stringResource(R.string.history_empty), style = MaterialTheme.typography.titleMedium)
      Spacer(Modifier.height(6.dp))
      Text(
        stringResource(R.string.history_empty_hint),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
      )
    }
  }
}
