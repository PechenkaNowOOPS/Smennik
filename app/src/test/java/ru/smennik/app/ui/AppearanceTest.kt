package ru.smennik.app.ui

import androidx.compose.ui.graphics.Color
import org.junit.Assert.*
import org.junit.Test

class AppearanceTest {
    @Test fun amoledRemainsBlackAndDarkIsDifferent() {
        assertEquals(Color.Black, appearanceColors(Appearance()).background)
        assertNotEquals(Color.Black, appearanceColors(Appearance(AppearanceMode.DARK)).background)
    }
    @Test fun lightThemeUsesDarkTextAndLightBackground() {
        val light = appearanceColors(Appearance(AppearanceMode.LIGHT))
        assertEquals(Color.White, light.surface)
        assertNotEquals(Color.White, light.foreground)
        assertEquals(Color.White, light.onAccent)
    }
    @Test fun allFourAccentsAreDistinctInEveryTheme() {
        AppearanceMode.entries.forEach { mode ->
            assertEquals(4, AccentChoice.entries.map { appearanceColors(Appearance(mode,it)).accent }.toSet().size)
        }
    }
}
