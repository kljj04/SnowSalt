package com.kljj04.snowsalt

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Matrix
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import com.kljj04.snowsalt.analysis.FakeColorClassifier
import com.kljj04.snowsalt.analysis.SurfaceClass
import com.kljj04.snowsalt.analysis.classifyGrid
import com.kljj04.snowsalt.ui.theme.SnowSaltTheme
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

private const val TAG = "SnowSalt"
private const val GRID_ROWS = 8
private const val GRID_COLS = 6

class MainActivity : ComponentActivity() {
    private lateinit var cameraExecutor: ExecutorService

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        cameraExecutor = Executors.newSingleThreadExecutor()
        enableEdgeToEdge()
        setContent {
            SnowSaltTheme {
                Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
                    Box(Modifier.padding(innerPadding).fillMaxSize()) {
                        SnowSaltApp(lifecycleOwner = this@MainActivity, executor = cameraExecutor)
                    }
                }
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        cameraExecutor.shutdown()
    }
}

/** 촬영 결과: 사진 + 칸별 판정. */
data class GridResult(val photo: Bitmap, val cells: List<SurfaceClass>)

@Composable
fun SnowSaltApp(lifecycleOwner: LifecycleOwner, executor: ExecutorService) {
    val context = LocalContext.current
    var hasPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted -> hasPermission = granted }

    var result by remember { mutableStateOf<GridResult?>(null) }
    var busy by remember { mutableStateOf(false) }

    when {
        !hasPermission -> Column(
            Modifier.fillMaxSize().padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("노면을 찍으려면 카메라 권한이 필요해요.")
            Spacer(Modifier.size(16.dp))
            Button(onClick = { launcher.launch(Manifest.permission.CAMERA) }) { Text("권한 허용") }
        }

        result != null -> ResultScreen(result!!, onRetake = { result = null })

        else -> CameraScreen(
            lifecycleOwner = lifecycleOwner,
            executor = executor,
            busy = busy,
            onCaptureStart = { busy = true },
            onCaptured = { r -> busy = false; result = r },
            onError = { busy = false },
        )
    }
}

@Composable
fun CameraScreen(
    lifecycleOwner: LifecycleOwner,
    executor: ExecutorService,
    busy: Boolean,
    onCaptureStart: () -> Unit,
    onCaptured: (GridResult) -> Unit,
    onError: () -> Unit,
) {
    val context = LocalContext.current
    val mainExecutor = remember { ContextCompat.getMainExecutor(context) }
    val imageCapture = remember {
        ImageCapture.Builder()
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
            .build()
    }
    val previewView = remember { PreviewView(context) }

    DisposableEffect(lifecycleOwner) {
        val providerFuture = ProcessCameraProvider.getInstance(context)
        providerFuture.addListener({
            val provider = providerFuture.get()
            val preview = Preview.Builder().build().also {
                it.surfaceProvider = previewView.surfaceProvider
            }
            try {
                provider.unbindAll()
                provider.bindToLifecycle(
                    lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, imageCapture
                )
            } catch (e: Exception) {
                Log.e(TAG, "카메라 연결 실패", e)
            }
        }, mainExecutor)
        onDispose {
            if (providerFuture.isDone) providerFuture.get().unbindAll()
        }
    }

    Box(Modifier.fillMaxSize()) {
        AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())
        GridOverlay(cells = null, modifier = Modifier.fillMaxSize())
        Button(
            onClick = {
                onCaptureStart()
                imageCapture.takePicture(executor, object : ImageCapture.OnImageCapturedCallback() {
                    override fun onCaptureSuccess(image: ImageProxy) {
                        // 카메라 스레드에서 회전 보정 + 격자 분류까지 끝내고 메인 스레드로 넘긴다.
                        val photo = image.toUprightBitmap()
                        val cells = classifyGrid(photo, GRID_ROWS, GRID_COLS, FakeColorClassifier)
                        mainExecutor.execute { onCaptured(GridResult(photo, cells)) }
                    }

                    override fun onError(exception: ImageCaptureException) {
                        Log.e(TAG, "촬영 실패", exception)
                        mainExecutor.execute(onError)
                    }
                })
            },
            enabled = !busy,
            modifier = Modifier.align(Alignment.BottomCenter).padding(32.dp),
        ) {
            if (busy) CircularProgressIndicator(Modifier.size(20.dp)) else Text("촬영")
        }
    }
}

@Composable
fun ResultScreen(result: GridResult, onRetake: () -> Unit) {
    val counts = SurfaceClass.entries.associateWith { c -> result.cells.count { it == c } }
    Column(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxWidth()
                .weight(1f),
            contentAlignment = Alignment.Center,
        ) {
            val ratio = result.photo.width.toFloat() / result.photo.height
            Box(Modifier.aspectRatio(ratio)) {
                Image(
                    bitmap = result.photo.asImageBitmap(),
                    contentDescription = "촬영한 노면",
                    contentScale = ContentScale.FillBounds,
                    modifier = Modifier.fillMaxSize(),
                )
                GridOverlay(cells = result.cells, modifier = Modifier.fillMaxSize())
            }
        }
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            SurfaceClass.entries.forEach { c ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(14.dp).background(Color(c.argb)))
                    Spacer(Modifier.width(8.dp))
                    Text("${c.label}: ${counts[c]}칸")
                }
            }
            Text("※ 지금은 색깔로 대충 판정하는 임시 분류기예요.")
            Spacer(Modifier.size(8.dp))
            Button(onClick = onRetake, modifier = Modifier.fillMaxWidth()) { Text("다시 찍기") }
        }
    }
}

/** cells가 null이면 격자선만, 있으면 칸마다 반투명 색칠. */
@Composable
fun GridOverlay(cells: List<SurfaceClass>?, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val cw = size.width / GRID_COLS
        val ch = size.height / GRID_ROWS
        cells?.forEachIndexed { i, c ->
            val row = i / GRID_COLS
            val col = i % GRID_COLS
            drawRect(
                color = Color(c.argb).copy(alpha = 0.45f),
                topLeft = Offset(col * cw, row * ch),
                size = Size(cw, ch),
            )
        }
        for (col in 1 until GRID_COLS) {
            drawLine(Color.White.copy(alpha = 0.7f), Offset(col * cw, 0f), Offset(col * cw, size.height), 2f)
        }
        for (row in 1 until GRID_ROWS) {
            drawLine(Color.White.copy(alpha = 0.7f), Offset(0f, row * ch), Offset(size.width, row * ch), 2f)
        }
        drawRect(Color.White.copy(alpha = 0.7f), style = Stroke(2f))
    }
}

/** ImageProxy를 회전 보정된 Bitmap으로 바꾸고 proxy를 닫는다. */
private fun ImageProxy.toUprightBitmap(): Bitmap {
    try {
        val raw = toBitmap()
        val degrees = imageInfo.rotationDegrees
        if (degrees == 0) return raw
        val m = Matrix().apply { postRotate(degrees.toFloat()) }
        return Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, m, true)
    } finally {
        close()
    }
}
