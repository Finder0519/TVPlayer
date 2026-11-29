package cn.finder0519.tvplayer.player

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.mutableStateOf
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import cn.finder0519.tvplayer.model.PlayRequest
import cn.finder0519.tvplayer.model.ProxyConfig
import cn.finder0519.tvplayer.model.ProxyType
import okhttp3.OkHttpClient
import java.net.InetSocketAddress
import java.net.Proxy

/**
 * 负责创建 ExoPlayer 并支持通过 http / socks5 代理播放。
 */
class PlayerManager(private val context: Context) {

    private var player: ExoPlayer? = null

    private var currentUrl: String? = null
    private var currentProxy: ProxyConfig = ProxyConfig.NONE

    /** 播放加载失败时的回调（只会回调一次）。 */
    var onPlayerError: (() -> Unit)? = null

    /** 播放器是否正在缓冲（首次加载或播放中途卡顿）。 */
    val isBuffering = mutableStateOf(false)

    /** 缓冲期间的实时下载速度（字节/秒）。 */
    val downloadSpeed = mutableStateOf(0L)

    private var errorNotified = false

    private val mainHandler = Handler(Looper.getMainLooper())
    private val speedMeter = DownloadSpeedMeter()

    /** 缓冲期间定时刷新下载速度，供界面展示。 */
    private val speedTicker = object : Runnable {
        override fun run() {
            downloadSpeed.value = speedMeter.bytesPerSecond()
            if (isBuffering.value) {
                mainHandler.postDelayed(this, SPEED_TICK_MS)
            }
        }
    }

    private val listener = object : Player.Listener {
        override fun onPlayerError(error: PlaybackException) {
            if (!errorNotified) {
                errorNotified = true
                onPlayerError?.invoke()
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            val buffering = playbackState == Player.STATE_BUFFERING
            if (buffering == isBuffering.value) return
            isBuffering.value = buffering
            if (buffering) {
                mainHandler.post(speedTicker)
            } else {
                mainHandler.removeCallbacks(speedTicker)
                speedMeter.reset()
                downloadSpeed.value = 0L
            }
        }
    }

    val exoPlayer: ExoPlayer?
        get() = player

    /**
     * 是否存在当前配置变更（URL 或代理）。
     */
    fun needsReset(req: PlayRequest): Boolean {
        return currentUrl != req.url || currentProxy != req.proxy
    }

    /**
     * 使用指定配置播放。若配置与当前一致则仅播放（恢复暂停）。\n     */
    fun play(req: PlayRequest) {
        val current = player
        if (current == null || needsReset(req)) {
            // 配置变化，重新构建播放器
            errorNotified = false
            mainHandler.removeCallbacks(speedTicker)
            isBuffering.value = false
            speedMeter.reset()
            downloadSpeed.value = 0L
            val old = current
            if (old != null) {
                old.removeListener(listener)
                old.release()
            }
            currentUrl = req.url
            currentProxy = req.proxy
            val newPlayer = buildPlayer(req.url, req.proxy)
            newPlayer.addListener(listener)
            player = newPlayer
            newPlayer.setMediaItem(MediaItem.fromUri(req.url))
            newPlayer.prepare()
            newPlayer.playWhenReady = true
        } else {
            current.playWhenReady = true
            current.play()
        }
    }

    /**
     * 停止播放并释放资源。
     */
    fun stop() {
        mainHandler.removeCallbacks(speedTicker)
        isBuffering.value = false
        speedMeter.reset()
        downloadSpeed.value = 0L
        player?.let {
            it.removeListener(listener)
            it.stop()
            it.release()
        }
        player = null
        currentUrl = null
        currentProxy = ProxyConfig.NONE
    }

    private fun buildPlayer(url: String, proxy: ProxyConfig): ExoPlayer {
        val client = when (proxy.type) {
            ProxyType.NONE -> OkHttpClient.Builder().build()
            else -> OkHttpClient.Builder()
                .proxy(
                    when (proxy.type) {
                        ProxyType.HTTP -> Proxy(Proxy.Type.HTTP, InetSocketAddress(proxy.host, proxy.port))
                        ProxyType.SOCKS5 -> Proxy(Proxy.Type.SOCKS, InetSocketAddress(proxy.host, proxy.port))
                        ProxyType.NONE -> Proxy.NO_PROXY
                    }
                )
                .build()
        }
        // 在真实数据源外包一层，统计缓冲期间的网络读取字节数
        val upstreamFactory = OkHttpDataSource.Factory(client)
        val dataSourceFactory = object : DataSource.Factory {
            override fun createDataSource(): DataSource =
                SpeedMeasureDataSource(upstreamFactory.createDataSource(), speedMeter)
        }
        return ExoPlayer.Builder(context)
            .setMediaSourceFactory(DefaultMediaSourceFactory(context).setDataSourceFactory(dataSourceFactory))
            .build()
    }

    private companion object {
        const val SPEED_TICK_MS = 500L
    }
}
