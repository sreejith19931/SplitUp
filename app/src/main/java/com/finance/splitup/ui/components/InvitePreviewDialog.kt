package com.finance.splitup.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.finance.splitup.R
import com.finance.splitup.data.InvitePreview

/**
 * What an invited person sees before asking to join: the group name, who
 * invited them and how many members there are. No amounts, no emails.
 */
@Composable
fun InvitePreviewDialog(
    preview: InvitePreview,
    onJoin: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.invite_preview_title, preview.groupName)) },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    stringResource(
                        R.string.invite_preview_body,
                        preview.ownerName.ifBlank { preview.groupName }
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    pluralStringResource(
                        R.plurals.invite_preview_members,
                        preview.memberCount,
                        preview.memberCount
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onJoin) {
                Text(stringResource(R.string.invite_preview_ask))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.invite_preview_cancel))
            }
        }
    )
}
