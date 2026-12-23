package nl.milzor.nzbplus.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.NetworkCheck
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import nl.milzor.nzbplus.R
import nl.milzor.nzbplus.ui.text.text
import nl.milzor.nzbplus.core.api.ServerConfig
import nl.milzor.nzbplus.ui.components.DialogCard
import nl.milzor.nzbplus.ui.theme.NzbTheme

private val ServerFormSaver =
  listSaver<ServerForm, Any>(
    save = {
      listOf(
        it.id, it.name, it.host, it.port, it.ssl, it.username, it.password,
        it.connections, it.priority, it.retentionDays, it.enabled, it.trustAllCertificates,
      )
    },
    restore = {
      ServerForm(
        id = it[0] as String,
        name = it[1] as String,
        host = it[2] as String,
        port = it[3] as String,
        ssl = it[4] as Boolean,
        username = it[5] as String,
        password = it[6] as String,
        connections = it[7] as String,
        priority = it[8] as String,
        retentionDays = it[9] as String,
        enabled = it[10] as Boolean,
        trustAllCertificates = it[11] as Boolean,
      )
    },
  )

/** Add or edit a news server, with "Test connection". [initial] null means a new server. */
@Composable
fun ServerDialog(
  initial: ServerConfig?,
  testState: ServerTestState,
  onTest: (ServerConfig) -> Unit,
  onDismiss: () -> Unit,
  onSave: (ServerConfig) -> Unit,
) {
  Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
    ServerDialogContent(initial, testState, onTest, onDismiss, onSave, Modifier.fillMaxWidth(0.94f).imePadding())
  }
}

@Composable
fun ServerDialogContent(
  initial: ServerConfig?,
  testState: ServerTestState,
  onTest: (ServerConfig) -> Unit,
  onDismiss: () -> Unit,
  onSave: (ServerConfig) -> Unit,
  modifier: Modifier = Modifier,
) {
  var form by rememberSaveable(stateSaver = ServerFormSaver) { mutableStateOf(initial?.let(ServerForm::from) ?: ServerForm()) }
  var showPassword by rememberSaveable { mutableStateOf(false) }
  var triedSave by rememberSaveable { mutableStateOf(false) }
  val errors = if (triedSave || form.host.isNotEmpty()) form.errors else emptySet()
  // Hide the keyboard on "Test connection" so the result below the fields is visible.
  val focusManager = LocalFocusManager.current

  DialogCard(
    title = stringResource(if (initial == null) R.string.server_add_title else R.string.server_edit_title),
    icon = Icons.Outlined.Dns,
    modifier = modifier,
    buttons = {
      OutlinedButton(
        onClick = {
          triedSave = true
          focusManager.clearFocus()
          if (form.isValid) onTest(form.toConfig())
        },
        enabled = testState != ServerTestState.Running,
      ) {
        Icon(Icons.Outlined.NetworkCheck, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(stringResource(R.string.server_test))
      }
      Spacer(Modifier.weight(1f))
      TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
      TextButton(
        onClick = {
          triedSave = true
          if (form.isValid) onSave(form.toConfig())
        },
      ) { Text(stringResource(R.string.action_save)) }
    },
  ) {
    OutlinedTextField(
      value = form.name,
      onValueChange = { form = form.copy(name = it) },
      label = { Text(stringResource(R.string.field_server_name)) },
      placeholder = { Text(form.host.ifEmpty { stringResource(R.string.field_server_name_hint) }) },
      singleLine = true,
      modifier = Modifier.fillMaxWidth(),
    )
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
      OutlinedTextField(
        value = form.host,
        onValueChange = { form = form.copy(host = it) },
        label = { Text(stringResource(R.string.field_host)) },
        placeholder = { Text("news.example.com") },
        isError = ServerForm.Field.HOST in errors,
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
        modifier = Modifier.weight(1f),
      )
      NumberField(form.port, { form = form.copy(port = it) }, R.string.field_port, ServerForm.Field.PORT in errors, Modifier.width(110.dp))
    }
    SwitchRow(stringResource(R.string.field_ssl), form.ssl, { form = form.withSsl(it) })
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
      OutlinedTextField(
        value = form.username,
        onValueChange = { form = form.copy(username = it) },
        label = { Text(stringResource(R.string.field_username)) },
        singleLine = true,
        modifier = Modifier.weight(1f),
      )
      OutlinedTextField(
        value = form.password,
        onValueChange = { form = form.copy(password = it) },
        label = { Text(stringResource(R.string.field_password)) },
        singleLine = true,
        visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        trailingIcon = {
          IconButton(onClick = { showPassword = !showPassword }) {
            Icon(
              if (showPassword) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
              contentDescription = stringResource(if (showPassword) R.string.password_hide else R.string.password_show),
            )
          }
        },
        modifier = Modifier.weight(1f),
      )
    }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
      NumberField(form.connections, { form = form.copy(connections = it) }, R.string.field_connections, ServerForm.Field.CONNECTIONS in errors, Modifier.weight(1f))
      NumberField(form.priority, { form = form.copy(priority = it) }, R.string.field_priority, ServerForm.Field.PRIORITY in errors, Modifier.weight(1f))
      NumberField(form.retentionDays, { form = form.copy(retentionDays = it) }, R.string.field_retention, ServerForm.Field.RETENTION in errors, Modifier.weight(1f))
    }
    Text(stringResource(R.string.field_priority_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    SwitchRow(stringResource(R.string.field_enabled), form.enabled, { form = form.copy(enabled = it) })
    SwitchRow(
      stringResource(R.string.field_trust_all),
      form.trustAllCertificates,
      { form = form.copy(trustAllCertificates = it) },
      supporting = stringResource(R.string.field_trust_all_hint),
    )
    TestResult(testState)
  }
}

@Composable
private fun NumberField(value: String, onChange: (String) -> Unit, label: Int, isError: Boolean, modifier: Modifier) {
  OutlinedTextField(
    value = value,
    onValueChange = { text -> onChange(text.filter(Char::isDigit).take(6)) },
    label = { Text(stringResource(label), maxLines = 1) },
    isError = isError,
    singleLine = true,
    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
    modifier = modifier,
  )
}

@Composable
fun SwitchRow(
  label: String,
  checked: Boolean,
  onChange: (Boolean) -> Unit,
  modifier: Modifier = Modifier,
  supporting: String? = null,
  enabled: Boolean = true,
) {
  Row(modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
    Column(Modifier.weight(1f)) {
      Text(label, style = MaterialTheme.typography.bodyLarge)
      if (supporting != null) {
        Text(supporting, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
      }
    }
    Spacer(Modifier.width(16.dp))
    Switch(checked = checked, onCheckedChange = onChange, enabled = enabled)
  }
}

@Composable
private fun TestResult(state: ServerTestState) {
  when (state) {
    ServerTestState.Idle -> Unit
    ServerTestState.Running ->
      Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
        Spacer(Modifier.width(12.dp))
        Text(stringResource(R.string.server_testing), style = MaterialTheme.typography.bodyMedium)
      }
    is ServerTestState.Done -> {
      val color = if (state.result.ok) NzbTheme.statusColors.completed else NzbTheme.statusColors.failed
      Surface(color = color.copy(alpha = 0.14f), contentColor = color, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
          Icon(if (state.result.ok) Icons.Outlined.CheckCircle else Icons.Outlined.ErrorOutline, contentDescription = null)
          Spacer(Modifier.width(12.dp))
          Column {
            Text(
              stringResource(if (state.result.ok) R.string.server_test_ok else R.string.server_test_failed),
              style = MaterialTheme.typography.labelLarge,
            )
            Text(state.result.message.text(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
          }
        }
      }
    }
  }
}
