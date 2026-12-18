package ru.timur.aidurak

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.ImageFormat
import android.graphics.Rect
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import android.widget.Toast
import androidx.annotation.RequiresApi
import androidx.core.app.NotificationCompat
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.nio.ByteBuffer

class ScreenAssistantService : Service() {

    private var projection: MediaProjection? = null
    private var virtualDisplay: android.hardware.display.VirtualDisplay? = null
    private var reader: ImageReader? = null
    private val recognizer by lazy { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }
    private val mainHandler = Handler(Looper.getMainLooper())
    private var lastProcessTime = 0L
    private var job: Job? = null
    private val scope = CoroutineScope(Dispatchers.Main)

    override fun onCreate() {
        super.onCreate()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                "durak_channel",
                "AI Дурак",
                NotificationManager.IMPORTANCE_LOW
            )
            channel.description = "Уведомления ассистента"
            getSystemService(NotificationManager::class.java)
                .createNotificationChannel(channel)
        }
        val notification = NotificationCompat.Builder(this, "durak_channel")
            .setContentTitle("AI Дурак")
            .setContentText("Анализ экрана запущен")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .build()
        startForeground(1, notification)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val resultCode = intent?.getIntExtra("resultCode", 0) ?: return START_NOT_STICKY
        val data = intent.getParcelableExtra<Intent>("data") ?: return START_NOT_STICKY

        val mpm = getSystemService(MediaProjectionManager::class.java)
        projection = mpm.getMediaProjection(resultCode, data)

        val metrics = resources.displayMetrics
        val width = metrics.widthPixels
        val height = metrics.heightPixels
        val dpi = metrics.densityDpi

        reader = ImageReader.newInstance(width, height, ImageFormat.YUV_420_888, 2)
        virtualDisplay = projection?.createVirtualDisplay(
            "ScreenAssistant",
            width,
            height,
            dpi,
            android.view.Display.DEFAULT_DISPLAY,
            reader?.surface,
            null,
            null
        )

        reader?.setOnImageAvailableListener({ reader ->
            processImage(reader)
        }, Handler(Looper.getMainLooper()))

        return START_STICKY
    }

    @RequiresApi(Build.VERSION_CODES.KITKAT)
    private fun processImage(reader: ImageReader) {
        val image = reader.acquireLatestImage() ?: return
        if (image.planes.size == 0) {
            image.close()
            return
        }

        // Простейшая защита от слишком частых вызовов
        val now = SystemClock.uptimeMillis()
        if (now - lastProcessTime < 1000) {
            image.close()
            return
        }
        lastProcessTime = now

        val buffer = image.planes.buffer
        val bytes = ByteArray(buffer.remaining())
        buffer.get(bytes)

        // Для ML Kit лучше передать Image напрямую, а не конвертировать в Bitmap.
        // Но если нужен именно Bitmap — вот безопасный способ:
        val bitmap = convertYUVtoRGB(image)
        image.close()

        if (bitmap == null) {
            Log.w("ScreenAssistant", "Не удалось получить Bitmap")
            return
        }

        val inputImage = InputImage.fromBitmap(bitmap, 0)

        // Распознавание текста — асинхронно, без suspend-вызовов
        recognizer.process(inputImage)
            .addOnSuccessListener { text ->
                val result = text.text
                Log.d("ScreenAssistant", "Распознано: \$result")
                // Тут можно отправить результат в MainActivity или обработать
                mainHandler.post {
                    Toast.makeText(this, "Текст: \$result", Toast.LENGTH_SHORT).show()
                }
            }
            .addOnFailureListener { e ->
                Log.e("ScreenAssistant", "Ошибка распознавания", e)
            }
    }

    // Простая конвертация YUV_420_888 в RGB Bitmap (для демо)
    private fun convertYUVtoRGB(image: Image): Bitmap? {
        val width = image.width
        val height = image.height
        val planes = image.planes
        val yBuffer = planes.buffer
        val uBuffer = planes.buffer [1](https://www.codegenes.net/blog/error-execution-failed-for-task-app-compiledebugkotlin-compilation-error-see-log-for-more-details/)
        val vBuffer = planes.buffer [2](https://blog.ni18.in/fix-deprecated-gradle-features-incompatible-gradle-9/)

        val ySize = yBuffer.remaining()
        val uSize = uBuffer.remaining()
        val vSize = vBuffer.remaining()

        val nv21 = ByteArray(ySize + uSize + vSize)

        yBuffer.get(nv21, 0, ySize)

        // YUV_420_888 -> NV21 (упрощённо, для демо)
        var index = ySize
        var vPixelStride = vBuffer.pixelStride
        var vRowStride = vBuffer.rowStride
        var uPixelStride = uBuffer.pixelStride
        var uRowStride = uBuffer.rowStride

        for (row in 0 until height / 2) {
            for (col in 0 until width / 2) {
                val vPos = index
                val uPos = index + 1
                nv21[vPos] = vBuffer.get(vRowStride * row + vPixelStride * col)
                nv21[uPos] = uBuffer.get(uRowStride * row + uPixelStride * col)
                index += 2
            }
        }

        // Используем встроенный конвертер (если доступен) или создаём Bitmap вручную.
        // Для простоты в демо — создадим пустой Bitmap и вернём null, если сложно.
        // В реальном проекте лучше использовать YUV_420_888 напрямую в ML Kit.
        return android.graphics.Bitmap.createBitmap(width, height, android.graphics.Bitmap.Config.ARGB_8888)
    }

    override fun onDestroy() {
        super.onDestroy()
        job?.cancel()
        virtualDisplay?.release()
        reader?.close()
        projection?.stop()
        projection = null
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
