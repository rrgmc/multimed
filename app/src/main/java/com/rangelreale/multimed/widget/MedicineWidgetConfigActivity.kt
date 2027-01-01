package com.rangelreale.multimed.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import com.rangelreale.multimed.R
import com.rangelreale.multimed.appContainer
import com.rangelreale.multimed.data.Medicine
import com.rangelreale.multimed.data.usualDose
import com.rangelreale.multimed.i18n.AppLocales
import com.rangelreale.multimed.ui.format
import com.rangelreale.multimed.ui.theme.MultimedTheme
import kotlinx.coroutines.launch

/**
 * Picks the medicine a [MedicineWidget] shows: when the widget is placed, and again from the
 * launcher's reconfigure (or a tap on a widget whose medicine was deleted). Backing out of the
 * first pick cancels the placement.
 */
class MedicineWidgetConfigActivity : ComponentActivity() {
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLocales.wrap(newBase))
    }

    private var medicines by mutableStateOf<List<Medicine>?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val appWidgetId = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        val result = Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
        setResult(RESULT_CANCELED, result)
        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            finish()
            return
        }
        enableEdgeToEdge()
        lifecycleScope.launch {
            // Active medicines first, each group by name.
            medicines = appContainer.medicineDao.allWithRules().map { it.medicine }
                .sortedWith(compareBy<Medicine> { !it.active }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.name })
        }
        setContent {
            MultimedTheme {
                MedicinePicker(medicines) { medicine ->
                    lifecycleScope.launch {
                        MedicineWidget.choose(applicationContext, appWidgetId, medicine.id)
                        setResult(RESULT_OK, result)
                        finish()
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MedicinePicker(medicines: List<Medicine>?, onPick: (Medicine) -> Unit) {
    Scaffold(topBar = { TopAppBar(title = { Text(stringResource(R.string.widget_choose_medicine)) }) }) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when {
                medicines == null -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                medicines.isEmpty() -> Text(
                    text = stringResource(R.string.widget_no_medicines_to_choose),
                    modifier = Modifier.align(Alignment.Center).padding(24.dp),
                    style = MaterialTheme.typography.bodyLarge,
                )
                else -> LazyColumn(Modifier.fillMaxSize()) {
                    items(medicines, key = { it.id }) { medicine ->
                        MedicineItem(medicine) { onPick(medicine) }
                        HorizontalDivider()
                    }
                }
            }
        }
    }
}

@Composable
private fun MedicineItem(medicine: Medicine, onClick: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(14.dp).clip(CircleShape).background(Color(medicine.color)))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(medicine.name, style = MaterialTheme.typography.titleMedium)
            val details = listOfNotNull(
                medicine.usualDose?.format(LocalContext.current.resources),
                stringResource(R.string.widget_inactive).takeIf { !medicine.active },
            )
            if (details.isNotEmpty()) {
                Text(details.joinToString(" · "), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
