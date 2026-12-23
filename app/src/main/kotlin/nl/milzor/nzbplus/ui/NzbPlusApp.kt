package nl.milzor.nzbplus.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteDefaults
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.rememberNavBackStack
import nl.milzor.nzbplus.HistoryKey
import nl.milzor.nzbplus.MainNavigation
import nl.milzor.nzbplus.QueueKey
import nl.milzor.nzbplus.R
import nl.milzor.nzbplus.SettingsKey
import nl.milzor.nzbplus.TopLevelKey
import nl.milzor.nzbplus.billing.BillingPort
import nl.milzor.nzbplus.core.api.DownloadManager
import nl.milzor.nzbplus.core.api.ServerTester
import nl.milzor.nzbplus.core.api.SettingsRepository
import nl.milzor.nzbplus.selectTopLevel
import nl.milzor.nzbplus.ui.play.DemoBanner
import nl.milzor.nzbplus.ui.play.PlayPort
import nl.milzor.nzbplus.ui.billing.BillingEventToasts
import nl.milzor.nzbplus.ui.billing.PaywallSheet
import nl.milzor.nzbplus.ui.billing.PremiumChip
import nl.milzor.nzbplus.ui.queue.DuplicateDialog
import nl.milzor.nzbplus.ui.queue.DuplicatePrompts
import nl.milzor.nzbplus.ui.status.StatusHeader
import nl.milzor.nzbplus.ui.status.StatusViewModel
import nl.milzor.nzbplus.watch.WatchFolderPort

/** Everything the UI needs from the rest of the app. Built by MainActivity / AppContainer. */
data class UiDependencies(
  val downloadManager: DownloadManager,
  val settings: SettingsRepository,
  val serverTester: ServerTester,
  val watchFolder: WatchFolderPort = WatchFolderPort.None,
  val billing: BillingPort = BillingPort.None,
  val play: PlayPort = PlayPort.None,
  /** "Add it again?" questions from the picker and from open/share intents. */
  val duplicates: DuplicatePrompts = DuplicatePrompts(),
)

/** Root of the NZB+ UI: status header, adaptive navigation (rail on tablet, bar on phone) and screens. */
@Composable
fun NzbPlusApp(deps: UiDependencies, modifier: Modifier = Modifier) {
  val backStack = rememberNavBackStack(QueueKey)
  // Sub-screens (About) keep their tab selected.
  val current = backStack.lastOrNull { it is TopLevelKey } as? TopLevelKey ?: QueueKey
  val statusViewModel = viewModel { StatusViewModel(deps.downloadManager, deps.settings) }
  val queueSize by statusViewModel.queueSize.collectAsStateWithLifecycle()

  NzbPlusScaffold(
    current = current,
    onSelect = { backStack.selectTopLevel(it) },
    queueSize = queueSize,
    modifier = modifier,
    header = {
      val status by statusViewModel.status.collectAsStateWithLifecycle()
      val actionError by statusViewModel.actionError.collectAsStateWithLifecycle()
      StatusHeader(
        status = status,
        actionError = actionError,
        onPauseAll = statusViewModel::pauseAll,
        onResumeAll = statusViewModel::resumeAll,
        onSetSpeedLimit = statusViewModel::setSpeedLimit,
        onDismissError = statusViewModel::dismissError,
        badge =
          if (deps.billing.enabled) {
            {
              val entitlement by deps.billing.entitlement.collectAsStateWithLifecycle()
              PremiumChip(entitlement, onClick = deps.billing::showPaywall)
            }
          } else {
            null
          },
      )
      DemoBanner(deps.play)
    },
  ) {
    MainNavigation(backStack = backStack, deps = deps)
  }

  val duplicateQuestion by deps.duplicates.question.collectAsStateWithLifecycle()
  duplicateQuestion?.let { question ->
    DuplicateDialog(question.items, onAnswer = { deps.duplicates.answer(question, it) })
  }

  if (deps.billing.enabled) {
    val paywall by deps.billing.paywallVisible.collectAsStateWithLifecycle()
    if (paywall) PaywallSheet(deps.billing, onDismiss = deps.billing::dismissPaywall)
    BillingEventToasts(deps.billing)
  }
}

private data class TopLevelItem(
  val key: TopLevelKey,
  val label: Int,
  val icon: ImageVector,
  val selectedIcon: ImageVector,
)

private val TopLevelItems =
  listOf(
    TopLevelItem(QueueKey, R.string.nav_queue, Icons.Outlined.Download, Icons.Filled.Download),
    TopLevelItem(HistoryKey, R.string.nav_history, Icons.Outlined.History, Icons.Filled.History),
    TopLevelItem(SettingsKey, R.string.nav_settings, Icons.Outlined.Settings, Icons.Filled.Settings),
  )

/** Stateless shell, shared by [NzbPlusApp] and the previews. */
@Composable
fun NzbPlusScaffold(
  current: TopLevelKey,
  onSelect: (TopLevelKey) -> Unit,
  queueSize: Int,
  header: @Composable () -> Unit,
  modifier: Modifier = Modifier,
  content: @Composable () -> Unit,
) {
  val colors = MaterialTheme.colorScheme
  val itemColors =
    NavigationSuiteDefaults.itemColors(
      navigationBarItemColors =
        NavigationBarItemDefaults.colors(
          indicatorColor = colors.primaryContainer,
          selectedIconColor = colors.onPrimaryContainer,
          selectedTextColor = colors.primary,
          unselectedIconColor = colors.onSurfaceVariant,
          unselectedTextColor = colors.onSurfaceVariant,
        ),
      navigationRailItemColors =
        NavigationRailItemDefaults.colors(
          indicatorColor = colors.primaryContainer,
          selectedIconColor = colors.onPrimaryContainer,
          selectedTextColor = colors.primary,
          unselectedIconColor = colors.onSurfaceVariant,
          unselectedTextColor = colors.onSurfaceVariant,
        ),
    )
  NavigationSuiteScaffold(
    modifier = modifier.fillMaxSize(),
    navigationSuiteColors =
      NavigationSuiteDefaults.colors(
        navigationBarContainerColor = colors.surfaceContainerLow,
        navigationRailContainerColor = colors.surfaceContainerLow,
      ),
    containerColor = colors.background,
    navigationSuiteItems = {
      TopLevelItems.forEach { item ->
        val selected = item.key == current
        item(
          selected = selected,
          onClick = { onSelect(item.key) },
          icon = {
            if (item.key == QueueKey && queueSize > 0) {
              BadgedBox(badge = { Badge { Text(queueSize.toString()) } }) {
                Icon(if (selected) item.selectedIcon else item.icon, contentDescription = null)
              }
            } else {
              Icon(if (selected) item.selectedIcon else item.icon, contentDescription = null)
            }
          },
          label = { Text(stringResource(item.label)) },
          colors = itemColors,
        )
      }
    },
  ) {
    Column(Modifier.fillMaxSize()) {
      header()
      content()
    }
  }
}
