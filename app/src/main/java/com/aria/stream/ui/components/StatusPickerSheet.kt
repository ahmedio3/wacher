package com.aria.stream.ui.components

import com.aria.stream.ui.components.AriaIcons
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StatusPickerSheet(
    currentDefault: String,
    onDismiss: () -> Unit,
    onStatusSelected: (String) -> Unit,
    onSetAsDefault: (String) -> Unit = {},
    /**
     * False when changing one title's status from the list (1.4.3): the
     * sheet then marks the title's current status and offers no
     * "make default" action, which would mean nothing there.
     */
    showDefaultOption: Boolean = true,
    /** True for a TMDB series: «تم» also marks every episode watched. */
    isTvSeries: Boolean = false
) {

    AriaSheet(
        onDismissRequest = onDismiss
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = if (showDefaultOption) "اختر حالة المشاهدة" else "حالة العمل",
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                modifier = Modifier.padding(bottom = 8.dp)
            )

            StatusOption(
                label = "أنوي مشاهدته",
                subtitle = "أضفته للقائمة ولم تبدأ بعد",
                icon = AriaIcons.BookmarkFilled,
                color = MaterialTheme.colorScheme.primary,
                isDefault = currentDefault == "PLAN_TO_WATCH",
                showDefaultOption = showDefaultOption,
                onClick = { onStatusSelected("PLAN_TO_WATCH") },
                onSetAsDefault = { onSetAsDefault("PLAN_TO_WATCH") }
            )

            StatusOption(
                label = "أشاهده",
                subtitle = "بدأت المشاهدة ولم تنتهِ بعد",
                icon = AriaIcons.PlayCircle,
                color = MaterialTheme.colorScheme.tertiary,
                isDefault = currentDefault == "WATCHING",
                showDefaultOption = showDefaultOption,
                onClick = { onStatusSelected("WATCHING") },
                onSetAsDefault = { onSetAsDefault("WATCHING") }
            )

            StatusOption(
                label = "تم",
                subtitle = if (isTvSeries)
                    "شاهدته بالكامل، وستُعلَّم كل حلقاته كمشاهدة"
                else
                    "شاهدته بالكامل",
                icon = AriaIcons.CheckmarkCircle,
                color = Color(0xFF32A852),
                isDefault = currentDefault == "COMPLETED",
                showDefaultOption = showDefaultOption,
                onClick = { onStatusSelected("COMPLETED") },
                onSetAsDefault = { onSetAsDefault("COMPLETED") }
            )

            if (showDefaultOption) {
                Spacer(modifier = Modifier.height(4.dp))

                Text(
                    text = "الحالة الافتراضية تُستخدم عند الحفظ السريع في قائمتي.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f)
                )
            }
        }
    }
}

@Composable
private fun StatusOption(
    label: String,
    subtitle: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    color: androidx.compose.ui.graphics.Color,
    isDefault: Boolean,
    showDefaultOption: Boolean = true,
    onClick: () -> Unit,
    onSetAsDefault: () -> Unit
) {
    AriaClickableCard(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (isDefault)
                color.copy(alpha = 0.1f)
            else
                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f)
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = color,
                modifier = Modifier.size(28.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f)
                )
            }
            if (isDefault) {
                Text(
                    text = if (showDefaultOption) "افتراضي" else "الحالية",
                    style = MaterialTheme.typography.labelSmall,
                    color = color,
                    fontWeight = FontWeight.Bold
                )
            } else if (showDefaultOption) {
                // Wired for real (1.4.1): sets the default without picking
                // the status for this title or closing the sheet.
                AriaTextButton(onClick = onSetAsDefault) {
                    Text(
                        text = "اجعلها الافتراضية",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }
    }
}
