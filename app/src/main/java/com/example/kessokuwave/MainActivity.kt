package com.example.kessokuwave

import android.Manifest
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
import androidx.compose.foundation.lazy.items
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
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.example.kessokuwave.audio.AudioEngineFactory
import com.example.kessokuwave.data.LocalMusicScanner
import com.example.kessokuwave.data.MusicFolder
import com.example.kessokuwave.data.Track
import com.example.kessokuwave.ui.theme.KessokuWaveTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {

    private lateinit var player: ExoPlayer

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        player = AudioEngineFactory.createPlayer(this)

        setContent {
            KessokuWaveTheme {
                KessokuWaveApp(player = player)
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        player.release()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KessokuWaveApp(player: ExoPlayer) {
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
    var currentTrack by remember { mutableStateOf<Track?>(null) }
    var isPlaying by remember { mutableStateOf(false) }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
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
            currentTrack?.let { track ->
                Surface(
                    tonalElevation = 6.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = track.title,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            val formatBadge = formatAudioSpecs(track)
                            Text(
                                text = "$formatBadge • 32-bit Float • DSP Bypass",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Button(
                            onClick = {
                                if (player.isPlaying) player.pause() else player.play()
                            }
                        ) {
                            Text(if (isPlaying) "Pause" else "Play")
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
                    items(folders) { folder ->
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
                    items(selectedFolder!!.tracks) { track ->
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
                                currentTrack = track
                                player.setMediaItem(MediaItem.fromUri(track.uri))
                                player.prepare()
                                player.play()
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