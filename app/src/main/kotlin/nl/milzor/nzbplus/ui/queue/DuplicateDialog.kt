package nl.milzor.nzbplus.ui.queue

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import nl.milzor.nzbplus.R
import nl.milzor.nzbplus.core.api.DuplicateMatch
import nl.milzor.nzbplus.core.api.JobStatus
import nl.milzor.nzbplus.ui.format.Formats
import nl.milzor.nzbplus.ui.format.rememberFormats
import nl.milzor.nzbplus.ui.text.Strings
import nl.milzor.nzbplus.ui.text.rememberStrings

/** "Already downloaded – add it again?" for one nzb, or a list when several picked files are duplicates. */
@Composable
fun DuplicateDialog(items: List<DuplicateNzb>, onAnswer: (addAnyway: Boolean) -> Unit) {
  val strings = rememberStrings()
  val formats = rememberFormats()
  val single = items.singleOrNull()
  AlertDialog(
    onDismissRequest = { onAnswer(false) },
    icon = { Icon(Icons.Outlined.ContentCopy, contentDescription = null) },
    title = {
      Text(
        if (single != null) strings.get(DuplicateTexts.title(single.match))
        else pluralStringResource(R.plurals.dupe_title_many, items.size, items.size),
      )
    },
    text = {
      Column {
        if (single != null) {
          Text(DuplicateTexts.message(single.match, strings, formats), style = MaterialTheme.typography.bodyMedium)
          if (!single.match.byContent) {
            Spacer(Modifier.height(8.dp))
            Text(
              stringResource(R.string.dupe_by_name),
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        } else {
          items.take(MAX_LISTED).forEach { item ->
            Text(
              item.name,
              style = MaterialTheme.typography.bodyMedium,
              fontWeight = FontWeight.Medium,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
            Text(
              DuplicateTexts.detail(item.match, strings, formats),
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
          }
          if (items.size > MAX_LISTED) {
            Text(stringResource(R.string.add_nzb_more, items.size - MAX_LISTED), style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(8.dp))
          }
          Text(stringResource(R.string.dupe_question_many), style = MaterialTheme.typography.bodyMedium)
        }
      }
    },
    confirmButton = {
      TextButton(onClick = { onAnswer(true) }, modifier = Modifier.testTag("dupe_add_anyway")) {
        Text(stringResource(R.string.dupe_add_anyway))
      }
    },
    dismissButton = {
      TextButton(onClick = { onAnswer(false) }, modifier = Modifier.testTag("dupe_cancel")) {
        Text(stringResource(if (single != null) R.string.dupe_cancel else R.string.dupe_skip))
      }
    },
  )
}

private const val MAX_LISTED = 6

/** Texts of the duplicate dialog, outside Compose so they can be unit tested. */
object DuplicateTexts {
  fun title(match: DuplicateMatch): Int = when {
    match.where == DuplicateMatch.Where.QUEUE -> R.string.dupe_title_queue
    match.status == JobStatus.FAILED -> R.string.dupe_title_failed
    else -> R.string.dupe_title_downloaded
  }

  /** "You downloaded “Name” on 23 Dec 2026, 14:05. Add it again?" and the queue / failed variants. */
  fun message(match: DuplicateMatch, strings: Strings, formats: Formats): String {
    val date = match.completedAt?.let(formats::dateTime).orEmpty()
    return when {
      match.where == DuplicateMatch.Where.QUEUE -> strings.get(R.string.dupe_message_queue, match.name)
      match.status == JobStatus.FAILED -> strings.get(R.string.dupe_message_failed, match.name, date)
      else -> strings.get(R.string.dupe_message_downloaded, match.name, date)
    }
  }

  /** One line per file in the list: "In the queue", "Downloaded on …", "Previously failed on …". */
  fun detail(match: DuplicateMatch, strings: Strings, formats: Formats): String {
    val date = match.completedAt?.let(formats::dateTime).orEmpty()
    return when {
      match.where == DuplicateMatch.Where.QUEUE -> strings.get(R.string.dupe_row_queue, match.name)
      match.status == JobStatus.FAILED -> strings.get(R.string.dupe_row_failed, match.name, date)
      else -> strings.get(R.string.dupe_row_downloaded, match.name, date)
    }
  }
}
