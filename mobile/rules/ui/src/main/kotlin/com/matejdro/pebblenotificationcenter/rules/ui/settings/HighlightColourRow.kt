package com.matejdro.pebblenotificationcenter.rules.ui.settings

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.FilterChip
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp

// Exact Pebble palette values, in the order of GlobalPreferenceKeys.watchListHighlight.
private val pebbleOxfordBlue = Color(0xFF000055)
private val pebbleCobaltBlue = Color(0xFF0055AA)
private val highlightOptions = listOf(
   "Automatic (light / dark)" to listOf(pebbleOxfordBlue, pebbleCobaltBlue),
   "Oxford blue" to listOf(pebbleOxfordBlue),
   "Cobalt blue" to listOf(pebbleCobaltBlue),
   "Dark grey" to listOf(Color(0xFF555555)),
   "Imperial purple" to listOf(Color(0xFF550055)),
   "PebbleOS red" to listOf(Color(0xFFFF0055)),
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun HighlightColourRow(
   selected: Int,
   onSelect: (Int) -> Unit,
) {
   ListItem(
      headlineContent = { Text("Highlight colour") },
      supportingContent = {
         Column {
            Text("The selected row in the watch list.")
            FlowRow(
               horizontalArrangement = Arrangement.spacedBy(8.dp),
               modifier = Modifier.padding(top = 8.dp),
            ) {
               highlightOptions.forEachIndexed { index, (label, colours) ->
                  FilterChip(
                     selected = selected == index,
                     onClick = { onSelect(index) },
                     label = { Text(label) },
                     leadingIcon = { ColourSwatch(colours) },
                  )
               }
            }
         }
      },
      colors = ListItemDefaults.colors(containerColor = Color.Transparent),
   )
}

/** A filled circle; with two colours, left half the first and right half the second. */
@Composable
private fun ColourSwatch(colours: List<Color>) {
   val outline = MaterialTheme.colorScheme.outline
   Canvas(Modifier.size(16.dp)) {
      if (colours.size == 2) {
         drawArc(colours[0], startAngle = 90f, sweepAngle = 180f, useCenter = true)
         drawArc(colours[1], startAngle = 270f, sweepAngle = 180f, useCenter = true)
      } else {
         drawCircle(colours[0])
      }
      // Keeps the dark colours visible on a dark chip.
      drawCircle(outline, style = Stroke(width = 1.dp.toPx()))
   }
}
