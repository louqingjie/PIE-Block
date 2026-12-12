package asia.pieblock.app.music

import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import asia.pieblock.core.model.MusicConfig
import asia.pieblock.core.music.BuzzerPreview
import java.awt.Component
import java.nio.file.Path
import java.util.concurrent.atomic.AtomicReference
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.DataLine
import javax.sound.sampled.SourceDataLine
import javax.swing.JFileChooser
import javax.swing.SwingUtilities
import javax.swing.filechooser.FileNameExtensionFilter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 音乐页的 MIDI/WAV 文件对话框与试听播放器。
 *
 * 与 `ProjectFileDialogs` 同一套 Swing 线程约定：对话框必须在 EDT 上弹出；
 * 若从协程里调用则切回 EDT，避免 Swing 线程约束。
 */

// ---------------------------------------------------------------------------
// 文件名纯逻辑（可单测）
// ---------------------------------------------------------------------------

/** MIDI/WAV 文件名与扩展名处理（纯逻辑，不碰文件系统）。 */
object MusicFiles {
    const val MIDI_EXTENSION: String = ".mid"
    const val WAV_EXTENSION: String = ".wav"

    /** 是否已带 `.mid` / `.midi` 后缀（大小写不敏感）。 */
    fun hasMidiExtension(path: Path): Boolean {
        val name = path.fileName?.toString()?.lowercase() ?: return false
        return name.endsWith(".mid") || name.endsWith(".midi")
    }

    /** 是否已带 `.wav` 后缀（大小写不敏感）。 */
    fun hasWavExtension(path: Path): Boolean =
        path.fileName?.toString()?.lowercase()?.endsWith(WAV_EXTENSION) == true

    /** 补 `.mid` 后缀；已有 `.mid`/`.midi` 时原样返回。 */
    fun normalizeMidiExtension(path: Path): Path {
        if (hasMidiExtension(path)) return path
        val fileName = path.fileName?.toString()
            ?: throw IllegalArgumentException("路径缺少文件名：$path")
        return path.resolveSibling(fileName + MIDI_EXTENSION)
    }

    /** 补 `.wav` 后缀；已有则原样返回。 */
    fun normalizeWavExtension(path: Path): Path {
        if (hasWavExtension(path)) return path
        val fileName = path.fileName?.toString()
            ?: throw IllegalArgumentException("路径缺少文件名：$path")
        return path.resolveSibling(fileName + WAV_EXTENSION)
    }

    /** 导出 MIDI 的默认文件名：轨名（去掉非法路径字符）或 `pieblock_music`。 */
    fun suggestedMidiName(trackName: String?): String =
        sanitize(trackName) ?: "pieblock_music"

    /** 导出 WAV 的默认文件名。 */
    fun suggestedWavName(trackName: String?): String = sanitize(trackName) ?: "pieblock_music"

    /** 去掉空白与路径分隔符，保证默认文件名可用。 */
    private fun sanitize(name: String?): String? {
        val trimmed = name?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        val cleaned = trimmed
            .replace('/', '_')
            .replace('\\', '_')
            .replace(':', '_')
            .replace('*', '_')
            .replace('?', '_')
            .replace('"', '_')
            .replace('<', '_')
            .replace('>', '_')
            .replace('|', '_')
        return cleaned.ifEmpty { null }
    }
}

/** Swing 文件对话框封装（只做选择，不做读写）。 */
object MusicFileDialogs {
    /** 打开 MIDI 文件；取消返回 `null`。 */
    fun chooseOpenMidi(
        parent: Component? = null,
        initialDirectory: Path? = null,
    ): Path? = onSwingThread {
        val chooser = JFileChooser().apply {
            dialogTitle = "导入 MIDI"
            fileSelectionMode = JFileChooser.FILES_ONLY
            isAcceptAllFileFilterUsed = false
            fileFilter = FileNameExtensionFilter("MIDI 文件 (*.mid, *.midi)", "mid", "midi")
            initialDirectory?.let { currentDirectory = it.toFile() }
        }
        if (chooser.showOpenDialog(parent) != JFileChooser.APPROVE_OPTION) return@onSwingThread null
        chooser.selectedFile?.toPath()
    }

    /** 另存 MIDI：返回补过 `.mid` 后缀的路径；取消返回 `null`。 */
    fun chooseSaveMidi(
        suggestedName: String,
        parent: Component? = null,
        initialDirectory: Path? = null,
    ): Path? = saveChooser(
        title = "导出 MIDI",
        suggestedFileName = MusicFiles.suggestedMidiName(suggestedName) + MusicFiles.MIDI_EXTENSION,
        filterDescription = "MIDI 文件 (*.mid)",
        extensions = arrayOf("mid"),
        parent = parent,
        initialDirectory = initialDirectory,
    )?.let(MusicFiles::normalizeMidiExtension)

    /** 另存 WAV：返回补过 `.wav` 后缀的路径；取消返回 `null`。 */
    fun chooseSaveWav(
        suggestedName: String,
        parent: Component? = null,
        initialDirectory: Path? = null,
    ): Path? = saveChooser(
        title = "导出蜂鸣器试听 WAV",
        suggestedFileName = MusicFiles.suggestedWavName(suggestedName) + MusicFiles.WAV_EXTENSION,
        filterDescription = "WAV 音频 (*.wav)",
        extensions = arrayOf("wav"),
        parent = parent,
        initialDirectory = initialDirectory,
    )?.let(MusicFiles::normalizeWavExtension)

    private fun saveChooser(
        title: String,
        suggestedFileName: String,
        filterDescription: String,
        extensions: Array<String>,
        parent: Component?,
        initialDirectory: Path?,
    ): Path? = onSwingThread {
        val startDirectory = initialDirectory?.takeIf { it.toFile().isDirectory }
        val chooser = JFileChooser().apply {
            dialogTitle = title
            fileSelectionMode = JFileChooser.FILES_ONLY
            isAcceptAllFileFilterUsed = false
            fileFilter = FileNameExtensionFilter(filterDescription, *extensions)
            startDirectory?.let {
                currentDirectory = it.toFile()
                selectedFile = it.resolve(suggestedFileName).toFile()
            }
        }
        if (chooser.showSaveDialog(parent) != JFileChooser.APPROVE_OPTION) return@onSwingThread null
        chooser.selectedFile?.toPath()
    }

    private fun <T> onSwingThread(block: () -> T): T {
        if (SwingUtilities.isEventDispatchThread()) return block()
        val result = AtomicReference<Result<T>?>(null)
        SwingUtilities.invokeAndWait { result.set(runCatching(block)) }
        return result.get()!!.getOrThrow()
    }
}

// ---------------------------------------------------------------------------
// 音频播放
// ---------------------------------------------------------------------------

/**
 * 极简 WAV 播放器（`javax.sound.sampled`，JDK 自带，不引入额外音频库）。
 *
 * 只支持 [BuzzerPreview] 产出的格式（16bit 单声道 PCM WAV）；播放线程是守护线程，
 * 停止时关闭 `SourceDataLine` 让阻塞中的 `write` 立刻返回。没有音频设备/无头环境
 * 时 [play] 返回 `false`，UI 会提示“改为导出 WAV”。
 */
class MusicAudioPlayer {
    @Volatile
    private var line: SourceDataLine? = null

    @Volatile
    private var running: Boolean = false

    @Volatile
    private var loop: Boolean = false

    @Volatile
    private var totalMillis: Long = 0

    @Volatile
    private var startedNanos: Long = 0

    private var thread: Thread? = null

    /** 当前是否真的在播放（音频线程结束后自动变 false）。 */
    val isPlaying: Boolean get() = running

    /**
     * 播放一段 WAV 字节（`loop=true` 时循环播放直到 [stop]）。
     *
     * @return 音频设备不可用/格式异常时返回 `false`（不抛出，交给 UI 提示）。
     */
    fun play(wav: ByteArray, loop: Boolean = false): Boolean {
        stop()
        val sampleRate = readIntLe(wav, 24)
        val dataSize = readIntLe(wav, 40)
        if (sampleRate <= 0 || dataSize <= 0 || wav.size < BuzzerPreview.HEADER_SIZE + dataSize) {
            return false
        }
        val pcm = wav.copyOfRange(BuzzerPreview.HEADER_SIZE, BuzzerPreview.HEADER_SIZE + dataSize)
        val format = AudioFormat(sampleRate.toFloat(), 16, 1, true, false)
        val dataLine = try {
            AudioSystem.getLine(DataLine.Info(SourceDataLine::class.java, format)) as SourceDataLine
        } catch (_: Exception) {
            return false
        }
        try {
            dataLine.open(format)
            dataLine.start()
        } catch (_: Exception) {
            try { dataLine.close() } catch (_: Exception) { /* 关闭失败不影响返回值 */ }
            return false
        }
        this.loop = loop
        totalMillis = (dataSize.toLong() * 1000L / (sampleRate.toLong() * 2L)).coerceAtLeast(1)
        startedNanos = System.nanoTime()
        running = true
        line = dataLine
        thread = Thread(
            { writeLoop(dataLine, pcm) },
            "pieblock-music-preview",
        ).apply {
            isDaemon = true
            start()
        }
        return true
    }

    /** 当前播放位置（毫秒；循环播放时在总时长内回绕）。 */
    fun positionMillis(): Long {
        if (!running) return 0
        val elapsed = (System.nanoTime() - startedNanos) / 1_000_000
        return if (loop && totalMillis > 0) elapsed % totalMillis else elapsed.coerceAtMost(totalMillis)
    }

    /** 停止播放并释放音频行（可重复调用）。 */
    fun stop() {
        running = false
        val active = line
        line = null
        thread?.interrupt()
        thread = null
        if (active != null) {
            try { active.stop() } catch (_: Exception) { /* 已停止 */ }
            try { active.close() } catch (_: Exception) { /* 已关闭 */ }
        }
    }

    private fun writeLoop(dataLine: SourceDataLine, pcm: ByteArray) {
        val shouldLoop = loop
        try {
            do {
                var offset = 0
                while (offset < pcm.size && running) {
                    val chunk = minOf(pcm.size - offset, 4096)
                    val written = dataLine.write(pcm, offset, chunk)
                    if (written <= 0) break
                    offset += written
                }
            } while (running && shouldLoop)
        } catch (_: Exception) {
            // 停止时关闭音频行会让 write 抛异常，属于预期路径。
        } finally {
            running = false
            try { dataLine.stop() } catch (_: Exception) { /* 已停止 */ }
            try { dataLine.close() } catch (_: Exception) { /* 已关闭 */ }
        }
    }

    private fun readIntLe(bytes: ByteArray, offset: Int): Int {
        if (offset < 0 || offset + 4 > bytes.size) return -1
        return (bytes[offset].toInt() and 0xff) or
            ((bytes[offset + 1].toInt() and 0xff) shl 8) or
            ((bytes[offset + 2].toInt() and 0xff) shl 16) or
            ((bytes[offset + 3].toInt() and 0xff) shl 24)
    }
}

/**
 * 音乐页的预览播放状态（Compose 状态 + 协程渲染 + 音频播放线程）。
 *
 * - [play] 在后台线程渲染 [BuzzerPreview.renderMusicPreviewWav]（长曲目可达数十 MB，
 *   不能阻塞 UI 线程），渲染完成后交给 [MusicAudioPlayer]；
 * - 播放中每 50ms 轮询一次播放位置，供播放头/五线谱预览跟随；
 * - 停止/重新播放用请求号防竞态：旧渲染完成后不会把声音放出来。
 */
class MusicPlaybackState(private val scope: CoroutineScope) {
    private val player = MusicAudioPlayer()
    private val auditionPlayer = MusicAudioPlayer()
    private var job: Job? = null
    private var request: Int = 0

    /** 是否处于播放（含后台渲染阶段）。 */
    var isPlaying by mutableStateOf(false)
        private set

    /** 是否正在后台渲染试听 WAV（长曲目需要一点时间）。 */
    var loading by mutableStateOf(false)
        private set

    /** 当前播放位置（毫秒）。 */
    var positionMs by mutableStateOf(0L)
        private set

    /** 最近一次播放失败的原因（没有音频设备/渲染失败）。 */
    var error by mutableStateOf<String?>(null)
        private set

    /** 循环预览开关（下次 [play] 生效）。 */
    var loop by mutableStateOf(false)

    /** 当前正在试听的音高（点钢琴键时高亮）。 */
    var auditionPitch by mutableStateOf<Int?>(null)
        private set

    /** 开始播放（会先停掉上一次播放）。 */
    fun play(config: MusicConfig) {
        stop()
        val currentRequest = request
        error = null
        isPlaying = true
        loading = true
        job = scope.launch {
            val wav = withContext(Dispatchers.Default) {
                runCatching { BuzzerPreview.renderMusicPreviewWav(config) }
            }.getOrElse { failure ->
                if (currentRequest == request) {
                    error = "试听音频生成失败：${failure.message ?: failure}"
                    isPlaying = false
                    loading = false
                }
                return@launch
            }
            if (currentRequest != request) return@launch
            loading = false
            val started = player.play(wav, loop)
            if (!started) {
                if (currentRequest == request) {
                    error = "无法打开音频设备，已生成试听数据；请改用“导出 WAV”"
                    isPlaying = false
                }
                return@launch
            }
            while (isActive && player.isPlaying) {
                delay(50)
                positionMs = player.positionMillis()
            }
            if (currentRequest == request) {
                isPlaying = false
                positionMs = 0L
                loading = false
            }
        }
    }

    /** 停止播放并作废尚未完成的渲染请求。 */
    fun stop() {
        request++
        job?.cancel()
        job = null
        player.stop()
        isPlaying = false
        loading = false
        positionMs = 0L
    }

    /** 播放/停止切换。 */
    fun toggle(config: MusicConfig) {
        if (isPlaying) stop() else play(config)
    }

    /** 点钢琴键试听：一段 180ms 的方波（替换上一段试听）。 */
    fun audition(pitch: Int) {
        if (pitch !in MusicEditLimits.MIN_PITCH..MusicEditLimits.MAX_PITCH) return
        auditionPitch = pitch
        val wav = runCatching { BuzzerPreview.renderSquareToneWav(pitch, 180) }.getOrNull() ?: return
        auditionPlayer.play(wav, loop = false)
    }

    /** 松开钢琴键/停止试听。 */
    fun stopAudition() {
        auditionPitch = null
        auditionPlayer.stop()
    }

    /** 页面离开时释放音频资源。 */
    fun dispose() {
        stop()
        stopAudition()
    }
}

/** 创建与当前组合生命周期绑定的预览播放状态。 */
@androidx.compose.runtime.Composable
fun rememberMusicPlayback(): MusicPlaybackState {
    val scope = rememberCoroutineScope()
    val state = remember(scope) { MusicPlaybackState(scope) }
    DisposableEffect(state) {
        onDispose { state.dispose() }
    }
    return state
}
