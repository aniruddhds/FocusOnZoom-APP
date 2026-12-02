package com.example.myapp

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

class SettingsActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                SettingsScreen(onBack = { finish() })
            }
        }
    }
}

@Composable
fun SettingsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    var frameRate by remember { mutableStateOf(AppSettings.frameRate(context)) }
    var crop by remember { mutableStateOf(AppSettings.cropGuide(context)) }
    var composition by remember { mutableStateOf(AppSettings.composition(context)) }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(start = 24.dp, top = 48.dp, end = 24.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(onClick = onBack) {
                    Text("Back")
                }
                Spacer(modifier = Modifier.width(16.dp))
                Text(
                    text = "Settings",
                    style = MaterialTheme.typography.headlineSmall
                )
            }

            // Frame rate
            Text(
                text = "Frame rate",
                style = MaterialTheme.typography.titleMedium
            )
            Text(
                text = "Used for the next recording. 4K is kept at either rate.",
                style = MaterialTheme.typography.bodyMedium
            )
            FrameRate.entries.forEach { option ->
                OptionRow(
                    label = option.label,
                    selected = frameRate == option,
                    onClick = {
                        frameRate = option
                        AppSettings.setFrameRate(context, option)
                    }
                )
            }

            Spacer(modifier = Modifier.width(8.dp))

            // Crop guides
            Text(
                text = "Crop guides",
                style = MaterialTheme.typography.titleMedium
            )
            Text(
                text = "Shades the area outside the chosen frame on the live preview. The recording is not cropped.",
                style = MaterialTheme.typography.bodyMedium
            )
            CropGuide.entries.forEach { option ->
                OptionRow(
                    label = option.label,
                    selected = crop == option,
                    onClick = {
                        crop = option
                        AppSettings.setCropGuide(context, option)
                    }
                )
            }

            Spacer(modifier = Modifier.width(8.dp))

            // Composition grid
            Text(
                text = "Composition grid",
                style = MaterialTheme.typography.titleMedium
            )
            Text(
                text = "Guide lines drawn on the live preview to help with framing.",
                style = MaterialTheme.typography.bodyMedium
            )
            CompositionGrid.entries.forEach { option ->
                OptionRow(
                    label = option.label,
                    selected = composition == option,
                    onClick = {
                        composition = option
                        AppSettings.setComposition(context, option)
                    }
                )
            }
        }
    }
}

// One radio option. The whole row is tappable.
@Composable
private fun OptionRow(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .selectable(
                selected = selected,
                onClick = onClick,
                role = Role.RadioButton
            )
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(selected = selected, onClick = null)
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge
        )
    }
}