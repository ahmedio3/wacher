package com.aria.stream.ui.components.navigation

import com.aria.stream.ui.components.TouchTarget
import androidx.compose.animation.*
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavHostController
import com.aria.stream.ui.components.rememberPressState
import com.aria.stream.ui.components.AriaHaptic
import com.aria.stream.ui.components.AriaIcons
import com.aria.stream.ui.components.FloatingHairline
import com.aria.stream.ui.components.FloatingShadowElevation
import com.aria.stream.ui.components.PressTier
import com.aria.stream.ui.components.pressFeedback
import com.aria.stream.ui.components.pressable
import com.aria.stream.ui.components.rememberAriaHaptics
import com.aria.stream.ui.components.touchTargetAtLeast
import kotlinx.coroutines.delay
import com.aria.stream.ui.components.AriaButton

data class NavigationTabItem(
    val route: String,
    val label: String,
    val filledIcon: ImageVector,
    val outlinedIcon: ImageVector
)

@Composable
fun FloatingBottomNavBar(
    navController: NavHostController,
    tabs: List<NavigationTabItem>,
    currentRoute: String,
    isSearchActive: Boolean = false,
    searchQuery: String = "",
    onOpenSearch: () -> Unit = {},
    onCloseSearch: () -> Unit = {},
    onSearchQueryChange: (String) -> Unit = {},
    onTriggerSearch: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    // Theme roles only (1.4.1): the dock used to carry its own hard-coded
    // greys, so it drifted from every other floating surface.
    val scheme = MaterialTheme.colorScheme
    val navBarBg = scheme.surfaceContainerLowest
    val navBarBorder = scheme.outlineVariant
    val activeCapsuleBg = scheme.surfaceContainerHighest
    val inputBg = scheme.surfaceContainer
    val primaryText = scheme.onSurface
    val mutedText = scheme.onSurface.copy(alpha = 0.65f)

    val haptics = rememberAriaHaptics()
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current

    // Outer container: floating above navigation bar
    Box(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .imePadding()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        AnimatedContent(
            targetState = isSearchActive,
            transitionSpec = {
                fadeIn(animationSpec = spring(stiffness = Spring.StiffnessMedium)) +
                        scaleIn(initialScale = 0.94f) togetherWith
                        fadeOut(animationSpec = spring(stiffness = Spring.StiffnessMedium)) +
                        scaleOut(targetScale = 0.94f)
            },
            label = "bottom_dock_mode"
        ) { searchActive ->
            if (searchActive) {
                // MORPHED FLOATING SEARCH BAR DOCK (iOS Style)
                Surface(
                    shape = CircleShape,
                    color = navBarBg,
                    tonalElevation = 0.dp,
                    shadowElevation = FloatingShadowElevation,
                    border = BorderStroke(FloatingHairline, navBarBorder),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(58.dp)
                ) {
                    val focusRequester = remember { FocusRequester() }
                    LaunchedEffect(Unit) {
                        delay(120)
                        try { focusRequester.requestFocus() } catch (caught: Exception) {
                            if (caught is kotlinx.coroutines.CancellationException &&
                                caught !is kotlinx.coroutines.TimeoutCancellationException) throw caught
                            }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        // Cancel / Close Button
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .touchTargetAtLeast(44.dp)
                                .pressable(tier = PressTier.Small, onClick = {
                                    keyboardController?.hide()
                                    focusManager.clearFocus()
                                    onCloseSearch()
                                }),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = AriaIcons.Close,
                                contentDescription = "إلغاء البحث",
                                tint = primaryText,
                                modifier = Modifier.size(20.dp)
                            )
                        }

                        // Search Input Field (single, clean text field with no duplicate mode toggle)
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .height(42.dp)
                                .clip(CircleShape)
                                .background(inputBg)
                                .padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = AriaIcons.Search,
                                contentDescription = null,
                                tint = mutedText,
                                modifier = Modifier.size(17.dp)
                            )

                            Box(
                                modifier = Modifier.weight(1f),
                                contentAlignment = Alignment.CenterStart
                            ) {
                                if (searchQuery.isEmpty()) {
                                    Text(
                                        text = "ابحث عن فيلم أو مسلسل...",
                                        color = mutedText,
                                        fontSize = 13.sp
                                    )
                                }
                                BasicTextField(
                                    value = searchQuery,
                                    onValueChange = onSearchQueryChange,
                                    singleLine = true,
                                    textStyle = TextStyle(
                                        color = primaryText,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Medium
                                    ),
                                    cursorBrush = SolidColor(primaryText),
                                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                    keyboardActions = KeyboardActions(onSearch = {
                                        keyboardController?.hide()
                                        onTriggerSearch()
                                    }),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .focusRequester(focusRequester)
                                )
                            }

                            if (searchQuery.isNotEmpty()) {
                                Box(
                                    modifier = Modifier.size(22.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    // The drawn circle stays 22dp; the hit area
                                    // grows over the field's end so it is tappable.
                                    TouchTarget(
                                        width = 44.dp,
                                        height = 48.dp,
                                        onClick = {
                                            haptics(AriaHaptic.Selection)
                                            onSearchQueryChange("")
                                        }
                                    ) {
                                    Box(
                                        modifier = Modifier
                                            .size(22.dp)
                                            .clip(CircleShape)
                                            .background(scheme.surfaceContainerHighest),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = AriaIcons.Close,
                                            contentDescription = "مسح",
                                            tint = scheme.onSurface,
                                            modifier = Modifier.size(11.dp)
                                        )
                                    }
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                // NORMAL DOCK: Circular Search Button (on the RIGHT) + Sliding Capsule Nav Bar
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // 1. CIRCULAR SEARCH BUTTON (First item in RTL Row -> Renders on the RIGHT!)
                    val (searchInteractionSource, searchPressed) = rememberPressState()

                    Surface(
                        shape = CircleShape,
                        color = navBarBg,
                        tonalElevation = 0.dp,
                        shadowElevation = FloatingShadowElevation,
                        border = BorderStroke(FloatingHairline, navBarBorder),
                        modifier = Modifier
                            .size(58.dp)
                            .pressFeedback(searchPressed, PressTier.Small)
                            .clickable(
                                interactionSource = searchInteractionSource,
                                indication = null,
                                onClick = onOpenSearch
                            )
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = AriaIcons.Search,
                                contentDescription = "بحث",
                                tint = primaryText,
                                modifier = Modifier.size(24.dp)
                            )
                        }
                    }

                    // 2. NAVIGATION PILL WITH SMOOTH SLIDING ACTIVE CAPSULE
                    val slotWidth = 72.dp
                    val slotHeight = 48.dp
                    val selectedIndex = tabs.indexOfFirst { it.route == currentRoute }.coerceAtLeast(0)
                    val animatedIndex by animateFloatAsState(
                        targetValue = selectedIndex.toFloat(),
                        // Calm iOS-like glide: slower, with only a whisper
                        // of overshoot instead of the old strong bounce.
                        animationSpec = spring(
                            dampingRatio = 0.86f,
                            stiffness = 170f
                        ),
                        label = "tab_pill_slide"
                    )

                    Surface(
                        shape = CircleShape,
                        color = navBarBg,
                        tonalElevation = 0.dp,
                        shadowElevation = FloatingShadowElevation,
                        border = BorderStroke(FloatingHairline, navBarBorder),
                        modifier = Modifier
                            .height(58.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .padding(horizontal = 5.dp, vertical = 5.dp),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            // SMOOTH SLIDING CAPSULE INDICATOR
                            // In Jetpack Compose, Modifier.offset has rtlAware = true by default.
                            // A positive x offset automatically moves from Start towards End (in RTL: moves left; in LTR: moves right).
                            Box(
                                modifier = Modifier
                                    .offset {
                                        IntOffset(
                                            x = (slotWidth.toPx() * animatedIndex).toInt(),
                                            y = 0
                                        )
                                    }
                                    .size(width = slotWidth, height = slotHeight)
                                    .clip(CircleShape)
                                    .background(activeCapsuleBg)
                            )

                            // TABS ROW
                            Row(
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                tabs.forEachIndexed { index, tab ->
                                    val isSelected = currentRoute == tab.route
                                    val iconColor by animateColorAsState(
                                        targetValue = if (isSelected) primaryText else mutedText,
                                        label = "icon_color"
                                    )
                                    val textColor by animateColorAsState(
                                        targetValue = if (isSelected) primaryText else mutedText,
                                        label = "text_color"
                                    )

                                    Box(
                                        modifier = Modifier
                                            .size(width = slotWidth, height = slotHeight)
                                            .clip(CircleShape)
                                            .pressable(
                                                tier = PressTier.Medium,
                                                onClick = {
                                                    if (currentRoute != tab.route) {
                                                        haptics(AriaHaptic.TabSwitch)
                                                        // One rule for every tab, Home included.
                                                        // Home is the start destination, so it
                                                        // stays in the back stack and returning
                                                        // to it just pops what is above it,
                                                        // keeping its saved state and scroll.
                                                        // The old Home-only popUpTo(0) popped
                                                        // Home itself: without restoreState it
                                                        // rebuilt from scratch on every return,
                                                        // and with restoreState (beta.733) the
                                                        // just-saved Home stack restored into a
                                                        // blank page that needed a second tap
                                                        // and then opened from the top.
                                                        navController.navigate(tab.route) {
                                                            popUpTo(navController.graph.startDestinationId) {
                                                                saveState = true
                                                            }
                                                            launchSingleTop = true
                                                            restoreState = true
                                                        }
                                                    }
                                                }
                                            ),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Column(
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.Center
                                        ) {
                                            Icon(
                                                imageVector = if (isSelected) tab.filledIcon else tab.outlinedIcon,
                                                contentDescription = tab.label,
                                                tint = iconColor,
                                                modifier = Modifier.size(20.dp)
                                            )
                                            Spacer(modifier = Modifier.height(2.dp))
                                            Text(
                                                text = tab.label,
                                                color = textColor,
                                                fontSize = 11.sp,
                                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
