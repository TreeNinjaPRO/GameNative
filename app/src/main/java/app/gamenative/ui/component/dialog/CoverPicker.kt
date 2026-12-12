package app.gamenative.ui.component.dialog

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import android.util.AtomicFile
import android.webkit.MimeTypeMap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.OpenMultipleDocuments
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Collections
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.gamenative.R
import app.gamenative.ui.component.NoExtractOutlinedTextField
import app.gamenative.ui.util.SnackbarManager
import com.alorma.compose.settings.ui.SettingsGroup
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

// Copy the Uri while Android still grants access. Never replace a cover with a partial write.
private fun copyInto(context: Context, uri: Uri, folder: File, name: String): File? {
    if (!folder.isDirectory) return null
    if (name != "cover" && name != "coverh" && name != "coverv") return null
    val type = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, type) }
    val ext = MimeTypeMap.getSingleton().getExtensionFromMimeType(type.outMimeType)
    if (ext != "png" && ext != "jpg" && ext != "jpeg" && ext != "webp") return null
    val target = File(folder, "$name.$ext")
    if (target.canonicalFile != File(folder.canonicalFile, target.name)) return null
    val input = context.contentResolver.openInputStream(uri) ?: return null
    val file = AtomicFile(target)
    input.use { source ->
        val output = file.startWrite()
        try {
            source.copyTo(output)
            file.finishWrite(output)
        } catch (error: Exception) {
            file.failWrite(output)
            throw error
        }
    }
    return target
}

@Composable
internal fun CoverPicker(folder: File, name: String, onNameChange: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var isDropdownExpanded by remember { mutableStateOf(false) }
    var visible by remember { mutableStateOf(false) }

    val pickCover = rememberLauncherForActivityResult(PickVisualMedia()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val saved = withContext(Dispatchers.IO) {
                try {
                    copyInto(context, uri, folder, "cover")
                } catch (_: java.io.IOException) {
                    null
                } catch (_: SecurityException) {
                    null
                }
            }
            if (saved == null) SnackbarManager.show(context.getString(R.string.container_image_import_error))
        }
    }
    val pickImages = rememberLauncherForActivityResult(OpenMultipleDocuments()) { uris: List<Uri> ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        scope.launch {
            val saved = withContext(Dispatchers.IO) {
                uris.map { uri ->
                    try {
                        val type = context.contentResolver.query(
                            uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null,
                        )?.use { if (it.moveToFirst()) it.getString(0) else null }
                        if (type == null) null else copyInto(context, uri, folder, type.substringBeforeLast('.').lowercase())
                    } catch (_: java.io.IOException) {
                        null
                    } catch (_: SecurityException) {
                        null
                    } catch (_: IllegalArgumentException) {
                        null
                    }
                }
            }
            if (saved.any { it == null }) SnackbarManager.show(context.getString(R.string.container_image_import_error))
        }
    }

    SettingsGroup {
        Text(
            text = stringResource(R.string.container_overview),
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        )
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box {
                OutlinedButton(
                    onClick = { isDropdownExpanded = true },
                    modifier = Modifier.size(56.dp),
                    shape = RectangleShape,
                    contentPadding = PaddingValues(0.dp),
                ) {
                    Icon(Icons.Default.Collections, contentDescription = stringResource(R.string.container_cover))
                }
                DropdownMenu(expanded = isDropdownExpanded, onDismissRequest = { isDropdownExpanded = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.container_option_cover)) },
                        leadingIcon = { Icon(Icons.Default.Collections, contentDescription = null) },
                        onClick = {
                            isDropdownExpanded = false
                            pickCover.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly))
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.container_option_images)) },
                        leadingIcon = { Icon(Icons.Default.Folder, contentDescription = null) },
                        onClick = {
                            isDropdownExpanded = false
                            pickImages.launch(arrayOf("image/png", "image/jpeg", "image/webp"))
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.container_option_image_types)) },
                        leadingIcon = { Icon(Icons.Default.Info, contentDescription = null) },
                        onClick = {
                            isDropdownExpanded = false
                            visible = true
                        },
                    )
                }
            }
            NoExtractOutlinedTextField(
                modifier = Modifier.weight(1f),
                value = name,
                onValueChange = onNameChange,
                placeholder = { Text(folder.name) },
                label = { Text(stringResource(R.string.container_name)) },
                singleLine = true,
            )
        }
    }

    MessageDialog(
        visible = visible,
        title = stringResource(R.string.container_option_image_types),
        message = stringResource(R.string.container_dialog_image),
        confirmBtnText = stringResource(R.string.ok),
        onDismissRequest = { visible = false },
        onConfirmClick = { visible = false },
    )
}
