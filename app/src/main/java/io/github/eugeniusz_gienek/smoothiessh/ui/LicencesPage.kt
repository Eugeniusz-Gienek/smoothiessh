@file:OptIn(ExperimentalMaterial3Api::class)

package io.github.eugeniusz_gienek.smoothiessh.ui

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import io.github.eugeniusz_gienek.smoothiessh.App
import io.github.eugeniusz_gienek.smoothiessh.R

/** The licences of the programs that are in it, but aren't ours */
@Composable
fun LicencesPage(app: App, go: Navigation) {
    val context = LocalContext.current
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    // Those of the programs are put there when they're built
    val all = remember { FOLDERS.flatMap { folder -> app.assets.list(folder).orEmpty().map { it to "$folder/$it" } }.sortedBy { it.first.lowercase() }.toMap() }
    val now = open
    BackHandler(now != null) { open = null }
    Page(now ?: stringResource(R.string.licences), { if (now != null) open = null else go.back() }) { inside ->
        if (now == null) {
            Column(Modifier.padding(inside)) {
                Text(stringResource(R.string.licences_more), Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium)
                for (name in all.keys) Line(name, null, Modifier.clickable { open = name })
                Line(SOURCES.removePrefix("https://"), null, Modifier.clickable { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, SOURCES.toUri())) } })
            }
        } else {
            val lines = remember(now) { app.assets.open(all.getValue(now)).bufferedReader().readLines() }
            LazyColumn(Modifier.padding(inside).fillMaxSize(), contentPadding = PaddingValues(16.dp)) {
                items(lines) { Text(it, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace) }
            }
        }
    }
}

private val FOLDERS = listOf("terminal/share/licences", "licences")
private const val SOURCES = "https://github.com/Eugeniusz-Gienek/smoothiessh/releases"
