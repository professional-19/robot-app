package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Api
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.FolderCopy
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material.icons.rounded.SmartToy
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.data.model.BotIconKey
import com.example.ui.theme.BotAccents

fun BotIconKey.toImageVector(): ImageVector = when (this) {
  BotIconKey.ROBOT -> Icons.Rounded.SmartToy
  BotIconKey.FILE -> Icons.Rounded.FolderCopy
  BotIconKey.WEB -> Icons.Rounded.Language
  BotIconKey.API -> Icons.Rounded.Api
  BotIconKey.TELEGRAM -> Icons.Rounded.Send
  BotIconKey.AI -> Icons.Rounded.AutoAwesome
  BotIconKey.DATA -> Icons.Rounded.BarChart
  BotIconKey.TERMINAL -> Icons.Rounded.Terminal
}

fun accentColorFor(index: Int): Color =
  BotAccents[index.mod(BotAccents.size)]

@Composable
fun BotIconBadge(
  iconKey: BotIconKey,
  accentIndex: Int,
  size: Dp = 48.dp,
  modifier: Modifier = Modifier
) {
  val accent = accentColorFor(accentIndex)
  Box(
    modifier = modifier
      .size(size)
      .clip(RoundedCornerShape(14.dp))
      .background(
        Brush.linearGradient(
          colors = listOf(accent.copy(alpha = 0.22f), accent.copy(alpha = 0.08f))
        )
      )
      .border(1.dp, accent.copy(alpha = 0.35f), RoundedCornerShape(14.dp)),
    contentAlignment = Alignment.Center
  ) {
    Icon(
      imageVector = iconKey.toImageVector(),
      contentDescription = iconKey.arabicLabel,
      tint = accent,
      modifier = Modifier.size(size * 0.54f)
    )
  }
}
