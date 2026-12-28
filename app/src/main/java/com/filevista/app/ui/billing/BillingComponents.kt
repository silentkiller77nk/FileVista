package com.filevista.app.ui.billing

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.WorkspacePremium
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.filevista.app.data.billing.SubscriptionTier
import com.filevista.app.ui.theme.FileVistaTheme
import com.filevista.app.ui.theme.JetBrainsMonoFontFamily

@Composable
fun PremiumUpgradeDialog(
    requiredTier: SubscriptionTier,
    title: String,
    message: String,
    onDismiss: () -> Unit,
    onViewPlans: () -> Unit
) {
    val accent = if (requiredTier == SubscriptionTier.BUSINESS_PREMIUM) {
        FileVistaTheme.colors.premiumGold
    } else {
        FileVistaTheme.colors.primaryAccent
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Default.WorkspacePremium,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(32.dp)
            )
        },
        title = {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
            )
        },
        text = {
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        },
        confirmButton = {
            Button(
                onClick = {
                    onDismiss()
                    onViewPlans()
                }
            ) {
                Text("View Plans")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Not Now")
            }
        }
    )
}

/**
 * Policy-safe, non-intrusive ad container rendered ONLY on Home / Files Browser
 * when [AdFrequencyController] allows an impression (Free users, max 2 per 20 minutes,
 * never during viewing/opening/saving/editing). Ready for AdMob SDK binding in Sprint 4.
 */
@Composable
fun SafeAdBannerSlot(
    visible: Boolean,
    onImpressionRecorded: () -> Unit,
    onUpgradeClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (!visible) return

    LaunchedEffect(Unit) {
        onImpressionRecorded()
    }

    val extended = FileVistaTheme.colors
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = extended.paperSurface,
        border = BorderStroke(1.dp, extended.borderHairline)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Surface(
                    shape = RoundedCornerShape(4.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.14f)
                ) {
                    Text(
                        text = "AD SLOT",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFamily = JetBrainsMonoFontFamily,
                            fontWeight = FontWeight.Bold
                        ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                    )
                }
                Text(
                    text = "Go ad-free & unlock Text/Code Editor from ₹99/mo",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            TextButton(onClick = onUpgradeClick) {
                Text("Go Ad-Free", fontWeight = FontWeight.SemiBold)
            }
        }
    }
}
