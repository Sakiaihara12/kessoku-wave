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
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

// --- Palet Warna Tema Diablo (Tensura) ---
private val DiabloBlack = Color(0xFF070709)       // Pitch Black / Obsidian (ramah OLED)
private val DiabloSurface = Color(0xFF121216)     // Dark Charcoal untuk Mini Player & Bar
private val DiabloCrimson = Color(0xFFC41E3A)     // Merah Crimson khas mata/aura Diablo
private val DiabloGold = Color(0xFFD4AF37)        // Emas elegan untuk aksen spek audio
private val DiabloTextPrimary = Color(0xFFF2F0ED) // Putih tulang (nyaman di mata)
private val DiabloTextMuted = Color(0xFF9A9691)   // Abu-abu hangat
private val DiabloDivider = Color(0xFF1E1E24)     // Garis pemisah tipis

private val DiabloColorScheme = darkColorScheme(
    primary = DiabloCrimson,
    onPrimary = Color.White,
    secondary = DiabloGold,
    onSecondary = DiabloBlack,
    background = DiabloBlack,
    onBackground = DiabloTextPrimary,
    surface = DiabloSurface,
    onSurface = DiabloTextPrimary,
    surfaceVariant = Color(0xFF1A1A20),
    onSurfaceVariant = DiabloTextMuted,
    outline = DiabloDivider
)

class MainActivity : ComponentActivity() {

    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var mediaController by mutableStateOf<MediaController?>(null)
    private var selectedFolder by mutableStateOf<MusicFolder?>(null)
    private var isNowPlayingExpanded by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Urutan tombol Back: Now Playing -> Daftar Lagu -> Daftar Folder -> Minimize
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when {
                    isNowPlayingExpanded -> isNowPlayingExpanded = false
                    selectedFolder != null -> selectedFolder = null
                    else -> moveTaskToBack(true)
                }
            }
        })

        setContent {
            MaterialTheme(colorScheme = DiabloColorScheme) {
                KessokuWaveApp(
                    player = mediaController,
                    selectedFolder = selectedFolder,
                    onSelectFolder = { selectedFolder = it },
                    isNowPlayingExpanded = isNowPlayingExpanded,
                    onSetNowPlayingExpanded = { isNowPlayingExpanded = it }
                )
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
fun KessokuWaveApp(
    player: MediaController?,
    selectedFolder: MusicFolder?,
    onSelectFolder: (MusicFolder?) -> Unit,
    isNowPlayingExpanded: Boolean,
    onSetNowPlayingExpanded: (Boolean) -> Unit
) {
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

    var isPlaying by remember { mutableStateOf(false) }
    var currentTitle by remember { mutableStateOf<String?>(null) }
    var currentArtist by remember { mutableStateOf("") }
    var audioFormatInfo by remember { mutableStateOf("32-bit Float Out") }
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

        // Sinkronisasi state awal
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

    Box(modifier = Modifier.fillMaxSize().background(DiabloBlack)) {
        Scaffold(
            containerColor = DiabloBlack,
            topBar = {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = DiabloBlack,
                        titleContentColor = DiabloTextPrimary,
                        navigationIconContentColor = DiabloGold
                    ),
                    title = {
                        Text(
                            text = selectedFolder?.name ?: "Kessoku Wave",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            fontWeight = FontWeight.SemiBold
                        )
                    },
                    navigationIcon = {
                        if (selectedFolder != null) {
                            TextButton(onClick = { onSelectFolder(null) }) {
                                Text("← Back", color = DiabloGold)
                            }
                        }
                    }
                )
            },
            bottomBar = {
                // Mini Player Ringkas — klik untuk membesar ke Now Playing Full-Screen
                if (currentTitle != null && player != null) {
                    Surface(
                        color = DiabloSurface,
                        tonalElevation = 8.dp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSetNowPlayingExpanded(true) }
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            // Garis progress tipis warna Crimson di atas Mini Player
                            val progress = if (currentDurationMs > 0L) {
                                (currentPositionMs.toFloat() / currentDurationMs.toFloat()).coerceIn(0f, 1f)
                            } else 0f
                            LinearProgressIndicator(
                                progress = { progress },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(2.dp),
                                color = DiabloCrimson,
                                trackColor = DiabloDivider
                            )

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (currentArtwork != null) {
                                    Image(
                                        bitmap = currentArtwork!!,
                                        contentDescription = "Album Art",
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .size(46.dp)
                                            .clip(RoundedCornerShape(6.dp))
                                    )
                                } else {
                                    Surface(
                                        color = Color(0xFF1A1A20),
                                        shape = RoundedCornerShape(6.dp),
                                        modifier = Modifier.size(46.dp)
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Text("♪", color = DiabloGold)
                                        }
                                    }
                                }

                                Spacer(modifier = Modifier.width(12.dp))

                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = currentTitle ?: "",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = DiabloTextPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (currentArtist.isNotEmpty()) {
                                        Text(
                                            text = currentArtist,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = DiabloTextMuted,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }

                                Spacer(modifier = Modifier.width(8.dp))

                                Button(
                                    onClick = {
                                        if (player.isPlaying) player.pause() else player.play()
                                    },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = DiabloCrimson,
                                        contentColor = Color.White
                                    ),
                                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp)
                                ) {
                                    Text(if (isPlaying) "Pause" else "Play")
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
                        Text(
                            "Izin akses audio dibutuhkan untuk membaca folder FLAC lokal.",
                            color = DiabloTextPrimary
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Button(
                            onClick = { permissionLauncher.launch(audioPermission) },
                            colors = ButtonDefaults.buttonColors(containerColor = DiabloCrimson)
                        ) {
                            Text("Izinkan Akses Musik")
                        }
                    }
                } else if (folders.isEmpty()) {
                    Text(
                        text = "Tidak ada file musik ditemukan di penyimpanan.",
                        color = DiabloTextMuted,
                        modifier = Modifier.align(Alignment.Center)
                    )
                } else if (selectedFolder == null) {
                    LazyColumn(modifier = Modifier.fillMaxSize()) {
                        itemsIndexed(folders) { _, folder ->
                            ListItem(
                                colors = ListItemDefaults.colors(containerColor = DiabloBlack),
                                leadingContent = {
                                    if (folder.tracks.isNotEmpty()) {
                                        TrackThumbnail(uri = folder.tracks.first().uri)
                                    }
                                },
                                headlineContent = {
                                    Text(
                                        folder.name,
                                        fontWeight = FontWeight.Medium,
                                        color = DiabloTextPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                supportingContent = {
                                    Text(
                                        "${folder.path} • ${folder.tracks.size} lagu",
                                        color = DiabloTextMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                modifier = Modifier.clickable { onSelectFolder(folder) }
                            )
                            HorizontalDivider(color = DiabloDivider)
                        }
                    }
                } else {
                    LazyColumn(modifier = Modifier.fillMaxSize()) {
                        itemsIndexed(selectedFolder.tracks) { index, track ->
                            ListItem(
                                colors = ListItemDefaults.colors(containerColor = DiabloBlack),
                                leadingContent = {
                                    TrackThumbnail(uri = track.uri)
                                },
                                headlineContent = {
                                    Text(
                                        text = track.title,
                                        color = DiabloTextPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                supportingContent = {
                                    Text(
                                        "${track.artist} • ${formatAudioSpecs(track)}",
                                        color = DiabloTextMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                modifier = Modifier.clickable {
                                    if (player != null) {
                                        val mediaItems = selectedFolder.tracks.map { t ->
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
                                        onSetNowPlayingExpanded(true)
                                    }
                                }
                            )
                            HorizontalDivider(color = DiabloDivider)
                        }
                    }
                }
            }
        }

        // --- Full-Screen "Now Playing" gaya Poweramp ---
        AnimatedVisibility(
            visible = isNowPlayingExpanded && currentTitle != null && player != null,
            enter = slideInVertically(initialOffsetY = { it }),
            exit = slideOutVertically(targetOffsetY = { it })
        ) {
            if (player != null) {
                NowPlayingScreen(
                    title = currentTitle.orEmpty(),
                    artist = currentArtist,
                    audioFormatInfo = audioFormatInfo,
                    artwork = currentArtwork,
                    isPlaying = isPlaying,
                    currentPositionMs = currentPositionMs,
                    currentDurationMs = currentDurationMs,
                    isDraggingSlider = isDraggingSlider,
                    sliderPositionMs = sliderPositionMs,
                    onSliderChange = {
                        isDraggingSlider = true
                        sliderPositionMs = it
                    },
                    onSliderFinish = {
                        player.seekTo(sliderPositionMs.toLong())
                        currentPositionMs = sliderPositionMs.toLong()
                        isDraggingSlider = false
                    },
                    onPlayPause = {
                        if (player.isPlaying) player.pause() else player.play()
                    },
                    onPrev = { player.seekToPreviousMediaItem() },
                    onNext = { player.seekToNextMediaItem() },
                    onCollapse = { onSetNowPlayingExpanded(false) }
                )
            }
        }
    }
}

@Composable
private fun NowPlayingScreen(
    title: String,
    artist: String,
    audioFormatInfo: String,
    artwork: ImageBitmap?,
    isPlaying: Boolean,
    currentPositionMs: Long,
    currentDurationMs: Long,
    isDraggingSlider: Boolean,
    sliderPositionMs: Float,
    onSliderChange: (Float) -> Unit,
    onSliderFinish: () -> Unit,
    onPlayPause: () -> Unit,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onCollapse: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(DiabloBlack)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 24.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Header atas: tombol collapse ke Mini Player
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            TextButton(onClick = onCollapse) {
                Text("⌄ Collapse", color = DiabloGold, fontWeight = FontWeight.Medium)
            }
            Text(
                text = "NOW PLAYING",
                style = MaterialTheme.typography.labelSmall,
                color = DiabloTextMuted,
                letterSpacing = 1.5.sp
            )
            Spacer(modifier = Modifier.width(72.dp))
        }

        Spacer(modifier = Modifier.height(20.dp))

        // Cover Album Besar & Tajam
        Surface(
            color = DiabloSurface,
            shape = RoundedCornerShape(16.dp),
            tonalElevation = 12.dp,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
        ) {
            if (artwork != null) {
                Image(
                    bitmap = artwork,
                    contentDescription = "Album Art",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Box(contentAlignment = Alignment.Center) {
                    Text("♪", fontSize = 72.sp, color = DiabloGold)
                }
            }
        }

        Spacer(modifier = Modifier.height(24.dp))

        // Judul & Artis
        Text(
            text = title,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            color = DiabloTextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = artist,
            style = MaterialTheme.typography.bodyMedium,
            color = DiabloTextMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )

        Spacer(modifier = Modifier.height(10.dp))

        // Badge Spek Audio (Emas Diablo)
        Surface(
            color = DiabloSurface,
            shape = RoundedCornerShape(20.dp)
        ) {
            Text(
                text = audioFormatInfo,
                style = MaterialTheme.typography.labelSmall,
                color = DiabloGold,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
            )
        }

        Spacer(modifier = Modifier.weight(1f))

        // Seekbar + Durasi
        val maxDuration = currentDurationMs.coerceAtLeast(1L).toFloat()
        val displayPos = if (isDraggingSlider) sliderPositionMs else currentPositionMs.toFloat()

        Slider(
            value = displayPos.coerceIn(0f, maxDuration),
            onValueChange = onSliderChange,
            onValueChangeFinished = onSliderFinish,
            valueRange = 0f..maxDuration,
            colors = SliderDefaults.colors(
                thumbColor = DiabloCrimson,
                activeTrackColor = DiabloCrimson,
                inactiveTrackColor = DiabloDivider
            ),
            modifier = Modifier.fillMaxWidth()
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = formatDuration(displayPos.toLong()),
                style = MaterialTheme.typography.labelSmall,
                color = DiabloTextMuted
            )
            Text(
                text = formatDuration(currentDurationMs),
                style = MaterialTheme.typography.labelSmall,
                color = DiabloTextMuted
            )
        }

        Spacer(modifier = Modifier.height(12.dp))

        // Kontrol Utama: Prev / Play-Pause besar Crimson / Next
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedButton(
                onClick = onPrev,
                colors = ButtonDefaults.outlinedButtonColors(contentColor = DiabloTextPrimary),
                modifier = Modifier.height(48.dp)
            ) {
                Text("⏮ Prev")
            }

            Button(
                onClick = onPlayPause,
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = DiabloCrimson,
                    contentColor = Color.White
                ),
                modifier = Modifier.size(72.dp),
                contentPadding = PaddingValues(0.dp)
            ) {
                Text(
                    text = if (isPlaying) "❚❚" else "▶",
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold
                )
            }

            OutlinedButton(
                onClick = onNext,
                colors = ButtonDefaults.outlinedButtonColors(contentColor = DiabloTextPrimary),
                modifier = Modifier.height(48.dp)
            ) {
                Text("Next ⏭")
            }
        }

        Spacer(modifier = Modifier.height(20.dp))

        // Baris Tombol Cepat ala Poweramp (siap dihubungkan ke DSP Engine v0.2)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(DiabloSurface)
                .padding(vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            TextButton(onClick = { /* TODO v0.2: Buka panel EQ & Preamp */ }) {
                Text("EQ / DSP", color = DiabloGold, style = MaterialTheme.typography.labelMedium)
            }
            TextButton(onClick = { /* TODO v0.2: Gain Staging / Volume */ }) {
                Text("Gain / Vol", color = DiabloTextMuted, style = MaterialTheme.typography.labelMedium)
            }
            TextButton(onClick = { /* TODO v0.2: Bypass A/B */ }) {
                Text("Bypass", color = DiabloTextMuted, style = MaterialTheme.typography.labelMedium)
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
            color = DiabloSurface,
            shape = RoundedCornerShape(6.dp),
            modifier = Modifier.size(44.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Text("♪", style = MaterialTheme.typography.titleMedium, color = DiabloGold)
            }
        }
    }
}