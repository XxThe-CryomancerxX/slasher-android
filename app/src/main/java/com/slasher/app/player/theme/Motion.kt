package com.slasher.app.player.theme

import androidx.compose.runtime.Composable

/**
 * Motion tokens for the video player UI.
 * Spring specs and duration tokens for consistent animations.
 * Using basic types for now - will be replaced with Compose animation specs later.
 */
object MotionTokens {
    // Duration tokens (in milliseconds)
    val durationExtraShort = 50
    val durationShort = 150
    val durationMedium = 300
    val durationLong = 500
    val durationExtraLong = 700

    // Spring configurations (stiffness/damping as strings for reference)
    val springMedium = "stiffness=Medium, dampingRatio=Medium"
    val springStiff = "stiffness=High, dampingRatio=Medium"
    val springSoft = "stiffness=Low, dampingRatio=Medium"
    val springBouncy = "stiffness=Medium, dampingRatio=Low"

    // Easing curves (as strings for reference)
    val easeInOut = "InOut"
    val easeOut = "Out"
    val easeIn = "In"
    val easeLinear = "Linear"

    // Common animation specs (as strings for reference)
    val fadeIn = "fadeIn"
    val fadeOut = "fadeOut"
    val slideUp = "slideUp"
    val slideDown = "slideDown"
    val scaleUp = "scaleUp"
    val scaleDown = "scaleDown"

    // Control visibility animation
    val controlsFadeIn = "controlsFadeIn"
    val controlsFadeOut = "controlsFadeOut"

    // PiP transition animation
    val pipTransition = "pipTransition"

    // Quality/speed menu animation
    val menuExpand = "menuExpand"
    val menuCollapse = "menuCollapse"

    // Seek preview animation
    val seekPreview = "seekPreview"
}

/**
 * Composable to provide motion tokens via CompositionLocal if needed.
 * Currently using object directly since tokens are stateless.
 */
@Composable
fun ProvideMotionTokens(content: @Composable () -> Unit) {
    content()
}