package nl.milzor.nzbplus.ui.settings

import android.app.Activity
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Label
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.WorkspacePremium
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import nl.milzor.nzbplus.R
import nl.milzor.nzbplus.app.AppLanguage
import nl.milzor.nzbplus.core.api.AppSettings
import nl.milzor.nzbplus.core.api.Category
import nl.milzor.nzbplus.core.api.ServerConfig
import nl.milzor.nzbplus.storage.MovePaths
import nl.milzor.nzbplus.storage.StorageAccess
import nl.milzor.nzbplus.ui.UiDependencies
import nl.milzor.nzbplus.ui.billing.SubscriptionStatusContent
import nl.milzor.nzbplus.ui.components.ScreenTitle
import nl.milzor.nzbplus.ui.format.displayFolder
import nl.milzor.nzbplus.ui.play.PlaySettingsSection
import nl.milzor.nzbplus.ui.text.rememberStrings
import nl.milzor.nzbplus.ui.theme.MonoStyle
import nl.milzor.nzbplus.ui.theme.NumberStyle
import nl.milzor.nzbplus.ui.theme.NzbTheme
import nl.milzor.nzbplus.watch.WatchFolderRules

/** Callbacks of the settings screen, so the screen itself stays stateless for previews. */
interface SettingsActions {
  fun saveServer(server: ServerConfig)
  fun removeServer(id: String)
  fun setServerEnabled(id: String, enabled: Boolean)
  fun testServer(server: ServerConfig)
  fun resetServerTest()
  fun addCategory(name: String, folder: String)
  fun removeCategory(name: String)
  fun pickFolder()
  fun resetFolder()
  fun setDeleteArchives(value: Boolean)
  fun setDeletePar2(value: Boolean)
  fun setWifiOnly(value: Boolean)
  fun setMaxRetries(value: Int)
  fun pickWatchFolder()
  fun clearWatchFolder()
  fun setWatchInterval(seconds: Int)
  fun scanWatchFolder()

  /** Language tag ("en", "nl", ...) or "" for the system language. */
  fun setLanguage(tag: String) {}

  fun setWarnDuplicates(value: Boolean) {}

  fun setWatchSkipDuplicates(value: Boolean) {}
}

/** Folder the watched-folder picker opens in; Android does not allow picking Download itself. */
private const val WATCH_FOLDER_SUGGESTION = "NZB-watch"

@Composable
fun SettingsRoute(deps: UiDependencies, modifier: Modifier = Modifier, onOpenAbout: () -> Unit = {}) {
  val viewModel = viewModel { SettingsViewModel(deps.settings, deps.serverTester) }
  val settings by viewModel.settings.collectAsStateWithLifecycle()
  val serverTest by viewModel.serverTest.collectAsStateWithLifecycle()
  val watchStatus by deps.watchFolder.status.collectAsStateWithLifecycle()
  val context = LocalContext.current
  val folderPicker =
    rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
      if (uri != null) {
        StorageAccess.persistTreePermission(context, uri)
        viewModel.setCompleteFolder(uri.toString())
      }
    }
  val watchPicker =
    rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
      if (uri != null) {
        if (!StorageAccess.persistTreePermission(context, uri)) {
          Toast.makeText(context, R.string.watch_permission_failed, Toast.LENGTH_LONG).show()
        }
        viewModel.setWatchFolder(uri.toString())
      }
    }
  val actions =
    remember(viewModel, folderPicker, watchPicker, deps.watchFolder) {
    object : SettingsActions {
      override fun saveServer(server: ServerConfig) = viewModel.saveServer(server)
      override fun removeServer(id: String) = viewModel.removeServer(id)
      override fun setServerEnabled(id: String, enabled: Boolean) = viewModel.setServerEnabled(id, enabled)
      override fun testServer(server: ServerConfig) = viewModel.testServer(server)
      override fun resetServerTest() = viewModel.resetServerTest()
      override fun addCategory(name: String, folder: String) = viewModel.addCategory(name, folder)
      override fun removeCategory(name: String) = viewModel.removeCategory(name)
      override fun pickFolder() = folderPicker.launch(StorageAccess.downloadSubfolder(MovePaths.ROOT_FOLDER))
      override fun resetFolder() = viewModel.setCompleteFolder("")
      override fun setDeleteArchives(value: Boolean) = viewModel.setDeleteArchives(value)
      override fun setDeletePar2(value: Boolean) = viewModel.setDeletePar2(value)
      override fun setWifiOnly(value: Boolean) = viewModel.setWifiOnly(value)
      override fun setWarnDuplicates(value: Boolean) = viewModel.setWarnDuplicates(value)
      override fun setWatchSkipDuplicates(value: Boolean) = viewModel.setWatchSkipDuplicates(value)
      override fun setMaxRetries(value: Int) = viewModel.setMaxRetries(value)
      override fun pickWatchFolder() = watchPicker.launch(StorageAccess.downloadSubfolder(WATCH_FOLDER_SUGGESTION))
      override fun clearWatchFolder() {
        val current = viewModel.settings.value ?: return
        val uri = current.watchFolderUri
        // The same tree may also be the destination folder; only give up access when it is not.
        if (uri.isNotEmpty() && uri != current.completeFolderUri) {
          StorageAccess.releaseTreePermission(context, android.net.Uri.parse(uri))
        }
        viewModel.setWatchFolder("")
      }
      override fun setWatchInterval(seconds: Int) = viewModel.setWatchInterval(seconds)
      override fun scanWatchFolder() = deps.watchFolder.scanNow()
      override fun setLanguage(tag: String) {
        (context as? Activity)?.let { AppLanguage.set(it, tag) }
      }
    }
    }
  val current = settings
  if (current == null) {
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
  } else {
    SettingsScreen(
      settings = current,
      serverTest = serverTest,
      actions = actions,
      modifier = modifier,
      watchStatus = WatchFolderRules.statusLine(watchStatus, rememberStrings()),
      language = remember(context) { AppLanguage.current(context) },
      extra = { PlaySettingsSection(deps.play, onOpenAbout) },
      subscription = if (deps.billing.enabled) ({ SubscriptionStatusContent(deps.billing, Modifier.padding(horizontal = 20.dp)) }) else null,
    )
  }
}

@Composable
fun SettingsScreen(
  settings: AppSettings,
  serverTest: ServerTestState,
  actions: SettingsActions,
  modifier: Modifier = Modifier,
  watchStatus: String? = null,
  subscription: (@Composable () -> Unit)? = null,
  language: String = "",
  extra: @Composable () -> Unit = {},
) {
  // "" = new server, an id = edit, null = closed.
  var editingServer by rememberSaveable { mutableStateOf<String?>(null) }
  var removingServer by rememberSaveable { mutableStateOf<String?>(null) }

  BoxWithConstraints(
    modifier
      .fillMaxSize()
      .background(MaterialTheme.colorScheme.background)
      .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)),
  ) {
    val twoColumns = maxWidth >= 900.dp
    Column(
      Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
    ) {
      Column(Modifier.widthIn(max = if (twoColumns) 1400.dp else 760.dp).fillMaxWidth()) {
        ScreenTitle(
          title = stringResource(R.string.nav_settings),
          summary = stringResource(R.string.settings_summary),
          modifier = Modifier.padding(start = 4.dp, bottom = 16.dp),
        )
        if (subscription != null) {
          Section(
            title = stringResource(R.string.billing_settings_title),
            subtitle = stringResource(R.string.billing_settings_hint),
            icon = Icons.Outlined.WorkspacePremium,
            modifier = Modifier.padding(bottom = 16.dp),
          ) { subscription() }
        }
        val servers: @Composable () -> Unit = {
          ServersSection(
            servers = settings.servers,
            onAdd = {
              actions.resetServerTest()
              editingServer = ""
            },
            onEdit = {
              actions.resetServerTest()
              editingServer = it.id
            },
            onRemove = { removingServer = it.id },
            onEnabled = actions::setServerEnabled,
          )
        }
        val categories: @Composable () -> Unit = {
          CategoriesSection(settings.categories, actions::addCategory, actions::removeCategory)
        }
        val folder: @Composable () -> Unit = {
          FolderSection(settings.completeFolderUri, actions::pickFolder, actions::resetFolder)
        }
        val watch: @Composable () -> Unit = { WatchFolderSection(settings, watchStatus, actions) }
        val processing: @Composable () -> Unit = { ProcessingSection(settings, actions) }
        val languageSection: @Composable () -> Unit = { LanguageSection(language, actions::setLanguage) }
        if (twoColumns) {
          Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(16.dp)) {
              servers()
              categories()
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(16.dp)) {
              folder()
              watch()
              processing()
              languageSection()
              extra()
            }
          }
        } else {
          Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            servers()
            folder()
            watch()
            categories()
            processing()
            languageSection()
            extra()
          }
        }
      }
    }
  }

  editingServer?.let { id ->
    ServerDialog(
      initial = settings.servers.firstOrNull { it.id == id },
      testState = serverTest,
      onTest = actions::testServer,
      onDismiss = {
        editingServer = null
        actions.resetServerTest()
      },
      onSave = {
        actions.saveServer(it)
        editingServer = null
        actions.resetServerTest()
      },
    )
  }
  removingServer?.let { id ->
    val server = settings.servers.firstOrNull { it.id == id }
    if (server == null) {
      removingServer = null
    } else {
      AlertDialog(
        onDismissRequest = { removingServer = null },
        icon = { Icon(Icons.Outlined.Delete, null) },
        title = { Text(stringResource(R.string.server_remove_title)) },
        text = { Text(stringResource(R.string.server_remove_body, server.name)) },
        confirmButton = {
          TextButton(onClick = {
            actions.removeServer(id)
            removingServer = null
          }) { Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = { TextButton(onClick = { removingServer = null }) { Text(stringResource(R.string.action_cancel)) } },
      )
    }
  }
}

@Composable
private fun Section(
  title: String,
  icon: ImageVector,
  modifier: Modifier = Modifier,
  subtitle: String? = null,
  action: @Composable () -> Unit = {},
  content: @Composable () -> Unit,
) {
  Surface(modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainerLow) {
    Column(Modifier.padding(vertical = 16.dp)) {
      Row(Modifier.padding(start = 20.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(
          Modifier.size(36.dp).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f), CircleShape),
          contentAlignment = Alignment.Center,
        ) {
          Icon(icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
          Text(title, style = MaterialTheme.typography.titleMedium)
          if (subtitle != null) {
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
          }
        }
        action()
      }
      Spacer(Modifier.height(12.dp))
      content()
    }
  }
}

@Composable
private fun ServersSection(
  servers: List<ServerConfig>,
  onAdd: () -> Unit,
  onEdit: (ServerConfig) -> Unit,
  onRemove: (ServerConfig) -> Unit,
  onEnabled: (String, Boolean) -> Unit,
) {
  Section(
    title = stringResource(R.string.settings_servers),
    subtitle = stringResource(R.string.settings_servers_hint),
    icon = Icons.Outlined.Dns,
    action = {
      FilledTonalButton(onClick = onAdd) {
        Icon(Icons.Filled.Add, null, Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(stringResource(R.string.server_add))
      }
    },
  ) {
    if (servers.isEmpty()) {
      Text(
        stringResource(R.string.settings_servers_empty),
        modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }
    servers.sortedBy { it.priority }.forEachIndexed { index, server ->
      if (index > 0) HorizontalDivider(Modifier.padding(horizontal = 20.dp), color = MaterialTheme.colorScheme.outlineVariant)
      Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        val dot = if (server.enabled) NzbTheme.statusColors.completed else NzbTheme.statusColors.paused
        Box(Modifier.size(10.dp).background(dot, CircleShape))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
          Row(verticalAlignment = Alignment.CenterVertically) {
            Text(server.name.ifEmpty { server.host }, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (server.ssl) {
              Spacer(Modifier.width(6.dp))
              Icon(Icons.Outlined.Lock, stringResource(R.string.field_ssl), Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
          }
          Text("${server.host}:${server.port}", style = MonoStyle, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
          Text(
            pluralStringResource(R.plurals.server_summary, server.connections, server.connections, server.priority) +
              if (server.retentionDays > 0) " · " + pluralStringResource(R.plurals.server_retention, server.retentionDays, server.retentionDays) else "",
            style = MaterialTheme.typography.bodySmall.merge(NumberStyle),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        Switch(checked = server.enabled, onCheckedChange = { onEnabled(server.id, it) })
        IconButton(onClick = { onEdit(server) }) { Icon(Icons.Outlined.Edit, stringResource(R.string.action_edit)) }
        IconButton(onClick = { onRemove(server) }) { Icon(Icons.Outlined.Delete, stringResource(R.string.action_delete)) }
      }
    }
  }
}

@Composable
private fun CategoriesSection(categories: List<Category>, onAdd: (String, String) -> Unit, onRemove: (String) -> Unit) {
  var name by rememberSaveable { mutableStateOf("") }
  var folder by rememberSaveable { mutableStateOf("") }
  val duplicate = categories.any { it.name.equals(name.trim(), ignoreCase = true) }
  Section(title = stringResource(R.string.settings_categories), subtitle = stringResource(R.string.settings_categories_hint), icon = Icons.Outlined.Label) {
    categories.forEachIndexed { index, category ->
      if (index > 0) HorizontalDivider(Modifier.padding(horizontal = 20.dp), color = MaterialTheme.colorScheme.outlineVariant)
      Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 2.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(category.name, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
        Icon(Icons.Outlined.Folder, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(6.dp))
        Text(
          category.folder.ifEmpty { category.name },
          style = MonoStyle,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          modifier = Modifier.weight(1f),
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        IconButton(onClick = { onRemove(category.name) }) { Icon(Icons.Outlined.Delete, stringResource(R.string.action_delete)) }
      }
    }
    Row(
      Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 8.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      OutlinedTextField(
        value = name,
        onValueChange = { name = it },
        label = { Text(stringResource(R.string.field_category_name)) },
        isError = duplicate,
        singleLine = true,
        modifier = Modifier.weight(1f),
      )
      OutlinedTextField(
        value = folder,
        onValueChange = { folder = it },
        label = { Text(stringResource(R.string.field_category_folder)) },
        placeholder = { Text(name.ifBlank { stringResource(R.string.field_category_folder_hint) }) },
        singleLine = true,
        modifier = Modifier.weight(1f),
      )
      FilledTonalIconButton(
        enabled = name.isNotBlank() && !duplicate,
        onClick = {
          onAdd(name, folder)
          name = ""
          folder = ""
        },
      ) { Icon(Icons.Filled.Add, stringResource(R.string.category_add)) }
    }
  }
}

@Composable
private fun FolderSection(uri: String, onPick: () -> Unit, onReset: () -> Unit) {
  Section(title = stringResource(R.string.settings_folder), subtitle = stringResource(R.string.settings_folder_hint), icon = Icons.Outlined.FolderOpen) {
    Surface(
      Modifier.fillMaxWidth().padding(horizontal = 20.dp),
      shape = RoundedCornerShape(12.dp),
      color = MaterialTheme.colorScheme.surfaceContainerLowest,
    ) {
      Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Outlined.Folder, null, tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
          Text(
            if (uri.isEmpty()) stringResource(R.string.folder_default) else displayFolder(uri),
            style = MaterialTheme.typography.titleSmall,
            maxLines = 2,
            overflow = TextOverflow.MiddleEllipsis,
          )
          Text(
            stringResource(if (uri.isEmpty()) R.string.folder_default_hint else R.string.folder_custom_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          Text(
            stringResource(R.string.folder_root_blocked_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp),
          )
        }
      }
    }
    Row(Modifier.padding(start = 12.dp, end = 12.dp, top = 8.dp)) {
      TextButton(onClick = onPick) { Text(stringResource(R.string.folder_pick)) }
      if (uri.isNotEmpty()) TextButton(onClick = onReset) { Text(stringResource(R.string.folder_reset)) }
    }
  }
}

@Composable
private fun WatchFolderSection(settings: AppSettings, status: String?, actions: SettingsActions) {
  val uri = settings.watchFolderUri
  Section(title = stringResource(R.string.settings_watch), subtitle = stringResource(R.string.settings_watch_hint), icon = Icons.Outlined.Visibility) {
    Surface(
      Modifier.fillMaxWidth().padding(horizontal = 20.dp),
      shape = RoundedCornerShape(12.dp),
      color = MaterialTheme.colorScheme.surfaceContainerLowest,
    ) {
      Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Outlined.Folder, null, tint = if (uri.isEmpty()) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
          Text(
            if (uri.isEmpty()) stringResource(R.string.watch_none) else displayFolder(uri),
            style = MaterialTheme.typography.titleSmall,
            maxLines = 2,
            overflow = TextOverflow.MiddleEllipsis,
          )
          Text(
            stringResource(if (uri.isEmpty()) R.string.watch_none_hint else R.string.watch_custom_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          Text(
            stringResource(R.string.folder_root_blocked_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp),
          )
        }
      }
    }
    Row(Modifier.padding(start = 12.dp, end = 12.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
      TextButton(onClick = actions::pickWatchFolder) { Text(stringResource(R.string.watch_pick)) }
      if (uri.isNotEmpty()) {
        TextButton(onClick = actions::clearWatchFolder) { Text(stringResource(R.string.watch_clear)) }
        Spacer(Modifier.weight(1f))
        FilledTonalButton(onClick = actions::scanWatchFolder) {
          Icon(Icons.Outlined.Refresh, null, Modifier.size(18.dp))
          Spacer(Modifier.width(6.dp))
          Text(stringResource(R.string.watch_scan_now))
        }
      }
    }
    if (uri.isNotEmpty()) {
      if (status != null) {
        Text(
          status,
          style = MaterialTheme.typography.bodySmall.merge(NumberStyle),
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
        )
      }
      Row(Modifier.padding(start = 20.dp, end = 20.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
          Text(stringResource(R.string.watch_interval), style = MaterialTheme.typography.bodyLarge)
          Text(stringResource(R.string.watch_interval_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(12.dp))
        val choices = WatchFolderRules.INTERVAL_CHOICES
        val strings = rememberStrings()
        SingleChoiceSegmentedButtonRow {
          choices.forEachIndexed { index, seconds ->
            SegmentedButton(
              selected = settings.watchFolderIntervalSeconds == seconds,
              onClick = { actions.setWatchInterval(seconds) },
              shape = SegmentedButtonDefaults.itemShape(index, choices.size),
              label = { Text(WatchFolderRules.intervalLabel(seconds, strings), maxLines = 1) },
            )
          }
        }
      }
      SwitchRow(
        stringResource(R.string.watch_skip_duplicates),
        settings.warnDuplicates && settings.watchSkipDuplicates,
        actions::setWatchSkipDuplicates,
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 8.dp),
        supporting = stringResource(
          if (settings.warnDuplicates) R.string.watch_skip_duplicates_hint else R.string.watch_skip_duplicates_off_hint,
        ),
        enabled = settings.warnDuplicates,
      )
    }
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LanguageSection(language: String, onSelect: (String) -> Unit) {
  Section(
    title = stringResource(R.string.settings_language),
    icon = Icons.Outlined.Language,
    subtitle = stringResource(R.string.settings_language_hint),
  ) {
    val options = listOf(
      "" to R.string.language_system,
      "en" to R.string.language_en,
      "nl" to R.string.language_nl,
      "de" to R.string.language_de,
      "fr" to R.string.language_fr,
    )
    FlowRow(
      Modifier.padding(horizontal = 20.dp),
      horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      options.forEach { (tag, label) ->
        FilterChip(
          selected = language == tag,
          onClick = { if (language != tag) onSelect(tag) },
          label = { Text(stringResource(label)) },
          leadingIcon = if (language == tag) {
            { Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(18.dp)) }
          } else {
            null
          },
        )
      }
    }
  }
}

@Composable
private fun ProcessingSection(settings: AppSettings, actions: SettingsActions) {
  Section(title = stringResource(R.string.settings_processing), icon = Icons.Outlined.Tune) {
    Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
      SwitchRow(
        stringResource(R.string.setting_delete_archives),
        settings.deleteArchivesAfterExtract,
        actions::setDeleteArchives,
        supporting = stringResource(R.string.setting_delete_archives_hint),
      )
      SwitchRow(
        stringResource(R.string.setting_delete_par2),
        settings.deletePar2AfterRepair,
        actions::setDeletePar2,
        supporting = stringResource(R.string.setting_delete_par2_hint),
      )
      SwitchRow(
        stringResource(R.string.setting_wifi_only),
        settings.downloadOnlyOnWifi,
        actions::setWifiOnly,
        supporting = stringResource(R.string.setting_wifi_only_hint),
      )
      SwitchRow(
        stringResource(R.string.setting_warn_duplicates),
        settings.warnDuplicates,
        actions::setWarnDuplicates,
        supporting = stringResource(R.string.setting_warn_duplicates_hint),
      )
      Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
          Text(stringResource(R.string.setting_max_retries), style = MaterialTheme.typography.bodyLarge)
          Text(stringResource(R.string.setting_max_retries_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        FilledTonalIconButton(onClick = { actions.setMaxRetries(settings.maxRetries - 1) }, enabled = settings.maxRetries > 0) {
          Icon(Icons.Outlined.Remove, stringResource(R.string.action_decrease))
        }
        Text(
          settings.maxRetries.toString(),
          style = MaterialTheme.typography.titleMedium.merge(NumberStyle),
          modifier = Modifier.width(36.dp),
          textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
        FilledTonalIconButton(onClick = { actions.setMaxRetries(settings.maxRetries + 1) }, enabled = settings.maxRetries < SettingsViewModel.MaxRetries) {
          Icon(Icons.Filled.Add, stringResource(R.string.action_increase))
        }
      }
    }
  }
}
