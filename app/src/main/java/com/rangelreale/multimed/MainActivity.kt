package com.rangelreale.multimed

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.rangelreale.multimed.ui.home.HomeScreen
import com.rangelreale.multimed.ui.medicines.MedicineEditorScreen
import com.rangelreale.multimed.ui.medicines.MedicinesScreen
import com.rangelreale.multimed.ui.medicines.MedicinesViewModel
import com.rangelreale.multimed.ui.theme.MultimedTheme

enum class Tab(val label: Int, val icon: ImageVector) {
    Home(R.string.tab_home, Icons.Filled.Home),
    @Suppress("DEPRECATION")
    Medicines(R.string.tab_medicines, Icons.Filled.List),
    History(R.string.tab_history, Icons.Filled.DateRange),
    Settings(R.string.tab_settings, Icons.Filled.Settings),
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { MultimedTheme { MainScreen() } }
    }
}

@Composable
fun MainScreen(medicinesViewModel: MedicinesViewModel = viewModel()) {
    var tab by rememberSaveable { mutableStateOf(Tab.Home) }
    val editor by medicinesViewModel.editor.collectAsStateWithLifecycle()

    // The medicine editor covers the whole screen, tabs included.
    editor?.let { state ->
        MedicineEditorScreen(
            state = state,
            onChange = medicinesViewModel::updateDraft,
            onSave = medicinesViewModel::save,
            onClose = medicinesViewModel::closeEditor,
        )
        return
    }

    Scaffold(
        bottomBar = {
            NavigationBar {
                Tab.entries.forEach { t ->
                    NavigationBarItem(
                        selected = t == tab,
                        onClick = { tab = t },
                        icon = { Icon(t.icon, contentDescription = null) },
                        label = { Text(stringResource(t.label)) },
                    )
                }
            }
        },
    ) { padding ->
        val modifier = Modifier.fillMaxSize().padding(padding)
        when (tab) {
            Tab.Home -> HomeScreen(onOpenMedicines = { tab = Tab.Medicines }, modifier = modifier)
            Tab.Medicines -> {
                val medicines by medicinesViewModel.medicines.collectAsStateWithLifecycle()
                MedicinesScreen(
                    medicines = medicines,
                    onAdd = medicinesViewModel::add,
                    onEdit = { medicinesViewModel.edit(it.id) },
                    onSetActive = { m, active -> medicinesViewModel.setActive(m, active) },
                    onDelete = { medicinesViewModel.delete(it) },
                    modifier = modifier,
                )
            }
            Tab.History, Tab.Settings -> Box(modifier, contentAlignment = Alignment.Center) {
                Text(stringResource(R.string.coming_soon))
            }
        }
    }
}
