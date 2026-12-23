package com.resqmesh.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/**
 * ResQMesh Tactical Emergency Response Material 3 Theme.
 *
 * Implements a high-contrast dark charcoal and navy palette engineered
 * for low-light legibility, battery conservation, and high-stress visibility:
 * - Background: Dark Navy Slate (#0F172A)
 * - Surface / Cards: Dark Charcoal Slate (#1E293B)
 * - SOS & Critical: High-Visibility Emergency Red (#DC2626)
 * - Success & Network: Forest Green (#10B981)
 * - Warnings & Pending: Amber (#F59E0B)
 * - Information & Discovery: Vibrant Blue (#3B82F6)
 */
private val EmergencyDarkColorScheme = darkColorScheme(
    primary = EmergencyRed,
    onPrimary = Color.White,
    primaryContainer = EmergencyRedContainer,
    onPrimaryContainer = Color(0xFFFECACA),
    secondary = InfoBlue,
    onSecondary = Color.White,
    secondaryContainer = InfoBlueContainer,
    onSecondaryContainer = Color(0xFFBFDBFE),
    tertiary = WarningAmber,
    onTertiary = Color.Black,
    tertiaryContainer = WarningAmberContainer,
    onTertiaryContainer = Color(0xFFFDE68A),
    background = ResQDarkBg,
    onBackground = TextPrimary,
    surface = ResQSurface,
    onSurface = TextPrimary,
    surfaceVariant = ResQSurfaceElevated,
    onSurfaceVariant = TextSecondary,
    outline = ResQOutline
)

@Composable
fun ResQMeshTheme(
    darkTheme: Boolean = true,
    dynamicColor: Boolean = false, // Always enforce consistent emergency branding
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = EmergencyDarkColorScheme,
        typography = Typography,
        content = content
    )
}
