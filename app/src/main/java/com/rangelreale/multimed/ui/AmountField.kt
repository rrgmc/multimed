package com.rangelreale.multimed.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.rangelreale.multimed.R
import com.rangelreale.multimed.data.DoseInput

/**
 * An amount of medicine, entered as [input] says: for a dose type, one tap on a common quantity
 * (again to clear it) or a typed one, which says so when it cannot be used; else free text, with
 * [placeholder] as the example.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AmountField(label: String, text: String, input: DoseInput, placeholder: String, onChange: (String) -> Unit) {
    val unit = input.unit
    if (unit == null) {
        OutlinedTextField(
            value = text,
            onValueChange = onChange,
            label = { Text(label) },
            placeholder = { Text(placeholder) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        return
    }
    val quantity = input.quantity(text)
    val error = !input.accepts(text)
    val resources = LocalContext.current.resources
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        OutlinedTextField(
            value = text,
            onValueChange = onChange,
            label = { Text(label) },
            suffix = { Text(unit.label(resources, quantity ?: 2.0)) },
            isError = error,
            supportingText = if (error) ({ Text(stringResource(input.errorMessage())) }) else null,
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            modifier = Modifier.fillMaxWidth(),
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            input.choices().forEach { choice ->
                FilterChip(
                    selected = choice == quantity,
                    onClick = { onChange(if (choice == quantity) "" else input.write(choice)) },
                    label = { Text(input.write(choice)) },
                )
            }
        }
    }
}

/** Why a quantity is not accepted. */
private fun DoseInput.errorMessage(): Int =
    if (unit?.counted == true && !allowFractions) R.string.error_dose_quantity_whole else R.string.error_dose_quantity
