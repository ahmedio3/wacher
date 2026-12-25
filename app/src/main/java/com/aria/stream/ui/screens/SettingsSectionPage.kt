package com.aria.stream.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.aria.stream.ui.components.navigation.FloatingControlsHeight
import com.aria.stream.ui.components.navigation.FloatingScreenControls

/**
 * The shared page for a settings section that has outgrown the main
 * settings list. Every such section opens here, from wherever its entry
 * row lives, so they all share the grouped background, the floating back
 * button and title capsule, and lazy composition: only the rows near the
 * viewport are composed, however long the section becomes.
 */
@Composable
fun SettingsSectionPage(
    title: String,
    onBackClick: () -> Unit,
    modifier: Modifier = Modifier,
    content: LazyListScope.() -> Unit,
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(settingsGroupedBackground())
    ) {
        LazyColumn(
            state = rememberLazyListState(),
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = FloatingControlsHeight + 8.dp,
                bottom = 40.dp,
            ),
            content = content,
        )
        FloatingScreenControls(title = title, onBack = onBackClick)
    }
}
