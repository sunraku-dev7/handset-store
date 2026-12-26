package app.handset.store.ui.components

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AlertDialogDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.window.DialogProperties
import app.handset.store.data.model.AppThemeStyle
import app.handset.store.ui.components.glass.glassRim
import app.handset.store.ui.theme.HandsetColors
import app.handset.store.ui.theme.LocalAppThemeStyle

/** The stock Material 3 dialog, or the same content on a rimmed glass pane in Liquid Glass. */
@Composable
fun HandsetAlertDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    dismissButton: (@Composable () -> Unit)? = null,
    icon: (@Composable () -> Unit)? = null,
    title: (@Composable () -> Unit)? = null,
    text: (@Composable () -> Unit)? = null,
    containerColor: Color = HandsetColors.BgSurface,
    shape: Shape = MaterialTheme.shapes.extraLarge,
    properties: DialogProperties = DialogProperties(),
) {
    val material = LocalAppThemeStyle.current == AppThemeStyle.MATERIAL
    AlertDialog(
        onDismissRequest = onDismissRequest,
        confirmButton = confirmButton,
        modifier = if (material) modifier else modifier.glassRim(shape),
        dismissButton = dismissButton,
        icon = icon,
        title = title,
        text = text,
        containerColor = if (material) AlertDialogDefaults.containerColor else containerColor,
        shape = if (material) AlertDialogDefaults.shape else shape,
        properties = properties,
    )
}
