package com.parkar.ai.ui.theme

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Section 22 Color System:
 * Background: #0B1420
 * Surface: #112438
 * Primary green: #B6FF35
 * Yellow: #FFD43B
 * Blue: #42A5F5
 * White: #FFFFFF
 * Secondary text: #A5B1BE
 */
object ParkarColors {
    val BgPrimary = Color(0xFF0B1420)
    val BgSecondary = Color(0xFF0E1B2B)
    val CardBg = Color(0xFF112438)
    val CardBorder = Color(0xFF1E3752)
    val AccentGreen = Color(0xFFB6FF35)
    val VerifiedGreen = Color(0xFF22C55E)
    val AccentYellow = Color(0xFFFFD43B)
    val TextPrimary = Color(0xFFFFFFFF)
    val TextSecondary = Color(0xFFA5B1BE)
    val RestrictedRed = Color(0xFFFF4D4D)
    val NavigationBlue = Color(0xFF42A5F5)
    val UnknownGrey = Color(0xFF7A8699)
}

@Composable
fun GreenPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.fillMaxWidth().height(50.dp),
        shape = RoundedCornerShape(25.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = ParkarColors.AccentGreen,
            contentColor = ParkarColors.BgPrimary,
            disabledContainerColor = ParkarColors.AccentGreen.copy(alpha = 0.4f),
        ),
    ) {
        Text(text = text, fontWeight = FontWeight.ExtraBold, fontSize = 15.sp)
    }
}

@Composable
fun StatusChipBadge(
    label: String,
    color: Color,
) {
    Box(
        modifier = Modifier
            .background(color.copy(alpha = 0.16f), RoundedCornerShape(8.dp))
            .border(1.dp, color.copy(alpha = 0.55f), RoundedCornerShape(8.dp))
            .padding(horizontal = 8.dp, vertical = 3.dp),
    ) {
        Text(label, color = color, fontSize = 10.sp, fontWeight = FontWeight.ExtraBold)
    }
}

@Composable
fun CitySkylineRoadGraphic(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        drawRect(
            brush = Brush.verticalGradient(
                colors = listOf(Color.Transparent, ParkarColors.AccentGreen.copy(alpha = 0.12f), ParkarColors.BgPrimary),
            )
        )
        val bColor = ParkarColors.CardBg
        val blocks = listOf(
            0.05f to 0.40f, 0.13f to 0.52f, 0.22f to 0.34f,
            0.66f to 0.46f, 0.76f to 0.56f, 0.86f to 0.38f,
        )
        blocks.forEach { (xPct, hPct) ->
            drawRect(
                color = bColor,
                topLeft = Offset(w * xPct, h * (0.68f - hPct * 0.45f)),
                size = Size(w * 0.06f, h * hPct * 0.45f),
            )
        }
        drawArc(
            color = Color(0xFF16304B),
            startAngle = 180f,
            sweepAngle = 180f,
            useCenter = true,
            topLeft = Offset(w * 0.39f, h * 0.24f),
            size = Size(w * 0.22f, h * 0.36f),
        )
        drawRect(
            color = Color(0xFF16304B),
            topLeft = Offset(w * 0.36f, h * 0.42f),
            size = Size(w * 0.28f, h * 0.26f),
        )
        val p1 = Path().apply {
            moveTo(w * 0.12f, h)
            quadraticTo(w * 0.48f, h * 0.62f, w * 0.52f, h * 0.68f)
        }
        val p2 = Path().apply {
            moveTo(w * 0.88f, h)
            quadraticTo(w * 0.56f, h * 0.64f, w * 0.52f, h * 0.68f)
        }
        drawPath(p1, color = ParkarColors.AccentGreen.copy(alpha = 0.8f), style = Stroke(width = 7f, cap = StrokeCap.Round))
        drawPath(p2, color = ParkarColors.NavigationBlue.copy(alpha = 0.65f), style = Stroke(width = 5f, cap = StrokeCap.Round))
    }
}
