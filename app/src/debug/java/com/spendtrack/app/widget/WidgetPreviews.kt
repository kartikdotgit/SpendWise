package com.spendtrack.app.widget

import android.content.res.Configuration
import android.view.LayoutInflater
import androidx.annotation.LayoutRes
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.viewinterop.AndroidView
import com.spendtrack.app.R

@Preview(name = "Review drafts · Light", widthDp = 300, heightDp = 164, uiMode = Configuration.UI_MODE_NIGHT_NO)
@Preview(name = "Review drafts · Dark · 1.3×", widthDp = 300, heightDp = 164,
    uiMode = Configuration.UI_MODE_NIGHT_YES, fontScale = 1.3f)
@Composable
private fun ReviewDraftsPreview() = WidgetPickerPreview(R.layout.widget_review_drafts_preview)

@Preview(name = "Quick actions · Light", widthDp = 176, heightDp = 176, uiMode = Configuration.UI_MODE_NIGHT_NO)
@Preview(name = "Quick actions · Wide · Dark · 1.3×", widthDp = 196, heightDp = 146,
    uiMode = Configuration.UI_MODE_NIGHT_YES, fontScale = 1.3f)
@Composable
private fun QuickActionsPreview() = WidgetPickerPreview(R.layout.widget_quick_actions_preview)

@Composable
private fun WidgetPickerPreview(@LayoutRes layout: Int) {
    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { context -> LayoutInflater.from(context).inflate(layout, null, false) },
    )
}
