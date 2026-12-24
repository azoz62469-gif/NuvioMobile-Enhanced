package com.nuvio.app.features.player

import androidx.compose.runtime.Composable
import com.nuvio.app.core.ui.DialogButton
import com.nuvio.app.core.ui.DialogButtonStyle
import com.nuvio.app.core.ui.DialogButtons
import com.nuvio.app.core.ui.DialogSurface
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.action_cancel
import nuvio.composeapp.generated.resources.action_delete
import nuvio.composeapp.generated.resources.player_ended_download_delete_and_next
import nuvio.composeapp.generated.resources.player_ended_download_message
import nuvio.composeapp.generated.resources.player_ended_download_title
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun PlayerEndedDownloadDialog(
    canPlayNext: Boolean,
    onDeleteAndPlayNext: () -> Unit,
    onDeleteOnly: () -> Unit,
    onDismiss: () -> Unit,
) {
    DialogSurface(
        onDismissRequest = onDismiss,
        title = stringResource(Res.string.player_ended_download_title),
        message = stringResource(Res.string.player_ended_download_message),
    ) {
        DialogButtons {
            DialogButton(
                text = stringResource(Res.string.action_cancel),
                onClick = onDismiss,
            )
            DialogButton(
                text = stringResource(Res.string.action_delete),
                onClick = onDeleteOnly,
                style = DialogButtonStyle.Destructive,
            )
            if (canPlayNext) {
                DialogButton(
                    text = stringResource(Res.string.player_ended_download_delete_and_next),
                    onClick = onDeleteAndPlayNext,
                    style = DialogButtonStyle.Primary,
                )
            }
        }
    }
}
