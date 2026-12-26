package uz.mediastudio.converter

import com.antonkarpenko.ffmpegkit.FFmpegKit
import com.antonkarpenko.ffmpegkit.FFmpegSession
import com.antonkarpenko.ffmpegkit.FFprobeKit
import com.antonkarpenko.ffmpegkit.ReturnCode
import java.io.File
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToLong

object MediaConverterEngine {

    private val timeRegex = Regex("^\\s*(?:(\\d+):)?(\\d{1,2}):(\\d{1,2}(?:\\.\\d+)?)\\s*$")
    private val secRegex = Regex("^\\s*(\\d+(?:\\.\\d+)?)\\s*$")

    @Volatile
    private var activeSessionId: Long? = null

    fun parseTimestampSeconds(raw: String?): Double? {
        if (raw.isNullOrBlank()) return null
        val text = raw.trim()
        timeRegex.matchEntire(text)?.let { m ->
            val h = m.groupValues[1].ifBlank { "0" }.toInt()
            val min = m.groupValues[2].toInt()
            val s = m.groupValues[3].toDouble()
            if (min >= 60 || s >= 60.0) {
                throw IllegalArgumentException("Noto‘g‘ri vaqt: '$text'. Masalan: 00:01:30 yoki 01:30")
            }
            return h * 3600.0 + min * 60.0 + s
        }
        secRegex.matchEntire(text)?.let { m ->
            return m.groupValues[1].toDouble()
        }
        throw IllegalArgumentException("Noto‘g‘ri vaqt: '$text'. Masalan: 00:01:30, 01:30 yoki 90")
    }

    fun formatDurationMs(ms: Long): String {
        if (ms <= 0L) return "--:--"
        val totalSec = (ms / 1000.0).roundToLong()
        val h = totalSec / 3600
        val m = (totalSec % 3600) / 60
        val s = totalSec % 60
        return if (h > 0) {
            String.format(Locale.US, "%02d:%02d:%02d", h, m, s)
        } else {
            String.format(Locale.US, "%02d:%02d", m, s)
        }
    }

    fun formatBytes(bytes: Long): String {
        if (bytes < 1024) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024) return String.format(Locale.US, "%.1f KB", kb)
        val mb = kb / 1024.0
        if (mb < 1024) return String.format(Locale.US, "%.2f MB", mb)
        return String.format(Locale.US, "%.2f GB", mb / 1024.0)
    }

    fun mimeTypeForExtension(ext: String): String = when (ext.lowercase(Locale.US)) {
        "flac" -> "audio/flac"
        "mp3" -> "audio/mpeg"
        "wav" -> "audio/wav"
        "m4a" -> "audio/mp4"
        "ogg" -> "audio/ogg"
        "mp4" -> "video/mp4"
        "gif" -> "image/gif"
        else -> "application/octet-stream"
    }

    fun probe(filePath: String): ProbedMedia? {
        return try {
            val session = FFprobeKit.getMediaInformation(filePath)
            val info = session.mediaInformation ?: return null
            val durationMs = ((info.duration?.toDoubleOrNull() ?: 0.0) * 1000.0).roundToLong()
            val sizeBytes = info.size?.toLongOrNull() ?: File(filePath).length()
            val formatName = info.format ?: ""

            var width: Int? = null
            var height: Int? = null
            val audioTracks = mutableListOf<AudioTrackInfo>()
            var audioCounter = 0

            info.streams?.forEach { stream ->
                when (stream.type?.lowercase(Locale.US)) {
                    "video" -> {
                        if (width == null && stream.width != null && stream.height != null) {
                            width = stream.width.toInt()
                            height = stream.height.toInt()
                        }
                    }

                    "audio" -> {
                        val tags = stream.tags
                        val lang = tags?.optString("language", "") ?: ""
                        val title = tags?.optString("title", "") ?: ""
                        audioTracks.add(
                            AudioTrackInfo(
                                audioIndex = audioCounter++,
                                codecName = stream.codec ?: "audio",
                                language = lang,
                                title = title,
                                sampleRate = stream.sampleRate ?: "",
                                channelLayout = stream.channelLayout ?: "",
                            )
                        )
                    }
                }
            }

            ProbedMedia(
                durationMs = durationMs,
                sizeBytes = sizeBytes,
                formatName = formatName,
                width = width,
                height = height,
                audioTracks = audioTracks,
            )
        } catch (_: Exception) {
            null
        }
    }

    fun buildArguments(request: ConversionRequest): Pair<Array<String>, Long> {
        val startSec = parseTimestampSeconds(request.startTime)
        val endSec = parseTimestampSeconds(request.endTime)
        if (startSec != null && endSec != null && endSec <= startSec) {
            throw IllegalArgumentException("Tugash vaqti boshlanish vaqtidan katta bo‘lishi kerak.")
        }

        val clipDurationSec = when {
            endSec != null -> max(0.1, endSec - (startSec ?: 0.0))
            else -> null
        }

        val expectedDurationMs = when {
            clipDurationSec != null -> (clipDurationSec * 1000.0).roundToLong()
            request.durationMs > 0L && startSec != null -> max(100L, request.durationMs - (startSec * 1000.0).roundToLong())
            else -> request.durationMs
        }

        val args = mutableListOf<String>()
        args.add("-y")
        args.add("-hide_banner")

        when (request.tool) {
            ConversionTool.VIDEO_TO_FLAC -> {
                addTrimInput(args, startSec, request.inputPath)
                addTrimDuration(args, clipDurationSec)
                args.addAll(
                    listOf(
                        "-map", "0:a:${request.audioTrackIndex}",
                        "-vn", "-sn", "-dn",
                        "-c:a", "flac",
                        "-compression_level", request.compressionLevel.coerceIn(0, 12).toString(),
                    )
                )
                applyFlacAudioParams(args, request)
                addMetadata(args, request)
            }

            ConversionTool.VIDEO_TO_AUDIO -> {
                addTrimInput(args, startSec, request.inputPath)
                addTrimDuration(args, clipDurationSec)
                args.addAll(listOf("-map", "0:a:${request.audioTrackIndex}", "-vn", "-sn", "-dn"))
                applyTargetAudioCodec(args, request.targetAudioFormat, request)
                addMetadata(args, request)
            }

            ConversionTool.AUDIO_TO_AUDIO -> {
                addTrimInput(args, startSec, request.inputPath)
                addTrimDuration(args, clipDurationSec)
                args.addAll(listOf("-map", "0:a:0", "-vn", "-sn", "-dn"))
                applyTargetAudioCodec(args, request.targetAudioFormat, request)
                addMetadata(args, request)
            }

            ConversionTool.MP3_TO_VIDEO -> {
                val w = request.resolution.width
                val h = request.resolution.height
                when (request.bgMode) {
                    AudioVideoBgMode.COVER_IMAGE -> {
                        val coverPath = request.coverImagePath
                            ?: throw IllegalArgumentException("Rasm (Cover) rejimida rasm tanlang yoki boshqa fon turini belgilang.")
                        args.addAll(listOf("-loop", "1", "-i", coverPath))
                        addTrimInput(args, startSec, request.inputPath)
                        addTrimDuration(args, clipDurationSec)
                        val vf = "scale=$w:$h:force_original_aspect_ratio=decrease,pad=$w:$h:(ow-iw)/2:(oh-ih)/2:color=#0F172A,setsar=1"
                        args.addAll(
                            listOf(
                                "-map", "0:v:0",
                                "-map", "1:a:0",
                                "-c:v", "libx264",
                                "-tune", "stillimage",
                                "-preset", "veryfast",
                                "-pix_fmt", "yuv420p",
                                "-vf", vf,
                                "-r", "2",
                                "-c:a", "aac",
                                "-b:a", "${request.audioBitrateKbps}k",
                                "-shortest",
                                "-movflags", "+faststart",
                            )
                        )
                    }

                    AudioVideoBgMode.WAVEFORM -> {
                        addTrimInput(args, startSec, request.inputPath)
                        addTrimDuration(args, clipDurationSec)
                        val waveHeight = (h * 0.48).toInt().coerceAtLeast(180)
                        val filter = "color=c=#0F172A:s=${w}x${h}:r=25[bg];" +
                            "[0:a]showwaves=s=${w}x${waveHeight}:mode=cline:colors=#3B82F6|#10B981:rate=25[w];" +
                            "[bg][w]overlay=0:(H-h)/2:shortest=1,format=yuv420p[v]"
                        args.addAll(
                            listOf(
                                "-filter_complex", filter,
                                "-map", "[v]",
                                "-map", "0:a:0",
                                "-c:v", "libx264",
                                "-preset", "veryfast",
                                "-c:a", "aac",
                                "-b:a", "${request.audioBitrateKbps}k",
                                "-shortest",
                                "-movflags", "+faststart",
                            )
                        )
                    }

                    AudioVideoBgMode.SOLID_COLOR -> {
                        args.addAll(listOf("-f", "lavfi", "-i", "color=c=#0F172A:s=${w}x${h}:r=2"))
                        addTrimInput(args, startSec, request.inputPath)
                        addTrimDuration(args, clipDurationSec)
                        args.addAll(
                            listOf(
                                "-map", "0:v:0",
                                "-map", "1:a:0",
                                "-c:v", "libx264",
                                "-tune", "stillimage",
                                "-preset", "veryfast",
                                "-pix_fmt", "yuv420p",
                                "-c:a", "aac",
                                "-b:a", "${request.audioBitrateKbps}k",
                                "-shortest",
                                "-movflags", "+faststart",
                            )
                        )
                    }
                }
                addMetadata(args, request)
            }

            ConversionTool.VIDEO_TO_GIF -> {
                addTrimInput(args, startSec, request.inputPath)
                addTrimDuration(args, clipDurationSec)
                val vf = "fps=${request.gifFps},scale=${request.gifWidth}:-1:flags=lanczos," +
                    "split[s0][s1];[s0]palettegen[p];[s1][p]paletteuse"
                args.addAll(listOf("-vf", vf, "-loop", "0"))
            }

            ConversionTool.COMPRESS_VIDEO -> {
                addTrimInput(args, startSec, request.inputPath)
                addTrimDuration(args, clipDurationSec)
                args.addAll(
                    listOf(
                        "-c:v", "libx264",
                        "-crf", request.compressCrf.toString(),
                        "-preset", "veryfast",
                        "-pix_fmt", "yuv420p",
                    )
                )
                request.compressMaxHeight?.let { maxH ->
                    args.addAll(listOf("-vf", "scale=-2:'min($maxH,ih)'"))
                }
                args.addAll(
                    listOf(
                        "-c:a", "aac",
                        "-b:a", "128k",
                        "-movflags", "+faststart",
                    )
                )
                addMetadata(args, request)
            }
        }

        args.add(request.outputPath)
        return Pair(args.toTypedArray(), expectedDurationMs)
    }

    private fun addTrimInput(args: MutableList<String>, startSec: Double?, path: String) {
        if (startSec != null) {
            args.addAll(listOf("-ss", String.format(Locale.US, "%.3f", startSec)))
        }
        args.addAll(listOf("-i", path))
    }

    private fun addTrimDuration(args: MutableList<String>, clipDurationSec: Double?) {
        if (clipDurationSec != null) {
            args.addAll(listOf("-t", String.format(Locale.US, "%.3f", clipDurationSec)))
        }
    }

    private fun applyFlacAudioParams(args: MutableList<String>, request: ConversionRequest) {
        when (request.bitDepth) {
            "16" -> args.addAll(listOf("-sample_fmt", "s16"))
            "24" -> args.addAll(listOf("-sample_fmt", "s32", "-bits_per_raw_sample", "24"))
        }
        request.sampleRate?.let { args.addAll(listOf("-ar", it.toString())) }
        request.channels?.let { args.addAll(listOf("-ac", it.toString())) }
    }

    private fun applyTargetAudioCodec(
        args: MutableList<String>,
        format: String,
        request: ConversionRequest,
    ) {
        when (format.lowercase(Locale.US)) {
            "flac" -> {
                args.addAll(
                    listOf(
                        "-c:a", "flac",
                        "-compression_level", request.compressionLevel.coerceIn(0, 12).toString(),
                    )
                )
                applyFlacAudioParams(args, request)
            }

            "mp3" -> {
                args.addAll(listOf("-c:a", "libmp3lame", "-b:a", "${request.audioBitrateKbps}k"))
                request.sampleRate?.let { args.addAll(listOf("-ar", it.toString())) }
                request.channels?.let { args.addAll(listOf("-ac", it.toString())) }
            }

            "wav" -> {
                val codec = if (request.bitDepth == "24") "pcm_s24le" else "pcm_s16le"
                args.addAll(listOf("-c:a", codec))
                request.sampleRate?.let { args.addAll(listOf("-ar", it.toString())) }
                request.channels?.let { args.addAll(listOf("-ac", it.toString())) }
            }

            "m4a" -> {
                args.addAll(listOf("-c:a", "aac", "-b:a", "${request.audioBitrateKbps}k"))
                request.sampleRate?.let { args.addAll(listOf("-ar", it.toString())) }
                request.channels?.let { args.addAll(listOf("-ac", it.toString())) }
            }

            "ogg" -> {
                args.addAll(listOf("-c:a", "libopus", "-b:a", "${request.audioBitrateKbps}k"))
                request.channels?.let { args.addAll(listOf("-ac", it.toString())) }
            }

            else -> throw IllegalArgumentException("Qo‘llab-quvvatlanmaydigan audio format: $format")
        }
    }

    private fun addMetadata(args: MutableList<String>, request: ConversionRequest) {
        request.metaTitle?.trim()?.takeIf { it.isNotEmpty() }?.let {
            args.addAll(listOf("-metadata", "title=$it"))
        }
        request.metaArtist?.trim()?.takeIf { it.isNotEmpty() }?.let {
            args.addAll(listOf("-metadata", "artist=$it"))
        }
        request.metaAlbum?.trim()?.takeIf { it.isNotEmpty() }?.let {
            args.addAll(listOf("-metadata", "album=$it"))
        }
    }

    fun execute(
        request: ConversionRequest,
        onProgress: (percent: Int, currentMs: Long, totalMs: Long) -> Unit,
        onComplete: (success: Boolean, cancelled: Boolean, errorMessage: String?) -> Unit,
    ) {
        val (args, expectedDurationMs) = try {
            buildArguments(request)
        } catch (e: Exception) {
            onComplete(false, false, e.message ?: "Noto‘g‘ri sozlamalar")
            return
        }

        val lastLogs = ArrayDeque<String>(25)

        val session: FFmpegSession = FFmpegKit.executeWithArgumentsAsync(
            args,
            { completedSession ->
                activeSessionId = null
                val rc = completedSession.returnCode
                when {
                    ReturnCode.isSuccess(rc) -> onComplete(true, false, null)
                    ReturnCode.isCancel(rc) -> onComplete(false, true, null)
                    else -> {
                        val lastErr = lastLogs.lastOrNull { it.isNotBlank() }
                            ?: "FFmpeg xato kodi: ${rc?.value}"
                        onComplete(false, false, lastErr)
                    }
                }
            },
            { log ->
                val msg = log.message?.trim().orEmpty()
                if (msg.isNotEmpty()) {
                    synchronized(lastLogs) {
                        if (lastLogs.size >= 25) lastLogs.removeFirst()
                        lastLogs.addLast(msg)
                    }
                }
            },
            { stats ->
                val currentMs = stats.time.roundToLong().coerceAtLeast(0L)
                val pct = if (expectedDurationMs > 0L) {
                    min(99, max(0, ((currentMs * 100.0) / expectedDurationMs).toInt()))
                } else {
                    0
                }
                onProgress(pct, currentMs, expectedDurationMs)
            },
        )
        activeSessionId = session.sessionId
    }

    fun cancelActive() {
        val id = activeSessionId
        if (id != null) {
            FFmpegKit.cancel(id)
        } else {
            FFmpegKit.cancel()
        }
        activeSessionId = null
    }
}
