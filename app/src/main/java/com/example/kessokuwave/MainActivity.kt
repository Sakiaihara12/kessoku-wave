package com.example.kessokuwave

import android.Manifest
import android.content.ComponentName
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.example.kessokuwave.audio.PlaybackService
import com.example.kessokuwave.data.LocalMusicScanner
import com.example.kessokuwave.data.MusicFolder
import com.example.kessokuwave.data.Track
import com.example.kessokuwave.ui.theme.KessokuWaveTheme
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {

    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var mediaController by mutableStateOf<MediaController?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setContent {
            KessokuWaveTheme {
                KessokuWaveApp(player = mediaController)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        val sessionToken = SessionToken(this, ComponentName(this, PlaybackService::class.java))
        controllerFuture = MediaController.Builder(this, sessionToken).buildAsync()
        controllerFuture?.addListener(
            { mediaController = controllerFuture?.get() },
            ContextCompat.getMainExecutor(this)
        )
    }

    override fun onStop() {
        super.onStop()
        controllerFuture?.let { MediaController.releaseFuture(it) }
        mediaController = null
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KessokuWaveApp(player: MediaController?) {
    val context = LocalContext.current

    val audioPermission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        Manifest.permission.READ_MEDIA_AUDIO
    } else {
        Manifest.permission.READ_EXTERNAL_STORAGE
    }

    var hasPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, audioPermission) == PackageManager.PERMISSION_GRANTED
        )
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasPermission = granted
    }

    var folders by remember { mutableStateOf<List<MusicFolder>>(emptyList()) }
    var selectedFolder by remember { mutableStateOf<MusicFolder?>(null) }

    var isPlaying by remember { mutableStateOf(false) }
    var currentTitle by remember { mutableStateOf<String?>(null) }
    var currentArtist by remember { mutableStateOf("") }
    var audioFormatInfo by remember { mutableStateOf("32-bit Float • DSP Bypass") }
    var currentArtwork by remember { mutableStateOf<ImageBitmap?>(null) }
    var currentDurationMs by remember { mutableLongStateOf(0L) }
    var currentPositionMs by remember { mutableLongStateOf(0L) }
    var isDraggingSlider by remember { mutableStateOf(false) }
    var sliderPositionMs by remember { mutableFloatStateOf(0f) }

    DisposableEffect(player) {
        if (player == null) return@DisposableEffect onDispose {}

        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                currentTitle = mediaItem?.mediaMetadata?.title?.toString()
                currentArtist = mediaItem?.mediaMetadata?.artist?.toString().orEmpty()
                currentDurationMs = player.duration.coerceAtLeast(0L)
                currentArtwork = extractArtwork(player.mediaMetadata.artworkData)
            }

            override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) {
                currentArtwork = extractArtwork(mediaMetadata.artworkData)
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY) {
                    currentDurationMs = player.duration.coerceAtLeast(0L)
                }
            }

            override fun onTracksChanged(tracks: Tracks) {
                audioFormatInfo = extractAudioFormatInfo(tracks)
                currentArtwork = extractArtwork(player.mediaMetadata.artworkData)
            }
        }

        // Sinkronisasi state awal kalau musik sudah jalan di background
        isPlaying = player.isPlaying
        currentTitle = player.currentMediaItem?.mediaMetadata?.title?.toString()
        currentArtist = player.currentMediaItem?.mediaMetadata?.artist?.toString().orEmpty()
        currentDurationMs = player.duration.coerceAtLeast(0L)
        currentPositionMs = player.currentPosition.coerceAtLeast(0L)
        audioFormatInfo = extractAudioFormatInfo(player.currentTracks)
        currentArtwork = extractArtwork(player.mediaMetadata.artworkData)

        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }

    // Update posisi seekbar tiap 500ms saat lagu berjalan
    LaunchedEffect(player, isPlaying, isDraggingSlider) {
        while (player != null && isPlaying && !isDraggingSlider) {
            currentPositionMs = player.currentPosition.coerceAtLeast(0L)
            if (player.duration > 0L) {
                currentDurationMs = player.duration
            }
            delay(500)
        }
    }

    LaunchedEffect(hasPermission) {
        if (hasPermission) {
            folders = withContext(Dispatchers.IO) {
                LocalMusicScanner.scanFolders(context)
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = selectedFolder?.name ?: "Kessoku Wave",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                navigationIcon = {
                    if (selectedFolder != null) {
                        TextButton(onClick = { selectedFolder = null }) {
                            Text("← Back")
                        }
                    }
                }
            )
        },
        bottomBar = {
            if (currentTitle != null && player != null) {
                Surface(
                    tonalElevation = 6.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp)
                    ) {
                        // Info Lagu + Album Art
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (currentArtwork != null) {
                                Image(
                                    bitmap = currentArtwork!!,
                                    contentDescription = "Album Art",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(48.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                            }

                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = currentTitle ?: "",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "$currentArtist • $audioFormatInfo",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        // Seekbar
                        val maxDuration = currentDurationMs.coerceAtLeast(1L).toFloat()
                        val displayPos = if (isDraggingSlider) sliderPositionMs else currentPositionMs.toFloat()

                        Slider(
                            value = displayPos.coerceIn(0f, maxDuration),
                            onValueChange = {
                                isDraggingSlider = true
                                sliderPositionMs = it
                            },
                            onValueChangeFinished = {
                                player.seekTo(sliderPositionMs.toLong())
                                currentPositionMs = sliderPositionMs.toLong()
                                isDraggingSlider = false
                            },
                            valueRange = 0f..maxDuration,
                            modifier = Modifier.fillMaxWidth()
                        )

                        // Durasi kiri & kanan
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = formatDuration(displayPos.toLong()),
                                style = MaterialTheme.typography.labelSmall
                            )
                            Text(
                                text = formatDuration(currentDurationMs),
                                style = MaterialTheme.typography.labelSmall
                            )
                        }

                        Spacer(modifier = Modifier.height(4.dp))

                        // Tombol Prev / Play-Pause / Next
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedButton(onClick = { player.seekToPreviousMediaItem() }) {
                                Text("Prev")
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Button(
                                onClick = {
                                    if (player.isPlaying) player.pause() else player.play()
                                }
                            ) {
                                Text(if (isPlaying) "Pause" else "Play")
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            OutlinedButton(onClick = { player.seekToNextMediaItem() }) {
                                Text("Next")
                            }
                        }
                    }
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            if (!hasPermission) {
                Column(
                    modifier = Modifier.align(Alignment.Center),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text("Izin akses audio dibutuhkan untuk membaca folder FLAC lokal.")
                    Spacer(modifier = Modifier.height(12.dp))
                    Button(onClick = { permissionLauncher.launch(audioPermission) }) {
                        Text("Izinkan Akses Musik")
                    }
                }
            } else if (folders.isEmpty()) {
                Text(
                    text = "Tidak ada file musik ditemukan di penyimpanan.",
                    modifier = Modifier.align(Alignment.Center)
                )
            } else if (selectedFolder == null) {
                LazyColumn(modifier = Modifier.fillMaxSize()) {
                    itemsIndexed(folders) { _, folder ->
                        ListItem(
                            leadingContent = {
                                if (folder.tracks.isNotEmpty()) {
                                    TrackThumbnail(uri = folder.tracks.first().uri)
                                }
                            },
                            headlineContent = { Text(folder.name, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            supportingContent = { Text("${folder.path} • ${folder.tracks.size} lagu", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            modifier = Modifier.clickable { selectedFolder = folder }
                        )
                        HorizontalDivider()
                    }
                }
            } else {
                LazyColumn(modifier = Modifier.fillMaxSize()) {
                    itemsIndexed(selectedFolder!!.tracks) { index, track ->
                        ListItem(
                            leadingContent = {
                                TrackThumbnail(uri = track.uri)
                            },
                            headlineContent = {
                                Text(
                                    text = track.title,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            supportingContent = {
                                Text("${track.artist} • ${formatAudioSpecs(track)}")
                            },
                            modifier = Modifier.clickable {
                                if (player != null) {
                                    // Masukkan semua lagu di folder ini ke antrean (queue)
                                    val mediaItems = selectedFolder!!.tracks.map { t ->
                                        MediaItem.Builder()
                                            .setUri(t.uri)
                                            .setMediaMetadata(
                                                MediaMetadata.Builder()
                                                    .setTitle(t.title)
                                                    .setArtist(t.artist)
                                                    .setAlbumTitle(t.album)
                                                    .build()
                                            )
                                            .build()
                                    }
                                    player.setMediaItems(mediaItems, index, 0L)
                                    player.prepare()
                                    player.play()
                                }
                            }
                        )
                        HorizontalDivider()
                    }
                }
            }
        }
    }
}

private fun formatAudioSpecs(track: Track): String {
    val codec = track.mimeType.substringAfter('/').uppercase()
    val kbps = if (track.bitrate > 0) "${track.bitrate / 1000} kbps" else "Lossless"
    return "$codec • $kbps"
}

private fun formatDuration(ms: Long): String {
    val totalSeconds = (ms / 1000).coerceAtLeast(0L)
    val minutes = totalSeconds / 60
    val seconds = totalSeconds % 60
    return "%d:%02d".format(minutes, seconds)
}

@androidx.annotation.OptIn(UnstableApi::class)
private fun extractAudioFormatInfo(tracks: Tracks): String {
    for (group in tracks.groups) {
        if (group.type == C.TRACK_TYPE_AUDIO && group.isSelected) {
            val format = group.getTrackFormat(0)

            val codec = format.sampleMimeType
                ?.substringAfter('/')
                ?.uppercase()
                ?: "AUDIO"

            val sampleRate = if (format.sampleRate != Format.NO_VALUE) {
                val khz = format.sampleRate / 1000.0
                if (khz % 1.0 == 0.0) "${khz.toInt()} kHz" else "%.1f kHz".format(khz)
            } else {
                ""
            }

            val bitDepth = when (format.pcmEncoding) {
                C.ENCODING_PCM_8BIT -> "8-bit"
                C.ENCODING_PCM_16BIT -> "16-bit"
                C.ENCODING_PCM_24BIT, C.ENCODING_PCM_24BIT_BIG_ENDIAN -> "24-bit"
                C.ENCODING_PCM_32BIT, C.ENCODING_PCM_32BIT_BIG_ENDIAN -> "32-bit"
                C.ENCODING_PCM_FLOAT -> "32-bit float"
                else -> ""
            }

            val parts = listOf(codec, sampleRate, bitDepth).filter { it.isNotEmpty() }
            return if (parts.isNotEmpty()) {
                "${parts.joinToString(" • ")} • 32-bit Float Out"
            } else {
                "32-bit Float Out"
            }
        }
    }
    return "32-bit Float • DSP Bypass"
}

private fun extractArtwork(data: ByteArray?): ImageBitmap? {
    if (data == null || data.isEmpty()) return null
    return BitmapFactory.decodeByteArray(data, 0, data.size)?.asImageBitmap()
}

private val artworkCache = mutableMapOf<Uri, ImageBitmap?>()

@Composable
private fun TrackThumbnail(uri: Uri) {
    val context = LocalContext.current
    var bitmap by remember(uri) { mutableStateOf(artworkCache[uri]) }

    LaunchedEffect(uri) {
        if (!artworkCache.containsKey(uri)) {
            val loaded = withContext(Dispatchers.IO) {
                try {
                    val retriever = MediaMetadataRetriever()
                    retriever.setDataSource(context, uri)
                    val data = retriever.embeddedPicture
                    retriever.release()
                    if (data != null && data.isNotEmpty()) {
                        val opts = BitmapFactory.Options().apply {
                            inSampleSize = 4
                        }
                        BitmapFactory.decodeByteArray(data, 0, data.size, opts)?.asImageBitmap()
                    } else null
                } catch (e: Exception) {
                    null
                }
            }
            artworkCache[uri] = loaded
            bitmap = loaded
        }
    }

    if (bitmap != null) {
        Image(
            bitmap = bitmap!!,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(6.dp))
        )
    } else {
        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant,
            shape = RoundedCornerShape(6.dp),
            modifier = Modifier.size(44.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Text("♪", style = MaterialTheme.typography.titleMedium)
            }
        }
    }
}