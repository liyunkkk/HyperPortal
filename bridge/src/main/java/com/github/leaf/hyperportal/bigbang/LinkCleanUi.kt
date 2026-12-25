// SPDX-License-Identifier: GPL-3.0-or-later
package com.github.leaf.hyperportal.bigbang

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.leaf.hyperportal.R

/**
 * 净化链接后的柔光快捷胶囊条：直接打开 / 复制链接 / 复制提取码。
 * 由经典 BigBang 面板与 Miuix Glass 抽屉共用。
 */
@Composable
internal fun CleanedLinkQuickBar(
    result: CleanLinkResult,
    onOpenLink: (String) -> Unit,
    onCopyLinks: () -> Unit,
    onCopyCode: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val links = result.links
    val extractCode = result.primaryExtractCode
    Box(
        modifier = modifier.fillMaxWidth(),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (links.size == 1) {
                CleanedLinkCapsule(
                    label = stringResource(R.string.bigbang_clean_link_open),
                    icon = LiquidGlassIcons.OpenExternal,
                    primary = true,
                    onClick = { onOpenLink(links[0].url) },
                )
                CleanedLinkCapsule(
                    label = stringResource(R.string.bigbang_clean_link_copy),
                    icon = LiquidGlassIcons.Copy,
                    primary = false,
                    onClick = onCopyLinks,
                )
            } else {
                links.forEachIndexed { index, item ->
                    CleanedLinkCapsule(
                        label = stringResource(R.string.bigbang_clean_link_open_index, index + 1),
                        icon = LiquidGlassIcons.OpenExternal,
                        primary = index == 0,
                        onClick = { onOpenLink(item.url) },
                    )
                }
                CleanedLinkCapsule(
                    label = stringResource(R.string.bigbang_clean_link_copy_all),
                    icon = LiquidGlassIcons.Copy,
                    primary = false,
                    onClick = onCopyLinks,
                )
            }
            if (!extractCode.isNullOrBlank()) {
                CleanedLinkCapsule(
                    label = stringResource(R.string.bigbang_clean_link_code_label, extractCode),
                    icon = LiquidGlassIcons.Copy,
                    primary = false,
                    onClick = { onCopyCode(extractCode) },
                )
            }
        }
    }
}

@Composable
internal fun CleanedLinkCapsule(
    label: String,
    icon: ImageVector,
    primary: Boolean,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(17.dp)
    val bgBrush = if (primary) {
        Brush.verticalGradient(listOf(Color(0xFF6AAEFF), Color(0xFF3E84EE)))
    } else {
        Brush.verticalGradient(listOf(Color(0xE8FFFFFF), Color(0xD2EDF5FF)))
    }
    val borderColor = if (primary) {
        Color.White.copy(alpha = 0.55f)
    } else {
        Color.White.copy(alpha = 0.95f)
    }
    val contentColor = if (primary) Color.White else Color(0xFF2D4360)

    Row(
        modifier = Modifier
            .height(34.dp)
            .clip(shape)
            .background(bgBrush)
            .border(1.dp, borderColor, shape)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = contentColor,
            modifier = Modifier.size(14.dp),
        )
        Spacer(modifier = Modifier.width(5.dp))
        Text(
            text = label,
            color = contentColor,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
