package com.slasher.app.player.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.dp

/**
 * Material 3 Shape tokens for the video player UI.
 * Corner sizes: 0, 4, 8, 12, 16, 28dp
 */
val SlasherShapes = Shapes(
    // Extra small - 4dp for chips, badges, small buttons
    extraSmall = RoundedCornerShape(4.dp),
    // Small - 8dp for cards, dialogs, menus
    small = RoundedCornerShape(8.dp),
    // Medium - 12dp for sheets, larger containers
    medium = RoundedCornerShape(12.dp),
    // Large - 16dp for bottom sheets, modal containers
    large = RoundedCornerShape(16.dp),
    // Extra large - 28dp for full-screen modals, PiP overlay
    extraLarge = RoundedCornerShape(28.dp)
)

/**
 * Extension properties for easier access to specific shapes.
 */
object SlasherShapeTokens {
    val videoSurface = RoundedCornerShape(0.dp)
    val controlButton = RoundedCornerShape(4.dp)
    val chip = RoundedCornerShape(4.dp)
    val card = RoundedCornerShape(8.dp)
    val menu = RoundedCornerShape(12.dp)
    val bottomSheet = RoundedCornerShape(16.dp)
    val modal = RoundedCornerShape(28.dp)
}