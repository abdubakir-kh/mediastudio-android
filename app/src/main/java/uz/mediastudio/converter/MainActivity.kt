package uz.mediastudio.converter

import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uz.mediastudio.converter.databinding.ActivityMainBinding
import java.io.File
import java.util.UUID

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var historyAdapter: HistoryAdapter
    private val historyItems = mutableListOf<HistoryItem>()

    private var currentTool: ConversionTool = ConversionTool.VIDEO_TO_FLAC
    private var selectedInputUri: Uri? = null
    private var selectedInputName: String = ""
    private var selectedCoverUri: Uri? = null
    private var probedMedia: ProbedMedia? = null
    private var isConverting = false

    private var activeInputCacheFile: File? = null
    private var activeCoverCacheFile: File? = null
    private var activeOutputTempFile: File? = null
    private var lastSavedItem: HistoryItem? = null

    private val toolViews: Map<ConversionTool, LinearLayout> by lazy {
        mapOf(
            ConversionTool.VIDEO_TO_FLAC to binding.toolVideoToFlac,
            ConversionTool.MP3_TO_VIDEO to binding.toolMp3ToVideo,
            ConversionTool.VIDEO_TO_AUDIO to binding.toolVideoToAudio,
            ConversionTool.AUDIO_TO_AUDIO to binding.toolAudioToAudio,
            ConversionTool.VIDEO_TO_GIF to binding.toolVideoToGif,
            ConversionTool.COMPRESS_VIDEO to binding.toolCompressVideo,
        )
    }

    private val bitDepthValues = listOf("auto", "16", "24")
    private val sampleRateValues = listOf<Int?>(null, 44100, 48000, 96000)
    private val channelValues = listOf<Int?>(null, 2, 1)
    private val compressionValues = (0..12).toList()
    private val bitrateValues = listOf(128, 192, 256, 320)
    private val videoAudioFormats = listOf("mp3", "wav", "m4a", "ogg")
    private val audioToAudioFormats = listOf("flac", "mp3", "wav", "m4a", "ogg")
    private val gifFpsValues = listOf(10, 15)
    private val gifWidthValues = listOf(360, 480, 720)
    private val compressCrfValues = listOf(23, 28, 33)
    private val compressHeightValues = listOf<Int?>(null, 720, 480)

    private val pickInputLauncher =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) {
                onInputFilePicked(uri)
            }
        }

    private val pickCoverLauncher =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) {
                selectedCoverUri = uri
                binding.tvCoverName.text = StorageHelper.queryDisplayName(this, uri)
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        ViewCompat.setOnApplyWindowInsetsListener(binding.rootScroll) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.updatePadding(top = bars.top, bottom = bars.bottom)
            insets
        }

        setupSpinners()
        setupToolCards()
        setupHistory()
        setupButtons()

        selectTool(ConversionTool.VIDEO_TO_FLAC, resetInput = false)
    }

    private fun bindSpinner(spinner: Spinner, items: List<String>, defaultIndex: Int = 0) {
        val adapter = ArrayAdapter(this, R.layout.item_spinner, items).apply {
            setDropDownViewResource(R.layout.item_spinner_dropdown)
        }
        spinner.adapter = adapter
        if (defaultIndex in items.indices) {
            spinner.setSelection(defaultIndex)
        }
    }

    private fun setupSpinners() {
        bindSpinner(binding.spinnerBitDepth, listOf("Avto (Asl)", "16-bit", "24-bit"), 0)
        bindSpinner(
            binding.spinnerSampleRate,
            listOf("Avto (Asl)", "44100 Hz", "48000 Hz", "96000 Hz"),
            0,
        )
        bindSpinner(binding.spinnerChannels, listOf("Avto (Asl)", "Stereo (2)", "Mono (1)"), 0)
        bindSpinner(
            binding.spinnerCompression,
            compressionValues.map {
                when (it) {
                    0 -> "0 (Eng tez)"
                    5 -> "5 (Standart)"
                    12 -> "12 (Eng kichik)"
                    else -> it.toString()
                }
            },
            5,
        )
        bindSpinner(binding.spinnerBitrate, bitrateValues.map { "$it kbps" }, 1)
        bindSpinner(
            binding.spinnerBgMode,
            AudioVideoBgMode.entries.map { it.labelUz },
            0,
        )
        binding.spinnerBgMode.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, pos: Int, id: Long) {
                val mode = AudioVideoBgMode.entries[pos]
                binding.layoutCoverPicker.visibility =
                    if (mode == AudioVideoBgMode.COVER_IMAGE) View.VISIBLE else View.GONE
            }

            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }

        bindSpinner(
            binding.spinnerResolution,
            VideoResolution.entries.map { it.labelUz },
            0,
        )
        bindSpinner(binding.spinnerGifFps, gifFpsValues.map { "$it FPS" }, 0)
        bindSpinner(binding.spinnerGifWidth, gifWidthValues.map { "${it}px" }, 1)
        bindSpinner(
            binding.spinnerCompressQuality,
            listOf("Yuqori (CRF 23)", "O‘rtacha (CRF 28)", "Kichik hajm (CRF 33)"),
            1,
        )
        bindSpinner(
            binding.spinnerCompressSize,
            listOf("Asl o‘lcham", "720p max", "480p max"),
            0,
        )

        binding.spinnerTargetFormat.onItemSelectedListener =
            object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(
                    parent: AdapterView<*>?,
                    view: View?,
                    pos: Int,
                    id: Long,
                ) {
                    updateFormatSpecificVisibility()
                }

                override fun onNothingSelected(parent: AdapterView<*>?) {}
            }
    }

    private fun setupToolCards() {
        toolViews.forEach { (tool, view) ->
            view.setOnClickListener {
                if (isConverting) {
                    Toast.makeText(this, "Avval joriy jarayon tugashini kuting", Toast.LENGTH_SHORT)
                        .show()
                    return@setOnClickListener
                }
                selectTool(tool, resetInput = true)
            }
        }
    }

    private fun selectTool(tool: ConversionTool, resetInput: Boolean) {
        val oldIsVideo = currentTool.inputMimeTypes.first().startsWith("video")
        val newIsVideo = tool.inputMimeTypes.first().startsWith("video")
        currentTool = tool

        toolViews.forEach { (t, view) ->
            view.setBackgroundResource(
                if (t == tool) R.drawable.bg_card_selected else R.drawable.bg_tool
            )
        }

        binding.tvInputLabel.text = if (newIsVideo) {
            "1. Video faylni tanlang"
        } else {
            "1. Audio (MP3/FLAC/WAV) faylni tanlang"
        }
        binding.btnPickInput.text = if (newIsVideo) "Video tanlash" else "Audio tanlash"

        if (resetInput && oldIsVideo != newIsVideo) {
            selectedInputUri = null
            selectedInputName = ""
            probedMedia = null
            binding.tvSelectedFile.text = "Hali fayl tanlanmagan"
            binding.tvMediaMeta.visibility = View.GONE
            binding.layoutAudioTrack.visibility = View.GONE
        }

        // Update target format spinner list when applicable
        when (tool) {
            ConversionTool.VIDEO_TO_AUDIO -> {
                bindSpinner(
                    binding.spinnerTargetFormat,
                    videoAudioFormats.map { it.uppercase() },
                    0,
                )
            }

            ConversionTool.AUDIO_TO_AUDIO -> {
                bindSpinner(
                    binding.spinnerTargetFormat,
                    audioToAudioFormats.map { it.uppercase() },
                    0,
                )
            }

            else -> Unit
        }

        binding.layoutTargetFormat.visibility =
            if (tool == ConversionTool.VIDEO_TO_AUDIO || tool == ConversionTool.AUDIO_TO_AUDIO) {
                View.VISIBLE
            } else {
                View.GONE
            }

        binding.layoutMp3ToVideo.visibility =
            if (tool == ConversionTool.MP3_TO_VIDEO) View.VISIBLE else View.GONE

        binding.layoutGifOptions.visibility =
            if (tool == ConversionTool.VIDEO_TO_GIF) View.VISIBLE else View.GONE

        binding.layoutCompressOptions.visibility =
            if (tool == ConversionTool.COMPRESS_VIDEO) View.VISIBLE else View.GONE

        binding.layoutMetadata.visibility =
            if (tool == ConversionTool.VIDEO_TO_GIF) View.GONE else View.VISIBLE

        binding.layoutAudioTrack.visibility =
            if (newIsVideo && (probedMedia?.audioTracks?.size ?: 0) > 1) {
                View.VISIBLE
            } else {
                View.GONE
            }

        updateFormatSpecificVisibility()
        binding.layoutResultActions.visibility = View.GONE
        binding.progressBar.progress = 0
        binding.tvStatus.text = "${tool.titleUz} rejimi tayyor."
    }

    private fun updateFormatSpecificVisibility() {
        when (currentTool) {
            ConversionTool.VIDEO_TO_FLAC -> {
                binding.layoutFlacOptions.visibility = View.VISIBLE
                binding.layoutBitrate.visibility = View.GONE
            }

            ConversionTool.VIDEO_TO_AUDIO -> {
                val fmt = videoAudioFormats.getOrElse(binding.spinnerTargetFormat.selectedItemPosition) { "mp3" }
                binding.layoutFlacOptions.visibility = View.GONE
                binding.layoutBitrate.visibility = if (fmt == "wav") View.GONE else View.VISIBLE
            }

            ConversionTool.AUDIO_TO_AUDIO -> {
                val fmt = audioToAudioFormats.getOrElse(binding.spinnerTargetFormat.selectedItemPosition) { "flac" }
                binding.layoutFlacOptions.visibility = if (fmt == "flac") View.VISIBLE else View.GONE
                binding.layoutBitrate.visibility =
                    if (fmt == "mp3" || fmt == "m4a" || fmt == "ogg") View.VISIBLE else View.GONE
            }

            ConversionTool.MP3_TO_VIDEO -> {
                binding.layoutFlacOptions.visibility = View.GONE
                binding.layoutBitrate.visibility = View.VISIBLE
            }

            ConversionTool.VIDEO_TO_GIF, ConversionTool.COMPRESS_VIDEO -> {
                binding.layoutFlacOptions.visibility = View.GONE
                binding.layoutBitrate.visibility = View.GONE
            }
        }
    }

    private fun setupHistory() {
        historyItems.addAll(StorageHelper.loadHistory(this))
        historyAdapter = HistoryAdapter(
            items = historyItems,
            onOpen = { item ->
                runCatching { StorageHelper.openItem(this, item.uriString, item.mimeType) }
                    .onFailure { Toast.makeText(this, "Faylni ochib bo‘lmadi", Toast.LENGTH_SHORT).show() }
            },
            onShare = { item ->
                runCatching { StorageHelper.shareItem(this, item.uriString, item.mimeType, "Ulashish") }
                    .onFailure { Toast.makeText(this, "Ulashib bo‘lmadi", Toast.LENGTH_SHORT).show() }
            },
            onDelete = { item ->
                historyItems.removeAll { it.id == item.id }
                StorageHelper.saveHistory(this, historyItems)
                historyAdapter.notifyDataSetChanged()
                updateHistoryEmptyState()
            },
        )
        binding.rvHistory.layoutManager = LinearLayoutManager(this)
        binding.rvHistory.adapter = historyAdapter
        updateHistoryEmptyState()
    }

    private fun updateHistoryEmptyState() {
        binding.tvHistoryEmpty.visibility = if (historyItems.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun setupButtons() {
        binding.btnPickInput.setOnClickListener {
            pickInputLauncher.launch(currentTool.inputMimeTypes)
        }
        binding.btnPickCover.setOnClickListener {
            pickCoverLauncher.launch(arrayOf("image/*"))
        }
        binding.btnConvert.setOnClickListener { startConversion() }
        binding.btnCancel.setOnClickListener { cancelConversion() }
        binding.btnOpenLast.setOnClickListener {
            lastSavedItem?.let { item ->
                runCatching { StorageHelper.openItem(this, item.uriString, item.mimeType) }
                    .onFailure { Toast.makeText(this, "Faylni ochib bo‘lmadi", Toast.LENGTH_SHORT).show() }
            }
        }
        binding.btnShareLast.setOnClickListener {
            lastSavedItem?.let { item ->
                runCatching { StorageHelper.shareItem(this, item.uriString, item.mimeType, "Ulashish") }
                    .onFailure { Toast.makeText(this, "Ulashib bo‘lmadi", Toast.LENGTH_SHORT).show() }
            }
        }
    }

    private fun onInputFilePicked(uri: Uri) {
        selectedInputUri = uri
        selectedInputName = StorageHelper.queryDisplayName(this, uri)
        probedMedia = null
        binding.tvSelectedFile.text = selectedInputName
        binding.tvMediaMeta.visibility = View.VISIBLE
        binding.tvMediaMeta.text = "Fayl tahlil qilinmoqda..."
        binding.layoutAudioTrack.visibility = View.GONE
        binding.layoutResultActions.visibility = View.GONE

        lifecycleScope.launch {
            val info = withContext(Dispatchers.IO) {
                var tmp: File? = null
                try {
                    tmp = StorageHelper.copyUriToCache(this@MainActivity, uri, "probe")
                    MediaConverterEngine.probe(tmp.absolutePath)
                } catch (_: Exception) {
                    null
                } finally {
                    StorageHelper.cleanupFile(tmp)
                }
            }
            if (selectedInputUri != uri) return@launch
            probedMedia = info
            if (info != null) {
                val parts = mutableListOf(
                    MediaConverterEngine.formatDurationMs(info.durationMs),
                    MediaConverterEngine.formatBytes(info.sizeBytes),
                )
                if (info.width != null && info.height != null) {
                    parts.add("${info.width}×${info.height}")
                }
                if (info.audioTracks.isNotEmpty()) {
                    parts.add("${info.audioTracks.size} ta audio trek")
                }
                binding.tvMediaMeta.text = parts.joinToString(" • ")

                val isVideoTool = currentTool.inputMimeTypes.first().startsWith("video")
                if (isVideoTool && info.audioTracks.size > 1) {
                    bindSpinner(
                        binding.spinnerAudioTrack,
                        info.audioTracks.map { it.displayLabel() },
                        0,
                    )
                    binding.layoutAudioTrack.visibility = View.VISIBLE
                }
            } else {
                binding.tvMediaMeta.text = "Fayl tayyor (davomiylik aniqlanmadi)"
            }
        }
    }

    private fun resolveTargetExtension(): String = when (currentTool) {
        ConversionTool.VIDEO_TO_FLAC -> "flac"
        ConversionTool.MP3_TO_VIDEO, ConversionTool.COMPRESS_VIDEO -> "mp4"
        ConversionTool.VIDEO_TO_GIF -> "gif"
        ConversionTool.VIDEO_TO_AUDIO ->
            videoAudioFormats.getOrElse(binding.spinnerTargetFormat.selectedItemPosition) { "mp3" }
        ConversionTool.AUDIO_TO_AUDIO ->
            audioToAudioFormats.getOrElse(binding.spinnerTargetFormat.selectedItemPosition) { "flac" }
    }

    private fun setConvertingUi(active: Boolean) {
        isConverting = active
        binding.btnConvert.isEnabled = !active
        binding.btnPickInput.isEnabled = !active
        binding.btnPickCover.isEnabled = !active
        binding.btnCancel.visibility = if (active) View.VISIBLE else View.GONE
        binding.btnCancel.isEnabled = active
        if (active) {
            binding.layoutResultActions.visibility = View.GONE
        }
    }

    private fun startConversion() {
        if (isConverting) return
        val inputUri = selectedInputUri
        if (inputUri == null) {
            Toast.makeText(this, "Avval fayl tanlang", Toast.LENGTH_SHORT).show()
            return
        }

        val bgMode = AudioVideoBgMode.entries[binding.spinnerBgMode.selectedItemPosition]
        if (currentTool == ConversionTool.MP3_TO_VIDEO &&
            bgMode == AudioVideoBgMode.COVER_IMAGE &&
            selectedCoverUri == null
        ) {
            Toast.makeText(
                this,
                "Cover rasm tanlang yoki fon turini 'Audio to‘lqin' / 'Rangli fon' ga o‘zgartiring",
                Toast.LENGTH_LONG,
            ).show()
            return
        }

        // Validate trim times before copying large file
        try {
            val s = MediaConverterEngine.parseTimestampSeconds(binding.etStartTime.text.toString())
            val e = MediaConverterEngine.parseTimestampSeconds(binding.etEndTime.text.toString())
            if (s != null && e != null && e <= s) {
                Toast.makeText(
                    this,
                    "Tugash vaqti boshlanish vaqtidan katta bo‘lishi kerak",
                    Toast.LENGTH_SHORT,
                ).show()
                return
            }
        } catch (ex: Exception) {
            Toast.makeText(this, ex.message, Toast.LENGTH_SHORT).show()
            return
        }

        val outExt = resolveTargetExtension()
        val mimeType = MediaConverterEngine.mimeTypeForExtension(outExt)
        setConvertingUi(true)
        binding.progressBar.progress = 0
        binding.tvStatus.text = "Fayl tayyorlanmoqda..."

        lifecycleScope.launch {
            val copyResult = withContext(Dispatchers.IO) {
                runCatching {
                    val inFile = StorageHelper.copyUriToCache(this@MainActivity, inputUri, "in")
                    val coverFile = if (currentTool == ConversionTool.MP3_TO_VIDEO &&
                        bgMode == AudioVideoBgMode.COVER_IMAGE &&
                        selectedCoverUri != null
                    ) {
                        StorageHelper.copyUriToCache(this@MainActivity, selectedCoverUri!!, "cover")
                    } else {
                        null
                    }
                    val outFile = StorageHelper.createTempOutputFile(
                        this@MainActivity,
                        selectedInputName,
                        outExt,
                    )
                    Triple(inFile, coverFile, outFile)
                }
            }

            val filesTriple = copyResult.getOrElse { err ->
                setConvertingUi(false)
                binding.tvStatus.text = "Xato: ${err.message}"
                Toast.makeText(this@MainActivity, err.message, Toast.LENGTH_LONG).show()
                return@launch
            }

            val (inFile, coverFile, outFile) = filesTriple
            activeInputCacheFile = inFile
            activeCoverCacheFile = coverFile
            activeOutputTempFile = outFile

            val req = ConversionRequest(
                tool = currentTool,
                inputPath = inFile.absolutePath,
                outputPath = outFile.absolutePath,
                coverImagePath = coverFile?.absolutePath,
                durationMs = probedMedia?.durationMs ?: 0L,
                audioTrackIndex = binding.spinnerAudioTrack.selectedItemPosition.coerceAtLeast(0),
                bitDepth = bitDepthValues.getOrElse(binding.spinnerBitDepth.selectedItemPosition) { "auto" },
                sampleRate = sampleRateValues.getOrNull(binding.spinnerSampleRate.selectedItemPosition),
                channels = channelValues.getOrNull(binding.spinnerChannels.selectedItemPosition),
                compressionLevel = compressionValues.getOrElse(binding.spinnerCompression.selectedItemPosition) { 5 },
                targetAudioFormat = outExt,
                audioBitrateKbps = bitrateValues.getOrElse(binding.spinnerBitrate.selectedItemPosition) { 192 },
                bgMode = bgMode,
                resolution = VideoResolution.entries.getOrElse(binding.spinnerResolution.selectedItemPosition) { VideoResolution.HD_720 },
                gifFps = gifFpsValues.getOrElse(binding.spinnerGifFps.selectedItemPosition) { 10 },
                gifWidth = gifWidthValues.getOrElse(binding.spinnerGifWidth.selectedItemPosition) { 480 },
                compressCrf = compressCrfValues.getOrElse(binding.spinnerCompressQuality.selectedItemPosition) { 28 },
                compressMaxHeight = compressHeightValues.getOrNull(binding.spinnerCompressSize.selectedItemPosition),
                startTime = binding.etStartTime.text.toString().trim().ifEmpty { null },
                endTime = binding.etEndTime.text.toString().trim().ifEmpty { null },
                metaTitle = binding.etTitle.text.toString().trim().ifEmpty { null },
                metaArtist = binding.etArtist.text.toString().trim().ifEmpty { null },
                metaAlbum = binding.etAlbum.text.toString().trim().ifEmpty { null },
            )

            binding.tvStatus.text = "O‘girilmoqda... 0%"

            MediaConverterEngine.execute(
                request = req,
                onProgress = { percent, currentMs, totalMs ->
                    runOnUiThread {
                        if (!isConverting) return@runOnUiThread
                        binding.progressBar.progress = percent
                        val timeText = if (totalMs > 0L) {
                            "${MediaConverterEngine.formatDurationMs(currentMs)} / ${MediaConverterEngine.formatDurationMs(totalMs)}"
                        } else {
                            MediaConverterEngine.formatDurationMs(currentMs)
                        }
                        binding.tvStatus.text = "O‘girilmoqda: $percent% ($timeText)"
                    }
                },
                onComplete = { success, cancelled, errorMessage ->
                    lifecycleScope.launch {
                        if (success && outFile.exists() && outFile.length() > 0L) {
                            val outputSizeBytes = outFile.length()
                            val saved = withContext(Dispatchers.IO) {
                                runCatching {
                                    StorageHelper.saveToPublicStorage(
                                        this@MainActivity,
                                        outFile,
                                        selectedInputName,
                                        outExt,
                                        mimeType,
                                    )
                                }
                            }
                            cleanupTempFiles()
                            setConvertingUi(false)

                            saved.onSuccess { (savedUri, savedName) ->
                                val finalItem = HistoryItem(
                                    id = UUID.randomUUID().toString(),
                                    displayName = savedName,
                                    uriString = savedUri.toString(),
                                    mimeType = mimeType,
                                    toolTitle = currentTool.titleUz,
                                    sizeBytes = outputSizeBytes,
                                    createdAt = System.currentTimeMillis(),
                                )

                                lastSavedItem = finalItem
                                historyItems.add(0, finalItem)
                                StorageHelper.saveHistory(this@MainActivity, historyItems)
                                historyAdapter.notifyItemInserted(0)
                                binding.rvHistory.scrollToPosition(0)
                                updateHistoryEmptyState()

                                binding.progressBar.progress = 100
                                binding.tvStatus.text = "✓ Tayyor! Saqlandi: $savedName (${MediaConverterEngine.formatBytes(outputSizeBytes)})"
                                binding.layoutResultActions.visibility = View.VISIBLE
                                Toast.makeText(this@MainActivity, "Saqlandi: $savedName", Toast.LENGTH_SHORT).show()
                            }.onFailure { err ->
                                binding.tvStatus.text = "Saqlash xatosi: ${err.message}"
                            }
                        } else {
                            cleanupTempFiles()
                            setConvertingUi(false)
                            binding.progressBar.progress = 0
                            if (cancelled) {
                                binding.tvStatus.text = "Jarayon bekor qilindi."
                            } else {
                                binding.tvStatus.text = "Xato: ${errorMessage ?: "noma’lum xato"}"
                                Toast.makeText(
                                    this@MainActivity,
                                    errorMessage ?: "Konvertatsiya xatosi",
                                    Toast.LENGTH_LONG,
                                ).show()
                            }
                        }
                    }
                },
            )
        }
    }

    private fun cancelConversion() {
        binding.btnCancel.isEnabled = false
        binding.tvStatus.text = "Bekor qilinmoqda..."
        MediaConverterEngine.cancelActive()
    }

    private fun cleanupTempFiles() {
        StorageHelper.cleanupFile(activeInputCacheFile)
        StorageHelper.cleanupFile(activeCoverCacheFile)
        StorageHelper.cleanupFile(activeOutputTempFile)
        activeInputCacheFile = null
        activeCoverCacheFile = null
        activeOutputTempFile = null
    }

    override fun onDestroy() {
        if (isConverting) {
            MediaConverterEngine.cancelActive()
        }
        cleanupTempFiles()
        super.onDestroy()
    }
}
