package nl.milzor.nzbplus

import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import nl.milzor.nzbplus.ui.UiDependencies
import nl.milzor.nzbplus.ui.history.HistoryRoute
import nl.milzor.nzbplus.ui.play.AboutRoute
import nl.milzor.nzbplus.ui.queue.QueueRoute
import nl.milzor.nzbplus.ui.settings.SettingsRoute

/**
 * Switches to a top-level tab. The queue is always the root, so back from another tab returns to
 * the queue and back from the queue leaves the app.
 */
fun NavBackStack<NavKey>.selectTopLevel(key: TopLevelKey) {
  if (lastOrNull() == key) return
  clear()
  add(QueueKey)
  if (key != QueueKey) add(key)
}

@Composable
fun MainNavigation(backStack: NavBackStack<NavKey>, deps: UiDependencies, modifier: Modifier = Modifier) {
  NavDisplay(
    backStack = backStack,
    modifier = modifier,
    onBack = { backStack.removeLastOrNull() },
    entryDecorators =
      listOf(rememberSaveableStateHolderNavEntryDecorator(), rememberViewModelStoreNavEntryDecorator()),
    transitionSpec = { fadeIn() togetherWith fadeOut() },
    popTransitionSpec = { fadeIn() togetherWith fadeOut() },
    predictivePopTransitionSpec = { fadeIn() togetherWith fadeOut() },
    entryProvider =
      entryProvider {
        entry<QueueKey> { QueueRoute(deps) }
        entry<HistoryKey> { HistoryRoute(deps) }
        entry<SettingsKey> { SettingsRoute(deps, onOpenAbout = { backStack.add(AboutKey) }) }
        entry<AboutKey> { AboutRoute(onBack = { backStack.removeLastOrNull() }) }
      },
  )
}
