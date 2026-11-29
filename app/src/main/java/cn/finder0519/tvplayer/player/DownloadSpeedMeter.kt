package cn.finder0519.tvplayer.player

import android.net.Uri
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener

/**
 * 统计最近一段时间内实际读取的字节数，用于估算当前下载速度。
 *
 * 读取发生在播放器的加载线程，读取速度查询发生在主线程，故内部用锁保护。
 */
class DownloadSpeedMeter {

    private val lock = Any()
    private val samples = ArrayDeque<Sample>()
    private var windowBytes = 0L
    private var lastReadAt = 0L

    /** 记录一次读取到的字节数。 */
    fun record(bytes: Int) {
        if (bytes <= 0) return
        val now = SystemClock.elapsedRealtime()
        synchronized(lock) {
            samples.addLast(Sample(now, bytes.toLong()))
            windowBytes += bytes
            lastReadAt = now
            trim(now)
        }
    }

    /** 最近一段时间内的平均下载速度（字节/秒）；长时间没有数据时返回 0。 */
    fun bytesPerSecond(): Long {
        val now = SystemClock.elapsedRealtime()
        synchronized(lock) {
            trim(now)
            if (samples.isEmpty() || now - lastReadAt > STALE_MS) return 0
            val spanMs = (now - samples.first().atMs).coerceIn(MIN_SPAN_MS, WINDOW_MS)
            return windowBytes * 1000 / spanMs
        }
    }

    /** 开始新一轮统计前清空历史采样。 */
    fun reset() {
        synchronized(lock) {
            samples.clear()
            windowBytes = 0
            lastReadAt = 0
        }
    }

    private fun trim(now: Long) {
        while (samples.isNotEmpty() && now - samples.first().atMs > WINDOW_MS) {
            windowBytes -= samples.removeFirst().bytes
        }
    }

    private data class Sample(val atMs: Long, val bytes: Long)

    private companion object {
        const val WINDOW_MS = 2000L
        const val MIN_SPAN_MS = 500L
        const val STALE_MS = 2500L
    }
}

/**
 * 包裹真实数据源，将每次读取的字节数上报给 [DownloadSpeedMeter]。
 */
@OptIn(UnstableApi::class)
internal class SpeedMeasureDataSource(
    private val upstream: DataSource,
    private val meter: DownloadSpeedMeter,
) : DataSource {

    override fun addTransferListener(transferListener: TransferListener) {
        upstream.addTransferListener(transferListener)
    }

    override fun open(dataSpec: DataSpec): Long = upstream.open(dataSpec)

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        val read = upstream.read(buffer, offset, length)
        meter.record(read)
        return read
    }

    override fun getUri(): Uri? = upstream.uri

    override fun getResponseHeaders(): Map<String, List<String>> = upstream.responseHeaders

    override fun close() {
        upstream.close()
    }
}
