package com.rangelreale.multimed.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.rangelreale.multimed.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The libraries in the app. Tapping one shows its license. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LicensesScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val licenses by produceState(emptyList<LibraryLicense>()) {
        value = withContext(Dispatchers.IO) { loadLicenses(context) }
    }
    var openIndex by rememberSaveable { mutableStateOf<Int?>(null) }
    val open = openIndex?.let(licenses::getOrNull)
    val listState = rememberLazyListState()
    val leave = { if (openIndex != null) openIndex = null else onBack() }
    BackHandler(onBack = leave)

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(open?.name ?: stringResource(R.string.licenses)) },
                navigationIcon = {
                    IconButton(onClick = leave) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back))
                    }
                },
            )
        },
    ) { padding ->
        if (open != null) {
            LicenseText(open.text, Modifier.padding(padding))
        } else {
            LazyColumn(Modifier.fillMaxSize().padding(padding), state = listState) {
                item {
                    Text(
                        stringResource(R.string.licenses_explanation),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(16.dp),
                    )
                }
                items(licenses.size) { i ->
                    ListItem(
                        headlineContent = { Text(licenses[i].name) },
                        modifier = Modifier.clickable { openIndex = i },
                    )
                }
            }
        }
    }
}

/** Some texts have over 100,000 characters, so only the paragraphs on screen are laid out. */
@Composable
private fun LicenseText(text: String, modifier: Modifier = Modifier) {
    val paragraphs = remember(text) { text.split(Regex("\n\\s*\n")) }
    SelectionContainer(modifier) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp)) {
            items(paragraphs) { Text(it.trimIndent(), Modifier.padding(bottom = 12.dp), style = MaterialTheme.typography.bodySmall) }
        }
    }
}
