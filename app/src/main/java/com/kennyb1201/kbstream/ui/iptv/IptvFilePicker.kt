package com.kennyb1201.kbstream.ui.iptv

import android.content.ActivityNotFoundException
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.kennyb1201.kbstream.R
import com.kennyb1201.kbstream.data.iptv.IptvLocalImportRules
import com.kennyb1201.kbstream.data.iptv.IptvSetupRules
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal sealed interface PickedIptvFile {
    data class Ok(val name: String, val bytes: ByteArray) : PickedIptvFile
    data class Failed(val error: IptvLocalImportRules.FileImportError) : PickedIptvFile
}

private fun readPickedIptvFile(context: Context, uri: Uri): PickedIptvFile {
    val input = try {
        context.contentResolver.openInputStream(uri)
    } catch (_: Throwable) {
        null
    } ?: return PickedIptvFile.Failed(IptvLocalImportRules.FileImportError.UNREADABLE)
    val output = ByteArrayOutputStream()
    try {
        input.use { stream ->
            val buffer = ByteArray(64 * 1024)
            var total = 0L
            while (true) {
                val read = stream.read(buffer)
                if (read < 0) break
                total += read
                if (total > IptvLocalImportRules.MAX_IMPORT_BYTES) {
                    return PickedIptvFile.Failed(IptvLocalImportRules.FileImportError.TOO_LARGE)
                }
                output.write(buffer, 0, read)
            }
        }
    } catch (_: Throwable) {
        return PickedIptvFile.Failed(IptvLocalImportRules.FileImportError.UNREADABLE)
    }
    val name = runCatching {
        context.contentResolver.query(
            uri,
            arrayOf(OpenableColumns.DISPLAY_NAME),
            null,
            null,
            null
        )?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    }.getOrNull()?.takeIf { it.isNotBlank() }
        ?: uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
        ?: "file"
    return PickedIptvFile.Ok(name, output.toByteArray())
}

/**
 * Batch G4: one picker for TV and phone. SAF first, GET_CONTENT fallback, and
 * the no-picker message when neither resolves. Reading is bounded and off the
 * main thread.
 */
@Composable
internal fun rememberIptvFileImporter(
    onPicked: (String, ByteArray) -> Unit,
    onError: (IptvLocalImportRules.FileImportError) -> Unit
): () -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val pickedState = rememberUpdatedState(onPicked)
    val errorState = rememberUpdatedState(onError)

    fun handle(uri: Uri?) {
        if (uri == null) return
        scope.launch {
            val result = withContext(Dispatchers.IO) { readPickedIptvFile(context, uri) }
            when (result) {
                is PickedIptvFile.Ok -> pickedState.value(result.name, result.bytes)
                is PickedIptvFile.Failed -> errorState.value(result.error)
            }
        }
    }

    val openDocument = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri -> handle(uri) }
    val getContent = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri -> handle(uri) }

    return remember(openDocument, getContent) {
        {
            try {
                openDocument.launch(arrayOf("*/*"))
            } catch (_: ActivityNotFoundException) {
                try {
                    getContent.launch("*/*")
                } catch (_: ActivityNotFoundException) {
                    errorState.value(IptvLocalImportRules.FileImportError.NO_PICKER)
                }
            }
        }
    }
}

@Composable
internal fun localFileImportErrorText(
    error: IptvLocalImportRules.FileImportError?
): String? = when (error) {
    null -> null
    IptvLocalImportRules.FileImportError.UNREADABLE ->
        stringResource(R.string.guide_file_import_unreadable)
    IptvLocalImportRules.FileImportError.INVALID ->
        stringResource(R.string.guide_file_import_invalid)
    IptvLocalImportRules.FileImportError.TOO_LARGE ->
        stringResource(R.string.guide_file_import_too_large)
    IptvLocalImportRules.FileImportError.NO_CHANNELS ->
        stringResource(R.string.guide_file_import_no_channels)
    IptvLocalImportRules.FileImportError.SOURCE_LIMIT ->
        stringResource(
            R.string.guide_setup_error_source_limit,
            IptvSetupRules.MAX_SOURCES
        )
    IptvLocalImportRules.FileImportError.DUPLICATE ->
        stringResource(R.string.guide_setup_error_duplicate_source)
    IptvLocalImportRules.FileImportError.NO_PICKER ->
        stringResource(R.string.guide_file_import_no_picker)
}
