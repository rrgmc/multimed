package com.rangelreale.multimed

import android.Manifest
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ScrollState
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.rangelreale.multimed.i18n.AppLocales
import com.rangelreale.multimed.reminder.AlarmService
import com.rangelreale.multimed.ui.FitText
import com.rangelreale.multimed.ui.history.HistoryScreen
import com.rangelreale.multimed.ui.home.HomeScreen
import com.rangelreale.multimed.ui.medicines.MedicineEditorScreen
import com.rangelreale.multimed.ui.medicines.MedicinesScreen
import com.rangelreale.multimed.ui.medicines.MedicinesViewModel
import com.rangelreale.multimed.ui.settings.LicensesScreen
import com.rangelreale.multimed.ui.settings.SettingsScreen
import com.rangelreale.multimed.ui.settings.SettingsViewModel
import com.rangelreale.multimed.ui.settings.openNotificationSettings
import com.rangelreale.multimed.ui.settings.permissionStatus
import com.rangelreale.multimed.ui.theme.MultimedTheme
import kotlinx.coroutines.launch

enum class Tab(val label: Int, val icon: ImageVector) {
    Home(R.string.tab_home, Icons.Filled.Home),
    @Suppress("DEPRECATION")
    Medicines(R.string.tab_medicines, Icons.Filled.List),
    History(R.string.tab_history, Icons.Filled.DateRange),
    Settings(R.string.tab_settings, Icons.Filled.Settings),
}

class MainActivity : ComponentActivity() {
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLocales.wrap(newBase))
    }

    /**
     * A medicine to open the take flow for (the alarm's or the banner's Take, an overdue widget
     * row), until Home handles it. Kept across a recreation so it is never lost.
     */
    private var takeRequest by mutableStateOf<Long?>(null)
    private var silenceOnResume = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) {
            handleIntent(intent)
        } else {
            takeRequest = savedInstanceState.getLong(STATE_TAKE_REQUEST, 0L).takeIf { it > 0 }
        }
        // Restores the alarm if it was lost (e.g. after a force stop) and refreshes the warnings.
        lifecycleScope.launch { appContainer.controller.reschedule() }
        setContent {
            MultimedTheme {
                MainScreen(takeRequest = takeRequest, onTakeRequestHandled = { takeRequest = null })
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        takeRequest?.let { outState.putLong(STATE_TAKE_REQUEST, it) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        if (silenceOnResume) {
            silenceOnResume = false
            // The take flow is open: stop the sound. The dose stays due and the alarm rings again
            // after the repeat interval if nothing is logged.
            if (AlarmService.isRunning) {
                try {
                    startService(AlarmService.silenceIntent(this))
                } catch (e: IllegalStateException) {
                    Log.w(TAG, "Could not silence the alarm", e)
                }
            }
        }
    }

    private fun handleIntent(intent: Intent) {
        val id = intent.getLongExtra(EXTRA_TAKE_MEDICINE_ID, 0L).takeIf { it > 0 } ?: return
        takeRequest = id
        silenceOnResume = intent.getBooleanExtra(EXTRA_SILENCE_ALARM, true)
    }

    companion object {
        private const val TAG = "MainActivity"
        private const val EXTRA_TAKE_MEDICINE_ID = "take_medicine_id"
        private const val EXTRA_SILENCE_ALARM = "silence_alarm"
        private const val STATE_TAKE_REQUEST = "take_request"

        /**
         * Opens Home with the take flow for [medicineId]. From the alarm, [silenceAlarm] stops the
         * sound while the flow is open; the heads-up banner leaves a ringing alarm alone.
         */
        fun takeIntent(context: Context, medicineId: Long, silenceAlarm: Boolean = true): Intent =
            homeIntent(context)
                .putExtra(EXTRA_TAKE_MEDICINE_ID, medicineId)
                .putExtra(EXTRA_SILENCE_ALARM, silenceAlarm)

        /** Opens Home. */
        fun homeIntent(context: Context): Intent = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
    }
}

@Composable
fun MainScreen(
    takeRequest: Long? = null,
    onTakeRequestHandled: () -> Unit = {},
    medicinesViewModel: MedicinesViewModel = viewModel(),
) {
    val context = LocalContext.current
    var tab by rememberSaveable { mutableStateOf(Tab.Home) }
    var showingLicenses by rememberSaveable { mutableStateOf(false) }
    // Kept here so that Settings is where it was after the license list; another tab starts it at the top.
    val settingsScroll = rememberSaveable(tab, saver = ScrollState.Saver) { ScrollState(0) }
    val editor by medicinesViewModel.editor.collectAsStateWithLifecycle()
    val globalSettings by medicinesViewModel.settings.collectAsStateWithLifecycle()

    // Alarms need notifications: ask once on launch (Android stops asking after two refusals).
    var askedNotifications by rememberSaveable { mutableStateOf(false) }
    val askNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    val fixNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        // Refused for good (or the app's notifications are off): the system settings can fix it.
        if (!context.permissionStatus().notifications) context.openNotificationSettings()
    }
    LaunchedEffect(Unit) {
        if (!askedNotifications && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !context.permissionStatus().notifications) {
            askedNotifications = true
            askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
    val requestNotifications = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            fixNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            context.openNotificationSettings()
        }
    }
    LaunchedEffect(takeRequest) {
        if (takeRequest != null) {
            showingLicenses = false
            tab = Tab.Home
        }
    }

    // The medicine editor covers the whole screen, tabs included.
    editor?.let { state ->
        MedicineEditorScreen(
            state = state,
            global = globalSettings,
            onChange = medicinesViewModel::updateDraft,
            onSave = medicinesViewModel::save,
            onClose = medicinesViewModel::closeEditor,
        )
        return
    }

    // So does the license list.
    if (showingLicenses) {
        LicensesScreen(onBack = { showingLicenses = false })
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
                        label = { FitText(stringResource(t.label)) },
                    )
                }
            }
        },
    ) { padding ->
        val modifier = Modifier.fillMaxSize().padding(padding)
        when (tab) {
            Tab.Home -> HomeScreen(
                onOpenMedicines = { tab = Tab.Medicines },
                onOpenSettings = { tab = Tab.Settings },
                onEditMedicine = { medicinesViewModel.edit(it.id) },
                takeRequest = takeRequest,
                onTakeRequestHandled = onTakeRequestHandled,
                modifier = modifier,
            )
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
            Tab.Settings -> {
                val settingsViewModel: SettingsViewModel = viewModel()
                val settings by settingsViewModel.settings.collectAsStateWithLifecycle()
                settings?.let {
                    SettingsScreen(
                        it,
                        settingsViewModel,
                        onRequestNotifications = requestNotifications,
                        onOpenLicenses = { showingLicenses = true },
                        scrollState = settingsScroll,
                        modifier = modifier,
                    )
                }
            }
            Tab.History -> HistoryScreen(modifier = modifier)
        }
    }
}
