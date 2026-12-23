package com.resqmesh.app.ui.theme

import androidx.compose.ui.graphics.Color

// Crimson & Coal Theme Colors (Match Mobile Reference Exact)
val CoalBlack = Color(0xFF0A0A0C)           // Pure deep coal background
val CoalDark = Color(0xFF121216)            // Dark panel / card surface
val CoalElevated = Color(0xFF1C1C22)        // Elevated panel surface
val CoalBorder = Color(0xFF282832)          // Subtle card border
val CoalMuted = Color(0xFF181820)           // Dark input background

// Crimson & Red Accents
val CrimsonPrimary = Color(0xFFE50914)      // Vibrant SOS Crimson
val CrimsonBright = Color(0xFFFF1E27)       // SOS Glow
val CrimsonDark = Color(0xFF8B0000)         // Dark crimson core / deep gradient
val CrimsonMaroon = Color(0xFF3B0005)       // Deep maroon shadow
val CrimsonBorder = Color(0xFF5A1015)       // Subtle red outline

// Tactical Emergency Dark Charcoal Palette (Re-mapped to Crimson & Coal)
val ResQDarkBg = CoalBlack
val ResQSurface = CoalDark
val ResQSurfaceElevated = CoalElevated
val ResQSurfaceBorder = CoalBorder
val ResQOutline = Color(0xFF3A3A46)

// High-contrast text
val TextPrimary = Color(0xFFFFFFFF)         // Pure white
val TextSecondary = Color(0xFFA0A0AB)       // Silver slate
val TextMuted = Color(0xFF656573)           // Muted charcoal text

// Emergency Action Accents
val EmergencyRed = CrimsonPrimary
val EmergencyRedHover = CrimsonDark
val EmergencyRedGlow = CrimsonBright
val EmergencyRedContainer = Color(0xFF2E0508) // Dark maroon pill/container

// Status Accents
val WarningAmber = Color(0xFFF59E0B)
val WarningAmberContainer = Color(0xFF2D1600)
val SuccessGreen = Color(0xFF10B981)
val SuccessGreenContainer = Color(0xFF042B1A)
val InfoBlue = Color(0xFF3B82F6)
val InfoBlueContainer = Color(0xFF0F2347)

// Legacy fallbacks if needed
val Purple80 = Color(0xFFD0BCFF)
val PurpleGrey80 = Color(0xFFCCC2DC)
val Pink80 = Color(0xFFEFB8C8)
val Purple40 = Color(0xFF6650a4)
val PurpleGrey40 = Color(0xFF625b71)
val Pink40 = Color(0xFF7D5260)
