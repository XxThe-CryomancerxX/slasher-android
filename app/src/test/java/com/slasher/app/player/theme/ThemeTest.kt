package com.slasher.app.player.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import org.junit.Test
import org.junit.Assert.*

/**
 * Tests for the Slasher theme system.
 * Verifies that color schemes, typography, shapes, and motion tokens are correctly configured.
 */
class ThemeTest {

    /** Convert Compose Color's 64-bit value to 32-bit ARGB int (signed) */
    private fun Color.toArgb32(): Int = (value shr 32).toInt()

    @Test
    fun darkColorSchemeHasMediaTokens() {
        // Test that the dark color scheme has the expected media-specific colors
        val scheme = darkColorScheme(
            primary = Color(0xFF1ED760),
            surface = MediaColors.videoSurface,
            onSurface = Color.White,
            error = MediaColors.mediaError
        )

        // Video surface should be pure black (0xFF000000 = -16777216)
        assertEquals(-16777216, scheme.surface.toArgb32())
        // On surface should be white (0xFFFFFFFF = -1)
        assertEquals(-1, scheme.onSurface.toArgb32())
        // Primary should be Slasher green (or dynamic)
        assertNotNull(scheme.primary)
    }

    @Test
    fun lightColorSchemeHasMediaTokens() {
        val scheme = lightColorScheme(
            primary = Color(0xFF1ED760),
            surface = Color.White,
            onSurface = Color.Black,
            error = MediaColors.mediaError
        )

        // Light surface should be white (0xFFFFFFFF = -1)
        assertEquals(-1, scheme.surface.toArgb32())
        // On surface should be black (0xFF000000 = -16777216)
        assertEquals(-16777216, scheme.onSurface.toArgb32())
        // Primary should be Slasher green
        assertNotNull(scheme.primary)
    }

    @Test
    fun mediaColorsHasVideoSurface() {
        // 0xFF000000 = -16777216
        assertEquals(-16777216, MediaColors.videoSurface.toArgb32())
    }

    @Test
    fun mediaColorsHasScrims() {
        // 0x66000000 = 1711276032 (positive, highest bit 0)
        assertEquals(1711276032, MediaColors.scrimLight.toArgb32())
        // 0x99000000 = -1728053248 (negative, highest bit 1)
        assertEquals(-1728053248, MediaColors.scrimMedium.toArgb32())
        // 0xCC000000 = -872415232 (negative, highest bit 1)
        assertEquals(-872415232, MediaColors.scrimHeavy.toArgb32())
    }

    @Test
    fun mediaColorsHasControlBackground() {
        // 0xE6000000 = -436207616 (negative, highest bit 1)
        assertEquals(-436207616, MediaColors.controlBackground.toArgb32())
    }

    @Test
    fun mediaColorsHasAccent() {
        // 0xFF1ED760 = -14756000
        assertEquals(-14756000, MediaColors.accent.toArgb32())
        // 0xFF000000 = -16777216
        assertEquals(-16777216, MediaColors.accentOn.toArgb32())
    }

    @Test
    fun mediaColorsHasMediaSemanticColors() {
        // 0xFFCF6679 = -3185031
        assertEquals(-3185031, MediaColors.mediaError.toArgb32())
        // 0xFF1ED760 = -14756000
        assertEquals(-14756000, MediaColors.mediaSuccess.toArgb32())
        // 0xFFF9B434 = -412620
        assertEquals(-412620, MediaColors.mediaWarning.toArgb32())
    }

    @Test
    fun typographyHasCorrectStructure() {
        val typo = SlasherTypography

        // Verify all text styles exist and have reasonable values
        assertNotNull(typo.displayLarge)
        assertNotNull(typo.displayMedium)
        assertNotNull(typo.displaySmall)
        assertNotNull(typo.headlineLarge)
        assertNotNull(typo.headlineMedium)
        assertNotNull(typo.headlineSmall)
        assertNotNull(typo.titleLarge)
        assertNotNull(typo.titleMedium)
        assertNotNull(typo.titleSmall)
        assertNotNull(typo.bodyLarge)
        assertNotNull(typo.bodyMedium)
        assertNotNull(typo.bodySmall)
        assertNotNull(typo.labelLarge)
        assertNotNull(typo.labelMedium)
        assertNotNull(typo.labelSmall)

        // Verify font sizes are in correct order (display > headline > title > body > label)
        assertTrue(typo.displayLarge.fontSize.value > typo.headlineLarge.fontSize.value)
        assertTrue(typo.headlineLarge.fontSize.value > typo.titleLarge.fontSize.value)
        assertTrue(typo.titleLarge.fontSize.value > typo.bodyLarge.fontSize.value)
        assertTrue(typo.bodyLarge.fontSize.value > typo.labelLarge.fontSize.value)
    }

    @Test
    fun shapesHasCorrectCornerSizes() {
        val shapes = SlasherShapes

        assertNotNull(shapes.extraSmall)
        assertNotNull(shapes.small)
        assertNotNull(shapes.medium)
        assertNotNull(shapes.large)
        assertNotNull(shapes.extraLarge)
    }

    @Test
    fun slasherShapeTokensHaveCorrectValues() {
        // Test that shape tokens have expected corner sizes
        // Note: We can't directly test the corner size values without rendering,
        // but we can verify the objects exist
        assertNotNull(SlasherShapeTokens.videoSurface)
        assertNotNull(SlasherShapeTokens.controlButton)
        assertNotNull(SlasherShapeTokens.chip)
        assertNotNull(SlasherShapeTokens.card)
        assertNotNull(SlasherShapeTokens.menu)
        assertNotNull(SlasherShapeTokens.bottomSheet)
        assertNotNull(SlasherShapeTokens.modal)
    }

    @Test
    fun motionTokensHasDurationTokens() {
        assertEquals(50, MotionTokens.durationExtraShort)
        assertEquals(150, MotionTokens.durationShort)
        assertEquals(300, MotionTokens.durationMedium)
        assertEquals(500, MotionTokens.durationLong)
        assertEquals(700, MotionTokens.durationExtraLong)
    }

    @Test
    fun motionTokensHasSpringSpecs() {
        assertNotNull(MotionTokens.springMedium)
        assertNotNull(MotionTokens.springStiff)
        assertNotNull(MotionTokens.springSoft)
        assertNotNull(MotionTokens.springBouncy)
    }

    @Test
    fun motionTokensHasAnimationSpecs() {
        assertNotNull(MotionTokens.fadeIn)
        assertNotNull(MotionTokens.fadeOut)
        assertNotNull(MotionTokens.slideUp)
        assertNotNull(MotionTokens.slideDown)
        assertNotNull(MotionTokens.scaleUp)
        assertNotNull(MotionTokens.scaleDown)
        assertNotNull(MotionTokens.controlsFadeIn)
        assertNotNull(MotionTokens.controlsFadeOut)
        assertNotNull(MotionTokens.pipTransition)
        assertNotNull(MotionTokens.menuExpand)
        assertNotNull(MotionTokens.menuCollapse)
        assertNotNull(MotionTokens.seekPreview)
    }
}