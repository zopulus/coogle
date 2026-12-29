package io.github.zopulus.coogle.ui

import android.content.Context
import android.view.RoundedCorner
import androidx.activity.BackEventCompat
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.toRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

// NeriPlayer 1:1 ColorOS 17 & Material 3 Predictive Back Physics & Geometry
private const val COLOROS_BACK_UNDERLAY_PARALLAX_FRACTION = 0.25f
private const val COLOROS_UNDERLAY_DIM_MAX_ALPHA = 0.5f
private const val COLOROS_BACK_MAX_DRAG_PROGRESS = 0.999f
private const val COLOROS_BACK_OPEN_DURATION_MS = 500
private val COLOROS_FALLBACK_SCREEN_CORNER_RADIUS = 36.dp

private const val COLOROS_SPRING_DAMPING_RATIO = 1.0f
private const val COLOROS_SPRING_STIFFNESS = 146.0f
private const val COLOROS_SPRING_VISIBILITY_THRESHOLD = 0.0025f
private val COLOROS_SPRING_OMEGA = sqrt(COLOROS_SPRING_STIFFNESS)
private const val VELOCITY_STALE_TIMEOUT_MS = 80L

private const val CONTINUOUS_CORNER_EXTENSION = 1.1f
private const val CONTINUOUS_CORNER_CONTROL = 0.643f
private const val MAX_GENERIC_CLIP_AXIS_PX = 8192f

// NeriPlayer Material full-screen PredictiveBackDismiss constants
private const val MATERIAL_PREDICTIVE_MIN_SCALE = 0.9f
private const val MATERIAL_PREDICTIVE_SHIFT_FRACTION = 1f / 20f
private const val MATERIAL_OPEN_DURATION_MS = 300
private const val MATERIAL_CANCEL_DURATION_MS = 200
private val MaterialPredictiveMaxCorner = 28.dp
private val MaterialPredictiveEdgeMargin = 8.dp
private val MaterialEnterEasing = CubicBezierEasing(0f, 0f, 0f, 1f)

private class ColorOSSettleEasing(
    response: Float = 0.8f,
    damping: Float = 0.95f,
) : Easing {
    private val r: Double
    private val w: Double
    private val c2: Double

    init {
        val omega = (2.0 * PI) / response.toDouble()
        val dampTerm = damping.toDouble() * 4.0 * PI / response.toDouble()
        w = sqrt((4.0 * omega * omega - dampTerm * dampTerm).coerceAtLeast(1e-6)) / 2.0
        r = -dampTerm / 2.0
        c2 = r / w
    }

    override fun transform(fraction: Float): Float {
        if (fraction <= 0f) return 0f
        if (fraction >= 1f) return 1f
        val t = fraction.toDouble()
        val value = 1.0 + exp(r * t) * (-cos(w * t) + c2 * sin(w * t))
        return value.toFloat().coerceIn(0f, 1f)
    }
}

private val ColorOSBackEnterEasing: Easing = ColorOSSettleEasing(response = 0.8f, damping = 0.95f)
private val ColorOSBackGestureEasing = CubicBezierEasing(0.1f, 0.1f, 0f, 1f)

private val ColorOSBackSettleSpring: SpringSpec<Float> = spring(
    dampingRatio = COLOROS_SPRING_DAMPING_RATIO,
    stiffness = COLOROS_SPRING_STIFFNESS,
    visibilityThreshold = COLOROS_SPRING_VISIBILITY_THRESHOLD,
)

private class ColorOSGestureVelocityTracker {
    private var lastProgress = Float.NaN
    private var lastTimestampMs = 0L
    private var smoothedVelocity = 0f

    fun reset() {
        lastProgress = Float.NaN
        lastTimestampMs = 0L
        smoothedVelocity = 0f
    }

    fun record(progress: Float) {
        val nowMs = System.nanoTime() / 1_000_000L
        val clamped = progress.coerceIn(0f, COLOROS_BACK_MAX_DRAG_PROGRESS)
        if (!lastProgress.isNaN() && lastTimestampMs > 0L && nowMs > lastTimestampMs) {
            val dtMs = nowMs - lastTimestampMs
            smoothedVelocity = if (dtMs <= VELOCITY_STALE_TIMEOUT_MS) {
                val instant = (clamped - lastProgress) * 1000f / dtMs.toFloat()
                if (smoothedVelocity == 0f) instant else instant * 0.65f + smoothedVelocity * 0.35f
            } else {
                0f
            }
        }
        lastProgress = clamped
        lastTimestampMs = nowMs
    }

    fun consumeReleaseVelocity(): Float {
        val nowMs = System.nanoTime() / 1_000_000L
        val velocity = if (lastTimestampMs > 0L && nowMs - lastTimestampMs > VELOCITY_STALE_TIMEOUT_MS) {
            0f
        } else {
            smoothedVelocity
        }
        reset()
        return velocity
    }
}

private fun clampColorOSCancelVelocity(rawVelocity: Float, currentProgress: Float): Float {
    if (currentProgress <= 0f || !rawVelocity.isFinite()) return 0f
    return rawVelocity.coerceIn(-COLOROS_SPRING_OMEGA * currentProgress, 0f)
}

private fun Path.addContinuousRoundRect(
    width: Float,
    height: Float,
    topLeft: Float,
    topRight: Float,
    bottomRight: Float,
    bottomLeft: Float,
) {
    if (width <= 0f || height <= 0f) return
    val halfMin = min(width, height) * 0.5f
    fun tile(radius: Float) = max(0f, radius * CONTINUOUS_CORNER_EXTENSION).coerceAtMost(halfMin)
    val tl = tile(topLeft)
    val tr = tile(topRight)
    val br = tile(bottomRight)
    val bl = tile(bottomLeft)
    val handle = 1f - CONTINUOUS_CORNER_CONTROL
    moveTo(tl, 0f)
    lineTo(width - tr, 0f)
    cubicTo(width - tr * handle, 0f, width, tr * handle, width, tr)
    lineTo(width, height - br)
    cubicTo(width, height - br * handle, width - br * handle, height, width - br, height)
    lineTo(bl, height)
    cubicTo(bl * handle, height, 0f, height - bl * handle, 0f, height - bl)
    lineTo(0f, tl)
    cubicTo(0f, tl * handle, tl * handle, 0f, tl, 0f)
    close()
}

@Immutable
private class ColorOSLeadingCornerShape(
    private val topLeftPx: Float,
    private val topRightPx: Float,
    private val bottomRightPx: Float,
    private val bottomLeftPx: Float,
) : Shape {
    private var cachedWidth = Float.NaN
    private var cachedHeight = Float.NaN
    private var cachedDirection: LayoutDirection? = null
    private var cachedOutline: Outline? = null

    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val existing = cachedOutline
        if (existing != null &&
            size.width == cachedWidth &&
            size.height == cachedHeight &&
            layoutDirection == cachedDirection
        ) return existing

        val ltr = layoutDirection == LayoutDirection.Ltr
        val tl = if (ltr) topLeftPx else 0f
        val bl = if (ltr) bottomLeftPx else 0f
        val tr = if (ltr) 0f else topRightPx
        val br = if (ltr) 0f else bottomRightPx
        val built = when {
            tl + tr + br + bl <= 0.5f -> Outline.Rectangle(size.toRect())
            size.width >= MAX_GENERIC_CLIP_AXIS_PX || size.height >= MAX_GENERIC_CLIP_AXIS_PX -> Outline.Rounded(
                RoundRect(
                    rect = size.toRect(),
                    topLeft = CornerRadius(tl),
                    topRight = CornerRadius(tr),
                    bottomRight = CornerRadius(br),
                    bottomLeft = CornerRadius(bl),
                ),
            )
            else -> Outline.Generic(
                Path().apply { addContinuousRoundRect(size.width, size.height, tl, tr, br, bl) },
            )
        }
        cachedWidth = size.width
        cachedHeight = size.height
        cachedDirection = layoutDirection
        cachedOutline = built
        return built
    }
}

private data class FrameworkCornerRadiiPx(val topPx: Int?, val bottomPx: Int?)

@Volatile
private var cachedFrameworkCornerRadii: FrameworkCornerRadiiPx? = null

@Suppress("DiscouragedApi")
private fun resolveFrameworkCornerRadiiPx(context: Context): FrameworkCornerRadiiPx {
    cachedFrameworkCornerRadii?.let { return it }
    fun query(name: String): Int {
        val id = context.resources.getIdentifier(name, "dimen", "android")
        return if (id > 0) context.resources.getDimensionPixelSize(id) else 0
    }
    val genericPx = query("rounded_corner_radius")
    val topPx = query("rounded_corner_radius_top").takeIf { it > 0 } ?: genericPx.takeIf { it > 0 }
    val bottomPx = query("rounded_corner_radius_bottom").takeIf { it > 0 } ?: genericPx.takeIf { it > 0 }
    return FrameworkCornerRadiiPx(topPx, bottomPx).also { cachedFrameworkCornerRadii = it }
}

@Composable
private fun rememberColorOSLeadingCornerShape(): Shape {
    val context = LocalContext.current
    val density = LocalDensity.current
    val rootWindowInsets = LocalView.current.rootWindowInsets
    return remember(density, rootWindowInsets) {
        val fallbackPx = with(density) { COLOROS_FALLBACK_SCREEN_CORNER_RADIUS.toPx() }
        val frameworkRadii = resolveFrameworkCornerRadiiPx(context)
        var tl = frameworkRadii.topPx?.toFloat() ?: fallbackPx
        var tr = frameworkRadii.topPx?.toFloat() ?: fallbackPx
        var br = frameworkRadii.bottomPx?.toFloat() ?: fallbackPx
        var bl = frameworkRadii.bottomPx?.toFloat() ?: fallbackPx
        if (rootWindowInsets != null) {
            rootWindowInsets.getRoundedCorner(RoundedCorner.POSITION_TOP_LEFT)
                ?.radius?.takeIf { it > 0 }?.let { tl = it.toFloat() }
            rootWindowInsets.getRoundedCorner(RoundedCorner.POSITION_TOP_RIGHT)
                ?.radius?.takeIf { it > 0 }?.let { tr = it.toFloat() }
            rootWindowInsets.getRoundedCorner(RoundedCorner.POSITION_BOTTOM_RIGHT)
                ?.radius?.takeIf { it > 0 }?.let { br = it.toFloat() }
            rootWindowInsets.getRoundedCorner(RoundedCorner.POSITION_BOTTOM_LEFT)
                ?.radius?.takeIf { it > 0 }?.let { bl = it.toFloat() }
        }
        ColorOSLeadingCornerShape(tl, tr, br, bl)
    }
}

private fun Modifier.blockInactiveLayer(blocked: Boolean): Modifier = if (blocked) {
    clearAndSetSemantics { hideFromAccessibility() }.pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) {
                awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
            }
        }
    }
} else {
    this
}

@Composable
internal fun CooglePredictiveBackStack(
    currentPage: SubPage,
    style: UiStyle,
    backEnabled: Boolean,
    onPop: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable (SubPage) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val stateHolder = rememberSaveableStateHolder()
    val leadingCornerShape = if (style == UiStyle.COUI) rememberColorOSLeadingCornerShape() else null
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val currentOnPop by rememberUpdatedState(onPop)
    val currentStyle by rememberUpdatedState(style)

    var depth1Branch by remember {
        mutableStateOf(
            when {
                currentPage.depth == 1 -> currentPage
                currentPage.depth == 2 -> currentPage.parent ?: SubPage.ABOUT
                else -> SubPage.ABOUT
            }
        )
    }
    if (currentPage.depth == 1) depth1Branch = currentPage
    else if (currentPage.depth == 2 && currentPage.parent != null) depth1Branch = currentPage.parent

    val depthAnim = remember { Animatable(currentPage.depth.toFloat()) }
    var gestureActive by remember { mutableStateOf(false) }
    var gestureVisualActive by remember { mutableStateOf(false) }
    var commitReleaseProgress by remember { mutableFloatStateOf(-1f) }
    var swipeEdge by remember { mutableIntStateOf(BackEventCompat.EDGE_LEFT) }
    var settleJob by remember { mutableStateOf<Job?>(null) }
    var settleTargetPage by remember { mutableStateOf<SubPage?>(null) }
    val velocityTracker = remember { ColorOSGestureVelocityTracker() }

    LaunchedEffect(currentPage) {
        if (gestureActive) return@LaunchedEffect
        if (settleJob?.isActive == true && settleTargetPage == currentPage) return@LaunchedEffect
        settleJob?.cancel()
        settleJob = null
        settleTargetPage = null
        commitReleaseProgress = -1f
        val target = currentPage.depth.toFloat()
        if (abs(depthAnim.value - target) > 0.0005f) {
            gestureVisualActive = false
            val spec = if (currentStyle == UiStyle.COUI) {
                tween<Float>(durationMillis = COLOROS_BACK_OPEN_DURATION_MS, easing = ColorOSBackEnterEasing)
            } else {
                tween<Float>(durationMillis = MATERIAL_OPEN_DURATION_MS, easing = MaterialEnterEasing)
            }
            depthAnim.animateTo(target, spec)
        }
    }

    PredictiveBackHandler(enabled = backEnabled && currentPage != SubPage.NONE) { events ->
        val originPage = currentPage
        val backTarget = originPage.parent ?: SubPage.NONE
        val originDepth = originPage.depth.toFloat()
        val targetDepth = backTarget.depth.toFloat()
        val resumeAnchor = if (depthAnim.isRunning || settleJob?.isActive == true) {
            (originDepth - depthAnim.value).coerceIn(0f, COLOROS_BACK_MAX_DRAG_PROGRESS)
        } else {
            0f
        }
        settleJob?.cancel()
        settleJob = null
        settleTargetPage = null
        commitReleaseProgress = -1f

        gestureActive = true
        gestureVisualActive = false
        var progressed = false
        velocityTracker.reset()
        try {
            events.collect { event ->
                progressed = true
                gestureVisualActive = true
                swipeEdge = event.swipeEdge
                val raw = event.progress.coerceIn(0f, COLOROS_BACK_MAX_DRAG_PROGRESS)
                velocityTracker.record(raw)
                val eased = if (currentStyle == UiStyle.COUI) {
                    ColorOSBackGestureEasing.transform(raw)
                } else {
                    raw
                }
                val combined = (resumeAnchor + eased).coerceIn(0f, COLOROS_BACK_MAX_DRAG_PROGRESS)
                depthAnim.snapTo(originDepth - combined)
            }
            val releaseProgress = (originDepth - depthAnim.value).coerceIn(0f, COLOROS_BACK_MAX_DRAG_PROGRESS)
            val releaseVel = velocityTracker.consumeReleaseVelocity().coerceAtLeast(0f)
            commitReleaseProgress = if (progressed) releaseProgress else -1f
            settleTargetPage = backTarget
            lateinit var launched: Job
            launched = scope.launch(start = CoroutineStart.LAZY) {
                try {
                    if (currentStyle == UiStyle.COUI) {
                        if (progressed) {
                            depthAnim.animateTo(
                                targetValue = targetDepth,
                                animationSpec = ColorOSBackSettleSpring,
                                initialVelocity = -releaseVel,
                            )
                        } else {
                            depthAnim.animateTo(
                                targetValue = targetDepth,
                                animationSpec = tween(durationMillis = COLOROS_BACK_OPEN_DURATION_MS, easing = ColorOSBackEnterEasing),
                            )
                        }
                    } else {
                        val duration = if (progressed) MATERIAL_CANCEL_DURATION_MS else MATERIAL_OPEN_DURATION_MS
                        depthAnim.animateTo(
                            targetValue = targetDepth,
                            animationSpec = tween(durationMillis = duration, easing = MaterialEnterEasing),
                        )
                    }
                } finally {
                    if (settleJob === launched) {
                        gestureVisualActive = false
                        commitReleaseProgress = -1f
                        settleTargetPage = null
                    }
                }
            }
            settleJob = launched
            launched.start()
            gestureActive = false
            currentOnPop()
        } catch (cancelled: CancellationException) {
            val currentProgress = (originDepth - depthAnim.value).coerceIn(0f, COLOROS_BACK_MAX_DRAG_PROGRESS)
            val cancelVel = clampColorOSCancelVelocity(velocityTracker.consumeReleaseVelocity(), currentProgress)
            commitReleaseProgress = -1f
            settleTargetPage = originPage
            lateinit var launched: Job
            launched = scope.launch(start = CoroutineStart.LAZY) {
                try {
                    if (currentProgress > COLOROS_SPRING_VISIBILITY_THRESHOLD) {
                        if (currentStyle == UiStyle.COUI) {
                            depthAnim.animateTo(
                                targetValue = originDepth,
                                animationSpec = ColorOSBackSettleSpring,
                                initialVelocity = -cancelVel,
                            )
                        } else {
                            depthAnim.animateTo(
                                targetValue = originDepth,
                                animationSpec = tween(durationMillis = MATERIAL_CANCEL_DURATION_MS),
                            )
                        }
                    } else {
                        depthAnim.snapTo(originDepth)
                    }
                } finally {
                    if (settleJob === launched) {
                        gestureVisualActive = false
                        settleTargetPage = null
                    }
                }
            }
            settleJob = launched
            launched.start()
            gestureActive = false
            throw cancelled
        }
    }

    // Only compose the 1 settled page when idle, or the 2 adjacent pages while moving between levels.
    val visiblePages by remember {
        derivedStateOf {
            fun pageAtDepth(level: Int): SubPage = when (level) {
                0 -> SubPage.NONE
                1 -> depth1Branch
                else -> SubPage.OPEN_SOURCE
            }
            val d = depthAnim.value.coerceIn(0f, 2f)
            val lower = floor(d).toInt().coerceIn(0, 2)
            val frac = d - lower.toFloat()
            if (frac <= 0.001f) {
                listOf(pageAtDepth(lower))
            } else if (frac >= 0.999f) {
                listOf(pageAtDepth((lower + 1).coerceAtMost(2)))
            } else {
                listOf(pageAtDepth(lower), pageAtDepth((lower + 1).coerceAtMost(2)))
            }
        }
    }
    val currentTargetPage by rememberUpdatedState(currentPage)
    val inMotion by remember {
        derivedStateOf {
            gestureActive || depthAnim.isRunning || abs(depthAnim.value - currentTargetPage.depth.toFloat()) > 0.001f
        }
    }

    Box(modifier.fillMaxSize()) {
        visiblePages.forEach { page ->
            key(page) {
                val pageDepth = page.depth.toFloat()
                val blocked = inMotion || page != currentPage
                val motionModifier = if (inMotion) {
                    Modifier
                        .graphicsLayer {
                            val rel = depthAnim.value - pageDepth
                            val widthPx = size.width.coerceAtLeast(1f)
                            val dir = if (isRtl) -1f else 1f
                            transformOrigin = TransformOrigin.Center

                            if (style == UiStyle.COUI) {
                                scaleX = 1f
                                scaleY = 1f
                                translationY = 0f
                                alpha = 1f
                                shadowElevation = 0f
                                if (rel < 0f) {
                                    // Foreground incoming/popping page: slides 0%..+100% with physical bezel leading clip
                                    val slide = (-rel).coerceIn(0f, 1f)
                                    val tx = dir * widthPx * slide
                                    translationX = tx
                                    val forwardShift = if (isRtl) -tx else tx
                                    if (leadingCornerShape != null && forwardShift >= 0.5f && forwardShift < widthPx - 0.5f) {
                                        shape = leadingCornerShape
                                        clip = true
                                    } else {
                                        clip = false
                                    }
                                } else if (rel > 0f) {
                                    // Underlay page: -25% ColorOS parallax
                                    val cover = rel.coerceIn(0f, 1f)
                                    translationX = -dir * widthPx * COLOROS_BACK_UNDERLAY_PARALLAX_FRACTION * cover
                                    clip = false
                                } else {
                                    translationX = 0f
                                    clip = false
                                }
                            } else {
                                // Material 3 Expressive: NeriPlayer PredictiveBackDismiss during gesture, scale+fade programmatic
                                if (rel < 0f) {
                                    val backFraction = (-rel).coerceIn(0f, 1f)
                                    if (gestureVisualActive) {
                                        val edgeDir = if (swipeEdge == BackEventCompat.EDGE_RIGHT) -1f else 1f
                                        val maxShift = (widthPx * MATERIAL_PREDICTIVE_SHIFT_FRACTION -
                                            MaterialPredictiveEdgeMargin.toPx()).coerceAtLeast(0f)
                                        val sc = 1f - (1f - MATERIAL_PREDICTIVE_MIN_SCALE) * backFraction
                                        val cornerPx = MaterialPredictiveMaxCorner.toPx() * backFraction
                                        scaleX = sc
                                        scaleY = sc
                                        translationX = edgeDir * maxShift * backFraction
                                        val releaseStart = commitReleaseProgress
                                        alpha = if (!gestureActive && releaseStart >= 0f) {
                                            ((1f - backFraction) / (1f - releaseStart).coerceAtLeast(0.05f)).coerceIn(0f, 1f)
                                        } else {
                                            1f
                                        }
                                        shape = RoundedCornerShape(cornerPx)
                                        clip = cornerPx > 0.5f
                                    } else {
                                        val vis = 1f - backFraction
                                        val sc = 0.98f + 0.02f * vis
                                        scaleX = sc
                                        scaleY = sc
                                        translationX = 0f
                                        alpha = vis
                                        clip = false
                                    }
                                } else if (rel > 0f) {
                                    val cover = rel.coerceIn(0f, 1f)
                                    val sc = if (gestureVisualActive) 1f else 1f - 0.01f * cover
                                    scaleX = sc
                                    scaleY = sc
                                    translationX = 0f
                                    alpha = 1f
                                    clip = false
                                } else {
                                    scaleX = 1f
                                    scaleY = 1f
                                    translationX = 0f
                                    alpha = 1f
                                    clip = false
                                }
                            }
                        }
                        .drawWithContent {
                            drawContent()
                            val rel = depthAnim.value - pageDepth
                            if (rel > 0f) {
                                val cover = rel.coerceIn(0f, 1f)
                                val maxDim = if (style == UiStyle.COUI) COLOROS_UNDERLAY_DIM_MAX_ALPHA else 0.28f
                                val dimAlpha = maxDim * cover
                                if (dimAlpha > 0.002f) {
                                    drawRect(Color.Black.copy(alpha = dimAlpha))
                                }
                            }
                        }
                } else {
                    Modifier
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .blockInactiveLayer(blocked)
                        .then(motionModifier),
                ) {
                    stateHolder.SaveableStateProvider(key = page.name) {
                        content(page)
                    }
                }
            }
        }
    }
}
