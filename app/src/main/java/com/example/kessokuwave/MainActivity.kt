package com.example.kessokuwave

import android.Manifest
import android.content.ComponentName
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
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
    var currentDurationMs by remember { mutableLongStateOf(0L) }
    var currentPositionMs by remember { mutableLongStateOf(0L) }
    var isDraggingSlider by remember { mutableStateOf(false) }
    var sliderPositionMs by remember { mutableFloatStateOf(0f) }

    // Pantau perubahan status Play/Pause & pindah lagu otomatis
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
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY) {
                    currentDurationMs = player.duration.coerceAtLeast(0L)
                }
            }
        }

        // Sinkronisasi state awal kalau musik sudah jalan di background
        isPlaying = player.isPlaying
        currentTitle = player.currentMediaItem?.mediaMetadata?.title?.toString()
        currentArtist = player.currentMediaItem?.mediaMetadata?.artist?.toString().orEmpty()
        currentDurationMs = player.duration.coerceAtLeast(0L)
        currentPositionMs = player.currentPosition.coerceAtLeast(0L)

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
                        // Info Lagu
                        Text(
                            text = currentTitle ?: "",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "$currentArtist • 32-bit Float • DSP Bypass",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )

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
                            headlineContent = { Text("📁 ${folder.name}", fontWeight = FontWeight.Medium) },
                            supportingContent = { Text("${folder.path} • ${folder.tracks.size} lagu") },
                            modifier = Modifier.clickable { selectedFolder = folder }
                        )
                        HorizontalDivider()
                    }
                }
            } else {
                LazyColumn(modifier = Modifier.fillMaxSize()) {
                    itemsIndexed(selectedFolder!!.tracks) { index, track ->
                        ListItem(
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