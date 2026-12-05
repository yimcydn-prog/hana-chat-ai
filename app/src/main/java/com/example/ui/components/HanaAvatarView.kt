package com.example.ui.components

import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.HanaMood
import com.example.ui.theme.StatusHappy
import com.example.ui.theme.StatusListening
import com.example.ui.theme.StatusSad
import com.example.ui.theme.StatusSpeaking
import com.example.ui.theme.StatusThinking

@Composable
fun HanaAvatarView(
    mood: HanaMood,
    modifier: Modifier = Modifier,
    size: Dp = 180.dp,
    micLevel: Float = 0f,
    showMoodBadge: Boolean = true
) {
    val infiniteTransition = rememberInfiniteTransition(label = "hanaAvatarAnim")

    val breathingScale by infiniteTransition.animateFloat(
        initialValue = 1.0f,
        targetValue = 1.032f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2600, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "breathing"
    )

    val pulseProgress by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "pulse"
    )

    val speakingBounce by infiniteTransition.animateFloat(
        initialValue = 0.985f,
        targetValue = 1.045f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 360, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "speakingBounce"
    )

    val dynamicScale by animateFloatAsState(
        targetValue = when (mood) {
            HanaMood.SPEAKING -> speakingBounce
            HanaMood.LISTENING -> 1.0f + (micLevel.coerceIn(0f, 1f) * 0.08f)
            HanaMood.HAPPY -> 1.03f
            HanaMood.THINKING -> 0.99f
            HanaMood.SAD -> 0.975f
            HanaMood.IDLE -> breathingScale
        },
        animationSpec = spring(),
        label = "avatarScale"
    )

    val auraColor by animateColorAsState(
        targetValue = when (mood) {
            HanaMood.IDLE -> MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
            HanaMood.THINKING -> StatusThinking
            HanaMood.LISTENING -> StatusListening
            HanaMood.SPEAKING -> StatusSpeaking
            HanaMood.HAPPY -> StatusHappy
            HanaMood.SAD -> StatusSad
        },
        animationSpec = tween(450),
        label = "auraColor"
    )

    val drawableRes = when (mood) {
        HanaMood.IDLE, HanaMood.LISTENING -> R.drawable.img_hana_idle
        HanaMood.HAPPY -> R.drawable.img_hana_happy
        HanaMood.THINKING, HanaMood.SAD -> R.drawable.img_hana_thinking
        HanaMood.SPEAKING -> R.drawable.img_hana_speaking
    }

    val colorFilter = if (mood == HanaMood.SAD) {
        ColorFilter.colorMatrix(
            ColorMatrix().apply { setToSaturation(0.72f) }
        )
    } else null

    Box(
        modifier = modifier.size(size + 36.dp),
        contentAlignment = Alignment.Center
    ) {
        // Animated aura rings
        Canvas(modifier = Modifier.fillMaxSize()) {
            val center = Offset(this.size.width / 2f, this.size.height / 2f)
            val baseRadius = (size.toPx() / 2f)

            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(auraColor.copy(alpha = 0.28f), Color.Transparent),
                    center = center,
                    radius = baseRadius + 36f
                ),
                radius = baseRadius + 36f,
                center = center
            )

            if (mood == HanaMood.LISTENING || mood == HanaMood.SPEAKING || mood == HanaMood.THINKING) {
                val rippleRadius = baseRadius + (pulseProgress * 34f) + (micLevel * 18f)
                drawCircle(
                    color = auraColor.copy(alpha = (1f - pulseProgress) * 0.65f),
                    radius = rippleRadius,
                    center = center,
                    style = Stroke(width = 3.5f)
                )
            }
        }

        // Expressive portrait container
        Box(
            modifier = Modifier
                .size(size)
                .scale(dynamicScale)
                .clip(CircleShape)
                .border(
                    width = 2.5.dp,
                    brush = Brush.linearGradient(
                        listOf(auraColor, MaterialTheme.colorScheme.tertiary)
                    ),
                    shape = CircleShape
                )
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
        ) {
            Crossfade(
                targetState = drawableRes,
                animationSpec = tween(350),
                label = "hanaPortraitCrossfade"
            ) { resId ->
                Image(
                    painter = painterResource(id = resId),
                    contentDescription = "Hana avatar expression: ${mood.label}",
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                    colorFilter = colorFilter
                )
            }
        }

        if (showMoodBadge) {
            Surface(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 2.dp),
                shape = RoundedCornerShape(50),
                color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.92f),
                tonalElevation = 4.dp
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(auraColor)
                    )
                    Text(
                        text = mood.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }
    }
}

@Composable
fun AudioWaveformBars(
    isActive: Boolean,
    color: Color,
    modifier: Modifier = Modifier,
    barCount: Int = 7
) {
    val infiniteTransition = rememberInfiniteTransition(label = "waveform")
    Row(
        modifier = modifier.height(28.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        repeat(barCount) { idx ->
            val animatedRatio by infiniteTransition.animateFloat(
                initialValue = 0.25f,
                targetValue = 1.0f,
                animationSpec = infiniteRepeatable(
                    animation = tween(
                        durationMillis = 320 + (idx % 3) * 140,
                        delayMillis = idx * 65,
                        easing = FastOutSlowInEasing
                    ),
                    repeatMode = RepeatMode.Reverse
                ),
                label = "bar$idx"
            )
            val ratio = if (isActive) animatedRatio else 0.2f
            Box(
                modifier = Modifier
                    .width(4.dp)
                    .height((26 * ratio).dp)
                    .clip(RoundedCornerShape(50))
                    .background(color)
            )
        }
    }
}
