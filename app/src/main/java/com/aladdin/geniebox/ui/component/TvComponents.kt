package com.aladdin.geniebox.ui.component

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.aladdin.geniebox.data.repository.SettingsRepository
import com.aladdin.geniebox.ui.theme.*

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TvCard(
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.(isFocused: Boolean) -> Unit
) {
    val context = LocalContext.current
    val isTv = remember(context) { SettingsRepository.isTvDevice(context) }
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()

    val scale by animateFloatAsState(
        targetValue = if (isFocused) (if (isTv) 1.035f else 1.02f) else 1.0f,
        animationSpec = tween(durationMillis = 120),
        label = "tvCardScale"
    )
    val surface by animateColorAsState(
        targetValue = if (isFocused) CardDarkFocused else CardDark,
        animationSpec = tween(durationMillis = 120),
        label = "cardSurface"
    )

    Card(
        modifier = modifier
            .scale(scale)
            .zIndex(if (isFocused) 2f else 0f)
            .combinedClickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick,
                onLongClick = onLongClick
            ),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = surface),
        border = if (isFocused) BorderStroke(3.dp, MaterialTheme.colorScheme.primary) else null,
        elevation = CardDefaults.cardElevation(defaultElevation = if (isFocused) 6.dp else 0.dp)
    ) {
        Column(modifier = Modifier.padding(8.dp)) {
            content(isFocused)
        }
    }
}

@Composable
fun FocusableButton(
    text: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    isPrimary: Boolean = false,
    enabled: Boolean = true
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    val scheme = MaterialTheme.colorScheme

    val scale by animateFloatAsState(
        targetValue = if (isFocused && enabled) 1.02f else 1.0f,
        animationSpec = tween(durationMillis = 110),
        label = "btnScale"
    )
    val containerColor = when {
        isFocused -> scheme.primary
        isPrimary -> scheme.primaryContainer
        else -> scheme.surfaceVariant
    }
    val contentColor = when {
        isFocused -> scheme.onPrimary
        isPrimary -> scheme.onPrimaryContainer
        else -> scheme.onSurface
    }

    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier
            .heightIn(min = 44.dp)
            .scale(scale),
        interactionSource = interactionSource,
        shape = RoundedCornerShape(10.dp),
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = containerColor,
            contentColor = contentColor,
            disabledContainerColor = scheme.surfaceVariant.copy(alpha = 0.45f),
            disabledContentColor = scheme.onSurfaceVariant.copy(alpha = 0.5f)
        ),
        border = if (isFocused) BorderStroke(2.dp, Color.White.copy(alpha = 0.85f)) else null,
        elevation = ButtonDefaults.buttonElevation(defaultElevation = 0.dp, focusedElevation = 4.dp)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun ConsoleNavItem(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    iconRes: Int? = null,
    iconTint: Color? = null,
    dotColor: Color? = null,
    badge: String? = null,
    compact: Boolean = false
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    val scheme = MaterialTheme.colorScheme

    val bgColor = when {
        isFocused -> scheme.primary
        selected -> scheme.surfaceVariant
        else -> Color.Transparent
    }
    val fgColor = when {
        isFocused -> scheme.onPrimary
        selected -> scheme.onSurface
        else -> scheme.onSurfaceVariant
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(if (compact) 34.dp else 42.dp)
            .clip(RoundedCornerShape(if (compact) 8.dp else 10.dp))
            .background(bgColor)
            .clickable(interactionSource = interactionSource, indication = null, onClick = onClick)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(
            modifier = Modifier
                .width(3.dp)
                .height(if (compact) 15.dp else 18.dp)
                .clip(CircleShape)
                .background(
                    when {
                        isFocused -> scheme.onPrimary
                        selected -> scheme.primary
                        else -> Color.Transparent
                    }
                )
        )
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = fgColor,
                modifier = Modifier.size(18.dp)
            )
        } else if (iconRes != null) {
            Icon(
                painter = androidx.compose.ui.res.painterResource(iconRes),
                contentDescription = null,
                tint = if (isFocused) scheme.onPrimary else (iconTint ?: fgColor),
                modifier = Modifier.size(18.dp)
            )
        } else if (dotColor != null) {
            Box(
                modifier = Modifier
                    .size(9.dp)
                    .clip(CircleShape)
                    .background(if (isFocused) scheme.onPrimary else dotColor)
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (selected || isFocused) FontWeight.SemiBold else FontWeight.Medium,
            color = fgColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        if (!badge.isNullOrEmpty()) {
            Text(
                text = badge,
                style = MaterialTheme.typography.labelSmall,
                color = if (isFocused) scheme.onPrimary.copy(alpha = 0.85f) else scheme.onSurfaceVariant
            )
        }
    }
}

@Composable
fun ConsoleSettingRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    trailing: @Composable () -> Unit
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(CardDark)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = TextPrimary
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary
                )
            }
        }
        trailing()
    }
}

@Composable
fun ConsoleKeyHint(
    keyLabel: String,
    actionLabel: String,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(6.dp))
                .background(CardDarkFocused)
                .border(1.dp, DividerDark.copy(alpha = 0.6f), RoundedCornerShape(6.dp))
                .padding(horizontal = 7.dp, vertical = 2.dp)
        ) {
            Text(
                text = keyLabel,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = TextPrimary
            )
        }
        Text(
            text = actionLabel,
            style = MaterialTheme.typography.labelMedium,
            color = TextSecondary
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ConsoleVolumeControls(
    volume: Float,
    enabled: Boolean = true,
    onVolumeChange: (Float) -> Unit
) {
    val percent = kotlin.math.round(volume.coerceIn(0f, 1f) * 100f).toInt()
    val isMuted = percent <= 0
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        FocusableButton(
            text = "-10%",
            enabled = enabled,
            onClick = { onVolumeChange(((percent - 10).coerceAtLeast(0)) / 100f) }
        )
        Text(
            text = "$percent%",
            style = MaterialTheme.typography.titleMedium,
            color = TextPrimary,
            modifier = Modifier
                .align(Alignment.CenterVertically)
                .widthIn(min = 52.dp)
        )
        FocusableButton(
            text = "+10%",
            enabled = enabled,
            onClick = { onVolumeChange(((percent + 10).coerceAtMost(100)) / 100f) }
        )
        FocusableButton(
            text = com.aladdin.geniebox.app.AppLanguage.text(
                if (isMuted) com.aladdin.geniebox.R.string.opt_unmute
                else com.aladdin.geniebox.R.string.opt_mute
            ),
            isPrimary = isMuted,
            enabled = enabled,
            onClick = { onVolumeChange(if (isMuted) 1f else 0f) }
        )
    }
}
