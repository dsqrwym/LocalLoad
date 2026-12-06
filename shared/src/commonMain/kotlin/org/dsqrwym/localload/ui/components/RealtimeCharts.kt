package org.dsqrwym.localload.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import io.github.composefluent.FluentTheme
import io.github.composefluent.component.Text
import io.github.composefluent.surface.Card
import org.dsqrwym.localload.engine.metrics.PercentilePoint
import org.dsqrwym.localload.format.HumanFormatter
import org.dsqrwym.localload.shared.resources.Res
import org.dsqrwym.localload.shared.resources.chart_waiting
import org.dsqrwym.localload.ui.theme.ChartColors
import org.dsqrwym.localload.viewmodel.LiveChartPoint
import org.jetbrains.compose.resources.stringResource
import kotlin.math.abs

data class ChartSeries(
    val label: String,
    val color: Color,
    val points: List<Pair<Double, Double>>,
    val fillArea: Boolean = false,
)

@Composable
fun LiveRpsChartCard(
    title: String,
    points: List<LiveChartPoint>,
    modifier: Modifier = Modifier,
) {
    val maxY = points.maxOfOrNull { it.rps }?.coerceAtLeast(1.0) ?: 1.0
    LineChartCard(
        title = title,
        series = if (points.isEmpty()) {
            emptyList()
        } else {
            listOf(
                ChartSeries(
                    label = "RPS",
                    color = ChartColors.Rps,
                    points = points.map { it.elapsedMs / 1_000.0 to it.rps },
                    fillArea = true,
                )
            )
        },
        maxYLabel = HumanFormatter.formatRps(maxY),
        midYLabel = HumanFormatter.formatRps(maxY / 2.0),
        xFormatter = { "${HumanFormatter.formatFixed(it, 1)}s" },
        yFormatter = { HumanFormatter.formatRps(it) },
        modifier = modifier,
    )
}

@Composable
fun LiveLatencyChartCard(
    title: String,
    points: List<LiveChartPoint>,
    modifier: Modifier = Modifier,
) {
    val maxMs = points.maxOfOrNull { maxOf(it.p50Ms, it.p95Ms, it.p99Ms) }?.coerceAtLeast(0.1) ?: 1.0
    LineChartCard(
        title = title,
        series = if (points.isEmpty()) {
            emptyList()
        } else {
            listOf(
                ChartSeries("P50", ChartColors.P50, points.map { it.elapsedMs / 1_000.0 to it.p50Ms }),
                ChartSeries("P95", ChartColors.P95, points.map { it.elapsedMs / 1_000.0 to it.p95Ms }),
                ChartSeries("P99", ChartColors.P99, points.map { it.elapsedMs / 1_000.0 to it.p99Ms }),
            )
        },
        maxYLabel = "${HumanFormatter.formatFixed(maxMs, 2)} ms",
        midYLabel = "${HumanFormatter.formatFixed(maxMs / 2.0, 2)} ms",
        xFormatter = { "${HumanFormatter.formatFixed(it, 1)}s" },
        yFormatter = { "${HumanFormatter.formatFixed(it, 2)} ms" },
        modifier = modifier,
    )
}

@Composable
fun PercentileCurveCard(
    title: String,
    seriesList: List<Pair<String, List<PercentilePoint>>>,
    colors: List<Color>,
    modifier: Modifier = Modifier,
) {
    val nonEmpty = seriesList.filter { it.second.isNotEmpty() }
    val maxMs = nonEmpty
        .flatMap { it.second }
        .maxOfOrNull { it.latencyNs.toDouble() / 1_000_000.0 }
        ?.coerceAtLeast(0.1) ?: 1.0

    val chartSeries = nonEmpty.mapIndexed { idx, (label, pts) ->
        ChartSeries(
            label = label,
            color = colors.getOrElse(idx) { ChartColors.Rps },
            points = pts.mapIndexed { i, pt ->
                val x = if (pts.size <= 1) 1.0 else i.toDouble() / (pts.size - 1).toDouble()
                x to (pt.latencyNs.toDouble() / 1_000_000.0)
            },
            fillArea = nonEmpty.size == 1,
        )
    }

    LineChartCard(
        title = title,
        series = chartSeries,
        maxYLabel = "${HumanFormatter.formatFixed(maxMs, 2)} ms",
        midYLabel = "${HumanFormatter.formatFixed(maxMs / 2.0, 2)} ms",
        xFormatter = { "${HumanFormatter.formatFixed(it * 100.0, 1)}%" },
        yFormatter = { "${HumanFormatter.formatFixed(it, 2)} ms" },
        modifier = modifier,
    )
}

@Composable
private fun LineChartCard(
    title: String,
    series: List<ChartSeries>,
    maxYLabel: String,
    midYLabel: String,
    xFormatter: (Double) -> String,
    yFormatter: (Double) -> String,
    modifier: Modifier = Modifier,
) {
    val gridColor = FluentTheme.colors.stroke.divider.default
    val labelColor = FluentTheme.colors.text.text.secondary
    val crosshairColor = FluentTheme.colors.text.text.tertiary
    var hoverFraction by remember(series) { mutableStateOf<Float?>(null) }

    val allPoints = remember(series) { series.flatMap { it.points } }
    val hasData = series.isNotEmpty() && allPoints.isNotEmpty()
    val minX = remember(allPoints) { allPoints.minOfOrNull { it.first } ?: 0.0 }
    val maxX = remember(allPoints, minX) {
        val raw = allPoints.maxOfOrNull { it.first } ?: 1.0
        if (raw <= minX) minX + 1.0 else raw
    }
    val hoverXValue = hoverFraction?.let { frac -> minX + frac.toDouble() * (maxX - minX) }

    Card(modifier = modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = title,
                    style = FluentTheme.typography.bodyStrong,
                    color = FluentTheme.colors.text.text.primary,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (hoverXValue != null && hasData) {
                        Text(
                            text = xFormatter(hoverXValue),
                            style = FluentTheme.typography.caption,
                            color = FluentTheme.colors.text.accent.primary,
                        )
                    }
                    for (s in series) {
                        val hoverPoint = hoverXValue?.let { targetX -> findNearestPoint(s.points, targetX) }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .background(s.color, CircleShape)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = if (hoverPoint != null) "${s.label}: ${yFormatter(hoverPoint.second)}" else s.label,
                                style = FluentTheme.typography.caption,
                                color = if (hoverPoint != null) FluentTheme.colors.text.text.primary else labelColor,
                            )
                        }
                    }
                }
            }

            if (!hasData) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(140.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = stringResource(Res.string.chart_waiting),
                        style = FluentTheme.typography.caption,
                        color = labelColor,
                    )
                }
            } else {
                val maxY = allPoints.maxOf { it.second }.coerceAtLeast(1e-6)
                val dashEffect = remember { PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f) }

                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(150.dp),
                    ) {
                        Column(
                            modifier = Modifier
                                .width(68.dp)
                                .height(150.dp)
                                .padding(end = 6.dp),
                            verticalArrangement = Arrangement.SpaceBetween,
                            horizontalAlignment = Alignment.End,
                        ) {
                            Text(maxYLabel, style = FluentTheme.typography.caption, color = labelColor, maxLines = 1)
                            Text(midYLabel, style = FluentTheme.typography.caption, color = labelColor, maxLines = 1)
                            Text("0", style = FluentTheme.typography.caption, color = labelColor, maxLines = 1)
                        }
                        Canvas(
                            modifier = Modifier
                                .fillMaxSize()
                                .pointerInput(series) {
                                    awaitPointerEventScope {
                                        while (true) {
                                            val event = awaitPointerEvent()
                                            val pos = event.changes.firstOrNull()?.position
                                            when (event.type) {
                                                PointerEventType.Move,
                                                PointerEventType.Enter,
                                                PointerEventType.Press -> {
                                                    if (pos != null && size.width > 0) {
                                                        hoverFraction = (pos.x / size.width.toFloat()).coerceIn(0f, 1f)
                                                    }
                                                }
                                                PointerEventType.Exit,
                                                PointerEventType.Release -> {
                                                    if (event.type == PointerEventType.Exit) {
                                                        hoverFraction = null
                                                    }
                                                }
                                                else -> Unit
                                            }
                                        }
                                    }
                                }
                        ) {
                            val w = size.width
                            val h = size.height

                            // 4 evenly spaced horizontal guide lines (top, 1/3, 2/3, bottom)
                            for (i in 0..3) {
                                val y = h * (i / 3f)
                                drawLine(
                                    color = gridColor,
                                    start = Offset(0f, y),
                                    end = Offset(w, y),
                                    strokeWidth = 1f,
                                )
                            }

                            for (s in series) {
                                if (s.points.isEmpty()) continue
                                val linePath = Path()
                                val fillPath = Path()
                                s.points.forEachIndexed { idx, (xVal, yVal) ->
                                    val x = (((xVal - minX) / (maxX - minX)).toFloat()).coerceIn(0f, 1f) * w
                                    val y = h - (((yVal / maxY).toFloat()).coerceIn(0f, 1f) * (h - 6f)) - 3f
                                    if (idx == 0) {
                                        linePath.moveTo(x, y)
                                        if (s.fillArea) {
                                            fillPath.moveTo(x, h)
                                            fillPath.lineTo(x, y)
                                        }
                                    } else {
                                        linePath.lineTo(x, y)
                                        if (s.fillArea) {
                                            fillPath.lineTo(x, y)
                                        }
                                    }
                                    if (s.points.size == 1) {
                                        drawCircle(color = s.color, radius = 4f, center = Offset(x, y))
                                    }
                                }
                                if (s.fillArea && s.points.size > 1) {
                                    val lastX = (((s.points.last().first - minX) / (maxX - minX)).toFloat()).coerceIn(0f, 1f) * w
                                    fillPath.lineTo(lastX, h)
                                    fillPath.close()
                                    drawPath(
                                        path = fillPath,
                                        brush = Brush.verticalGradient(
                                            colors = listOf(s.color.copy(alpha = 0.24f), s.color.copy(alpha = 0.02f)),
                                            startY = 0f,
                                            endY = h,
                                        ),
                                    )
                                }
                                if (s.points.size > 1) {
                                    drawPath(
                                        path = linePath,
                                        color = s.color,
                                        style = Stroke(width = 2.5f, cap = StrokeCap.Round, join = StrokeJoin.Round),
                                    )
                                }
                            }

                            // Hover crosshair and nearest sample dot markers
                            if (hoverXValue != null) {
                                val crosshairX = ((hoverXValue - minX) / (maxX - minX)).toFloat().coerceIn(0f, 1f) * w
                                drawLine(
                                    color = crosshairColor.copy(alpha = 0.7f),
                                    start = Offset(crosshairX, 0f),
                                    end = Offset(crosshairX, h),
                                    strokeWidth = 1.5f,
                                    pathEffect = dashEffect,
                                )
                                for (s in series) {
                                    val nearest = findNearestPoint(s.points, hoverXValue) ?: continue
                                    val px = (((nearest.first - minX) / (maxX - minX)).toFloat()).coerceIn(0f, 1f) * w
                                    val py = h - (((nearest.second / maxY).toFloat()).coerceIn(0f, 1f) * (h - 6f)) - 3f
                                    drawCircle(color = s.color.copy(alpha = 0.28f), radius = 8f, center = Offset(px, py))
                                    drawCircle(color = s.color, radius = 4f, center = Offset(px, py))
                                }
                            }
                        }
                    }

                    // X-axis range labels
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 68.dp, top = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(xFormatter(minX), style = FluentTheme.typography.caption, color = labelColor)
                        Text(xFormatter((minX + maxX) / 2.0), style = FluentTheme.typography.caption, color = labelColor)
                        Text(xFormatter(maxX), style = FluentTheme.typography.caption, color = labelColor)
                    }
                }
            }
        }
    }
}

private fun findNearestPoint(
    points: List<Pair<Double, Double>>,
    targetX: Double,
): Pair<Double, Double>? {
    if (points.isEmpty()) return null
    var best = points[0]
    var bestDist = abs(points[0].first - targetX)
    for (i in 1 until points.size) {
        val dist = abs(points[i].first - targetX)
        if (dist < bestDist) {
            best = points[i]
            bestDist = dist
        }
    }
    return best
}
