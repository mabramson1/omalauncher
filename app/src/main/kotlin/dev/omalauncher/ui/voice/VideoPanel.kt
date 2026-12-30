package dev.omalauncher.ui.voice

import android.Manifest
import android.graphics.SurfaceTexture
import android.view.TextureView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import dev.omalauncher.R
import dev.omalauncher.ScreenAgent
import dev.omalauncher.theme.LauncherStyle
import dev.omalauncher.theme.Palette
import dev.omalauncher.ui.Mono
import dev.omalauncher.ui.TextSize
import dev.omalauncher.voice.CameraFeed
import dev.omalauncher.voice.Orb
import dev.omalauncher.voice.VideoFeed
import dev.omalauncher.voice.VoiceSession

@Composable
internal fun VideoPanel(
    session: VoiceSession,
    shown: Boolean,
) {
    val context = LocalContext.current
    val feed = session.feed
    val camera = remember { CameraFeed(context.applicationContext, feed) }
    var allowed by remember { mutableStateOf(camera.allowed) }
    var texture by remember { mutableStateOf<SurfaceTexture?>(null) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted -> allowed = granted }
    val onCamera = feed.source == VideoFeed.Source.Camera
    LaunchedEffect(onCamera) { if (onCamera && !allowed) ask.launch(Manifest.permission.CAMERA) }
    val surface = texture
    DisposableEffect(surface, onCamera, feed.front, allowed, shown) {
        if (surface != null && onCamera && allowed && shown) camera.start(surface, feed.front)
        onDispose { camera.stop() }
    }
    val size = remember(feed.front) { camera.previewSize(feed.front) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
        Box(Modifier.fillMaxWidth().height(PANEL).clip(LauncherStyle.shape(12.dp)).background(Palette.surface), contentAlignment = Alignment.Center) {
            if (onCamera && allowed) {
                val ratio = size?.let { it.height.toFloat() / it.width } ?: (3f / 4f)
                AndroidView(
                    factory = { c ->
                        TextureView(c).apply {
                            surfaceTextureListener =
                                object : TextureView.SurfaceTextureListener {
                                    override fun onSurfaceTextureAvailable(
                                        st: SurfaceTexture,
                                        width: Int,
                                        height: Int,
                                    ) {
                                        texture = st
                                    }

                                    override fun onSurfaceTextureSizeChanged(
                                        st: SurfaceTexture,
                                        width: Int,
                                        height: Int,
                                    ) = Unit

                                    override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                                        texture = null
                                        return true
                                    }

                                    override fun onSurfaceTextureUpdated(st: SurfaceTexture) = Unit
                                }
                        }
                    },
                    modifier = Modifier.fillMaxHeight().aspectRatio(ratio),
                )
            } else {
                val text = if (onCamera) R.string.voice_video_no_camera else R.string.voice_video_screen_note
                BasicText(stringResource(text), Modifier.padding(16.dp), style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small))
            }
            if (session.does(Orb.Watch)) {
                BasicText("● " + stringResource(R.string.voice_video_watching), Modifier.align(Alignment.TopStart).padding(8.dp), style = Mono.copy(color = Palette.red, fontSize = TextSize.Small))
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Chip(stringResource(R.string.voice_video_camera), if (onCamera) Palette.accent else Palette.muted) { feed.source = VideoFeed.Source.Camera }
            if (ScreenAgent.declared(context)) {
                Chip(stringResource(R.string.voice_video_screen), if (!onCamera) Palette.accent else Palette.muted) {
                    feed.clear()
                    feed.source = VideoFeed.Source.Screen
                }
            }
            if (onCamera) {
                Chip(stringResource(R.string.voice_video_flip), Palette.muted) {
                    feed.clear()
                    feed.front = !feed.front
                }
            }
            Chip(stringResource(R.string.voice_video_off), Palette.muted) { session.videoOn(false) }
        }
    }
}

private val PANEL = 260.dp
