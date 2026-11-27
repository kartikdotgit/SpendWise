package com.spendtrack.app.ui.recurring

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.spendtrack.app.data.local.RecurrenceFrequency
import com.spendtrack.app.ui.components.ExpressiveConnectedButtonGroup

@Composable
fun RecurrenceFrequencySelector(
    selectedFrequency: RecurrenceFrequency,
    onFrequencySelected: (RecurrenceFrequency) -> Unit,
    modifier: Modifier = Modifier
) {
    ExpressiveConnectedButtonGroup(
        options = RecurrenceFrequency.entries.toList(),
        selected = selectedFrequency,
        onSelect = onFrequencySelected,
        label = { it.displayName },
        modifier = modifier.fillMaxWidth()
    )
}
