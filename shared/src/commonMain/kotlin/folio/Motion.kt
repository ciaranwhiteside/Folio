package folio

import androidx.compose.animation.core.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.*

internal data class ScreenPosition(
    val tab: Int,
    val volume: String?,
    val search: Boolean,
    val depth: Int,
) {
    private val level
        get() = (if (volume != null) 1 else 0) + (if (search) 1 else 0) + depth

    fun directionFrom(old: ScreenPosition): Int =
        when {
            level != old.level -> level.compareTo(old.level)
            tab != old.tab -> tab.compareTo(old.tab)
            else -> 0
        }
}

// Only the incoming content is composed. An outgoing WebView must release immediately.
@Composable
internal fun Modifier.destinationMotion(route: ScreenPosition): Modifier {
    val previous = remember { mutableStateOf(route) }
    val layoutDirection = androidx.compose.ui.platform.LocalLayoutDirection.current
    val direction = remember(route) { route.directionFrom(previous.value) }
    SideEffect { previous.value = route }
    val scale = rememberCoroutineScope().coroutineContext[MotionDurationScale]
    val offset =
        remember(route) { Animatable(if (scale?.scaleFactor == 0f) 0f else direction.toFloat()) }
    LaunchedEffect(offset) {
        if (offset.value != 0f) offset.animateTo(0f, tween(205, easing = LinearOutSlowInEasing))
    }
    return graphicsLayer {
        val distance = offset.value
        translationX =
            distance * 22.dp.toPx() * if (layoutDirection == LayoutDirection.Rtl) -1 else 1
        alpha = 1f - kotlin.math.abs(distance) * .32f
    }
}

@Composable
internal fun Modifier.selectionMotion(selected: Boolean): Modifier {
    val size =
        animateFloatAsState(
            if (selected) 1.12f else 1f,
            spring(dampingRatio = .63f, stiffness = 520f),
        )
    return graphicsLayer {
        scaleX = size.value
        scaleY = size.value
    }
}
