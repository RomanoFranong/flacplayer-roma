package dev.flacplayer.ui.screen

import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import kotlin.math.min

/** A small still picture of the whole device in one theme: face, screen and wheel. */
@Composable
internal fun ThemePreview(choice: ThemeChoice, modifier: Modifier) {
    val theme = themeFor(choice)
    // A moving face is shown as one frame of itself.
    val face = remember(choice) {
        val visual = theme.visual
        if (visual != null && Build.VERSION.SDK_INT >= 33) stillFrame(visual) else null
    }
    Canvas(modifier.semantics { contentDescription = "Preview of the ${choice.label} theme" }) {
        // A phone's shape, as large as fits.
        val height = min(size.height, size.width * 1.7f)
        val width = height / 1.7f
        translate((size.width - width) / 2, (size.height - height) / 2) {
            device(theme, Size(width, height), face)
        }
    }
}

@RequiresApi(33)
private fun stillFrame(visual: Visual): Pair<RuntimeShader, ShaderBrush> {
    val shader = visualShader(defaultMask, visual)
    shader.setFloatUniform("phase", 2.4f)
    shader.setFloatUniform("energy", 0.25f)
    shader.setFloatUniform("jitter", 1f, 1f)
    return shader to ShaderBrush(shader)
}

private fun DrawScope.device(theme: PlayerTheme, body: Size, face: Pair<RuntimeShader, ShaderBrush>?) {
    val w = body.width
    val corner = CornerRadius(w * 0.1f)
    if (face != null && Build.VERSION.SDK_INT >= 33) {
        face.first.setFloatUniform("size", w, body.height)
        drawRoundRect(face.second, size = body, cornerRadius = corner)
    } else {
        drawRoundRect(
            Brush.verticalGradient(listOf(theme.faceTop, theme.faceBottom), endY = body.height),
            size = body,
            cornerRadius = corner,
        )
    }
    drawRoundRect(Color(0x55808080), size = body, cornerRadius = corner, style = Stroke(1.5f))
    screen(theme, Offset(w * 0.08f, w * 0.1f), Size(w * 0.84f, w * 0.63f))
    wheel(theme, Offset(w / 2, body.height - w * 0.46f), w * 0.37f)
}

private fun DrawScope.screen(theme: PlayerTheme, at: Offset, area: Size) {
    val corner = CornerRadius(theme.bezelCorner * area.width / 300f)
    drawRoundRect(
        Brush.verticalGradient(listOf(theme.lcdBackground, theme.lcdBackgroundBottom), at.y, at.y + area.height),
        at,
        area,
        corner,
    )
    val bar = area.height * 0.14f
    if (theme.barTop != Color.Transparent) {
        drawRect(Brush.verticalGradient(listOf(theme.barTop, theme.barBottom), at.y, at.y + bar), at, Size(area.width, bar))
    }
    fun words(x: Float, y: Float, length: Float, color: Color) =
        drawRect(color, at + Offset(area.width * x, area.height * y), Size(area.width * length, area.height * 0.045f))
    words(0.36f, 0.05f, 0.28f, theme.lcdText)
    // Menu rows, the second one highlighted.
    val row = area.height * 0.155f
    drawRect(
        Brush.verticalGradient(
            listOf(theme.highlightTop, theme.highlightBottom),
            at.y + bar + row,
            at.y + bar + row * 2,
        ),
        at + Offset(0f, bar + row),
        Size(area.width, row),
    )
    listOf(0.42f, 0.55f, 0.36f, 0.48f, 0.3f).forEachIndexed { i, length ->
        words(0.07f, 0.19f + 0.155f * i, length, if (i == 1) theme.highlightText else theme.lcdText)
    }
    drawRoundRect(Color(0xFF15171A), at, area, corner, style = Stroke(theme.bezelWidth * area.width / 260f))
}

private fun DrawScope.wheel(theme: PlayerTheme, centre: Offset, radius: Float) {
    drawCircle(theme.wheelRing, radius, centre)
    drawCircle(theme.wheelOutline, radius, centre, style = Stroke(1f))
    val label = radius * 0.73f
    val places = listOf(Offset(0f, -label), Offset(label, 0f), Offset(0f, label), Offset(-label, 0f))
    if (theme.segmentedWheel) {
        drawCircle(theme.wheelInner, radius * 0.6f, centre)
        // The gaps between the four buttons.
        for (side in listOf(-1f, 1f)) {
            val reach = radius * 0.72f
            drawLine(theme.wheelOutline, centre, centre + Offset(side * reach, -reach), 1.5f)
            drawLine(theme.wheelOutline, centre, centre + Offset(side * reach, reach), 1.5f)
        }
        drawCircle(theme.wheelInner, radius * 0.6f, centre)
    }
    drawCircle(theme.wheelCenter, radius * 0.37f, centre)
    places.forEachIndexed { i, offset ->
        val mark = radius * 0.11f
        if (i == 0 && theme.outlineWheel) {
            // The grid that stands for MENU.
            for (x in 0..1) for (y in 0..1) {
                drawRect(
                    theme.wheelLabel,
                    centre + offset + Offset((x - 1) * mark * 0.8f, (y - 1) * mark * 0.8f),
                    Size(mark * 0.6f, mark * 0.6f),
                    style = Stroke(1f),
                )
            }
        } else {
            drawRect(theme.wheelLabel, centre + offset + Offset(-mark, -mark * 0.3f), Size(mark * 2, mark * 0.6f))
        }
    }
}
