package com.sindbad.launcher.next.ui.runtimes

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.sindbad.launcher.next.R
import com.sindbad.launcher.next.core.CoreJson
import com.sindbad.launcher.next.core.RuntimeRow
import com.sindbad.launcher.next.core.RustCore
import com.sindbad.launcher.next.ui.components.EmptyState
import com.sindbad.launcher.next.ui.components.InfoRow
import com.sindbad.launcher.next.ui.components.Panel
import com.sindbad.launcher.next.ui.components.ScreenHeader
import com.sindbad.launcher.next.ui.components.ltrNumber
import com.sindbad.launcher.next.ui.theme.SindbadDimens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * What Rust's discovery finds under the runtimes root.
 *
 * The list is the truth, not a remembered setting: a directory without a
 * `runtime.json` is not installed, so a half-finished unpack never appears here.
 */
@Composable
fun RuntimesScreen(runtimesRoot: String, onBack: () -> Unit) {
    var runtimes by remember { mutableStateOf<List<RuntimeRow>?>(null) }

    LaunchedEffect(runtimesRoot) {
        runtimes = withContext(Dispatchers.IO) {
            runCatching { CoreJson.parseRuntimes(RustCore.nativeRuntimeList(runtimesRoot)) }
                .getOrDefault(emptyList())
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        ScreenHeader(title = stringResource(R.string.runtimes_title), onBack = onBack)
        val list = runtimes
        when {
            list == null -> Text(
                text = stringResource(R.string.loading),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(SindbadDimens.ScreenPadding),
            )

            list.isEmpty() -> EmptyState(
                title = stringResource(R.string.runtimes_empty_title),
                body = stringResource(R.string.runtimes_empty_body),
                actionText = null,
                onAction = null,
            )

            else -> LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(SindbadDimens.Gap),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(
                    start = SindbadDimens.ScreenPadding,
                    end = SindbadDimens.ScreenPadding,
                    top = 4.dp,
                    bottom = SindbadDimens.SectionGap,
                ),
            ) {
                items(list, key = { it.id }) { runtime ->
                    Panel(modifier = Modifier.fillMaxWidth()) {
                        InfoRow(
                            label = stringResource(R.string.plan_runtime),
                            value = ltrNumber(runtime.id),
                        )
                        InfoRow(
                            label = stringResource(R.string.plan_java_home),
                            value = runtime.javaHome,
                        )
                    }
                }
            }
        }
    }
}
