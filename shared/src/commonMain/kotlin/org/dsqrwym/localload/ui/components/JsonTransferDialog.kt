package org.dsqrwym.localload.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import io.github.composefluent.FluentTheme
import io.github.composefluent.component.ContentDialog
import io.github.composefluent.component.ContentDialogButton
import io.github.composefluent.component.Text
import io.github.composefluent.component.TextField
import org.dsqrwym.localload.shared.resources.Res
import org.dsqrwym.localload.shared.resources.action_cancel
import org.dsqrwym.localload.shared.resources.action_close
import org.dsqrwym.localload.shared.resources.action_copy
import org.dsqrwym.localload.shared.resources.action_import_json
import org.dsqrwym.localload.shared.resources.dialog_export_title
import org.dsqrwym.localload.shared.resources.dialog_import_hint
import org.dsqrwym.localload.shared.resources.dialog_import_title
import org.dsqrwym.localload.ui.preview.LocalLoadPreviewSurface
import org.dsqrwym.localload.viewmodel.TransferDialogState
import org.jetbrains.compose.resources.stringResource

@Composable
fun JsonTransferDialog(
    state: TransferDialogState?,
    onUpdateImportText: (String) -> Unit,
    onConfirmImport: (String) -> Unit,
    onCopyContent: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    when (state) {
        null -> Unit
        is TransferDialogState.ExportContent -> {
            ContentDialog(
                title = "${stringResource(Res.string.dialog_export_title)} - ${state.title}",
                visible = true,
                content = {
                    Column(Modifier.fillMaxWidth()) {
                        TextField(
                            value = state.content,
                            onValueChange = {},
                            readOnly = true,
                            singleLine = false,
                            maxLines = 12,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(260.dp),
                        )
                    }
                },
                primaryButtonText = stringResource(Res.string.action_copy),
                closeButtonText = stringResource(Res.string.action_close),
                onButtonClick = { btn ->
                    if (btn == ContentDialogButton.Primary) {
                        onCopyContent(state.content)
                    } else {
                        onDismiss()
                    }
                },
            )
        }
        is TransferDialogState.ImportJson -> {
            ContentDialog(
                title = stringResource(Res.string.dialog_import_title),
                visible = true,
                content = {
                    Column(Modifier.fillMaxWidth()) {
                        Text(
                            text = stringResource(Res.string.dialog_import_hint),
                            style = FluentTheme.typography.caption,
                            color = FluentTheme.colors.text.text.secondary,
                        )
                        Spacer(Modifier.height(8.dp))
                        TextField(
                            value = state.text,
                            onValueChange = onUpdateImportText,
                            singleLine = false,
                            maxLines = 12,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(240.dp),
                        )
                    }
                },
                primaryButtonText = stringResource(Res.string.action_import_json),
                closeButtonText = stringResource(Res.string.action_cancel),
                onButtonClick = { btn ->
                    if (btn == ContentDialogButton.Primary) {
                        onConfirmImport(state.text)
                    } else {
                        onDismiss()
                    }
                },
            )
        }
    }
}

@Suppress("unused")
@Preview
@Composable
private fun JsonTransferDialogPreview() {
    LocalLoadPreviewSurface {
        Box(modifier = Modifier.size(640.dp, 420.dp)) {
            JsonTransferDialog(
                state = TransferDialogState.ImportJson(text = "{\n    \"entries\": []\n}"),
                onUpdateImportText = {},
                onConfirmImport = {},
                onCopyContent = {},
                onDismiss = {},
            )
        }
    }
}
