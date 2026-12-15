package com.hayderameen.accountant.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hayderameen.accountant.ui.formatMoney
import com.hayderameen.accountant.ui.theme.Palette
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow

/** Same series colours as the web charts. */
val ChartColors = listOf(
    Color(0xFF0A84FF), Color(0xFF30D158), Color(0xFFFF9F0A), Color(0xFFFF453A),
    Color(0xFF64D2FF), Color(0xFFBF5AF2), Color(0xFFFFD60A), Color(0xFF5E5CE6),
)

data class ChartSeries(val name: String, val color: Color, val values: List<Long?>)

private val axisColor = Color(0x12FFFFFF)
private val axisText = TextStyle(color = Color(0x73EBEBF5), fontSize = 9.sp)

/** 12345678 cents -> "123k", 250000 -> "2.5k" */
private fun compact(cents: Long): String {
    val v = abs(cents) / 100.0
    val sign = if (cents < 0) "-" else ""
    fun short(x: Double, unit: String) =
        (if (x < 10) String.format(Locale.US, "%.1f", x) else String.format(Locale.US, "%.0f", x))
            .removeSuffix(".0") + unit
    return sign + when {
        v >= 1_000_000_000 -> short(v / 1_000_000_000, "B")
        v >= 1_000_000 -> short(v / 1_000_000, "M")
        v >= 1_000 -> short(v / 1_000, "k")
        else -> String.format(Locale.US, "%.0f", v)
    }
}

/** A round axis maximum just above [max], whose quarters are round too. */
private fun niceMax(max: Long): Long {
    if (max <= 0) return 100
    val magnitude = 10.0.pow(floor10(max.toDouble()))
    val step = listOf(1.0, 2.0, 4.0, 6.0, 8.0, 10.0).first { it * magnitude >= max } * magnitude
    return ceil(step).toLong()
}

private fun floor10(v: Double) = kotlin.math.floor(log10(v))

/** Shared frame: y gridlines with labels, x labels thinned to fit, tap to select an index. */
@Composable
private fun ChartFrame(
    labels: List<String>,
    maxValue: Long,
    height: Dp,
    selected: Int?,
    onSelect: (Int?) -> Unit,
    plot: DrawScope.(left: Float, top: Float, width: Float, height: Float, yMax: Long, measurer: TextMeasurer) -> Unit,
) {
    val measurer = rememberTextMeasurer()
    val yMax = niceMax(maxValue)
    // The tap handler outlives recompositions: read the latest values through these.
    val currentSelected by rememberUpdatedState(selected)
    val currentOnSelect by rememberUpdatedState(onSelect)
    Canvas(
        Modifier
            .fillMaxWidth()
            .height(height)
            .pointerInput(labels.size) {
                detectTapGestures { pos ->
                    val left = 40.dp.toPx()
                    val width = size.width - left
                    if (labels.isEmpty() || pos.x < left) return@detectTapGestures currentOnSelect(null)
                    val index = ((pos.x - left) / width * labels.size).toInt().coerceIn(0, labels.size - 1)
                    currentOnSelect(if (index == currentSelected) null else index)
                }
            },
    ) {
        val left = 40.dp.toPx()
        val bottomPad = 18.dp.toPx()
        val top = 6.dp.toPx()
        val plotW = size.width - left
        val plotH = size.height - bottomPad - top

        for (i in 0..4) {
            val y = top + plotH - plotH * i / 4f
            drawLine(axisColor, Offset(left, y), Offset(size.width, y), strokeWidth = 1f)
            val text = measurer.measure(compact(yMax * i / 4), axisText)
            drawText(text, topLeft = Offset(left - text.size.width - 6.dp.toPx(), y - text.size.height / 2f))
        }

        if (selected != null && labels.isNotEmpty()) {
            val slot = plotW / labels.size
            drawRect(Color(0x14FFFFFF), Offset(left + slot * selected, top), Size(slot, plotH))
        }

        plot(left, top, plotW, plotH, yMax, measurer)

        if (labels.isNotEmpty()) {
            val slot = plotW / labels.size
            val widest = labels.maxOf { measurer.measure(it, axisText).size.width }.toFloat() + 8.dp.toPx()
            val every = max(1, ceil(widest / slot).toInt())
            labels.forEachIndexed { i, label ->
                if (i % every != 0) return@forEachIndexed
                val text = measurer.measure(label, axisText)
                val x = left + slot * i + slot / 2 - text.size.width / 2f
                drawText(text, topLeft = Offset(x.coerceIn(left, size.width - text.size.width), top + plotH + 4.dp.toPx()))
            }
        }
    }
}

@Composable
fun Legend(items: List<Pair<String, Color>>) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(top = 6.dp)) {
        items.forEach { (name, color) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(8.dp).background(color, CircleShape))
                Text(name, color = Palette.paperMuted, fontSize = 11.sp, modifier = Modifier.padding(start = 5.dp))
            }
        }
    }
}

/** Values of the tapped bucket, under the chart. */
@Composable
private fun SelectionLine(label: String?, series: List<ChartSeries>, index: Int?, currency: String) {
    if (index == null || label == null) {
        Text("Tap the chart for details", color = Palette.mist, fontSize = 11.sp, modifier = Modifier.padding(top = 4.dp))
        return
    }
    Column(Modifier.padding(top = 4.dp)) {
        Text(label, color = Palette.paper, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        series.forEach { s ->
            val v = s.values.getOrNull(index) ?: 0L
            Text("${s.name}: ${formatMoney(v, currency)}", color = s.color, fontSize = 12.sp)
        }
    }
}

/** Grouped vertical bars, one group per label. */
@Composable
fun BarChart(labels: List<String>, series: List<ChartSeries>, currency: String, height: Dp = 220.dp) {
    var selected by remember(labels) { mutableStateOf<Int?>(null) }
    val maxValue = series.flatMap { it.values }.maxOfOrNull { it ?: 0L } ?: 0L
    Column {
        ChartFrame(labels, maxValue, height, selected, { selected = it }) { left, top, w, h, yMax, _ ->
            if (labels.isEmpty()) return@ChartFrame
            val slot = w / labels.size
            val groupW = slot * 0.8f
            val barW = groupW / series.size
            val radius = CornerRadius(minOf(4.dp.toPx(), barW / 2))
            labels.indices.forEach { i ->
                series.forEachIndexed { s, data ->
                    val v = data.values.getOrNull(i) ?: 0L
                    if (v <= 0) return@forEachIndexed
                    val barH = h * v / yMax.toFloat()
                    val x = left + slot * i + (slot - groupW) / 2 + barW * s
                    drawRoundRect(
                        data.color,
                        topLeft = Offset(x, top + h - barH),
                        size = Size(max(1f, barW - 1.dp.toPx()), barH),
                        cornerRadius = radius,
                    )
                }
            }
        }
        Legend(series.map { it.name to it.color })
        SelectionLine(selected?.let { labels.getOrNull(it) }, series, selected, currency)
    }
}

/** One line per series; null values are skipped (gaps joined). */
@Composable
fun LineChart(labels: List<String>, series: List<ChartSeries>, currency: String, height: Dp = 230.dp) {
    var selected by remember(labels) { mutableStateOf<Int?>(null) }
    val maxValue = series.flatMap { it.values }.maxOfOrNull { it ?: 0L } ?: 0L
    Column {
        ChartFrame(labels, maxValue, height, selected, { selected = it }) { left, top, w, h, yMax, _ ->
            if (labels.isEmpty()) return@ChartFrame
            val slot = w / labels.size
            series.forEach { data ->
                val path = Path()
                var started = false
                data.values.forEachIndexed { i, v ->
                    if (v == null) return@forEachIndexed
                    val x = left + slot * i + slot / 2
                    val y = top + h - h * v / yMax.toFloat()
                    if (!started) path.moveTo(x, y).also { started = true } else path.lineTo(x, y)
                }
                drawPath(path, data.color, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round))
                if (labels.size == 1) {
                    data.values.firstOrNull()?.let { v ->
                        drawCircle(data.color, 3.dp.toPx(), Offset(left + slot / 2, top + h - h * v / yMax.toFloat()))
                    }
                }
            }
            selected?.let { i ->
                series.forEach { data ->
                    val v = data.values.getOrNull(i) ?: return@forEach
                    drawCircle(data.color, 3.5.dp.toPx(), Offset(left + slot * i + slot / 2, top + h - h * v / yMax.toFloat()))
                }
            }
        }
        Legend(series.map { it.name to it.color })
        SelectionLine(selected?.let { labels.getOrNull(it) }, series, selected, currency)
    }
}

data class Slice(val name: String, val amount: Long, val color: Color)

/** Donut with a legend listing every slice and its amount. */
@Composable
fun DonutChart(slices: List<Slice>, currency: String) {
    val data = slices.filter { it.amount > 0 }
    if (data.isEmpty()) {
        EmptyText("No data for this period.")
        return
    }
    val total = data.sumOf { it.amount }.toFloat()
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.fillMaxWidth().height(170.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.size(156.dp)) {
                val stroke = 28.dp.toPx()
                val gap = if (data.size > 1) 1.5f else 0f
                var start = -90f
                data.forEach { slice ->
                    val sweep = 360f * slice.amount / total
                    drawArc(
                        slice.color,
                        startAngle = start + gap / 2,
                        sweepAngle = max(0.5f, sweep - gap),
                        useCenter = false,
                        topLeft = Offset(stroke / 2, stroke / 2),
                        size = Size(size.width - stroke, size.height - stroke),
                        style = Stroke(width = stroke),
                    )
                    start += sweep
                }
            }
        }
        data.forEach { slice ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(9.dp).background(slice.color, CircleShape))
                Text(
                    slice.name,
                    color = Palette.paperMuted,
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(start = 8.dp),
                )
                Text(
                    "${formatMoney(slice.amount, currency)} · ${(slice.amount * 100 / total).toInt()}%",
                    color = Palette.paper,
                    fontSize = 13.sp,
                )
            }
        }
    }
}
