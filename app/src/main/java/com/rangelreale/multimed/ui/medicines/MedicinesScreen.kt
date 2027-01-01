package com.rangelreale.multimed.ui.medicines

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FloatingActionButton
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.rangelreale.multimed.R
import com.rangelreale.multimed.data.Medicine
import com.rangelreale.multimed.data.MedicineWithRules
import com.rangelreale.multimed.data.usualDose
import com.rangelreale.multimed.ui.ColorDot
import com.rangelreale.multimed.ui.format
import com.rangelreale.multimed.ui.rememberClockFormatter

@Composable
fun MedicinesScreen(
    medicines: List<MedicineWithRules>?,
    onAdd: () -> Unit,
    onEdit: (Medicine) -> Unit,
    onSetActive: (Medicine, Boolean) -> Unit,
    onDelete: (Medicine) -> Unit,
    modifier: Modifier = Modifier,
) {
    var deleting by remember { mutableStateOf<Medicine?>(null) }
    Box(modifier.fillMaxSize()) {
        when {
            medicines == null -> Unit
            medicines.isEmpty() -> Text(
                stringResource(R.string.medicines_empty),
                modifier = Modifier.align(Alignment.Center).padding(32.dp),
            )
            else -> LazyColumn(
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 88.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(medicines, key = { it.medicine.id }) { item ->
                    MedicineCard(item, onEdit, onSetActive, onDelete = { deleting = it })
                }
            }
        }
        FloatingActionButton(onClick = onAdd, modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp)) {
            Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.add_medicine))
        }
    }
    deleting?.let { medicine ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(stringResource(R.string.delete_medicine_title, medicine.name)) },
            text = { Text(stringResource(R.string.delete_medicine_text)) },
            confirmButton = {
                TextButton(onClick = {
                    onDelete(medicine)
                    deleting = null
                }) { Text(stringResource(R.string.delete)) }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun MedicineCard(
    item: MedicineWithRules,
    onEdit: (Medicine) -> Unit,
    onSetActive: (Medicine, Boolean) -> Unit,
    onDelete: (Medicine) -> Unit,
) {
    val medicine = item.medicine
    val context = LocalContext.current
    val clock = rememberClockFormatter()
    Card(Modifier.fillMaxWidth().clickable { onEdit(medicine) }) {
        Row(Modifier.padding(start = 16.dp, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(
                Modifier.weight(1f).alpha(if (medicine.active) 1f else 0.6f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ColorDot(medicine.color)
                    Text(medicine.name, style = MaterialTheme.typography.titleMedium)
                    medicine.usualDose?.let {
                        Text(it.format(context.resources), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Text(
                    RuleSummary.describeAll(item.rules, context.resources, clock, medicine.followsDose),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (!medicine.active) {
                    Text(stringResource(R.string.inactive), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.error)
                }
            }
            MedicineMenu(medicine, onEdit, onSetActive, onDelete)
        }
    }
}

@Composable
private fun MedicineMenu(
    medicine: Medicine,
    onEdit: (Medicine) -> Unit,
    onSetActive: (Medicine, Boolean) -> Unit,
    onDelete: (Medicine) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) {
            Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.more_options))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(text = { Text(stringResource(R.string.edit)) }, onClick = {
                open = false
                onEdit(medicine)
            })
            DropdownMenuItem(
                text = { Text(stringResource(if (medicine.active) R.string.deactivate else R.string.reactivate)) },
                onClick = {
                    open = false
                    onSetActive(medicine, !medicine.active)
                },
            )
            DropdownMenuItem(text = { Text(stringResource(R.string.delete)) }, onClick = {
                open = false
                onDelete(medicine)
            })
        }
    }
}
