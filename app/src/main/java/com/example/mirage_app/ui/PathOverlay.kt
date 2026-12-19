package com.example.mirage_app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.mirage_app.Assessment
import com.example.mirage_app.CameraOptics
import com.example.mirage_app.GroundModel
import com.example.mirage_app.LiveSettings
import com.example.mirage_app.Tilt
import com.example.mirage_app.meters

private val PathColor = Color(0xFF00E5FF)
private val StopColor = Color(0xFFFF1744)
private val InPathColor = Color(0xFFFFC400)
private val OtherColor = Color(0xB3FFFFFF)
private val GuideColor = Color(0x80FFFFFF)
private val ZoneColor = Color(0x3300E5FF)
private const val FAR_M = 6

private fun Path.moveTo(point: Offset) = moveTo(point.x, point.y)

private fun Path.lineTo(point: Offset) = lineTo(point.x, point.y)

/**
 * ADAS-style walking corridor projected onto the floor with the live tilt, plus the boxes from the
 * last analysed frame: red = blocking, amber = in the path but beyond the stop line, white = ignored. The
 * shaded part of the corridor, up to the red stop line, is the stop zone.
 */
@Composable
fun PathOverlay(
    tilt: Tilt?,
    optics: CameraOptics,
    settings: LiveSettings,
    assessments: List<Assessment>,
    modifier: Modifier = Modifier,
) {
    val textMeasurer = rememberTextMeasurer()
    val labelStyle = TextStyle(color = Color.White, fontSize = 12.sp, background = Color(0x99000000))

    Canvas(modifier) {
        for (assessment in assessments) {
            val detection = assessment.detection
            val color = when {
                assessment.blocking -> StopColor
                assessment.inPath && assessment.ignoredBecause == null && !detection.isSurface -> InPathColor
                else -> OtherColor
            }
            val topLeft = Offset((detection.left * size.width).toFloat(), (detection.top * size.height).toFloat())
            val boxSize = Size(
                ((detection.right - detection.left) * size.width).toFloat(),
                ((detection.bottom - detection.top) * size.height).toFloat(),
            )
            drawRect(color, topLeft, boxSize, style = Stroke(2.dp.toPx()))
            // The floor contacts the decision used: where this object meets the ground.
            for ((x, y) in assessment.contacts) {
                drawCircle(color, radius = 2.dp.toPx(), center = Offset((x * size.width).toFloat(), (y * size.height).toFloat()))
            }
            val distance = assessment.distanceM?.let { " ${meters(it)}" }.orEmpty()
            // Say why something that reached the stop zone doesn't count (floors need no explaining).
            val why = assessment.ignoredBecause?.takeIf { it != "floor" }?.let { " ($it)" }.orEmpty()
            val label = "${detection.name}$distance$why"
            drawLabel(textMeasurer, label, topLeft, labelStyle)
        }

        val currentTilt = tilt ?: return@Canvas
        val ground = GroundModel(
            settings.heightM,
            currentTilt.pitchDeg.toDouble(),
            optics.focalPx(size.width.toDouble(), size.height.toDouble()),
            size.width.toDouble(),
            size.height.toDouble(),
        )
        val near = ground.distanceAtRow(size.height.toDouble()) ?: return@Canvas
        if (near >= FAR_M) return@Canvas
        val half = settings.pathWidthM / 2
        fun point(lateralM: Double, distanceM: Double) =
            Offset(ground.columnAt(lateralM, distanceM).toFloat(), ground.rowAt(distanceM).toFloat())

        for (side in listOf(-half, half)) {
            drawLine(PathColor, point(side, near), point(side, FAR_M.toDouble()), strokeWidth = 3.dp.toPx())
        }
        for (distance in 1..FAR_M) {
            if (distance <= near) continue
            val d = distance.toDouble()
            drawLine(GuideColor, point(-half, d), point(half, d), strokeWidth = 1.dp.toPx())
            drawLabel(textMeasurer, "$distance m", point(half, d) + Offset(4.dp.toPx(), -8.dp.toPx()), labelStyle)
        }
        if (settings.stopDistanceM > near) {
            val stop = settings.stopDistanceM
            // Shade the stop zone: only objects whose floor contacts land here can cause STOP.
            // Straight lines on the floor stay straight on screen, so the four corners are enough.
            val zone = Path().apply {
                moveTo(point(-half, near))
                lineTo(point(-half, stop))
                lineTo(point(half, stop))
                lineTo(point(half, near))
                close()
            }
            drawPath(zone, ZoneColor)
            drawLine(StopColor, point(-half, stop), point(half, stop), strokeWidth = 3.dp.toPx())
        }
    }
}

// drawText throws if its top-left leaves the canvas, so keep labels inside.
private fun DrawScope.drawLabel(textMeasurer: TextMeasurer, text: String, at: Offset, style: TextStyle) {
    val x = at.x.coerceAtMost(size.width - 80.dp.toPx()).coerceAtLeast(0f)
    val y = at.y.coerceAtMost(size.height - 20.dp.toPx()).coerceAtLeast(0f)
    drawText(textMeasurer, text, Offset(x, y), style, maxLines = 1)
}
