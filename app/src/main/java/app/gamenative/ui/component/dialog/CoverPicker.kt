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
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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

// Named images keep their slot. Without a named default cover, use the first usable extra image.
internal fun <T> importCoverImages(images: List<Pair<String?, T>>, save: (T, String) -> Boolean): Boolean {
    val (named, other) = images.partition { (name, _) ->
        name == "cover" || name == "coverh" || name == "coverv"
    }
    val namedSaved = named.map { (name, image) -> save(image, checkNotNull(name)) }.all { it }
    val fallbackSaved = named.any { (name, _) -> name == "cover" } || other.isEmpty() ||
        other.any { (_, image) -> save(image, "cover") }
    return namedSaved && fallbackSaved
}


@OptIn(ExperimentalMaterial3Api::class)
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
                val images = uris.map { uri ->
                    val name = runCatching {
                        context.contentResolver.query(
                            uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null,
                        )?.use { if (it.moveToFirst()) it.getString(0) else null }
                    }.getOrNull()
                    name?.substringBeforeLast('.')?.lowercase() to uri
                }
                importCoverImages(images) { uri, slot ->
                    try {
                        copyInto(context, uri, folder, slot) != null
                    } catch (_: java.io.IOException) {
                        false
                    } catch (_: SecurityException) {
                        false
                    } catch (_: IllegalArgumentException) {
                        false
                    }
                }
            }
            if (!saved) SnackbarManager.show(context.getString(R.string.container_image_import_error))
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
            // The field reserves extra space above its outline for the floating label.
            verticalAlignment = Alignment.Bottom,
        ) {
            Box {
                OutlinedButton(
                    onClick = { isDropdownExpanded = true },
                    modifier = Modifier.size(OutlinedTextFieldDefaults.MinHeight),
                    shape = OutlinedTextFieldDefaults.shape,
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = TopAppBarDefaults.topAppBarColors().actionIconContentColor,
                    ),
                    border = BorderStroke(
                        OutlinedTextFieldDefaults.UnfocusedBorderThickness,
                        OutlinedTextFieldDefaults.colors().unfocusedIndicatorColor,
                    ),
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
