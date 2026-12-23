package nl.milzor.nzbplus

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable

/** Top-level destinations, one per item in the navigation rail/bar. */
@Serializable sealed interface TopLevelKey : NavKey

@Serializable data object QueueKey : TopLevelKey

@Serializable data object HistoryKey : TopLevelKey

@Serializable data object SettingsKey : TopLevelKey

/** About NZB+ and licenses; opened from the settings, not a tab. */
@Serializable data object AboutKey : NavKey
