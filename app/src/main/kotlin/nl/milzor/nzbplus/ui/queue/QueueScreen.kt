package nl.milzor.nzbplus.ui.queue

import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.automirrored.outlined.DriveFileMove
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.FactCheck
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Label
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Unarchive
import androidx.compose.material.icons.outlined.VerticalAlignBottom
import androidx.compose.material.icons.outlined.VerticalAlignTop
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import nl.milzor.nzbplus.R
import nl.milzor.nzbplus.core.api.JobStatus
import nl.milzor.nzbplus.core.api.Priority
import nl.milzor.nzbplus.core.api.QueueItem
import nl.milzor.nzbplus.ui.UiDependencies
import nl.milzor.nzbplus.ui.components.Caption
import nl.milzor.nzbplus.ui.components.breakableName
import nl.milzor.nzbplus.ui.components.NzbProgressBar
import nl.milzor.nzbplus.ui.components.ScreenTitle
import nl.milzor.nzbplus.ui.components.StatusTag
import nl.milzor.nzbplus.ui.components.Tag
import nl.milzor.nzbplus.ui.components.isPostProcessing
import nl.milzor.nzbplus.ui.components.priorityLabel
import nl.milzor.nzbplus.ui.components.statusColor
import nl.milzor.nzbplus.ui.components.statusLabel
import nl.milzor.nzbplus.ui.components.tableRowShape
import nl.milzor.nzbplus.ui.format.Formats
import nl.milzor.nzbplus.ui.format.rememberFormats
import nl.milzor.nzbplus.ui.text.message
import nl.milzor.nzbplus.ui.text.rememberStrings
import nl.milzor.nzbplus.ui.text.text
import nl.milzor.nzbplus.ui.theme.NumberStyle
import nl.milzor.nzbplus.ui.theme.NzbTheme

private val NzbMimeTypes = arrayOf("application/x-nzb", "application/xml", "text/xml", "*/*")

/** Content width from which the queue is shown as a table instead of cards. */
private val WideLayoutWidth = 600.dp

@Composable
fun QueueRoute(deps: UiDependencies, modifier: Modifier = Modifier) {
  val viewModel = viewModel { QueueViewModel(deps.downloadManager, deps.settings, deps.duplicates) }
  val queue by viewModel.queue.collectAsStateWithLifecycle()
  val pending by viewModel.pending.collectAsStateWithLifecycle()
  val categories by viewModel.categories.collectAsStateWithLifecycle()
  val context = LocalContext.current
  val resources = LocalResources.current
  val strings = rememberStrings()
  val scope = rememberCoroutineScope()
  val snackbarHostState = remember { SnackbarHostState() }

  val picker =
    rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
      if (uris.isEmpty()) return@rememberLauncherForActivityResult
      scope.launch {
        val files = withContext(Dispatchers.IO) { uris.map { PendingNzb(it.toString(), displayName(context, it)) } }
        viewModel.setPending(files)
      }
    }

  LaunchedEffect(viewModel) {
    viewModel.events.collect { event ->
      if (event is QueueEvent.LimitReached) {
        deps.billing.showPaywall()
        return@collect
      }
      val text =
        when (event) {
          is QueueEvent.Added -> resources.getQuantityString(R.plurals.nzb_added, event.count, event.count)
          is QueueEvent.AddFailed -> resources.getString(R.string.nzb_add_failed, event.name, strings.message(event.error))
          is QueueEvent.ActionFailed -> resources.getString(R.string.action_failed, strings.message(event.error))
          is QueueEvent.LimitReached -> resources.getString(R.string.billing_limit_reached)
        }
      snackbarHostState.showSnackbar(text)
    }
  }

  QueueScreen(
    queue = queue,
    onAction = viewModel::onAction,
    onAddNzb = { picker.launch(NzbMimeTypes) },
    snackbarHostState = snackbarHostState,
    modifier = modifier,
  )

  if (pending.isNotEmpty()) {
    AddNzbDialog(
      files = pending,
      categories = categories,
      onDismiss = viewModel::cancelPending,
      onConfirm = { options ->
        val resolver = context.contentResolver
        viewModel.addPending(options) { uri ->
          withContext(Dispatchers.IO) {
            resolver.openInputStream(Uri.parse(uri))?.use { it.readBytes() } ?: error(resources.getString(R.string.nzb_read_failed))
          }
        }
      },
    )
  }
}

private fun displayName(context: android.content.Context, uri: Uri): String {
  val fromResolver =
    runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
          if (cursor.moveToFirst()) cursor.getString(0) else null
        }
      }
      .getOrNull()
  return fromResolver ?: uri.lastPathSegment?.substringAfterLast('/') ?: "NZB"
}

@Composable
fun QueueScreen(
  queue: List<QueueItem>,
  onAction: (QueueAction) -> Unit,
  onAddNzb: () -> Unit,
  modifier: Modifier = Modifier,
  snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
) {
  val fmt = rememberFormats()
  var pendingDelete by rememberSaveable { mutableStateOf<String?>(null) }
  var editPassword by rememberSaveable { mutableStateOf<String?>(null) }
  Scaffold(
    modifier = modifier,
    containerColor = MaterialTheme.colorScheme.background,
    contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom),
    snackbarHost = { SnackbarHost(snackbarHostState) },
    floatingActionButton = {
      if (queue.isNotEmpty()) {
        ExtendedFloatingActionButton(
          onClick = onAddNzb,
          icon = { Icon(Icons.Filled.Add, contentDescription = null) },
          text = { Text(stringResource(R.string.action_add_nzb)) },
          containerColor = MaterialTheme.colorScheme.primary,
          contentColor = MaterialTheme.colorScheme.onPrimary,
        )
      }
    },
  ) { padding ->
    if (queue.isEmpty()) {
      EmptyQueue(onAddNzb = onAddNzb, modifier = Modifier.padding(padding))
    } else {
      BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= WideLayoutWidth
        val remaining = queue.sumOf { (it.totalBytes - it.downloadedBytes).coerceAtLeast(0) }
        LazyColumn(
          state = rememberLazyListState(),
          modifier = Modifier.fillMaxSize().testTag("queue_list"),
          contentPadding =
            PaddingValues(
              start = 16.dp,
              end = 16.dp,
              top = padding.calculateTopPadding() + 16.dp,
              bottom = padding.calculateBottomPadding() + 96.dp,
            ),
        ) {
          item(key = "title", contentType = "title") {
            ScreenTitle(
              title = stringResource(R.string.nav_queue),
              summary =
                pluralStringResource(R.plurals.queue_summary, queue.size, queue.size, fmt.bytes(remaining)),
              modifier = Modifier.padding(start = 4.dp, bottom = 16.dp),
            )
          }
          if (wide) {
            item(key = "header", contentType = "header") { QueueTableHeader() }
          }
          itemsIndexed(queue, key = { _, item -> item.id }, contentType = { _, _ -> "job" }) { index, item ->
            QueueRow(
              item = item,
              index = index,
              lastIndex = queue.lastIndex,
              wide = wide,
              onAction = onAction,
              onDelete = { pendingDelete = item.id },
              onPassword = { editPassword = item.id },
              modifier = Modifier.animateItem(),
            )
          }
        }
      }
    }
  }

  val deleting = pendingDelete?.let { id -> queue.firstOrNull { it.id == id } }
  if (deleting != null) {
    DeleteJobDialog(
      name = deleting.name,
      onDismiss = { pendingDelete = null },
      onConfirm = { deleteFiles ->
        pendingDelete = null
        onAction(QueueAction.Delete(deleting.id, deleteFiles))
      },
    )
  }
  val passwordJob = editPassword?.let { id -> queue.firstOrNull { it.id == id } }
  if (passwordJob != null) {
    PasswordDialog(
      jobName = passwordJob.name,
      initial = passwordJob.password.orEmpty(),
      onDismiss = { editPassword = null },
      onConfirm = { password ->
        editPassword = null
        onAction(QueueAction.SetPassword(passwordJob.id, password.ifEmpty { null }))
      },
      onClear = {
        editPassword = null
        onAction(QueueAction.SetPassword(passwordJob.id, null))
      },
    )
  }
}

@Composable
private fun QueueTableHeader() {
  Surface(
    color = MaterialTheme.colorScheme.surfaceContainer,
    shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp),
  ) {
    Row(
      Modifier.fillMaxWidth().padding(start = 64.dp, end = 56.dp, top = 10.dp, bottom = 10.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Caption(stringResource(R.string.column_name), Modifier.weight(1.25f))
      Spacer(Modifier.width(20.dp))
      Caption(stringResource(R.string.column_progress), Modifier.weight(1f))
      Spacer(Modifier.width(20.dp))
      Caption(stringResource(R.string.column_speed_eta), Modifier.width(96.dp), )
    }
  }
}

@Composable
private fun QueueRow(
  item: QueueItem,
  index: Int,
  lastIndex: Int,
  wide: Boolean,
  onAction: (QueueAction) -> Unit,
  onDelete: () -> Unit,
  onPassword: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val shape = if (wide) tableRowShape(index, lastIndex, hasHeader = true) else RoundedCornerShape(16.dp)
  Column(modifier.then(if (wide) Modifier else Modifier.padding(bottom = 12.dp))) {
    if (wide) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, shape = shape, modifier = Modifier.fillMaxWidth()) {
      if (wide) {
        WideQueueRow(item, index, lastIndex, onAction, onDelete, onPassword)
      } else {
        CompactQueueRow(item, index, lastIndex, onAction, onDelete, onPassword)
      }
    }
  }
}

@Composable
private fun WideQueueRow(
  item: QueueItem,
  index: Int,
  lastIndex: Int,
  onAction: (QueueAction) -> Unit,
  onDelete: () -> Unit,
  onPassword: () -> Unit,
) {
  Row(
    Modifier.fillMaxWidth().padding(start = 8.dp, end = 4.dp, top = 12.dp, bottom = 12.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    JobLeadingButton(item, onAction)
    Spacer(Modifier.width(8.dp))
    Column(Modifier.weight(1.25f)) {
      Text(breakableName(item.name), style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
      Spacer(Modifier.height(6.dp))
      JobTags(item)
    }
    Spacer(Modifier.width(20.dp))
    JobProgress(item, Modifier.weight(1f))
    Spacer(Modifier.width(20.dp))
    Column(Modifier.width(96.dp), horizontalAlignment = Alignment.End) {
      SpeedEta(item)
    }
    JobMenu(item, index, lastIndex, onAction, onDelete, onPassword)
  }
}

@Composable
private fun CompactQueueRow(
  item: QueueItem,
  index: Int,
  lastIndex: Int,
  onAction: (QueueAction) -> Unit,
  onDelete: () -> Unit,
  onPassword: () -> Unit,
) {
  val fmt = rememberFormats()
  Column(Modifier.fillMaxWidth().padding(start = 8.dp, end = 4.dp, top = 8.dp, bottom = 14.dp)) {
    Row(verticalAlignment = Alignment.CenterVertically) {
      JobLeadingButton(item, onAction)
      Spacer(Modifier.width(4.dp))
      Text(breakableName(item.name), modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
      JobMenu(item, index, lastIndex, onAction, onDelete, onPassword)
    }
    Column(Modifier.padding(start = 12.dp, end = 12.dp)) {
      JobTags(item)
      Spacer(Modifier.height(12.dp))
      JobProgress(item, Modifier.fillMaxWidth())
      if (item.status == JobStatus.DOWNLOADING) {
        Spacer(Modifier.height(6.dp))
        Row {
          Text(fmt.speed(item.speed), style = MaterialTheme.typography.bodySmall.merge(NumberStyle), color = MaterialTheme.colorScheme.primary)
          Spacer(Modifier.weight(1f))
          Text(
            stringResource(R.string.eta_left, fmt.eta(item.etaSeconds)),
            style = MaterialTheme.typography.bodySmall.merge(NumberStyle),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
    }
  }
}

/** Pause/resume for downloadable jobs; a stage icon while post-processing. */
@Composable
private fun JobLeadingButton(item: QueueItem, onAction: (QueueAction) -> Unit) {
  val color = statusColor(item.status)
  when {
    item.status == JobStatus.PAUSED ->
      IconButton(onClick = { onAction(QueueAction.Resume(item.id)) }) {
        Icon(Icons.Filled.PlayArrow, contentDescription = stringResource(R.string.action_resume), tint = MaterialTheme.colorScheme.primary)
      }
    item.status.isPostProcessing ->
      Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
        Icon(stageIcon(item.status), contentDescription = stringResource(statusLabel(item.status)), tint = color)
      }
    else ->
      IconButton(onClick = { onAction(QueueAction.Pause(item.id)) }) {
        Icon(Icons.Filled.Pause, contentDescription = stringResource(R.string.action_pause), tint = MaterialTheme.colorScheme.onSurfaceVariant)
      }
  }
}

private fun stageIcon(status: JobStatus) =
  when (status) {
    JobStatus.VERIFYING -> Icons.Outlined.FactCheck
    JobStatus.REPAIRING -> Icons.Outlined.Build
    JobStatus.EXTRACTING -> Icons.Outlined.Unarchive
    else -> Icons.AutoMirrored.Outlined.DriveFileMove
  }

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun JobTags(item: QueueItem) {
  FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
    StatusTag(item.status)
    if (item.priority != Priority.NORMAL) {
      val color = if (item.priority == Priority.LOW) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary
      Tag(stringResource(priorityLabel(item.priority)), color)
    }
    if (item.category.isNotEmpty()) {
      Tag(item.category, MaterialTheme.colorScheme.secondary, icon = Icons.Outlined.Label)
    }
    if (!item.password.isNullOrEmpty()) {
      Icon(
        Icons.Outlined.Lock,
        contentDescription = stringResource(R.string.job_password_set),
        modifier = Modifier.size(16.dp).align(Alignment.CenterVertically),
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }
    if (item.missingArticles > 0) {
      Tag(
        pluralStringResource(R.plurals.missing_articles, item.missingArticles, item.missingArticles),
        NzbTheme.statusColors.warning,
        icon = Icons.Outlined.WarningAmber,
      )
    }
    Text(
      pluralStringResource(R.plurals.files_done, item.fileCount, item.filesDone, item.fileCount),
      modifier = Modifier.align(Alignment.CenterVertically),
      style = MaterialTheme.typography.labelMedium.merge(NumberStyle),
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
  }
}

@Composable
private fun JobProgress(item: QueueItem, modifier: Modifier = Modifier) {
  val fmt = rememberFormats()
  val color = statusColor(item.status)
  Column(modifier) {
    if (item.status.isPostProcessing) {
      Row(verticalAlignment = Alignment.Bottom) {
        Text(stringResource(statusLabel(item.status)), style = MaterialTheme.typography.labelLarge, color = color)
        Spacer(Modifier.weight(1f))
        Text(fmt.percent(item.stageProgress), style = MaterialTheme.typography.labelLarge.merge(NumberStyle), color = color)
      }
      Spacer(Modifier.height(6.dp))
      NzbProgressBar(progress = { item.stageProgress }, color = color)
      val stageDetail = item.stageDetail?.text().orEmpty()
      if (stageDetail.isNotEmpty()) {
        Spacer(Modifier.height(4.dp))
        Text(
          stageDetail,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }
    } else {
      Row(verticalAlignment = Alignment.Bottom) {
        Text(
          fmt.percent(item.progress),
          style = MaterialTheme.typography.labelLarge.merge(NumberStyle),
          fontWeight = FontWeight.Bold,
          color = if (item.status == JobStatus.DOWNLOADING) color else MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.weight(1f))
        Text(
          stringResource(R.string.size_of, fmt.bytes(item.downloadedBytes), fmt.bytes(item.totalBytes)),
          style = MaterialTheme.typography.bodySmall.merge(NumberStyle),
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 1,
        )
      }
      Spacer(Modifier.height(6.dp))
      NzbProgressBar(progress = { item.progress }, color = color)
    }
  }
}

@Composable
private fun SpeedEta(item: QueueItem) {
  val fmt = rememberFormats()
  if (item.status == JobStatus.DOWNLOADING) {
    Text(fmt.speed(item.speed), style = MaterialTheme.typography.bodyMedium.merge(NumberStyle), color = MaterialTheme.colorScheme.primary, maxLines = 1)
    Text(fmt.eta(item.etaSeconds), style = MaterialTheme.typography.bodySmall.merge(NumberStyle), color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
  } else {
    Text(Formats.NONE, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
  }
}

@Composable
private fun JobMenu(
  item: QueueItem,
  index: Int,
  lastIndex: Int,
  onAction: (QueueAction) -> Unit,
  onDelete: () -> Unit,
  onPassword: () -> Unit,
) {
  var open by remember { mutableStateOf(false) }
  Box {
    IconButton(onClick = { open = true }) {
      Icon(Icons.Outlined.MoreVert, contentDescription = stringResource(R.string.action_more, item.name))
    }
    DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
      fun act(action: QueueAction) {
        open = false
        onAction(action)
      }
      if (item.status == JobStatus.PAUSED) {
        DropdownMenuItem(
          text = { Text(stringResource(R.string.action_resume)) },
          leadingIcon = { Icon(Icons.Filled.PlayArrow, null) },
          onClick = { act(QueueAction.Resume(item.id)) },
        )
      } else if (!item.status.isPostProcessing) {
        DropdownMenuItem(
          text = { Text(stringResource(R.string.action_pause)) },
          leadingIcon = { Icon(Icons.Filled.Pause, null) },
          onClick = { act(QueueAction.Pause(item.id)) },
        )
      }
      DropdownMenuItem(
        text = { Text(stringResource(R.string.job_password_action)) },
        leadingIcon = { Icon(Icons.Outlined.Key, null) },
        onClick = {
          open = false
          onPassword()
        },
      )
      HorizontalDivider()
      Caption(stringResource(R.string.priority), Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
      Priority.entries.forEach { priority ->
        val selected = priority == item.priority
        DropdownMenuItem(
          text = { Text(stringResource(priorityLabel(priority)), fontWeight = if (selected) FontWeight.Bold else null) },
          leadingIcon = { if (selected) Icon(Icons.Outlined.Check, null, tint = MaterialTheme.colorScheme.primary) else Spacer(Modifier.size(24.dp)) },
          onClick = { act(QueueAction.SetPriority(item.id, priority)) },
        )
      }
      HorizontalDivider()
      DropdownMenuItem(
        text = { Text(stringResource(R.string.move_top)) },
        leadingIcon = { Icon(Icons.Outlined.VerticalAlignTop, null) },
        enabled = index > 0,
        onClick = { act(QueueAction.Move(item.id, 0)) },
      )
      DropdownMenuItem(
        text = { Text(stringResource(R.string.move_up)) },
        leadingIcon = { Icon(Icons.Outlined.ArrowUpward, null) },
        enabled = index > 0,
        onClick = { act(QueueAction.Move(item.id, index - 1)) },
      )
      DropdownMenuItem(
        text = { Text(stringResource(R.string.move_down)) },
        leadingIcon = { Icon(Icons.Outlined.ArrowDownward, null) },
        enabled = index < lastIndex,
        onClick = { act(QueueAction.Move(item.id, index + 1)) },
      )
      DropdownMenuItem(
        text = { Text(stringResource(R.string.move_bottom)) },
        leadingIcon = { Icon(Icons.Outlined.VerticalAlignBottom, null) },
        enabled = index < lastIndex,
        onClick = { act(QueueAction.Move(item.id, lastIndex)) },
      )
      HorizontalDivider()
      DropdownMenuItem(
        text = { Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error) },
        leadingIcon = { Icon(Icons.Outlined.Delete, null, tint = MaterialTheme.colorScheme.error) },
        onClick = {
          open = false
          onDelete()
        },
      )
    }
  }
}

@Composable
fun DeleteJobDialog(
  name: String,
  onDismiss: () -> Unit,
  onConfirm: (deleteFiles: Boolean) -> Unit,
  title: String = stringResource(R.string.delete_job_title),
  defaultDeleteFiles: Boolean = true,
) {
  var deleteFiles by rememberSaveable { mutableStateOf(defaultDeleteFiles) }
  AlertDialog(
    onDismissRequest = onDismiss,
    icon = { Icon(Icons.Outlined.Delete, contentDescription = null) },
    title = { Text(title) },
    text = {
      Column {
        Text(name, style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
          Checkbox(checked = deleteFiles, onCheckedChange = { deleteFiles = it })
          Text(stringResource(R.string.delete_files_too), style = MaterialTheme.typography.bodyMedium)
        }
      }
    },
    confirmButton = {
      TextButton(onClick = { onConfirm(deleteFiles) }) {
        Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error)
      }
    },
    dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
  )
}

@Composable
fun EmptyQueue(onAddNzb: () -> Unit, modifier: Modifier = Modifier) {
  Box(modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.widthIn(max = 560.dp)) {
      Box(
        Modifier.size(112.dp).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f), CircleShape),
        contentAlignment = Alignment.Center,
      ) {
        Icon(Icons.Outlined.CloudDownload, contentDescription = null, modifier = Modifier.size(56.dp), tint = MaterialTheme.colorScheme.primary)
      }
      Spacer(Modifier.height(28.dp))
      Text(
        stringResource(R.string.welcome),
        style = MaterialTheme.typography.headlineMedium,
        fontWeight = FontWeight.SemiBold,
        textAlign = TextAlign.Center,
      )
      Spacer(Modifier.height(12.dp))
      Text(
        stringResource(R.string.queue_empty_hint),
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
      )
      Spacer(Modifier.height(28.dp))
      Button(onClick = onAddNzb, contentPadding = ButtonDefaults.ButtonWithIconContentPadding, modifier = Modifier.height(52.dp)) {
        Icon(Icons.Filled.Add, contentDescription = null)
        Spacer(Modifier.width(ButtonDefaults.IconSpacing))
        Text(stringResource(R.string.action_add_nzb), style = MaterialTheme.typography.titleMedium)
      }
    }
  }
}
