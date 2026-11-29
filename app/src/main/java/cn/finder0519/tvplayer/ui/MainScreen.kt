package cn.finder0519.tvplayer.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.PlayerView
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.MaterialTheme as TvMaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import cn.finder0519.tvplayer.TvPlayerController
import cn.finder0519.tvplayer.util.QrBitmap
import java.util.Locale

@OptIn(ExperimentalTvMaterial3Api::class)
@UnstableApi
@Composable
fun MainScreen(controller: TvPlayerController) {
    val isPlaying by controller.isPlaying
    val qrUrl by controller.qrUrl
    val statusText by controller.statusText

    Surface(
        modifier = Modifier.fillMaxSize(),
        shape = RectangleShape,
    ) {
        if (isPlaying) {
            PlayerScreen(controller)
        } else {
            HomeScreen(
                qrUrl = qrUrl,
                statusText = statusText,
            )
        }
    }
}

@Composable
private fun HomeScreen(qrUrl: String?, statusText: String) {
    val context = LocalContext.current
    Box(
        modifier = Modifier.fillMaxSize().padding(32.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            Text(
                text = "TV Player",
                style = TvMaterialTheme.typography.headlineLarge,
            )
            if (qrUrl != null) {
                Text(
                    text = "请用手机扫描二维码打开控制页",
                    style = TvMaterialTheme.typography.bodyLarge,
                    textAlign = TextAlign.Center,
                )
                val bmp = QrBitmap.generate(qrUrl, 480)
                Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = "控制页二维码",
                    modifier = Modifier.size(420.dp),
                )
                Text(
                    text = qrUrl,
                    style = TvMaterialTheme.typography.bodyMedium,
                    color = Color.LightGray,
                )
            } else {
                Text(
                    text = "无法获取局域网 IP，请检查网络连接",
                    style = TvMaterialTheme.typography.bodyLarge,
                    color = Color.LightGray,
                    textAlign = TextAlign.Center,
                )
            }
            if (statusText.isNotEmpty()) {
                Text(
                    text = statusText,
                    style = TvMaterialTheme.typography.bodyMedium,
                    color = Color.LightGray,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
private fun PlayerScreen(controller: TvPlayerController) {
    // 播放页中按下系统「返回」键：直接销毁播放器并回到二维码主页
    BackHandler(enabled = true) {
        controller.backToHome()
    }

    val isBuffering by controller.playerManager.isBuffering

    Box(modifier = Modifier.fillMaxSize()) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                PlayerView(ctx).apply {
                    player = controller.playerManager.exoPlayer
                    // 不使用 ExoPlayer 默认播放控件，保持纯视频画面
                    useController = false
                    // 缓冲提示统一由下方 Compose 遮罩展示，关闭自带转圈避免重复
                    setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
                    // 播放页保持屏幕常亮，禁止系统休眠
                    keepScreenOn = true
                }
            },
            update = { view ->
                view.player = controller.playerManager.exoPlayer
            },
        )
        if (isBuffering) {
            BufferingOverlay(controller)
        }
    }
}

/** 缓冲遮罩：半透明背景上展示转圈动画与实时下载速度。 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun BufferingOverlay(controller: TvPlayerController) {
    val speed by controller.playerManager.downloadSpeed
    val speedText = formatSpeed(speed)
    val accentColor = TvMaterialTheme.colorScheme.primary

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.6f)),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            val transition = rememberInfiniteTransition(label = "buffering")
            val angle by transition.animateFloat(
                initialValue = 0f,
                targetValue = 360f,
                animationSpec = infiniteRepeatable(tween(durationMillis = 1000, easing = LinearEasing)),
                label = "angle",
            )
            Canvas(modifier = Modifier.size(56.dp)) {
                drawArc(
                    color = accentColor,
                    startAngle = angle,
                    sweepAngle = 280f,
                    useCenter = false,
                    style = Stroke(width = 5.dp.toPx(), cap = StrokeCap.Round),
                )
            }
            Text(
                text = "缓冲中…",
                style = TvMaterialTheme.typography.titleMedium,
            )
            Text(
                text = "↓ $speedText",
                style = TvMaterialTheme.typography.bodyMedium,
                color = Color.LightGray,
            )
        }
    }
}

private fun formatSpeed(bytesPerSecond: Long): String = when {
    bytesPerSecond >= 1024 * 1024 -> String.format(Locale.US, "%.1f MB/s", bytesPerSecond / 1048576.0)
    bytesPerSecond >= 1024 -> String.format(Locale.US, "%.0f KB/s", bytesPerSecond / 1024.0)
    else -> "$bytesPerSecond B/s"
}
