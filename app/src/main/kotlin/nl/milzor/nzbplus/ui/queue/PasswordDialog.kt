package nl.milzor.nzbplus.ui.queue

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import nl.milzor.nzbplus.R

/**
 * Asks for the archive password of a job. Used from the queue (save or remove the password) and
 * from the history (retry a job that failed on its password; then [onClear] is null).
 */
@Composable
fun PasswordDialog(
  jobName: String,
  initial: String,
  onDismiss: () -> Unit,
  onConfirm: (String) -> Unit,
  confirmLabel: String = stringResource(R.string.job_password_save),
  requirePassword: Boolean = false,
  onClear: (() -> Unit)? = null,
) {
  var password by rememberSaveable { mutableStateOf(initial) }
  var visible by rememberSaveable { mutableStateOf(false) }
  val focus = remember { FocusRequester() }
  val canConfirm = !requirePassword || password.isNotEmpty()
  LaunchedEffect(Unit) { focus.requestFocus() }

  AlertDialog(
    onDismissRequest = onDismiss,
    icon = { Icon(Icons.Outlined.Key, contentDescription = null) },
    title = { Text(stringResource(R.string.job_password_title)) },
    text = {
      Column {
        Text(jobName, style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(16.dp))
        OutlinedTextField(
          value = password,
          onValueChange = { password = it },
          label = { Text(stringResource(R.string.job_password_field)) },
          supportingText = { Text(stringResource(R.string.job_password_hint)) },
          singleLine = true,
          visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
          keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
          keyboardActions = KeyboardActions(onDone = { if (canConfirm) onConfirm(password) }),
          trailingIcon = {
            IconButton(onClick = { visible = !visible }) {
              Icon(
                if (visible) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                contentDescription = stringResource(if (visible) R.string.job_password_hide else R.string.job_password_show),
              )
            }
          },
          modifier = Modifier.fillMaxWidth().focusRequester(focus).testTag("job_password_field"),
        )
      }
    },
    confirmButton = {
      TextButton(enabled = canConfirm, onClick = { onConfirm(password) }) { Text(confirmLabel) }
    },
    dismissButton = {
      Row {
        if (onClear != null && initial.isNotEmpty()) {
          TextButton(onClick = onClear) { Text(stringResource(R.string.job_password_clear), color = MaterialTheme.colorScheme.error) }
        }
        TextButton(onClick = onDismiss) { Text(stringResource(R.string.job_password_cancel)) }
      }
    },
  )
}
