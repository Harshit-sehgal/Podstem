package me.kavishdevar.librepods.presentation.components.apple

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.res.stringResource
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.presentation.components.primitives.StyledSlider
import kotlin.math.roundToInt
import kotlin.time.Duration.Companion.milliseconds

/**
 * How much Adaptive blocks: 0 lets the most noise in, 100 the least. It runs the same way as the
 * listening mode buttons above it, from Transparency on the left to Noise Cancellation on the right.
 */
@OptIn(FlowPreview::class)
@Composable
fun AdaptiveStrengthSlider(strength: Int, onStrengthChanged: (Int) -> Unit, enabled: Boolean = true) {
    var value by remember { mutableFloatStateOf(strength.toFloat()) }
    var sent by remember { mutableIntStateOf(strength) }
    val send by rememberUpdatedState(onStrengthChanged)

    // the AirPods report theirs some time after connecting; what comes back from a drag is old news
    LaunchedEffect(strength) {
        if (strength != sent) {
            sent = strength
            value = strength.toFloat()
        }
    }
    LaunchedEffect(Unit) {
        snapshotFlow { value.roundToInt() }.drop(1).debounce(100.milliseconds).collect {
            if (it != sent) {
                sent = it
                send(it)
            }
        }
    }

    StyledSlider(
        label = stringResource(R.string.adaptive_level),
        description = stringResource(
            when {
                value < 34 -> R.string.adaptive_level_more
                value < 67 -> R.string.adaptive_level_balanced
                else -> R.string.adaptive_level_less
            }
        ),
        startLabel = stringResource(R.string.adaptive_more_noise),
        endLabel = stringResource(R.string.adaptive_less_noise),
        value = value,
        onValueChange = { value = it },
        valueRange = 0f..100f,
        snapPoints = listOf(0f, 50f, 100f),
        independent = true,
        enabled = enabled
    )
}
