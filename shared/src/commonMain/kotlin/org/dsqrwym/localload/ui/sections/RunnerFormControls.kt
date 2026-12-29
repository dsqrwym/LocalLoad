package org.dsqrwym.localload.ui.sections

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import io.github.composefluent.FluentTheme
import io.github.composefluent.component.Switcher
import io.github.composefluent.component.Text
import io.github.composefluent.component.TextField
import io.github.composefluent.surface.Card
import org.dsqrwym.localload.shared.resources.Res
import org.dsqrwym.localload.shared.resources.hint_option_unsupported
import org.dsqrwym.localload.ui.components.InfoTipIcon
import org.dsqrwym.localload.ui.components.displayText
import org.dsqrwym.localload.ui.preview.LocalLoadPreviewSurface
import org.dsqrwym.localload.viewmodel.FormFieldError
import org.jetbrains.compose.resources.stringResource

internal const val MS_PER_SECOND_FLOAT = 1_000f

@Composable
internal fun ClampedNumberField(
    value: String,
    onValueChange: (String) -> Unit,
    onNormalize: () -> Unit,
    label: String,
    tooltip: String?,
    enabled: Boolean,
    modifier: Modifier = Modifier,
) {
    var hadFocus by remember { mutableStateOf(false) }
    TextField(
        value = value,
        onValueChange = onValueChange,
        enabled = enabled,
        singleLine = true,
        header = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(label)
                if (tooltip != null) {
                    InfoTipIcon(text = tooltip)
                }
            }
        },
        modifier = modifier.onFocusChanged { focusState ->
            if (hadFocus && !focusState.isFocused) {
                onNormalize()
            }
            hadFocus = focusState.isFocused
        },
    )
}

@Composable
internal fun KpiTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    tooltip: String? = null,
) {
    Card(modifier = modifier) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = label,
                    style = FluentTheme.typography.caption,
                    color = FluentTheme.colors.text.text.secondary,
                )
                if (tooltip != null) {
                    InfoTipIcon(text = tooltip)
                }
            }
            Text(
                text = value,
                style = FluentTheme.typography.bodyLarge,
                color = FluentTheme.colors.text.text.primary,
            )
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    style = FluentTheme.typography.caption,
                    color = FluentTheme.colors.text.text.tertiary,
                )
            }
        }
    }
}

@Composable
internal fun CapabilitySwitcher(
    checked: Boolean,
    text: String,
    tooltip: String,
    supported: Boolean,
    enabled: Boolean,
    onChange: (Boolean) -> Unit,
) {
    Column {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Switcher(
                checked = supported && checked,
                onCheckStateChange = onChange,
                text = text,
                enabled = enabled && supported,
            )
            InfoTipIcon(text = tooltip)
        }
        if (!supported) {
            UnsupportedHint()
        }
    }
}

@Composable
internal fun UnsupportedHint() {
    Text(
        text = stringResource(Res.string.hint_option_unsupported),
        style = FluentTheme.typography.caption,
        color = FluentTheme.colors.text.text.tertiary,
    )
}

@Composable
internal fun FieldErrorLine(error: FormFieldError?) {
    if (error == null) return
    Text(
        text = error.displayText(),
        style = FluentTheme.typography.caption,
        color = FluentTheme.colors.system.critical,
    )
}

@Suppress("unused")
@Preview
@Composable
private fun RunnerFormControlsPreview() {
    LocalLoadPreviewSurface {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                KpiTile(label = "RPS", value = "12,840", modifier = Modifier.weight(1f))
                KpiTile(label = "P99", value = "8.20 ms", subtitle = "TTLB", modifier = Modifier.weight(1f))
            }
            ClampedNumberField(
                value = "32",
                onValueChange = {},
                onNormalize = {},
                label = "Concurrency",
                tooltip = "Number of concurrent connections.",
                enabled = true,
            )
            CapabilitySwitcher(
                checked = true,
                text = "Keep-Alive",
                tooltip = "Reuse persistent TCP connections.",
                supported = true,
                enabled = true,
                onChange = {},
            )
        }
    }
}
