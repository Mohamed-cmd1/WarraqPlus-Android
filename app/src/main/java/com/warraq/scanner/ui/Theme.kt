package com.warraq.scanner.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val Light = lightColorScheme(
    primary = Color(0xFF1F4E5F),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFCDE8EF),
    onPrimaryContainer = Color(0xFF06222B),
    secondary = Color(0xFF9A5B13),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFFFDDB5),
    onSecondaryContainer = Color(0xFF2E1800),
    background = Color(0xFFF8F6F1),
    surface = Color(0xFFF8F6F1),
)

private val Dark = darkColorScheme(
    primary = Color(0xFF9ED0DE),
    onPrimary = Color(0xFF04343F),
    primaryContainer = Color(0xFF1D4B58),
    onPrimaryContainer = Color(0xFFCDE8EF),
    secondary = Color(0xFFFFB961),
    onSecondary = Color(0xFF4A2800),
    secondaryContainer = Color(0xFF6A3C00),
    onSecondaryContainer = Color(0xFFFFDDB5),
    background = Color(0xFF111416),
    surface = Color(0xFF111416),
)

@Composable
fun WarraqTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) Dark else Light, content = content)
}
