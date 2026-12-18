@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, ExperimentalComposeUiApi::class)

package dev.cluvex.zedsecure.ui.platform

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.material3.SheetState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier

@Composable
actual fun rememberAppSheetState(): SheetState = rememberModalBottomSheetState()

@Composable
actual fun BackHandler(enabled: Boolean, onBack: () -> Unit) {
    androidx.compose.ui.backhandler.BackHandler(enabled = enabled, onBack = onBack)
}

@Composable
actual fun GridScrollbar(state: LazyGridState, modifier: Modifier) = Unit

actual fun Modifier.mouseDragScroll(state: ScrollableState): Modifier = this

actual fun Modifier.mouseWheelScroll(state: ScrollableState): Modifier = this

actual fun Modifier.mouseDragScrollVertical(state: ScrollableState, reverse: Boolean): Modifier = this

actual fun Modifier.desktopScrollbar(state: ScrollState, padding: PaddingValues): Modifier = this
