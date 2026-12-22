package com.aria.stream.ui.navigation

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.ui.unit.LayoutDirection
import androidx.navigation.NavBackStackEntry

/**
 * iOS-style navigation motion (1.4.2).
 *
 * A push slides the incoming screen over the outgoing one: the new screen
 * travels the full width while the old one only drifts 30% of the width
 * and dims, the way a UINavigationController stack parallaxes. A pop is
 * the same move reversed. Switching between the bottom tabs is a plain
 * crossfade, because tabs are siblings, not a stack.
 *
 * The reading direction decides the physical sides: in Arabic the stack
 * grows from the left, so a push enters from the left and the screen
 * underneath drifts right; the edge swipe-back in MainActivity follows
 * the same geometry with the finger.
 */

/** The bottom-tab routes. Everything else is a pushed screen. */
val TAB_ROUTES = listOf("home", "downloads", "settings")

fun isTabRoute(route: String?): Boolean = route in TAB_ROUTES

/** True when both ends are tabs: that switch crossfades, never slides. */
fun isTabSwitch(fromRoute: String?, toRoute: String?): Boolean =
    isTabRoute(fromRoute) && isTabRoute(toRoute)

/**
 * Whether a navigation is a push (forward) or a pop (back). Tab order no
 * longer matters for direction because tabs crossfade; it is kept only
 * so callers can ask one question.
 */
fun isForwardNavigation(
    fromRoute: String?,
    toRoute: String?,
    isPopTransition: Boolean
): Boolean = !isPopTransition

/** The iOS navigation curve: fast out of the gate, long soft landing. */
val IosNavEasing = CubicBezierEasing(0.32f, 0.72f, 0f, 1f)

const val IOS_NAV_DURATION_MS = 380

/** How far the covered screen drifts, as a fraction of the width. */
private const val PARALLAX_FRACTION = 0.30f

/** How dark the covered screen gets under the incoming one. */
private const val COVERED_ALPHA = 0.62f

/**
 * Entering screen. A push comes in over the full width; a pop reveals
 * the screen underneath from its 30% parallax rest, brightening as it
 * settles.
 */
fun AnimatedContentTransitionScope<NavBackStackEntry>.slideIn(
    forward: Boolean,
    layoutDirection: LayoutDirection,
    durationMillis: Int = IOS_NAV_DURATION_MS
): EnterTransition {
    val isRtl = layoutDirection == LayoutDirection.Rtl
    return if (forward) {
        slideInHorizontally(
            initialOffsetX = { fullWidth -> if (isRtl) -fullWidth else fullWidth },
            animationSpec = tween(durationMillis, easing = IosNavEasing)
        )
    } else {
        slideInHorizontally(
            initialOffsetX = { fullWidth ->
                val drift = (fullWidth * PARALLAX_FRACTION).toInt()
                if (isRtl) drift else -drift
            },
            animationSpec = tween(durationMillis, easing = IosNavEasing)
        ) + fadeIn(
            animationSpec = tween(durationMillis, easing = IosNavEasing),
            initialAlpha = COVERED_ALPHA
        )
    }
}

/**
 * Leaving screen. A push only drifts it 30% and dims it under the new
 * screen; a pop carries it the full width off the stack.
 */
fun AnimatedContentTransitionScope<NavBackStackEntry>.slideOut(
    forward: Boolean,
    layoutDirection: LayoutDirection,
    durationMillis: Int = IOS_NAV_DURATION_MS
): ExitTransition {
    val isRtl = layoutDirection == LayoutDirection.Rtl
    return if (forward) {
        slideOutHorizontally(
            targetOffsetX = { fullWidth ->
                val drift = (fullWidth * PARALLAX_FRACTION).toInt()
                if (isRtl) drift else -drift
            },
            animationSpec = tween(durationMillis, easing = IosNavEasing)
        ) + fadeOut(
            animationSpec = tween(durationMillis, easing = IosNavEasing),
            targetAlpha = COVERED_ALPHA
        )
    } else {
        slideOutHorizontally(
            targetOffsetX = { fullWidth -> if (isRtl) -fullWidth else fullWidth },
            animationSpec = tween(durationMillis, easing = IosNavEasing)
        )
    }
}

/** Tab switch: the incoming tab simply fades in over the outgoing one. */
fun tabFadeIn(): EnterTransition = fadeIn(tween(180, easing = IosNavEasing))

fun tabFadeOut(): ExitTransition = fadeOut(tween(180, easing = IosNavEasing))
