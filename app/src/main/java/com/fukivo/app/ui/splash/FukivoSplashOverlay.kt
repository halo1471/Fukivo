package com.fukivo.app.ui.splash

import android.content.Context
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.provider.Settings
import android.view.Surface
import android.view.TextureView
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.fukivo.app.R
import kotlinx.coroutines.isActive

internal object FukivoSplashTiming {
    const val FIRST_FRAME_FADE_IN_MS = 120f
    const val SAFETY_TIMEOUT_MS = 4500f
    const val FADE_OUT_MS = 300f
    const val TITLE_START_MS = 900f
    const val TITLE_END_MS = 1350f

    fun shouldPlay(reducedMotion: Boolean, alreadyStarted: Boolean = false): Boolean =
        !reducedMotion && !alreadyStarted

    fun phaseProgress(elapsedMs: Float, startMs: Float, endMs: Float): Float =
        ((elapsedMs - startMs) / (endMs - startMs)).coerceIn(0f, 1f)

    fun titleProgress(elapsedMs: Float): Float =
        phaseProgress(elapsedMs, TITLE_START_MS, TITLE_END_MS)
}

internal class FukivoSplashController(
    reducedMotion: Boolean = false,
    alreadyStarted: Boolean = false,
) {
    var visible: Boolean = FukivoSplashTiming.shouldPlay(reducedMotion, alreadyStarted)
        private set
    var closing: Boolean = false
        private set
    var fadeAlpha: Float = 1f
        private set
    var elapsedMs: Float = 0f
        private set
    private var closeElapsedMs: Float = 0f

    fun advance(deltaMs: Float): Boolean {
        if (!visible) return false
        val delta = deltaMs.coerceAtLeast(0f)
        if (!closing) {
            elapsedMs = (elapsedMs + delta).coerceAtMost(FukivoSplashTiming.SAFETY_TIMEOUT_MS)
            if (elapsedMs >= FukivoSplashTiming.SAFETY_TIMEOUT_MS) beginClose()
            return visible
        }
        closeElapsedMs = (closeElapsedMs + delta).coerceAtMost(FukivoSplashTiming.FADE_OUT_MS)
        fadeAlpha = 1f - closeElapsedMs / FukivoSplashTiming.FADE_OUT_MS
        if (closeElapsedMs >= FukivoSplashTiming.FADE_OUT_MS) {
            fadeAlpha = 0f
            visible = false
        }
        return visible
    }

    fun complete() = beginClose()

    fun skip() = beginClose()

    private fun beginClose() {
        if (visible && !closing) {
            closing = true
            closeElapsedMs = 0f
            fadeAlpha = 1f
        }
    }
}

private val SplashEasing = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)
private val SplashPaper = Color(0xFFF2EFE7)
private val SplashIvory = Color(0xFFFAF7F2)
private val SplashAccent = Color(0xFFD93829)

/**
 * Fukivo cold-start video splash. The static first frame prevents any black
 * flash while the muted MediaPlayer warms up on its TextureView.
 */
@Composable
fun FukivoSplashOverlay(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val reducedMotion = remember(context) { isReducedMotion(context) }
    var splashVisible by rememberSaveable {
        mutableStateOf(FukivoSplashTiming.shouldPlay(reducedMotion))
    }
    var splashStarted by rememberSaveable { mutableStateOf(!splashVisible) }
    if (!splashVisible) return

    val closing = remember { mutableStateOf(false) }
    var elapsedMs by remember { mutableStateOf(0f) }
    val overlayAlpha = remember { Animatable(1f) }
    val contentAlpha = remember { Animatable(0f) }
    val mediaHandle = remember { SplashVideoHandle() }

    DisposableEffect(Unit) {
        onDispose { mediaHandle.release() }
    }

    LaunchedEffect(Unit) {
        contentAlpha.animateTo(
            targetValue = 1f,
            animationSpec = tween(FukivoSplashTiming.FIRST_FRAME_FADE_IN_MS.toInt()),
        )
    }

    LaunchedEffect(closing.value) {
        if (!closing.value) return@LaunchedEffect
        overlayAlpha.animateTo(
            targetValue = 0f,
            animationSpec = tween(
                durationMillis = FukivoSplashTiming.FADE_OUT_MS.toInt(),
                easing = SplashEasing,
            ),
        )
        splashVisible = false
    }

    LaunchedEffect(Unit) {
        if (splashStarted) {
            splashVisible = false
            return@LaunchedEffect
        }
        splashStarted = true
        val startNanos = withFrameNanos { it }
        while (isActive && !closing.value) {
            val nowNanos = withFrameNanos { it }
            val elapsed = (nowNanos - startNanos) / 1_000_000f
            elapsedMs = elapsed.coerceAtMost(FukivoSplashTiming.SAFETY_TIMEOUT_MS)
            if (elapsed >= FukivoSplashTiming.SAFETY_TIMEOUT_MS) {
                closing.value = true
            }
        }
    }

    val titleProgress = SplashEasing.transform(FukivoSplashTiming.titleProgress(elapsedMs))

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(SplashPaper)
            .graphicsLayer { alpha = overlayAlpha.value },
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = contentAlpha.value },
        ) {
            Image(
                painter = painterResource(R.drawable.fukivo_splash_first_frame),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )

            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { viewContext ->
                    TextureView(viewContext).also { view ->
                        mediaHandle.bind(view, viewContext) {
                            closing.value = true
                        }
                    }
                },
            )

            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(280.dp)
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color.Transparent,
                                Color(0x33000000),
                                Color(0xB3000000),
                            ),
                        ),
                    ),
            )

            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(bottom = 40.dp)
                    .graphicsLayer {
                        alpha = titleProgress
                        translationY = (1f - titleProgress) * 14.dp.toPx()
                    },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = "F U K I V O",
                    color = SplashIvory,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 4.sp,
                    ),
                )
                Spacer(modifier = Modifier.height(10.dp))
                Canvas(
                    modifier = Modifier
                        .width(84.dp)
                        .height(2.dp),
                ) {
                    drawLine(
                        color = SplashAccent,
                        start = Offset(0f, size.height / 2f),
                        end = Offset(size.width, size.height / 2f),
                        strokeWidth = size.height,
                        cap = StrokeCap.Round,
                    )
                }
            }
        }

        // Transparent top layer so taps anywhere, including over the TextureView, skip immediately.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    detectTapGestures(
                        onPress = { closing.value = true },
                    )
                },
        )
    }
}

private class SplashVideoHandle {
    private var mediaPlayer: MediaPlayer? = null
    private var surface: Surface? = null
    private var textureView: TextureView? = null
    private var videoWidth = 0
    private var videoHeight = 0

    fun bind(view: TextureView, context: Context, onFinished: () -> Unit) {
        textureView = view
        view.isOpaque = false
        view.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(
                surfaceTexture: SurfaceTexture,
                width: Int,
                height: Int,
            ) {
                start(context, surfaceTexture, onFinished)
            }

            override fun onSurfaceTextureSizeChanged(
                surfaceTexture: SurfaceTexture,
                width: Int,
                height: Int,
            ) {
                applyCenterCrop()
            }

            override fun onSurfaceTextureDestroyed(surfaceTexture: SurfaceTexture): Boolean {
                releasePlayer()
                return true
            }

            override fun onSurfaceTextureUpdated(surfaceTexture: SurfaceTexture) = Unit
        }
        if (view.isAvailable) {
            view.surfaceTexture?.let { start(context, it, onFinished) }
        }
    }

    private fun start(
        context: Context,
        surfaceTexture: SurfaceTexture,
        onFinished: () -> Unit,
    ) {
        releasePlayer()
        val playbackSurface = Surface(surfaceTexture)
        surface = playbackSurface
        val player = MediaPlayer()
        mediaPlayer = player
        try {
            context.resources.openRawResourceFd(R.raw.fukivo_splash).use { descriptor ->
                player.setDataSource(
                    descriptor.fileDescriptor,
                    descriptor.startOffset,
                    descriptor.length,
                )
            }
            player.setSurface(playbackSurface)
            player.setVolume(0f, 0f)
            player.isLooping = false
            player.setOnVideoSizeChangedListener { _, width, height ->
                videoWidth = width
                videoHeight = height
                applyCenterCrop()
            }
            player.setOnCompletionListener { onFinished() }
            player.setOnErrorListener { _, _, _ ->
                onFinished()
                true
            }
            player.setOnPreparedListener { prepared ->
                runCatching { prepared.start() }
            }
            player.prepareAsync()
        } catch (_: Throwable) {
            releasePlayer()
            onFinished()
        }
    }

    private fun applyCenterCrop() {
        val view = textureView ?: return
        val crop = centerCropTransform(
            viewWidth = view.width.toFloat(),
            viewHeight = view.height.toFloat(),
            sourceWidth = videoWidth.toFloat(),
            sourceHeight = videoHeight.toFloat(),
        )
        view.setTransform(
            Matrix().apply {
                setScale(crop.scaleX, crop.scaleY)
                postTranslate(crop.dx, crop.dy)
            },
        )
    }

    private fun releasePlayer() {
        val player = mediaPlayer
        mediaPlayer = null
        if (player != null) {
            runCatching { player.setOnPreparedListener(null) }
            runCatching { player.setOnCompletionListener(null) }
            runCatching { player.setOnErrorListener(null) }
            runCatching { player.setOnVideoSizeChangedListener(null) }
            runCatching { player.stop() }
            runCatching { player.release() }
        }
        surface?.let { runCatching { it.release() } }
        surface = null
        videoWidth = 0
        videoHeight = 0
    }

    fun release() {
        releasePlayer()
        textureView?.surfaceTextureListener = null
        textureView = null
    }
}

internal data class SplashCropTransform(
    val scaleX: Float,
    val scaleY: Float,
    val dx: Float,
    val dy: Float,
)

// TextureView's identity transform already stretches the video to the view bounds.
// Express the uniform cover mapping in that view space.
internal fun centerCropTransform(
    viewWidth: Float,
    viewHeight: Float,
    sourceWidth: Float,
    sourceHeight: Float,
): SplashCropTransform {
    if (viewWidth <= 0f || viewHeight <= 0f || sourceWidth <= 0f || sourceHeight <= 0f) {
        return SplashCropTransform(1f, 1f, 0f, 0f)
    }
    val coverScale = maxOf(viewWidth / sourceWidth, viewHeight / sourceHeight)
    val contentWidth = sourceWidth * coverScale
    val contentHeight = sourceHeight * coverScale
    return SplashCropTransform(
        scaleX = contentWidth / viewWidth,
        scaleY = contentHeight / viewHeight,
        dx = (viewWidth - contentWidth) / 2f,
        dy = (viewHeight - contentHeight) / 2f,
    )
}

private fun isReducedMotion(context: Context): Boolean = runCatching {
    Settings.Global.getFloat(
        context.contentResolver,
        Settings.Global.ANIMATOR_DURATION_SCALE,
        1f,
    ) == 0f
}.getOrDefault(false)
