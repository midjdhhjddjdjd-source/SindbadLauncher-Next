package com.sindbad.launcher.next.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.sindbad.launcher.next.R
import com.sindbad.launcher.next.data.AccountRefusal
import com.sindbad.launcher.next.ui.theme.SindbadDimens

/**
 * The two cards for an account that cannot launch, and nothing else.
 *
 * They are written as a pair because they are the same moment seen twice: in one
 * the refresh was refused and signing in again fixes it, in the other the network
 * failed and signing in would fix nothing. A card that offers an action that
 * cannot work is worse than one that offers none, so the action comes from the
 * card rather than from a shared button.
 *
 * The words live in the string files under `launch_account_*`, one key set per
 * card, so the copy can change without touching this file.
 */
@Composable
fun AccountRefusalCard(
    card: AccountRefusal,
    onAction: () -> Unit,
) {
    val title = when (card) {
        AccountRefusal.SessionExpired -> R.string.launch_account_expired_title
        AccountRefusal.Unreachable -> R.string.launch_account_unreachable_title
    }
    val body = when (card) {
        AccountRefusal.SessionExpired -> R.string.launch_account_expired_body
        AccountRefusal.Unreachable -> R.string.launch_account_unreachable_body
    }
    val action = when (card) {
        AccountRefusal.SessionExpired -> R.string.launch_account_expired_action
        AccountRefusal.Unreachable -> R.string.launch_account_unreachable_action
    }
    val note = when (card) {
        AccountRefusal.SessionExpired -> R.string.launch_account_expired_note
        AccountRefusal.Unreachable -> R.string.launch_account_unreachable_note
    }
    Panel {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = stringResource(title),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.error,
            )
            Text(
                text = stringResource(body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Button(
                onClick = onAction,
                modifier = Modifier.heightIn(min = SindbadDimens.TouchTarget),
            ) {
                Text(
                    text = stringResource(action),
                    style = MaterialTheme.typography.labelLarge,
                )
            }
            Text(
                text = stringResource(note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
