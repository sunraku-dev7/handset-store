package app.handset.store.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.autofill.contentType
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import app.handset.store.ui.components.IosGroupedCard
import app.handset.store.ui.theme.HandsetDimens
import app.handset.store.ui.theme.HandsetType

@Composable
fun FormField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    password: Boolean = false,
    lines: Int = 1,
    /** Tells a password manager what belongs here. */
    fills: ContentType? = null,
    trailing: @Composable (() -> Unit)? = null,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        singleLine = lines == 1,
        minLines = lines,
        textStyle = HandsetType.Body,
        visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = if (password) KeyboardOptions(keyboardType = KeyboardType.Password) else KeyboardOptions.Default,
        trailingIcon = trailing,
        modifier = Modifier.fillMaxWidth().then(if (fills != null) Modifier.contentType(fills) else Modifier),
    )
}

/** A grouped card with the screen's side margin and inner padding. */
@Composable
fun PaddedCard(content: @Composable () -> Unit) {
    IosGroupedCard(modifier = Modifier.padding(horizontal = HandsetDimens.ScreenPad, vertical = 5.dp)) {
        Column(Modifier.padding(16.dp)) { content() }
    }
}
