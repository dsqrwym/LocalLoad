package org.dsqrwym.localload.ui.components

import androidx.compose.animation.core.snap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import io.github.composefluent.FluentTheme
import io.github.composefluent.component.Text
import io.github.composefluent.surface.Card
import io.github.koalaplot.core.gestures.GestureConfig
import io.github.koalaplot.core.line.AreaBaseline
import io.github.koalaplot.core.line.AreaPlot
import io.github.koalaplot.core.line.LinePlot
import io.github.koalaplot.core.style.AreaStyle
import io.github.koalaplot.core.style.Axis
import io.github.koalaplot.core.style.KoalaPlotTheme
import io.github.koalaplot.core.style.LineStyle
import io.github.koalaplot.core.xygraph.*
import org.dsqrwym.localload.engine.metrics.PercentilePoint
import org.dsqrwym.localload.format.HumanFormatter
import org.dsqrwym.localload.shared.resources.Res
import org.dsqrwym.localload.shared.resources.chart_waiting
import org.dsqrwym.localload.ui.preview.LocalLoadPreviewSurface
import org.dsqrwym.localload.ui.preview.PreviewFixtures
import org.dsqrwym.localload.ui.theme.ChartColors
import org.dsqrwym.localload.viewmodel.LiveChartPoint
import org.jetbrains.compose.resources.stringResource
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.pow

private const val MS_PER_SECOND = 1_000.0
private const val NS_PER_MS = 1_000_000.0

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
    val series = remember(points) {
        if (points.isEmpty()) {
            emptyList()
        } else {
            listOf(
                ChartSeries(
                    label = "RPS",
                    color = ChartColors.Rps,
                    points = points.map { (val elapsedMs, val rps) -> elapsedMs / MS_PER_SECOND to rps },
                    fillArea = true,
                )
            )
        }
    }
    LineChartCard(
        title = title,
        series = series,
        xFormatter = { "${HumanFormatter.formatFixed(it, 1)}s" },
        yFormatter = { HumanFormatter.formatRps(it) },
        interactiveZoomPan = false,
        modifier = modifier,
    )
}

@Composable
fun LiveLatencyChartCard(
    title: String,
    points: List<LiveChartPoint>,
    modifier: Modifier = Modifier,
) {
    val series = remember(points) {
        if (points.isEmpty()) {
            emptyList()
        } else {
            listOf(
                ChartSeries("P50", ChartColors.P50, points.map { (val elapsedMs, val p50Ms) -> elapsedMs / MS_PER_SECOND to p50Ms }),
                ChartSeries("P95", ChartColors.P95, points.map { (val elapsedMs, val p95Ms) -> elapsedMs / MS_PER_SECOND to p95Ms }),
                ChartSeries("P99", ChartColors.P99, points.map { (val elapsedMs, val p99Ms) -> elapsedMs / MS_PER_SECOND to p99Ms }),
            )
        }
    }
    LineChartCard(
        title = title,
        series = series,
        xFormatter = { "${HumanFormatter.formatFixed(it, 1)}s" },
        yFormatter = { "${HumanFormatter.formatFixed(it, 2)} ms" },
        interactiveZoomPan = false,
        modifier = modifier,
    )
}

internal object PercentileTailAxis {
    const val MAX_TAIL_PERCENTILE: Double = 99.999
    const val MAX_TAIL_NINES: Double = 5.0
    private const val MIN_REMAINING_TAIL: Double = 1e-5

    fun percentileToTailX(percentile: Double): Double {
        val clampedPct = percentile.coerceIn(0.0, MAX_TAIL_PERCENTILE)
        val remaining = (1.0 - clampedPct / 100.0).coerceIn(MIN_REMAINING_TAIL, 1.0)
        return -log10(remaining)
    }

    fun tailXToPercentile(x: Double): Double {
        val clampedX = x.coerceIn(0.0, MAX_TAIL_NINES)
        return (100.0 * (1.0 - 10.0.pow(-clampedX))).coerceIn(0.0, MAX_TAIL_PERCENTILE)
    }

    fun formatTailX(x: Double): String {
        val pct = tailXToPercentile(x)
        val decimals = when {
            x < 1.5 -> 1
            x < 2.5 -> 2
            x < 3.5 -> 3
            x < 4.5 -> 4
            else -> 5
        }
        val formatted = HumanFormatter.formatFixed(pct, decimals)
            .let { if ('.' in it) it.trimEnd('0').trimEnd('.') else it }
        return "$formatted%"
    }

    fun mapSeriesPoints(pts: List<PercentilePoint>): List<Pair<Double, Double>> {
        if (pts.isEmpty()) return emptyList()
        val filtered = if (pts.count { it.percentile < 100.0 } >= 2) {
            pts.filter { it.percentile < 100.0 }
        } else {
            pts
        }
        return filtered.map { pt ->
            percentileToTailX(pt.percentile) to (pt.latencyNs.toDouble() / NS_PER_MS)
        }
    }
}

@Composable
fun PercentileCurveCard(
    title: String,
    seriesList: List<Pair<String, List<PercentilePoint>>>,
    colors: List<Color>,
    modifier: Modifier = Modifier,
) {
    val chartSeries = remember(seriesList, colors) {
        val nonEmpty = seriesList.filter { it.second.isNotEmpty() }
        nonEmpty.mapIndexed { idx, [label, pts] ->
            ChartSeries(
                label = label,
                color = colors.getOrElse(idx) { ChartColors.Rps },
                points = PercentileTailAxis.mapSeriesPoints(pts),
                fillArea = nonEmpty.size == 1,
            )
        }
    }
    LineChartCard(
        title = title,
        series = chartSeries,
        xFormatter = PercentileTailAxis::formatTailX,
        yFormatter = { "${HumanFormatter.formatFixed(it, 2)} ms" },
        interactiveZoomPan = true,
        modifier = modifier,
    )
}

@Composable
private fun LineChartCard(
    title: String,
    series: List<ChartSeries>,
    xFormatter: (Double) -> String,
    yFormatter: (Double) -> String,
    interactiveZoomPan: Boolean,
    modifier: Modifier = Modifier,
) {
    val gridColor = FluentTheme.colors.stroke.divider.default
    val labelColor = FluentTheme.colors.text.text.secondary
    val accentColor = FluentTheme.colors.text.accent.primary
    var hoverXValue by remember(series) { mutableStateOf<Double?>(null) }

    val plotSeries = remember(series) {
        series.filter { it.points.isNotEmpty() }.map { s ->
            PlotSeriesData(
                source = s,
                points = s.points.map { [x, y] -> DefaultPoint(x, y) },
            )
        }
    }
    val hasData = plotSeries.isNotEmpty()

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
                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val hoveredX = hoverXValue
                    if (hoveredX != null && hasData) {
                        Text(
                            text = xFormatter(hoveredX),
                            style = FluentTheme.typography.caption,
                            color = accentColor,
                            maxLines = 1,
                        )
                    }
                    for (entry in plotSeries) {
                        (val label, val color, val points) = entry.source
                        val hoveredPt = hoveredX?.let { targetX -> findNearestPoint(points, targetX) }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .background(color, CircleShape)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = if (hoveredPt != null) "$label: ${yFormatter(hoveredPt.second)}" else label,
                                style = FluentTheme.typography.caption,
                                color = if (hoveredPt != null) FluentTheme.colors.text.text.primary else labelColor,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }

            if (!hasData) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(170.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = stringResource(Res.string.chart_waiting),
                        style = FluentTheme.typography.caption,
                        color = labelColor,
                    )
                }
            } else {
                val [minX, maxX, maxY] = remember(plotSeries) {
                    var loX = Double.POSITIVE_INFINITY
                    var hiX = Double.NEGATIVE_INFINITY
                    var hiY = 0.0
                    for (entry in plotSeries) {
                        for (pt in entry.points) {
                            if (pt.x < loX) loX = pt.x
                            if (pt.x > hiX) hiX = pt.x
                            if (pt.y > hiY) hiY = pt.y
                        }
                    }
                    if (!loX.isFinite()) loX = 0.0
                    if (!hiX.isFinite() || hiX <= loX) hiX = loX + 1.0
                    val safeMaxY = (hiY * 1.08).coerceAtLeast(1.0)
                    Triple(loX, hiX, safeMaxY)
                }

                // Disable live-chart reveal animation with snap() so 500ms updates never spin at 60fps during load tests.
                val xAxisModel = remember(minX, maxX) {
                    DoubleLinearAxisModel(
                        range = minX..maxX,
                        minorTickCount = 0,
                        minimumMajorTickSpacing = 64.dp,
                    )
                }
                val yAxisModel = remember(maxY) {
                    DoubleLinearAxisModel(
                        range = 0.0..maxY,
                        minorTickCount = 0,
                        minimumMajorTickSpacing = 36.dp,
                    )
                }
                val gestureConfig = remember(interactiveZoomPan) {
                    GestureConfig(
                        panXEnabled = interactiveZoomPan,
                        panYEnabled = false,
                        zoomXEnabled = interactiveZoomPan,
                        zoomYEnabled = interactiveZoomPan,
                        independentZoomEnabled = interactiveZoomPan,
                        panFlingAnimationEnabled = false,
                    )
                }
                val axisConfig = remember(gridColor) {
                    Axis(
                        color = gridColor,
                        majorTickSize = 0.dp,
                        minorTickSize = 0.dp,
                        lineThickness = 1.dp,
                        xyGraphTickPosition = TickPosition.None,
                        majorGridlineStyle = LineStyle(SolidColor(gridColor), strokeWidth = 1.dp),
                        minorGridlineStyle = null,
                    )
                }

                KoalaPlotTheme(
                    animationSpec = snap(),
                    axis = axisConfig,
                ) {
                    val axisStyle = rememberAxisStyle(color = gridColor, lineWidth = 1.dp)
                    val xAxisContent = rememberAxisContent(
                        style = axisStyle,
                        labels = { value ->
                            Text(
                                text = xFormatter(value),
                                style = FluentTheme.typography.caption,
                                color = labelColor,
                                maxLines = 1,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                        },
                    )
                    val yAxisContent = rememberAxisContent(
                        style = axisStyle,
                        labels = { value ->
                            Text(
                                text = yFormatter(value),
                                style = FluentTheme.typography.caption,
                                color = labelColor,
                                maxLines = 1,
                                modifier = Modifier.padding(end = 6.dp),
                            )
                        },
                    )
                    val gridStyle = rememberGridStyle(
                        horizontalMajorStyle = LineStyle(SolidColor(gridColor), strokeWidth = 1.dp),
                        horizontalMinorStyle = null,
                        verticalMajorStyle = LineStyle(SolidColor(gridColor.copy(alpha = 0.45f)), strokeWidth = 1.dp),
                        verticalMinorStyle = null,
                    )

                    XYGraph(
                        xAxisModel = xAxisModel,
                        yAxisModel = yAxisModel,
                        xAxisContent = xAxisContent,
                        yAxisContent = yAxisContent,
                        gridStyle = gridStyle,
                        gestureConfig = gestureConfig,
                        onPointerEvent = { event ->
                            when (event.type) {
                                PointerEventType.Move,
                                PointerEventType.Enter,
                                PointerEventType.Press -> {
                                    event.changes.firstOrNull()?.position?.let { pos ->
                                        hoverXValue = scale(pos).x
                                    }
                                }
                                PointerEventType.Exit -> hoverXValue = null
                                else -> Unit
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(178.dp),
                    ) {
                        for ((val s = source, val points) in plotSeries) {
                            val hoveredX = hoverXValue
                            val nearestX = hoveredX?.let { findNearestPoint(s.points, it)?.first }
                            val lineStyle = LineStyle(
                                brush = SolidColor(s.color),
                                strokeWidth = 2.dp,
                            )
                            val dotSymbol: (@Composable (Point<Double, Double>) -> Unit)? =
                                if (points.size == 1 || nearestX != null) {
                                    { pt ->
                                        if (points.size == 1 || pt.x == nearestX) {
                                            Box(
                                                modifier = Modifier
                                                    .size(if (pt.x == nearestX) 8.dp else 6.dp)
                                                    .background(s.color, CircleShape)
                                            )
                                        }
                                    }
                                } else {
                                    null
                                }

                            if (s.fillArea && points.size > 1) {
                                AreaPlot(
                                    data = points,
                                    areaBaseline = AreaBaseline.HorizontalLine(0.0),
                                    areaStyle = AreaStyle(
                                        brush = Brush.verticalGradient(
                                            colors = listOf(s.color.copy(alpha = 0.24f), s.color.copy(alpha = 0.02f)),
                                        ),
                                    ),
                                    lineStyle = lineStyle,
                                    symbol = dotSymbol,
                                    animationSpec = snap(),
                                    modifier = Modifier.fillMaxSize(),
                                )
                            } else {
                                LinePlot(
                                    data = points,
                                    lineStyle = lineStyle,
                                    symbol = dotSymbol,
                                    animationSpec = snap(),
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private data class PlotSeriesData(
    val source: ChartSeries,
    val points: List<Point<Double, Double>>,
)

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

@Suppress("unused")
@Preview
@Composable
private fun RealtimeChartsPreview() {
    LocalLoadPreviewSurface {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            LiveRpsChartCard(
                title = "Live RPS",
                points = PreviewFixtures.sampleChartPoints,
            )
            LiveLatencyChartCard(
                title = "Live Latency (P50 / P95 / P99)",
                points = PreviewFixtures.sampleChartPoints,
            )
        }
    }
}
