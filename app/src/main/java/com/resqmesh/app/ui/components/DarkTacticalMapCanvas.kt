package com.resqmesh.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.resqmesh.app.ui.theme.CoalBlack
import com.resqmesh.app.ui.theme.CrimsonDark
import com.resqmesh.app.ui.theme.CrimsonMaroon
import com.resqmesh.app.ui.theme.CrimsonPrimary
import com.resqmesh.app.ui.theme.TextMuted

/**
 * Offline dark tactical street map backdrop matching the Crimson & Coal reference style.
 *
 * Uses zero external paid map APIs and works reliably 100% offline during emergencies.
 * Includes proper map attribution at the bottom corner.
 */
@Composable
fun DarkTacticalMapBackdrop(
    attributionText: String = "Offline Tactical Vector Map • ResQMesh Schematic",
    modifier: Modifier = Modifier,
    overlayContent: DrawScope.() -> Unit = {}
) {
    Box(modifier = modifier.fillMaxSize()) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height

            // 1. Deep coal-black base
            drawRect(color = CoalBlack)

            // 2. Subtle dark maroon terrain glow pockets (matching reference street-map shading)
            drawRect(
                brush = Brush.radialGradient(
                    colors = listOf(
                        CrimsonMaroon.copy(alpha = 0.55f),
                        CrimsonDark.copy(alpha = 0.18f),
                        Color.Transparent
                    ),
                    center = Offset(w * 0.68f, h * 0.25f),
                    radius = w * 0.85f
                )
            )
            drawRect(
                brush = Brush.radialGradient(
                    colors = listOf(
                        CrimsonMaroon.copy(alpha = 0.45f),
                        Color.Transparent
                    ),
                    center = Offset(w * 0.22f, h * 0.72f),
                    radius = w * 0.75f
                )
            )

            // 3. Subtle city-block polygons and street grid
            val minorRoadColor = Color(0xFF1A1518)
            val majorRoadColor = Color(0xFF281216)
            val arterialAccentColor = CrimsonDark.copy(alpha = 0.32f)

            // Horizontal & angled minor street grid
            val rows = 14
            for (i in 1 until rows) {
                val y = h * (i / rows.toFloat())
                drawLine(
                    color = minorRoadColor,
                    start = Offset(0f, y),
                    end = Offset(w, y + (if (i % 2 == 0) 28f else -22f)),
                    strokeWidth = 2.2f
                )
            }

            // Vertical & angled minor street grid
            val cols = 9
            for (j in 1 until cols) {
                val x = w * (j / cols.toFloat())
                drawLine(
                    color = minorRoadColor,
                    start = Offset(x, 0f),
                    end = Offset(x + (if (j % 2 == 0) -30f else 24f), h),
                    strokeWidth = 2.2f
                )
            }

            // Winding arterial roads matching reference texture
            val arterial1 = Path().apply {
                moveTo(-w * 0.1f, h * 0.18f)
                cubicTo(w * 0.35f, h * 0.28f, w * 0.55f, h * 0.08f, w * 1.1f, h * 0.32f)
            }
            drawPath(arterial1, color = majorRoadColor, style = androidx.compose.ui.graphics.drawscope.Stroke(width = 6f, cap = StrokeCap.Round))
            drawPath(arterial1, color = arterialAccentColor, style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.5f, cap = StrokeCap.Round))

            val arterial2 = Path().apply {
                moveTo(w * 0.18f, -h * 0.05f)
                cubicTo(w * 0.32f, h * 0.35f, w * 0.12f, h * 0.65f, w * 0.48f, h * 1.05f)
            }
            drawPath(arterial2, color = majorRoadColor, style = androidx.compose.ui.graphics.drawscope.Stroke(width = 5.5f, cap = StrokeCap.Round))
            drawPath(arterial2, color = arterialAccentColor, style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.4f, cap = StrokeCap.Round))

            val arterial3 = Path().apply {
                moveTo(-w * 0.05f, h * 0.68f)
                cubicTo(w * 0.38f, h * 0.56f, w * 0.68f, h * 0.78f, w * 1.08f, h * 0.54f)
            }
            drawPath(arterial3, color = majorRoadColor, style = androidx.compose.ui.graphics.drawscope.Stroke(width = 5f, cap = StrokeCap.Round))
            drawPath(arterial3, color = CrimsonPrimary.copy(alpha = 0.16f), style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.2f, cap = StrokeCap.Round))

            val arterial4 = Path().apply {
                moveTo(w * 0.78f, -h * 0.05f)
                cubicTo(w * 0.62f, h * 0.42f, w * 0.85f, h * 0.72f, w * 0.68f, h * 1.05f)
            }
            drawPath(arterial4, color = majorRoadColor, style = androidx.compose.ui.graphics.drawscope.Stroke(width = 4.5f, cap = StrokeCap.Round))

            // Caller-supplied dynamic map markers, ripples, and route arrows
            overlayContent()
        }

        // Map attribution (required by implementation spec)
        Text(
            text = attributionText,
            fontSize = 8.sp,
            fontFamily = FontFamily.Monospace,
            color = TextMuted.copy(alpha = 0.65f),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 8.dp, bottom = 4.dp)
        )
    }
}
