package uz.mediastudio.converter

enum class ConversionTool(
    val titleUz: String,
    val subtitleUz: String,
    val inputMimeTypes: Array<String>,
    val defaultOutputExt: String,
) {
    VIDEO_TO_FLAC(
        titleUz = "Video → FLAC",
        subtitleUz = "Sifat yo‘qotmasdan audio",
        inputMimeTypes = arrayOf("video/*"),
        defaultOutputExt = "flac",
    ),
    MP3_TO_VIDEO(
        titleUz = "MP3 → Video",
        subtitleUz = "Rasm, to‘lqin yoki fon",
        inputMimeTypes = arrayOf("audio/*"),
        defaultOutputExt = "mp4",
    ),
    VIDEO_TO_AUDIO(
        titleUz = "Video → Audio",
        subtitleUz = "MP3, WAV, M4A, OGG",
        inputMimeTypes = arrayOf("video/*"),
        defaultOutputExt = "mp3",
    ),
    AUDIO_TO_AUDIO(
        titleUz = "Audio → Audio",
        subtitleUz = "FLAC ↔ MP3 ↔ WAV",
        inputMimeTypes = arrayOf("audio/*"),
        defaultOutputExt = "flac",
    ),
    VIDEO_TO_GIF(
        titleUz = "Video → GIF",
        subtitleUz = "Telegram va chat uchun",
        inputMimeTypes = arrayOf("video/*"),
        defaultOutputExt = "gif",
    ),
    COMPRESS_VIDEO(
        titleUz = "Video siqish",
        subtitleUz = "Hajmini kichraytirish",
        inputMimeTypes = arrayOf("video/*"),
        defaultOutputExt = "mp4",
    ),
}

enum class AudioVideoBgMode(val labelUz: String) {
    COVER_IMAGE("Rasm (Cover)"),
    WAVEFORM("Audio to‘lqin"),
    SOLID_COLOR("Rangli fon"),
}

enum class VideoResolution(val labelUz: String, val width: Int, val height: Int) {
    HD_720("720p (16:9)", 1280, 720),
    FHD_1080("1080p (16:9)", 1920, 1080),
    SQUARE("1:1 Kvadrat", 1080, 1080),
    VERTICAL("9:16 Reels/Shorts", 1080, 1920),
}

data class AudioTrackInfo(
    val audioIndex: Int, // 0-based index among audio streams
    val codecName: String,
    val language: String,
    val title: String,
    val sampleRate: String,
    val channelLayout: String,
) {
    fun displayLabel(): String {
        val parts = mutableListOf("Trek ${audioIndex + 1}", codecName.uppercase())
        if (language.isNotBlank()) parts.add(language)
        if (title.isNotBlank()) parts.add(title)
        if (channelLayout.isNotBlank()) parts.add(channelLayout)
        if (sampleRate.isNotBlank()) parts.add("$sampleRate Hz")
        return parts.joinToString(" | ")
    }
}

data class ProbedMedia(
    val durationMs: Long,
    val sizeBytes: Long,
    val formatName: String,
    val width: Int?,
    val height: Int?,
    val audioTracks: List<AudioTrackInfo>,
)

data class ConversionRequest(
    val tool: ConversionTool,
    val inputPath: String,
    val outputPath: String,
    val coverImagePath: String? = null,
    val durationMs: Long = 0L,
    val audioTrackIndex: Int = 0,
    // FLAC settings
    val bitDepth: String = "auto", // "auto", "16", "24"
    val sampleRate: Int? = null,
    val channels: Int? = null,
    val compressionLevel: Int = 5,
    // Audio format / bitrate settings
    val targetAudioFormat: String = "mp3", // "mp3", "flac", "wav", "m4a", "ogg"
    val audioBitrateKbps: Int = 192,
    // MP3 -> Video settings
    val bgMode: AudioVideoBgMode = AudioVideoBgMode.COVER_IMAGE,
    val resolution: VideoResolution = VideoResolution.HD_720,
    // GIF settings
    val gifFps: Int = 10,
    val gifWidth: Int = 480,
    // Compress settings
    val compressCrf: Int = 28,
    val compressMaxHeight: Int? = null, // null = original, 720, 480
    // Common trim & metadata
    val startTime: String? = null,
    val endTime: String? = null,
    val metaTitle: String? = null,
    val metaArtist: String? = null,
    val metaAlbum: String? = null,
)

data class HistoryItem(
    val id: String,
    val displayName: String,
    val uriString: String,
    val mimeType: String,
    val toolTitle: String,
    val sizeBytes: Long,
    val createdAt: Long,
)
