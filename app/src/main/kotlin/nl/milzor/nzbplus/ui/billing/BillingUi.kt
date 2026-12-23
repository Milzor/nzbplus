package nl.milzor.nzbplus.ui.billing

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CardGiftcard
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.WorkspacePremium
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import nl.milzor.nzbplus.R
import nl.milzor.nzbplus.billing.BillingAvailability
import nl.milzor.nzbplus.billing.BillingEvent
import nl.milzor.nzbplus.billing.BillingPort
import nl.milzor.nzbplus.billing.BillingSnapshot
import nl.milzor.nzbplus.billing.Entitlement
import nl.milzor.nzbplus.billing.GiftResult
import nl.milzor.nzbplus.billing.PremiumProduct
import nl.milzor.nzbplus.billing.Tier

/** "Premium" / "Gratis: 1 over vandaag" in the status header; opens the paywall. */
@Composable
fun PremiumChip(entitlement: Entitlement, onClick: () -> Unit, modifier: Modifier = Modifier) {
  val premium = entitlement.isPremium
  val text =
    when (entitlement.tier) {
      Tier.TRIAL -> stringResource(R.string.billing_chip_trial)
      Tier.SUBSCRIBED, Tier.GIFT -> stringResource(R.string.billing_chip_premium)
      Tier.FREE -> pluralStringResource(R.plurals.billing_chip_free, entitlement.freeRemainingToday, entitlement.freeRemainingToday)
    }
  val colors = MaterialTheme.colorScheme
  Surface(
    onClick = onClick,
    shape = RoundedCornerShape(50),
    color = if (premium) colors.primary.copy(alpha = 0.18f) else colors.surfaceContainerHighest,
    modifier = modifier.testTag("premium_chip"),
  ) {
    Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
      Icon(
        if (premium) Icons.Outlined.WorkspacePremium else Icons.Outlined.CardGiftcard,
        contentDescription = null,
        tint = if (premium) colors.primary else colors.onSurfaceVariant,
        modifier = Modifier.size(16.dp),
      )
      Spacer(Modifier.width(6.dp))
      Text(text, style = MaterialTheme.typography.labelLarge, color = if (premium) colors.primary else colors.onSurface, maxLines = 1)
    }
  }
}

/** Shows Play Billing results (purchase, restore) as toasts; lives at the root of the UI. */
@Composable
fun BillingEventToasts(port: BillingPort) {
  val context = LocalContext.current
  val resources = LocalResources.current
  LaunchedEffect(port) {
    port.events.collect { event ->
      val text =
        when (event) {
          is BillingEvent.PurchaseCompleted -> resources.getString(R.string.billing_purchase_success)
          BillingEvent.PurchasePending -> resources.getString(R.string.billing_purchase_pending)
          BillingEvent.PurchaseCancelled -> resources.getString(R.string.billing_purchase_cancelled)
          is BillingEvent.PurchaseFailed -> resources.getString(R.string.billing_purchase_failed, event.responseCode)
          BillingEvent.Unavailable -> resources.getString(R.string.billing_unavailable)
          BillingEvent.RestoreFound -> resources.getString(R.string.billing_restore_found)
          BillingEvent.RestoreNothing -> resources.getString(R.string.billing_restore_nothing)
          BillingEvent.RestoreFailed -> resources.getString(R.string.billing_restore_failed)
        }
      Toast.makeText(context, text, Toast.LENGTH_LONG).show()
    }
  }
}

/** The paywall as a bottom sheet: price and trial from Play, subscribe, restore, manage, gift code. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PaywallSheet(port: BillingPort, onDismiss: () -> Unit) {
  val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
  ModalBottomSheet(onDismissRequest = onDismiss, sheetState = state, modifier = Modifier.testTag("paywall")) {
    Column(
      Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(horizontal = 24.dp).padding(bottom = 24.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
    ) {
      Column(Modifier.widthIn(max = 560.dp).fillMaxWidth()) {
        PaywallContent(port, onDismiss)
      }
    }
  }
}

@Composable
private fun PaywallContent(port: BillingPort, onDismiss: () -> Unit) {
  val entitlement by port.entitlement.collectAsStateWithLifecycle()
  val billing by port.billingState.collectAsStateWithLifecycle()
  val colors = MaterialTheme.colorScheme

  Row(verticalAlignment = Alignment.CenterVertically) {
    Icon(Icons.Outlined.WorkspacePremium, null, tint = colors.primary, modifier = Modifier.size(32.dp))
    Spacer(Modifier.width(12.dp))
    Text(stringResource(R.string.billing_paywall_title), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
  }
  Spacer(Modifier.height(12.dp))
  val body =
    if (!entitlement.isPremium && entitlement.freeRemainingToday <= 0) {
      pluralStringResource(R.plurals.billing_paywall_limit_body, entitlement.freePerDay, entitlement.freePerDay)
    } else {
      pluralStringResource(R.plurals.billing_paywall_intro, entitlement.freePerDay, entitlement.freePerDay)
    }
  Text(body, style = MaterialTheme.typography.bodyLarge, color = colors.onSurfaceVariant)
  Spacer(Modifier.height(16.dp))
  listOf(R.string.billing_benefit_unlimited, R.string.billing_benefit_watch, R.string.billing_benefit_queue).forEach { res ->
    Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
      Icon(Icons.Outlined.CheckCircle, null, tint = colors.primary, modifier = Modifier.size(20.dp))
      Spacer(Modifier.width(10.dp))
      Text(stringResource(res), style = MaterialTheme.typography.bodyMedium)
    }
  }
  Spacer(Modifier.height(20.dp))

  if (entitlement.isPremium) {
    StatusLine(entitlement)
    Spacer(Modifier.height(12.dp))
    ManageButtons(port, showRestore = false)
  } else {
    PurchaseBlock(port, billing, entitlement)
  }

  Spacer(Modifier.height(16.dp))
  GiftCodeEntry(port, collapsed = true)
  Spacer(Modifier.height(8.dp))
  Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
    TextButton(onClick = onDismiss) { Text(stringResource(R.string.billing_not_now)) }
  }
}

@Composable
private fun PurchaseBlock(port: BillingPort, billing: BillingSnapshot, entitlement: Entitlement) {
  val activity = LocalActivity.current
  val colors = MaterialTheme.colorScheme
  val offer = billing.offer
  when {
    billing.availability == BillingAvailability.UNAVAILABLE -> UnavailableNotice()
    offer == null && billing.availability == BillingAvailability.CONNECTING -> {
      Row(verticalAlignment = Alignment.CenterVertically) {
        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
        Spacer(Modifier.width(12.dp))
        Text(stringResource(R.string.billing_loading), style = MaterialTheme.typography.bodyMedium)
      }
    }
    offer == null -> Text(stringResource(R.string.billing_product_missing), style = MaterialTheme.typography.bodyMedium, color = colors.error)
    else -> {
      val trial = offer.trialDays
      Surface(shape = RoundedCornerShape(16.dp), color = colors.surfaceContainerHigh, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
          if (trial != null) {
            Text(
              pluralStringResource(R.plurals.billing_trial_free, trial, trial),
              style = MaterialTheme.typography.titleLarge,
              color = colors.primary,
              fontWeight = FontWeight.Bold,
            )
          }
          Text(stringResource(R.string.billing_price_per_month, offer.formattedPrice), style = MaterialTheme.typography.titleMedium)
          Spacer(Modifier.height(6.dp))
          Text(
            if (trial != null) {
              pluralStringResource(R.plurals.billing_trial_terms, trial, trial, offer.formattedPrice)
            } else {
              stringResource(R.string.billing_terms, offer.formattedPrice)
            },
            style = MaterialTheme.typography.bodySmall,
            color = colors.onSurfaceVariant,
          )
        }
      }
      Spacer(Modifier.height(12.dp))
      Button(onClick = { activity?.let(port::subscribe) }, modifier = Modifier.fillMaxWidth().height(52.dp)) {
        Text(stringResource(if (trial != null) R.string.billing_start_trial else R.string.billing_subscribe))
      }
    }
  }
  if (entitlement.pendingPurchase || entitlement.suspended) {
    Spacer(Modifier.height(8.dp))
    StatusLine(entitlement)
  }
  Spacer(Modifier.height(8.dp))
  ManageButtons(port, showRestore = billing.availability != BillingAvailability.UNAVAILABLE)
  Spacer(Modifier.height(8.dp))
  Text(
    pluralStringResource(R.plurals.billing_free_still_usable, entitlement.freePerDay, entitlement.freePerDay),
    style = MaterialTheme.typography.bodySmall,
    color = colors.onSurfaceVariant,
    textAlign = TextAlign.Center,
    modifier = Modifier.fillMaxWidth(),
  )
}

@Composable
private fun UnavailableNotice() {
  val colors = MaterialTheme.colorScheme
  Surface(shape = RoundedCornerShape(16.dp), color = colors.surfaceContainerHigh, modifier = Modifier.fillMaxWidth().testTag("billing_unavailable")) {
    Row(Modifier.padding(16.dp)) {
      Icon(Icons.Outlined.CloudOff, null, tint = colors.onSurfaceVariant)
      Spacer(Modifier.width(12.dp))
      Column {
        Text(stringResource(R.string.billing_unavailable), style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.height(4.dp))
        Text(stringResource(R.string.billing_unavailable_hint), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
      }
    }
  }
}

@Composable
private fun ManageButtons(port: BillingPort, showRestore: Boolean) {
  val context = LocalContext.current
  Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
    if (showRestore) {
      TextButton(onClick = port::restorePurchases) { Text(stringResource(R.string.billing_restore)) }
    }
    TextButton(onClick = { openManageSubscription(context) }) { Text(stringResource(R.string.billing_manage)) }
  }
}

@Composable
private fun StatusLine(entitlement: Entitlement) {
  val colors = MaterialTheme.colorScheme
  val warning = entitlement.suspended || entitlement.pendingPurchase
  Text(
    statusText(entitlement),
    style = MaterialTheme.typography.bodyMedium,
    color = if (warning) colors.error else colors.primary,
    fontWeight = if (warning) FontWeight.Normal else FontWeight.SemiBold,
  )
}

@Composable
private fun statusText(entitlement: Entitlement): String =
  when {
    entitlement.tier == Tier.TRIAL -> stringResource(R.string.billing_status_trial)
    entitlement.tier == Tier.SUBSCRIBED -> stringResource(R.string.billing_status_subscribed)
    entitlement.tier == Tier.GIFT -> stringResource(R.string.billing_status_gift)
    entitlement.suspended -> stringResource(R.string.billing_status_suspended)
    entitlement.pendingPurchase -> stringResource(R.string.billing_status_pending)
    else -> pluralStringResource(R.plurals.billing_status_free, entitlement.freePerDay, entitlement.freePerDay, entitlement.freeRemainingToday)
  }

/** Gift code field. Verification runs off the main thread in [BillingPort.redeemGiftCode]. */
@Composable
fun GiftCodeEntry(port: BillingPort, collapsed: Boolean, modifier: Modifier = Modifier) {
  if (!port.giftCodeEnabled) return
  val entitlement by port.entitlement.collectAsStateWithLifecycle()
  if (entitlement.giftUnlocked) return
  var open by rememberSaveable { mutableStateOf(!collapsed) }
  var code by rememberSaveable { mutableStateOf("") }
  var checking by rememberSaveable { mutableStateOf(false) }
  var message by rememberSaveable { mutableStateOf<String?>(null) }
  var error by rememberSaveable { mutableStateOf(false) }
  val scope = rememberCoroutineScope()
  val resources = LocalResources.current

  if (!open) {
    Text(
      stringResource(R.string.billing_gift_have_code),
      style = MaterialTheme.typography.bodyMedium,
      color = MaterialTheme.colorScheme.primary,
      textAlign = TextAlign.Center,
      modifier = modifier.fillMaxWidth().clickable { open = true }.padding(vertical = 8.dp).testTag("gift_toggle"),
    )
    return
  }
  val redeem = {
    if (!checking && code.isNotBlank()) {
      checking = true
      message = null
      scope.launch {
        val result = port.redeemGiftCode(code)
        checking = false
        error = result !is GiftResult.Success
        message =
          when (result) {
            GiftResult.Success -> resources.getString(R.string.billing_gift_success)
            is GiftResult.Wrong -> resources.getQuantityString(R.plurals.billing_gift_wrong, result.attemptsLeft, result.attemptsLeft)
            is GiftResult.LockedOut -> resources.getQuantityString(R.plurals.billing_gift_locked, result.seconds.toInt(), result.seconds.toInt())
            GiftResult.Disabled -> resources.getString(R.string.billing_gift_disabled)
          }
        if (result is GiftResult.Success) code = ""
      }
    }
  }
  Column(modifier.fillMaxWidth()) {
    Row(verticalAlignment = Alignment.CenterVertically) {
      OutlinedTextField(
        value = code,
        onValueChange = {
          code = it
          message = null
        },
        label = { Text(stringResource(R.string.billing_gift_field)) },
        leadingIcon = { Icon(Icons.Outlined.CardGiftcard, null) },
        singleLine = true,
        enabled = !checking,
        isError = error && message != null,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done, autoCorrectEnabled = false),
        keyboardActions = KeyboardActions(onDone = { redeem() }),
        modifier = Modifier.weight(1f).testTag("gift_field"),
      )
      Spacer(Modifier.width(8.dp))
      OutlinedButton(onClick = { redeem() }, enabled = !checking && code.isNotBlank(), modifier = Modifier.testTag("gift_redeem")) {
        if (checking) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) else Text(stringResource(R.string.billing_gift_redeem))
      }
    }
    val shown = message ?: if (checking) stringResource(R.string.billing_gift_checking) else null
    if (shown != null) {
      Spacer(Modifier.height(4.dp))
      Text(
        shown,
        style = MaterialTheme.typography.bodySmall,
        color = if (error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
        modifier = Modifier.testTag("gift_message"),
      )
    }
  }
}

/** Content of Instellingen → Abonnement: current status, upgrade/restore/manage and the gift code. */
@Composable
fun SubscriptionStatusContent(port: BillingPort, modifier: Modifier = Modifier) {
  val entitlement by port.entitlement.collectAsStateWithLifecycle()
  val billing by port.billingState.collectAsStateWithLifecycle()
  Column(modifier.fillMaxWidth()) {
    StatusLine(entitlement)
    Spacer(Modifier.height(12.dp))
    if (!entitlement.isPremium) {
      if (billing.availability == BillingAvailability.UNAVAILABLE) {
        UnavailableNotice()
      } else {
        Button(onClick = port::showPaywall, modifier = Modifier.testTag("billing_upgrade")) {
          Icon(Icons.Outlined.WorkspacePremium, null, Modifier.size(18.dp))
          Spacer(Modifier.width(8.dp))
          Text(stringResource(R.string.billing_upgrade))
        }
      }
      Spacer(Modifier.height(4.dp))
    }
    ManageButtons(port, showRestore = billing.availability != BillingAvailability.UNAVAILABLE)
    Spacer(Modifier.height(8.dp))
    GiftCodeEntry(port, collapsed = false)
  }
}

fun openManageSubscription(context: Context) {
  val intent = Intent(Intent.ACTION_VIEW, Uri.parse(PremiumProduct.MANAGE_URL)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
  try {
    context.startActivity(intent)
  } catch (e: ActivityNotFoundException) {
    Toast.makeText(context, R.string.billing_restore_failed, Toast.LENGTH_SHORT).show()
  }
}
