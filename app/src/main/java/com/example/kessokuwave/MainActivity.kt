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
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.example.kessokuwave.audio.AudioEngineFactory
import com.example.kessokuwave.audio.DspPresetManager
import com.example.kessokuwave.audio.PlaybackService
import com.example.kessokuwave.data.LocalMusicScanner
import com.example.kessokuwave.data.MusicFolder
import com.example.kessokuwave.data.Track
import com.example.kessokuwave.ui.DspControlPanel
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.util.Locale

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

    @androidx.annotation.OptIn(UnstableApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Muat setting DSP (Preamp, Limiter, 10-Band EQ) yang tersimpan
        DspPresetManager.loadState(this, AudioEngineFactory.dspProcessor)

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

@androidx.annotation.OptIn(UnstableApi::class)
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

    // --- State DSP Engine (v0.2) ---
    val dsp = AudioEngineFactory.dspProcessor
    var showDspSheet by remember { mutableStateOf(false) }
    var isDspBypassed by remember { mutableStateOf(dsp.isBypassed) }
    var isClipping by remember { mutableStateOf(dsp.isClipping) }

    // Polling clipping indicator di Now Playing
    LaunchedEffect(isPlaying, showDspSheet) {
        while (isPlaying || showDspSheet) {
            isDspBypassed = dsp.isBypassed
            isClipping = dsp.isClipping
            delay(100)
        }
    }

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
                    isDspBypassed = isDspBypassed,
                    isClipping = isClipping,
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
                    onOpenDspSheet = { showDspSheet = true },
                    onCollapse = { onSetNowPlayingExpanded(false) }
                )
            }
        }

        // --- Modal Bottom Sheet: DSP Control Panel (Modular) ---
        if (showDspSheet) {
            ModalBottomSheet(
                onDismissRequest = { showDspSheet = false },
                containerColor = Color(0xFF0E0E10),
                contentColor = DiabloTextPrimary
            ) {
                DspControlPanel(
                    modifier = Modifier.navigationBarsPadding()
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
    isDspBypassed: Boolean,
    isClipping: Boolean,
    onSliderChange: (Float) -> Unit,
    onSliderFinish: () -> Unit,
    onPlayPause: () -> Unit,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onOpenDspSheet: () -> Unit,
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
        // Header atas: tombol collapse + indikator CLIP
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(onClick = onCollapse) {
                Text("⌄ Collapse", color = DiabloTextMuted, fontSize = 14.sp)
            }

            Text(
                text = "NOW PLAYING",
                color = DiabloTextMuted,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 1.5.sp
            )

            Text(
                text = if (isClipping) "• CLIP" else " ",
                color = DiabloCrimson,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .padding(end = 8.dp)
                    .clickable(enabled = isClipping) { onOpenDspSheet() }
            )
        }

        Spacer(modifier = Modifier.height(20.dp))

        // Album Art Besar
        if (artwork != null) {
            Image(
                bitmap = artwork,
                contentDescription = "Album Art",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
                    .clip(RoundedCornerShape(16.dp))
            )
        } else {
            Surface(
                color = DiabloSurface,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text("♪", color = DiabloGold, fontSize = 64.sp)
                }
            }
        }

        Spacer(modifier = Modifier.height(24.dp))

        // Judul & Artis
        Text(
            text = title,
            color = DiabloTextPrimary,
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
        if (artist.isNotEmpty()) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = artist,
                color = DiabloTextMuted,
                fontSize = 14.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
        }

        Spacer(modifier = Modifier.height(8.dp))

        // Info format audio
        Text(
            text = audioFormatInfo,
            color = DiabloGold,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium
        )

        Spacer(modifier = Modifier.height(20.dp))

        // Seekbar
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
                color = DiabloTextMuted,
                fontSize = 11.sp
            )
            Text(
                text = formatDuration(currentDurationMs),
                color = DiabloTextMuted,
                fontSize = 11.sp
            )
        }

        Spacer(modifier = Modifier.height(16.dp))

        // Kontrol Playback: Prev / Play-Pause / Next
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(onClick = onPrev) {
                Text("⏮", color = DiabloTextPrimary, fontSize = 26.sp)
            }

            Surface(
                shape = CircleShape,
                color = DiabloCrimson,
                modifier = Modifier
                    .size(68.dp)
                    .clickable { onPlayPause() }
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = if (isPlaying) "❚❚" else "▶",
                        color = Color.White,
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            TextButton(onClick = onNext) {
                Text("⏭", color = DiabloTextPrimary, fontSize = 26.sp)
            }
        }

        Spacer(modifier = Modifier.weight(1f))

        // Satu tombol terpadu DSP / EQ (tidak ada tombol Bypass dobel)
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = DiabloSurface,
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onOpenDspSheet() }
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "DSP / EQ & Limiter",
                    color = DiabloTextPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = if (isDspBypassed) "BYPASSED" else "ACTIVE",
                    color = if (isDspBypassed) DiabloTextMuted else DiabloCrimson,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

@Composable
private fun TrackThumbnail(uri: Uri) {
    val context = LocalContext.current
    var bitmap by remember(uri) { mutableStateOf<ImageBitmap?>(null) }

    LaunchedEffect(uri) {
        bitmap = withContext(Dispatchers.IO) {
            runCatching {
                val retriever = MediaMetadataRetriever()
                retriever.setDataSource(context, uri)
                val bytes = retriever.embeddedPicture
                retriever.release()
                if (bytes != null) {
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
                } else null
            }.getOrNull()
        }
    }

    if (bitmap != null) {
        Image(
            bitmap = bitmap!!,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(48.dp)
                .clip(RoundedCornerShape(6.dp))
        )
    } else {
        Surface(
            color = DiabloSurface,
            shape = RoundedCornerShape(6.dp),
            modifier = Modifier.size(48.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Text("♪", color = DiabloGold)
            }
        }
    }
}

private fun extractArtwork(bytes: ByteArray?): ImageBitmap? {
    if (bytes == null || bytes.isEmpty()) return null
    return runCatching {
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
    }.getOrNull()
}

@androidx.annotation.OptIn(UnstableApi::class)
private fun extractAudioFormatInfo(tracks: Tracks): String {
    for (group in tracks.groups) {
        if (group.type == C.TRACK_TYPE_AUDIO && group.isSelected) {
            val format = group.getTrackFormat(0)
            val sampleRateKhz = if (format.sampleRate > 0) "${format.sampleRate / 1000f} kHz" else ""
            val mime = format.sampleMimeType?.substringAfter("/")?.uppercase(Locale.US).orEmpty()
            return listOf(mime, sampleRateKhz, "32-bit Float DSP").filter { it.isNotEmpty() }.joinToString(" • ")
        }
    }
    return "32-bit Float DSP"
}

private fun formatAudioSpecs(track: Track): String {
    return track.mimeType.substringAfter("/").uppercase(Locale.US)
}

private fun formatDuration(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val min = totalSec / 60L
    val sec = totalSec % 60L
    return String.format(Locale.US, "%d:%02d", min, sec)
}