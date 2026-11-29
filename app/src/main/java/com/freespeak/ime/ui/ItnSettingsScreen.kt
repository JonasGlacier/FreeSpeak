package com.freespeak.ime.ui

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.freespeak.ime.R
import com.freespeak.ime.data.UserSettings
import com.freespeak.ime.ui.theme.NothingRed

@Composable
internal fun ItnSettingsScreen(settings: UserSettings, viewModel: MainViewModel, onBack: () -> Unit) {
    val state by viewModel.itnPacks.collectAsStateWithLifecycle()
    var pendingDelete by rememberSaveable { mutableStateOf<String?>(null) }
    val installed = state.packs.filter { it.isBundled || it.language in state.installed }
    val available = state.packs.filterNot { it.isBundled || it.language in state.installed }
        .sortedBy { it.language !in settings.preferredLanguages }

    SubPageScaffold(stringResource(R.string.itn_title), onBack) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(bottom = 24.dp)) {
            item(key = "settings") {
                RowGroup(rows = listOf {
                    SwitchRow(stringResource(R.string.itn_enable), settings.itnEnabled, onChange = viewModel::setItnEnabled)
                })
                Text(
                    stringResource(R.string.itn_description),
                    Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            listOf(R.string.hub_installed to installed, R.string.itn_packs to available).forEach { (title, packs) ->
                if (packs.isNotEmpty()) item(key = title) { SectionLabel(stringResource(title)) }
                items(packs, key = { it.language }) { pack ->
                    val language = pack.language
                    val installedBytes = state.installed[language]
                    val isDownloading = state.activeLanguage == language
                    val isQueued = language in state.queuedLanguages
                    ItnPackRow(
                        title = nativeLanguageName(language),
                        bytes = installedBytes ?: pack.diskBytes,
                        isBundled = pack.isBundled,
                        installed = pack.isBundled || installedBytes != null,
                        isDownloading = isDownloading,
                        isQueued = isQueued,
                        downloadedBytes = state.downloadedBytes.takeIf { isDownloading },
                        error = state.errors[language],
                        onDownload = { viewModel.downloadItnPack(language) },
                        onCancel = { viewModel.cancelItnDownload(language) },
                        onDelete = { pendingDelete = language },
                    )
                    HairlineDivider(Modifier.padding(horizontal = 20.dp))
                }
            }
        }
    }

    pendingDelete?.let { language ->
        ConfirmDeleteDialog(
            name = nativeLanguageName(language),
            onDismiss = { pendingDelete = null },
            onConfirm = {
                pendingDelete = null
                viewModel.deleteItnPack(language)
            },
        )
    }
}

@Composable
private fun ItnPackRow(
    title: String,
    bytes: Long,
    isBundled: Boolean,
    installed: Boolean,
    isDownloading: Boolean,
    isQueued: Boolean,
    downloadedBytes: Long?,
    error: String?,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
    onDelete: () -> Unit,
) {
    val readout = if (isBundled) {
        "${formatBytes(bytes)} · ${stringResource(R.string.itn_builtin)}"
    } else {
        formatBytes(bytes)
    }
    DownloadListRow(title = title, readout = readout, actions = {
        when {
            isBundled -> Unit
            isDownloading || isQueued -> IconAction(Icons.Outlined.Close, stringResource(R.string.action_cancel), onCancel)
            installed -> IconAction(
                Icons.Outlined.DeleteOutline,
                stringResource(R.string.action_delete),
                onDelete,
                tint = MaterialTheme.colorScheme.outline,
                iconSize = 20.dp,
            )
            error != null -> IconAction(Icons.Outlined.Refresh, stringResource(R.string.action_retry), onDownload, tint = NothingRed)
            else -> IconAction(Icons.Outlined.Download, stringResource(R.string.action_download), onDownload)
        }
    }) {
        val inset = Modifier.padding(end = 12.dp)
        when {
            isDownloading -> {
                Spacer(Modifier.height(10.dp))
                val cur = downloadedBytes ?: 0L
                ThinProgress((cur.toFloat() / bytes).coerceIn(0f, 1f), inset)
                Spacer(Modifier.height(6.dp))
                Readout("${formatBytes(cur)} / ${formatBytes(bytes)}", inset)
            }
            isQueued -> {
                Spacer(Modifier.height(10.dp))
                ThinProgress(null, inset)
            }
            error != null -> {
                Spacer(Modifier.height(4.dp))
                Readout(error, inset, color = NothingRed)
            }
        }
    }
}
