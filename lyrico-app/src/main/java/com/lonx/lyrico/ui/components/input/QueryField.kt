package com.lonx.lyrico.ui.components.input

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.lonx.lyrico.ui.components.StudioColors
import com.lonx.lyrico.ui.components.icons.LucideIcons

@Composable
internal fun QueryField(value: String, initial: String?, label: String, action: ImeAction, onAction: () -> Unit, change: (String) -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = if (focused) MaterialTheme.colorScheme.primary else StudioColors.ink.copy(alpha = .66f),
            style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(end = 12.dp))
        var edit by remember { mutableStateOf(androidx.compose.ui.text.input.TextFieldValue(value)) }
        val current = if (edit.text == value) edit else androidx.compose.ui.text.input.TextFieldValue(value)
        BasicTextField(current, {
            edit = it
            if (it.text != value) change(it.text)
        }, Modifier.weight(1f).onFocusChanged { focused = it.isFocused }
            .semantics { contentDescription = label }.padding(vertical = 10.dp),
            maxLines = 3, textStyle = MaterialTheme.typography.bodyLarge.copy(color = StudioColors.ink),
            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
            keyboardOptions = KeyboardOptions(imeAction = action),
            keyboardActions = KeyboardActions(onNext = { onAction() }, onSearch = { onAction() }))
        if (initial != null && value != initial) TextButton({ change(initial) }) { Text("恢复") }
        if (focused && value.isNotEmpty()) IconButton(onClick = { change("") }) {
            Icon(LucideIcons.Close, "清空$label", Modifier.size(16.dp))
        }
    }
}
