package nl.milzor.nzbplus.ui.queue

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.NoteAdd
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import nl.milzor.nzbplus.ui.components.DialogCard
import nl.milzor.nzbplus.R
import nl.milzor.nzbplus.core.api.Category
import nl.milzor.nzbplus.core.api.Priority
import nl.milzor.nzbplus.ui.components.Caption
import nl.milzor.nzbplus.ui.components.priorityLabel

/** Options for one or more picked .nzb files: name (single file only), category, priority, password. */
@Composable
fun AddNzbDialog(
  files: List<PendingNzb>,
  categories: List<Category>,
  onDismiss: () -> Unit,
  onConfirm: (AddNzbOptions) -> Unit,
) {
  Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
    AddNzbDialogContent(files, categories, onDismiss, onConfirm, Modifier.fillMaxWidth(0.94f).imePadding())
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddNzbDialogContent(
  files: List<PendingNzb>,
  categories: List<Category>,
  onDismiss: () -> Unit,
  onConfirm: (AddNzbOptions) -> Unit,
  modifier: Modifier = Modifier,
) {
  val single = files.size == 1
  var name by rememberSaveable { mutableStateOf(if (single) QueueViewModel.nameFromFile(files.first().displayName) else "") }
  var category by rememberSaveable { mutableStateOf("") }
  var priority by rememberSaveable { mutableStateOf(Priority.NORMAL) }
  var password by rememberSaveable { mutableStateOf("") }
  var showPassword by rememberSaveable { mutableStateOf(false) }
  var categoryOpen by rememberSaveable { mutableStateOf(false) }
  val noCategory = stringResource(R.string.category_none)

  DialogCard(
    title = pluralStringResource(R.plurals.add_nzb_title, files.size, files.size),
    icon = Icons.Outlined.NoteAdd,
    modifier = modifier,
    buttons = {
      Spacer(Modifier.weight(1f))
      TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
      TextButton(
        enabled = !single || name.isNotBlank(),
        onClick = { onConfirm(AddNzbOptions(name = name, category = category, priority = priority, password = password)) },
      ) {
        Text(stringResource(R.string.action_add))
      }
    },
  ) {
      Column {
        if (single) {
          OutlinedTextField(
            value = name,
            onValueChange = { name = it },
            label = { Text(stringResource(R.string.field_name)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
          )
        } else {
          Caption(stringResource(R.string.add_nzb_files))
          Spacer(Modifier.height(4.dp))
          files.take(6).forEach { file ->
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.height(28.dp)) {
              Icon(Icons.Outlined.Description, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
              Spacer(Modifier.width(8.dp))
              Text(file.displayName, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
          }
          if (files.size > 6) {
            Text(
              stringResource(R.string.add_nzb_more, files.size - 6),
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
        Spacer(Modifier.height(16.dp))
        ExposedDropdownMenuBox(expanded = categoryOpen, onExpandedChange = { categoryOpen = it }) {
          OutlinedTextField(
            value = category.ifEmpty { noCategory },
            onValueChange = {},
            readOnly = true,
            label = { Text(stringResource(R.string.field_category)) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = categoryOpen) },
            modifier = Modifier.fillMaxWidth().menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable),
          )
          ExposedDropdownMenu(expanded = categoryOpen, onDismissRequest = { categoryOpen = false }) {
            DropdownMenuItem(text = { Text(noCategory) }, onClick = { category = ""; categoryOpen = false })
            categories.forEach { cat ->
              DropdownMenuItem(text = { Text(cat.name) }, onClick = { category = cat.name; categoryOpen = false })
            }
          }
        }
        Spacer(Modifier.height(16.dp))
        Caption(stringResource(R.string.priority))
        Spacer(Modifier.height(6.dp))
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
          Priority.entries.forEachIndexed { index, p ->
            SegmentedButton(
              selected = priority == p,
              onClick = { priority = p },
              shape = SegmentedButtonDefaults.itemShape(index, Priority.entries.size),
              label = { Text(stringResource(priorityLabel(p)), maxLines = 1) },
            )
          }
        }
        Spacer(Modifier.height(16.dp))
        OutlinedTextField(
          value = password,
          onValueChange = { password = it },
          label = { Text(stringResource(R.string.field_archive_password)) },
          supportingText = { Text(stringResource(R.string.field_archive_password_hint)) },
          singleLine = true,
          visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
          trailingIcon = {
            IconButton(onClick = { showPassword = !showPassword }) {
              Icon(
                if (showPassword) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                contentDescription = stringResource(if (showPassword) R.string.password_hide else R.string.password_show),
              )
            }
          },
          modifier = Modifier.fillMaxWidth(),
        )
      }
    }
}
