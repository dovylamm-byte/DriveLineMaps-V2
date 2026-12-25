package com.dovy.carlauncher.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dovy.carlauncher.data.Units
import com.dovy.carlauncher.nav.ExitSign
import com.dovy.carlauncher.nav.Lane
import kotlin.math.cos
import kotlin.math.sin

/** Speed-limit sign: US-style white rectangle in mph, European red circle in km/h. [height] sets its size. */
@Composable
fun LimitSign(limitKmh: Int, height: Dp, modifier: Modifier = Modifier, estimated: Boolean = false) {
    val v = Units.speedFromKmh(limitKmh)
    // an estimate (road has no posted limit in the map) is drawn faded so it isn't mistaken for a real sign
    @Suppress("NAME_SHADOWING") val modifier = if (estimated) modifier.alpha(0.45f) else modifier
    if (Units.metric) {
        Box(
            modifier.size(height).clip(CircleShape).background(Color.White).border(height * 0.12f, Color(0xFFD32F2F), CircleShape),
            contentAlignment = Alignment.Center,
        ) { Text("$v", color = Color.Black, fontWeight = FontWeight.Bold, fontSize = (height.value * 0.38f).sp) }
    } else {
        Column(
            modifier.width(height * 0.8f).clip(RoundedCornerShape(height * 0.1f)).background(Color.White)
                .border(height * 0.04f, Color.Black, RoundedCornerShape(height * 0.1f)).padding(vertical = height * 0.06f),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("SPEED\nLIMIT", color = Color.Black, fontSize = (height.value * 0.12f).sp, lineHeight = (height.value * 0.13f).sp,
                fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            Text("$v", color = Color.Black, fontSize = (height.value * 0.42f).sp, lineHeight = (height.value * 0.44f).sp, fontWeight = FontWeight.Bold)
        }
    }
}

/** Green highway sign for an exit ramp. */
@Composable
fun ExitSignView(sign: ExitSign, modifier: Modifier = Modifier) {
    val green = Color(0xFF0B6B3A)
    Column(modifier.widthIn(max = 430.dp)) {
        if (sign.exit.isNotEmpty()) {
            Text("EXIT ${sign.exit}", Modifier.padding(start = 10.dp).clip(RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp))
                .background(green).border(1.dp, Color.White, RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp))
                .padding(horizontal = 10.dp, vertical = 2.dp), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        }
        Column(
            Modifier.clip(RoundedCornerShape(8.dp)).background(green).border(2.dp, Color.White, RoundedCornerShape(8.dp))
                .padding(horizontal = 14.dp, vertical = 8.dp),
        ) {
            if (sign.refs.isNotEmpty()) Text(sign.refs, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (sign.toward.isNotEmpty()) Text(sign.toward, color = Color.White, fontSize = 17.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

private fun angleFor(t: String): Float? = when (t) {
    "through", "none" -> 0f
    "slight_left" -> -40f; "left" -> -90f; "sharp_left" -> -135f; "reverse" -> -180f
    "slight_right" -> 40f; "right" -> 90f; "sharp_right" -> 135f
    "merge_to_left" -> -25f; "merge_to_right" -> 25f
    else -> null
}

/** One lane: its painted arrows, bright when it's a lane to be in. */
@Composable
fun LaneArrow(lane: Lane, size: Dp) {
    val col = if (lane.recommended) Color.White else Color.White.copy(alpha = 0.3f)
    Canvas(Modifier.size(size)) {
        val w = this.size.width; val h = this.size.height
        val sw = w * 0.11f
        val base = Offset(w / 2, h * 0.96f)
        val bend = Offset(w / 2, h * 0.52f)
        for (t in lane.turns) {
            val a = angleFor(t) ?: continue
            val rad = Math.toRadians(a.toDouble())
            val len = if (a == 0f) h * 0.42f else h * 0.34f
            val end = if (a == -180f) Offset(w * 0.22f, h * 0.72f)
                else Offset(bend.x + (sin(rad) * len).toFloat(), bend.y - (cos(rad) * len).toFloat())
            val path = Path().apply {
                moveTo(base.x, base.y); lineTo(bend.x, bend.y)
                if (a == -180f) { quadraticBezierTo(bend.x, h * 0.18f, w * 0.22f, h * 0.45f); lineTo(end.x, end.y) } else lineTo(end.x, end.y)
            }
            drawPath(path, col, style = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
            // arrow head pointing along the last stretch
            val dir = if (a == -180f) Math.toRadians(180.0) else rad
            val hx = sin(dir).toFloat(); val hy = -cos(dir).toFloat()
            val px = -hy; val py = hx
            val hs = w * 0.17f
            val tip = Offset(end.x + hx * hs * 0.6f, end.y + hy * hs * 0.6f)
            drawPath(Path().apply {
                moveTo(tip.x, tip.y)
                lineTo(end.x - hx * hs * 0.5f + px * hs, end.y - hy * hs * 0.5f + py * hs)
                lineTo(end.x - hx * hs * 0.5f - px * hs, end.y - hy * hs * 0.5f - py * hs)
                close()
            }, col)
        }
    }
}

@Composable
fun LaneRow(lanes: List<Lane>, modifier: Modifier = Modifier) {
    Row(
        modifier.clip(RoundedCornerShape(10.dp)).background(Color(0xFF0B1A2E)).border(1.dp, Color.White.copy(alpha = 0.25f), RoundedCornerShape(10.dp))
            .padding(horizontal = 6.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        lanes.forEachIndexed { i, l ->
            if (i > 0) Box(Modifier.width(1.dp).size(width = 1.dp, height = 40.dp).background(Color.White.copy(alpha = 0.25f)))
            LaneArrow(l, 40.dp)
        }
    }
}
