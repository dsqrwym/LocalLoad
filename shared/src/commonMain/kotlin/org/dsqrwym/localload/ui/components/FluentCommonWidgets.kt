package org.dsqrwym.localload.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.composefluent.ExperimentalFluentApi
import io.github.composefluent.FluentTheme
import io.github.composefluent.component.Icon
import io.github.composefluent.component.Text
import io.github.composefluent.component.TooltipBox
import io.github.composefluent.icons.Icons
import io.github.composefluent.icons.regular.Info

@Composable
fun FluentDivider(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(FluentTheme.colors.stroke.divider.default)
    )
}

@OptIn(ExperimentalFluentApi::class, ExperimentalFoundationApi::class)
@Composable
fun FluentTooltip(
    text: String,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    TooltipBox(
        tooltip = {
            Text(
                text = text,
                style = FluentTheme.typography.caption,
                modifier = Modifier.widthIn(max = 320.dp),
            )
        },
        modifier = modifier,
        content = content,
    )
}

@Composable
fun InfoTipIcon(
    text: String,
    modifier: Modifier = Modifier,
) {
    FluentTooltip(text = text, modifier = modifier) {
        Icon(
            imageVector = Icons.Regular.Info,
            contentDescription = text,
            tint = FluentTheme.colors.text.text.tertiary,
            modifier = Modifier.size(14.dp),
        )
    }
}
