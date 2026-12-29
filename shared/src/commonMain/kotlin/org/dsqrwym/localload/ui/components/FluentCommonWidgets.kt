package org.dsqrwym.localload.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.composefluent.ExperimentalFluentApi
import io.github.composefluent.FluentTheme
import io.github.composefluent.component.Icon
import io.github.composefluent.component.Text
import io.github.composefluent.component.TooltipBox
import io.github.composefluent.component.scrollbar
import io.github.composefluent.icons.Icons
import io.github.composefluent.icons.regular.Info
import org.dsqrwym.localload.ui.preview.LocalLoadPreviewSurface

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

private val VERTICAL_SCROLLBAR_TRACK_WIDTH = 14.dp

/**
 * Draws a Fluent vertical scrollbar constrained strictly to the trailing gutter and inset by
 * [topInset]/[bottomInset], so sibling content remains fully interactive and the track never
 * sits underneath a floating top bar or system navigation bar.
 */
@Composable
fun BoxScope.InsetVerticalScrollbar(
    state: ScrollState,
    topInset: Dp,
    modifier: Modifier = Modifier,
    bottomInset: Dp = 0.dp,
) {
    if (state.maxValue <= 0) return
    Box(
        modifier = modifier
            .align(Alignment.TopEnd)
            .fillMaxHeight()
            .padding(top = topInset, bottom = bottomInset)
            .width(VERTICAL_SCROLLBAR_TRACK_WIDTH)
            .scrollbar(state, Orientation.Vertical),
    )
}

@Composable
fun BoxScope.InsetVerticalScrollbar(
    state: LazyListState,
    topInset: Dp,
    modifier: Modifier = Modifier,
    bottomInset: Dp = 0.dp,
) {
    if (!state.canScrollForward && !state.canScrollBackward) return
    Box(
        modifier = modifier
            .align(Alignment.TopEnd)
            .fillMaxHeight()
            .padding(top = topInset, bottom = bottomInset)
            .width(VERTICAL_SCROLLBAR_TRACK_WIDTH)
            .scrollbar(state),
    )
}

@Suppress("unused")
@Preview
@Composable
private fun FluentCommonWidgetsPreview() {
    LocalLoadPreviewSurface {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text("Tooltip anchor", style = FluentTheme.typography.body)
                InfoTipIcon(text = "Sample Fluent tooltip hint")
            }
            FluentDivider()
        }
    }
}
