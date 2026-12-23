package me.kavishdevar.librepods.presentation.components.apple

import android.content.Context
import android.text.format.DateFormat
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.repository.HeartRateHistory
import me.kavishdevar.librepods.repository.HeartRateRange
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** The lowest to the highest reading of each slot. Touch a bar to read it. */
@Composable
fun HeartRateHistoryCard(
    history: HeartRateHistory?,
    range: HeartRateRange,
    setRange: (HeartRateRange) -> Unit,
) {
    val context = LocalContext.current
    var picked by remember(range) { mutableStateOf<Int?>(null) }
    val current = history?.takeIf { it.range == range }
    val bar = picked?.let { current?.bars?.getOrNull(it) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(28.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        RangePicker(range, setRange)

        if (current == null) {
            Box(Modifier.height(CHART_HEIGHT + 64.dp)) // still loading; keeps the page from jumping
        } else if (current.span == null) {
            Text(
                text = stringResource(R.string.heart_rate_history_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 8.dp)
            )
        } else {
            val span = bar?.let { it.min..it.max } ?: current.span
            val average = bar?.let { (it.sum / it.count).toInt() } ?: current.average ?: 0
            Column {
                Text(
                    text = spanText(span),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = listOfNotNull(
                        stringResource(R.string.heart_rate_history_average, average),
                        bar?.let { slotLabel(context, current, it.slot) }
                    ).joinToString(" · "),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Chart(current, picked.takeIf { bar != null }) { picked = it }
        }
    }
}

private val CHART_HEIGHT = 160.dp

@Composable
private fun RangePicker(range: HeartRateRange, setRange: (HeartRateRange) -> Unit) = Row(
    modifier = Modifier
        .fillMaxWidth()
        .background(MaterialTheme.colorScheme.surfaceContainerLow, CircleShape)
        .padding(4.dp)
        .selectableGroup()
) {
    HeartRateRange.entries.forEach { option ->
        val selected = option == range
        Box(
            modifier = Modifier
                .weight(1f)
                .height(40.dp)
                .clip(CircleShape)
                .background(if (selected) MaterialTheme.colorScheme.primary else Color.Transparent)
                .selectable(selected = selected, role = Role.Tab) { setRange(option) },
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = stringResource(
                    when (option) {
                        HeartRateRange.HOUR -> R.string.heart_rate_history_hour
                        HeartRateRange.DAY -> R.string.heart_rate_history_day
                        HeartRateRange.WEEK -> R.string.heart_rate_history_week
                        HeartRateRange.MONTH -> R.string.heart_rate_history_month
                    }
                ),
                style = MaterialTheme.typography.labelLarge,
                color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun Chart(history: HeartRateHistory, picked: Int?, pick: (Int?) -> Unit) {
    val context = LocalContext.current
    val span = history.span ?: return
    // whole tens around the readings, an even number of them so that the middle line is one too
    val low = (span.first - 5).floorDiv(10) * 10
    val high = ((span.last + 5).ceilDiv(10) * 10).let { if ((it - low) % 20 == 0) it else it + 10 }

    val barColor = MaterialTheme.colorScheme.primary
    val lineColor = MaterialTheme.colorScheme.outlineVariant
    val labelStyle = MaterialTheme.typography.labelSmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
    val measurer = rememberTextMeasurer()
    val description = spanText(span) + ", " +
        stringResource(R.string.heart_rate_history_average, history.average ?: 0)

    val slots = history.bars.size
    fun slotAt(x: Float, width: Float) = (x / width * slots).toInt().coerceIn(0, slots - 1)

    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(CHART_HEIGHT)
            .semantics { contentDescription = description }
            .pointerInput(slots) {
                val plot = size.width - LABEL_WIDTH.toPx()
                detectTapGestures { pick(slotAt(it.x, plot)) }
            }
            .pointerInput(slots) {
                val plot = size.width - LABEL_WIDTH.toPx()
                detectHorizontalDragGestures { change, _ ->
                    change.consume()
                    pick(slotAt(change.position.x, plot))
                }
            }
    ) {
        val plotWidth = size.width - LABEL_WIDTH.toPx()
        val labelHeight = measurer.measure("0", labelStyle).size.height
        val top = labelHeight / 2f
        val plotHeight = size.height - labelHeight - 6.dp.toPx() - top
        fun y(bpm: Int) = top + plotHeight * (high - bpm) / (high - low)

        listOf(low, (low + high) / 2, high).forEach { bpm ->
            drawLine(lineColor, Offset(0f, y(bpm)), Offset(plotWidth, y(bpm)), 1.dp.toPx())
            drawText(measurer, bpm.toString(), Offset(plotWidth + 8.dp.toPx(), y(bpm) - labelHeight / 2f), labelStyle)
        }

        val slotWidth = plotWidth / slots
        val barWidth = (slotWidth - 2.dp.toPx()).coerceIn(1.dp.toPx(), 20.dp.toPx())
        history.bars.forEachIndexed { slot, bar ->
            if (bar == null) return@forEachIndexed
            val height = (y(bar.min) - y(bar.max)).coerceAtLeast(4.dp.toPx())
            drawRoundRect(
                color = barColor.copy(alpha = if (picked == null || picked == slot) 1f else 0.35f),
                topLeft = Offset(slotWidth * (slot + 0.5f) - barWidth / 2, (y(bar.min) + y(bar.max) - height) / 2),
                size = Size(barWidth, height),
                cornerRadius = CornerRadius(minOf(barWidth / 2, 4.dp.toPx()))
            )
        }

        val labelled = if (history.range == HeartRateRange.WEEK) history.bars.indices.toList() else listOf(0, slots / 2, slots - 1)
        labelled.forEach { slot ->
            val text = measurer.measure(slotLabel(context, history, slot), labelStyle)
            val x = (slotWidth * (slot + 0.5f) - text.size.width / 2).coerceIn(0f, plotWidth - text.size.width)
            drawText(text, topLeft = Offset(x, size.height - text.size.height))
        }
    }
}

@Composable
private fun spanText(span: IntRange) =
    if (span.first == span.last) stringResource(R.string.heart_rate_history_value, span.first)
    else stringResource(R.string.heart_rate_history_span, span.first, span.last)

private val LABEL_WIDTH = 36.dp

private fun Int.ceilDiv(other: Int) = -(-this).floorDiv(other)

private fun slotLabel(context: Context, history: HeartRateHistory, slot: Int): String {
    val time = Date(history.start + slot * history.range.width)
    return when (history.range) {
        HeartRateRange.WEEK -> SimpleDateFormat("EEE", Locale.getDefault()).format(time)
        HeartRateRange.MONTH -> SimpleDateFormat(DateFormat.getBestDateTimePattern(Locale.getDefault(), "dMMM"), Locale.getDefault()).format(time)
        else -> DateFormat.getTimeFormat(context).format(time)
    }
}
