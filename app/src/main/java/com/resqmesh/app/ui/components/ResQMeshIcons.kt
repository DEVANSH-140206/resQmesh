package com.resqmesh.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Built-in tactical emergency icons drawn with Canvas.
 * Guaranteed 100% dependency-free, zero font dependencies, razor-sharp on all screen densities.
 */
@Composable
fun IconBack(
    tint: Color,
    size: Dp = 20.dp,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val stroke = w * 0.12f

        // Arrow head and stem: <-
        val path = Path().apply {
            moveTo(w * 0.45f, h * 0.25f)
            lineTo(w * 0.2f, h * 0.5f)
            lineTo(w * 0.45f, h * 0.75f)
        }
        drawPath(
            path = path,
            color = tint,
            style = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
        drawLine(
            color = tint,
            start = Offset(w * 0.22f, h * 0.5f),
            end = Offset(w * 0.8f, h * 0.5f),
            strokeWidth = stroke,
            cap = StrokeCap.Round
        )
    }
}

@Composable
fun IconHome(
    tint: Color,
    size: Dp = 22.dp,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val stroke = w * 0.1f

        // House roof
        val roof = Path().apply {
            moveTo(w * 0.15f, h * 0.5f)
            lineTo(w * 0.5f, h * 0.18f)
            lineTo(w * 0.85f, h * 0.5f)
        }
        drawPath(
            path = roof,
            color = tint,
            style = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )

        // House walls
        val walls = Path().apply {
            moveTo(w * 0.25f, h * 0.45f)
            lineTo(w * 0.25f, h * 0.82f)
            lineTo(w * 0.75f, h * 0.82f)
            lineTo(w * 0.75f, h * 0.45f)
        }
        drawPath(
            path = walls,
            color = tint,
            style = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
    }
}

@Composable
fun IconMesh(
    tint: Color,
    size: Dp = 22.dp,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val nodeRadius = w * 0.12f
        val stroke = w * 0.08f

        val topNode = Offset(w * 0.5f, h * 0.22f)
        val leftNode = Offset(w * 0.22f, h * 0.75f)
        val rightNode = Offset(w * 0.78f, h * 0.75f)

        // Connecting mesh branches
        drawLine(color = tint.copy(alpha = 0.6f), start = topNode, end = leftNode, strokeWidth = stroke)
        drawLine(color = tint.copy(alpha = 0.6f), start = topNode, end = rightNode, strokeWidth = stroke)
        drawLine(color = tint.copy(alpha = 0.6f), start = leftNode, end = rightNode, strokeWidth = stroke)

        // Node circles
        drawCircle(color = tint, radius = nodeRadius, center = topNode)
        drawCircle(color = tint, radius = nodeRadius, center = leftNode)
        drawCircle(color = tint, radius = nodeRadius, center = rightNode)
    }
}

@Composable
fun IconAlerts(
    tint: Color,
    size: Dp = 22.dp,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val stroke = w * 0.1f

        // Warning triangle
        val triangle = Path().apply {
            moveTo(w * 0.5f, h * 0.18f)
            lineTo(w * 0.88f, h * 0.82f)
            lineTo(w * 0.12f, h * 0.82f)
            close()
        }
        drawPath(
            path = triangle,
            color = tint,
            style = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )

        // Exclamation mark
        drawLine(
            color = tint,
            start = Offset(w * 0.5f, h * 0.42f),
            end = Offset(w * 0.5f, h * 0.62f),
            strokeWidth = stroke * 1.1f,
            cap = StrokeCap.Round
        )
        drawCircle(
            color = tint,
            radius = stroke * 0.7f,
            center = Offset(w * 0.5f, h * 0.73f)
        )
    }
}

@Composable
fun IconGateway(
    tint: Color,
    size: Dp = 22.dp,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val stroke = w * 0.09f

        // Uplink tower / broadcast waves
        // Vertical antenna pole
        drawLine(
            color = tint,
            start = Offset(w * 0.5f, h * 0.4f),
            end = Offset(w * 0.5f, h * 0.85f),
            strokeWidth = stroke,
            cap = StrokeCap.Round
        )
        // Tower base
        drawLine(
            color = tint,
            start = Offset(w * 0.3f, h * 0.85f),
            end = Offset(w * 0.7f, h * 0.85f),
            strokeWidth = stroke,
            cap = StrokeCap.Round
        )
        // Center transmitter sphere
        drawCircle(color = tint, radius = w * 0.1f, center = Offset(w * 0.5f, h * 0.35f))

        // Uplink broadcast waves
        val waveLeft = Path().apply {
            moveTo(w * 0.28f, h * 0.2f)
            quadraticTo(w * 0.2f, h * 0.35f, w * 0.28f, h * 0.5f)
        }
        val waveRight = Path().apply {
            moveTo(w * 0.72f, h * 0.2f)
            quadraticTo(w * 0.8f, h * 0.35f, w * 0.72f, h * 0.5f)
        }
        drawPath(waveLeft, tint, style = Stroke(stroke, cap = StrokeCap.Round))
        drawPath(waveRight, tint, style = Stroke(stroke, cap = StrokeCap.Round))
    }
}

@Composable
fun IconSettings(
    tint: Color,
    size: Dp = 22.dp,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val stroke = w * 0.1f

        // Slider track 1
        drawLine(color = tint, start = Offset(w * 0.15f, h * 0.3f), end = Offset(w * 0.85f, h * 0.3f), strokeWidth = stroke, cap = StrokeCap.Round)
        drawCircle(color = tint, radius = w * 0.12f, center = Offset(w * 0.35f, h * 0.3f))

        // Slider track 2
        drawLine(color = tint, start = Offset(w * 0.15f, h * 0.7f), end = Offset(w * 0.85f, h * 0.7f), strokeWidth = stroke, cap = StrokeCap.Round)
        drawCircle(color = tint, radius = w * 0.12f, center = Offset(w * 0.65f, h * 0.7f))
    }
}

@Composable
fun IconLocationPin(
    tint: Color,
    size: Dp = 18.dp,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val stroke = w * 0.11f

        val pinPath = Path().apply {
            moveTo(w * 0.5f, h * 0.9f)
            cubicTo(w * 0.25f, h * 0.6f, w * 0.15f, h * 0.45f, w * 0.15f, h * 0.35f)
            cubicTo(w * 0.15f, h * 0.15f, w * 0.85f, h * 0.15f, w * 0.85f, h * 0.35f)
            cubicTo(w * 0.85f, h * 0.45f, w * 0.75f, h * 0.6f, w * 0.5f, h * 0.9f)
            close()
        }
        drawPath(pinPath, color = tint, style = Stroke(stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
        drawCircle(color = tint, radius = w * 0.12f, center = Offset(w * 0.5f, h * 0.35f))
    }
}

@Composable
fun IconRoute(
    tint: Color,
    size: Dp = 22.dp,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val stroke = w * 0.1f

        // Node A
        drawCircle(color = tint, radius = w * 0.12f, center = Offset(w * 0.25f, h * 0.25f))
        // Node B
        drawCircle(color = tint, radius = w * 0.12f, center = Offset(w * 0.75f, h * 0.5f))
        // Node C
        drawCircle(color = tint, radius = w * 0.12f, center = Offset(w * 0.25f, h * 0.75f))

        // Route line connecting them
        val path = Path().apply {
            moveTo(w * 0.25f, h * 0.25f)
            lineTo(w * 0.75f, h * 0.5f)
            lineTo(w * 0.25f, h * 0.75f)
        }
        drawPath(path, color = tint, style = Stroke(stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

