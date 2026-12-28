package com.filevista.app.ui.billing

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.WorkspacePremium
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.filevista.app.data.billing.BillingPeriod
import com.filevista.app.data.billing.FeatureGate
import com.filevista.app.data.billing.PlanOffer
import com.filevista.app.data.billing.SubscriptionTier
import com.filevista.app.ui.TestTags
import com.filevista.app.ui.theme.FileVistaTheme
import com.filevista.app.ui.theme.JetBrainsMonoFontFamily
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlansScreen(
    viewModel: EntitlementViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val coroutineScope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val state by viewModel.state.collectAsState()
    val activeTier = FeatureGate.effectiveTier(state.entitlement)
    val extended = FileVistaTheme.colors

    LaunchedEffect(Unit) {
        viewModel.refreshOffers()
    }

    LaunchedEffect(state.billingMessage) {
        val msg = state.billingMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg, duration = SnackbarDuration.Short)
        viewModel.consumeBillingMessage()
    }

    val personalOffer = state.offers.firstOrNull {
        it.tier == SubscriptionTier.PERSONAL_PREMIUM && it.billingPeriod == state.selectedPeriod
    }
    val businessOffer = state.offers.firstOrNull {
        it.tier == SubscriptionTier.BUSINESS_PREMIUM && it.billingPeriod == state.selectedPeriod
    }

    fun openManageSubscriptions() {
        val intent = Intent(
            Intent.ACTION_VIEW,
            Uri.parse("https://play.google.com/store/account/subscriptions")
        )
        try {
            context.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            coroutineScope.launch {
                snackbarHostState.showSnackbar("Unable to open Google Play subscriptions on this device.")
            }
        }
    }

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .testTag(TestTags.PLANS_SCREEN),
        containerColor = extended.canvasBackdrop,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            Column(modifier = Modifier.fillMaxWidth()) {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = extended.chromeSurface,
                        titleContentColor = MaterialTheme.colorScheme.onSurface
                    ),
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        }
                    },
                    title = {
                        Text(
                            text = "Plans & Subscriptions",
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
                        )
                    },
                    actions = {
                        TextButton(
                            onClick = viewModel::restorePurchases,
                            enabled = !state.isRestoring
                        ) {
                            if (state.isRestoring) {
                                CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                            } else {
                                Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            }
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Restore")
                        }
                    }
                )
                HorizontalDivider(thickness = 1.dp, color = extended.borderHairline)
            }
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item(key = "active_plan_header") {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = extended.paperSurface,
                    border = BorderStroke(1.dp, extended.borderHairline)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Default.WorkspacePremium,
                                    contentDescription = null,
                                    tint = if (activeTier == SubscriptionTier.BUSINESS_PREMIUM) {
                                        extended.premiumGold
                                    } else {
                                        extended.primaryAccent
                                    }
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "Current Plan",
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                                )
                            }
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = extended.primaryAccent.copy(alpha = 0.14f)
                            ) {
                                Text(
                                    text = activeTier.displayName,
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = extended.primaryAccent,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                        }
                        if (state.entitlement.isDebugOverride) {
                            Text(
                                text = "Preview override active (Debug build only).",
                                style = MaterialTheme.typography.labelSmall,
                                color = extended.premiumGold
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = viewModel::restorePurchases,
                                enabled = !state.isRestoring
                            ) {
                                Text("Restore Purchases")
                            }
                            TextButton(onClick = ::openManageSubscriptions) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                                    contentDescription = null,
                                    modifier = Modifier.size(15.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Manage in Google Play")
                            }
                        }
                    }
                }
            }

            item(key = "billing_period_toggle") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally)
                ) {
                    FilterChip(
                        selected = state.selectedPeriod == BillingPeriod.MONTHLY,
                        onClick = { viewModel.selectPeriod(BillingPeriod.MONTHLY) },
                        label = { Text("Monthly") }
                    )
                    FilterChip(
                        selected = state.selectedPeriod == BillingPeriod.ANNUAL,
                        onClick = { viewModel.selectPeriod(BillingPeriod.ANNUAL) },
                        label = { Text("Annual (Save 2 Months)") }
                    )
                }
            }

            item(key = "plan_free") {
                PlanCard(
                    title = "Free",
                    price = "₹0",
                    subtitle = "Core offline viewing & saving — free forever",
                    accentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    badge = if (activeTier == SubscriptionTier.FREE) "CURRENT" else null,
                    features = listOf(
                        "Open & view all 38 supported offline formats",
                        "Save / download copies directly to your device",
                        "Receive files from WhatsApp, Telegram & Gmail",
                        "Limited ads (max 2 per 20 minutes, never in viewer)"
                    ),
                    ctaLabel = if (activeTier == SubscriptionTier.FREE) "Active Plan" else "Included",
                    ctaEnabled = false,
                    onCtaClick = {}
                )
            }

            item(key = "plan_personal") {
                val offer = personalOffer
                PlanCard(
                    title = "Personal Premium",
                    price = offer?.formattedPrice ?: "₹99 / month",
                    subtitle = "Ad-free productivity + full Text & Code Editor",
                    accentColor = extended.primaryAccent,
                    badge = when {
                        activeTier == SubscriptionTier.PERSONAL_PREMIUM -> "CURRENT"
                        else -> offer?.badgeLabel
                    },
                    features = listOf(
                        "Everything in Free",
                        "Completely ad-free across the entire app",
                        "Edit TXT, MD, CSV, JSON, XML, YAML, HTML & code files",
                        "Atomic crash-safe saves with recovery & draft restore"
                    ),
                    ctaLabel = when (activeTier) {
                        SubscriptionTier.PERSONAL_PREMIUM -> "Current Plan"
                        SubscriptionTier.BUSINESS_PREMIUM -> "Included in Business"
                        SubscriptionTier.FREE -> "Upgrade to Personal"
                    },
                    ctaEnabled = activeTier == SubscriptionTier.FREE && offer != null && activity != null,
                    onCtaClick = {
                        if (offer != null && activity != null) {
                            viewModel.purchasePlan(activity, offer)
                        }
                    }
                )
            }

            item(key = "plan_business") {
                val offer = businessOffer
                PlanCard(
                    title = "Business Premium",
                    price = offer?.formattedPrice ?: "₹149 / month",
                    subtitle = "Complete offline suite for freelancers & small teams",
                    accentColor = extended.premiumGold,
                    badge = when {
                        activeTier == SubscriptionTier.BUSINESS_PREMIUM -> "CURRENT"
                        else -> offer?.badgeLabel ?: "BEST VALUE"
                    },
                    features = listOf(
                        "Everything in Personal Premium (Ad-Free + Editor)",
                        "Unlimited offline Invoices with live tax & discount totals",
                        "Native A4 vector PDF Invoice Generator & exporter",
                        "Receipt tracker, file attachments & Business Templates",
                        "Structured Contracts, Quotes & Tax Records library"
                    ),
                    ctaLabel = if (activeTier == SubscriptionTier.BUSINESS_PREMIUM) {
                        "Current Plan"
                    } else {
                        "Upgrade to Business"
                    },
                    ctaEnabled = activeTier != SubscriptionTier.BUSINESS_PREMIUM && offer != null && activity != null,
                    onCtaClick = {
                        if (offer != null && activity != null) {
                            viewModel.purchasePlan(activity, offer)
                        }
                    },
                    highlighted = true
                )
            }

            item(key = "billing_disclosure") {
                Text(
                    text = "Billed via Google Play in your local currency. Cancel anytime in Google Play. " +
                        "Core viewing and saving remain 100% free with zero cloud upload.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 6.dp)
                )
            }
        }
    }
}

@Composable
private fun PlanCard(
    title: String,
    price: String,
    subtitle: String,
    accentColor: Color,
    badge: String?,
    features: List<String>,
    ctaLabel: String,
    ctaEnabled: Boolean,
    onCtaClick: () -> Unit,
    highlighted: Boolean = false
) {
    val extended = FileVistaTheme.colors
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = extended.paperSurface,
        border = BorderStroke(if (highlighted) 1.5.dp else 1.dp, if (highlighted) accentColor else extended.borderHairline)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
                )
                if (!badge.isNullOrBlank()) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = accentColor.copy(alpha = 0.14f)
                    ) {
                        Text(
                            text = badge,
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = accentColor,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
                        )
                    }
                }
            }
            Text(
                text = price,
                style = MaterialTheme.typography.headlineMedium.copy(
                    fontFamily = JetBrainsMonoFontFamily,
                    fontWeight = FontWeight.Bold
                ),
                color = accentColor
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            HorizontalDivider(color = extended.borderHairline)
            features.forEach { feature ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.CheckCircle,
                        contentDescription = null,
                        tint = accentColor,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = feature,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
            Spacer(modifier = Modifier.height(4.dp))
            Button(
                onClick = onCtaClick,
                enabled = ctaEnabled,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(ctaLabel, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}
