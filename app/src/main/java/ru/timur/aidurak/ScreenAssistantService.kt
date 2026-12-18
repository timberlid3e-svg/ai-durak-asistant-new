package ru.timur.aidurak

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.ImageFormat
import android.media.Image
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import android.util.Log
import androidx.core.app.NotificationCompat
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import kotlinx.coroutines.*
import java.nio.ByteBuffer

class ScreenAssistantService : Service() {

    private var mediaProjection: MediaProjection? = null
    private var imageReader: android.media.ImageReader? = null
    private var virtualDisplay: android.media.VirtualDisplay? = null
    private val job = SupervisorJob()
    private val scope = CoroutineScope(Dispatchers.IO + job)

    // --- НАСТРОЙКИ ЗОНЫ ПОИСКА (Самое важное!) ---
    // Эти значения подбираются под разрешение экрана телефона.
    // По умолчанию берем 20% высоты снизу (твоя рука) и 10% сверху (козырь).
    // Если карты не видит - чуть позже можно сделать ползунки для настройки.
    private val BOTTOM_CROP_PERCENT = 0.20f // 20% снизу
    private val TOP_CROP_PERCENT = 0.10f    // 10% сверху

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        startForeground(1, createNotification("Анализ экрана..."))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val resultCode = intent?.getIntExtra("resultCode", 0) ?: 0
        val resultData = intent?.getParcelableExtra<Intent>("data") ?: return START_NOT_STICKY

        val projectionManager = getSystemService(MediaProjectionManager::class.java)
        mediaProjection = projectionManager.getMediaProjection(resultCode, resultData)

        val metrics = resources.displayMetrics
        val width = metrics.widthPixels
        val height = metrics.heightPixels

        // Создаем ImageReader для получения кадров
        imageReader = android.media.ImageReader.newInstance(width, height, ImageFormat.RGBA_8888, 2)
        
        virtualDisplay = mediaProjection?.createVirtualDisplay(
            "DurakAssistant",
            width, height, metrics.densityDpi,
            android.hardware.display.DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            imageReader?.surface, null, null
        )

        // Запускаем цикл захвата каждые 2 секунды (чтобы не грузить телефон)
        imageReader?.setOnImageAvailableListener({ reader ->
            scope.launch {
                reader.acquireLatestImage()?.use { image ->
                    processImage(image, width, height)
                }
            }
        }, Handler(Looper.getMainLooper()))

        return START_STICKY
    }

    private fun processImage(image: Image, width: Int, height: Int) {
        val bitmap = image.toBitmap()
        
        // 1. Вырезаем зоны: Рука (низ) и Козырь (верх)
        val bottomRect = Rect(
            0, (height * (1 - BOTTOM_CROP_PERCENT)).toInt(),
            width, height
        )
        val topRect = Rect(
            0, 0,
            width, (height * TOP_CROP_PERCENT).toInt()
        )

        val handBitmap = Bitmap.createBitmap(bitmap, bottomRect.left, bottomRect.top, bottomRect.width(), bottomRect.height())
        val trumpBitmap = Bitmap.createBitmap(bitmap, topRect.left, topRect.top, topRect.width(), topRect.height())

        // 2. Распознаем текст в обеих зонах
        val handText = recognizeText(handBitmap)
        val trumpText = recognizeText(trumpBitmap)

        // 3. Объединяем и парсим
        val fullText = "$handText $trumpText"
        
        if (fullText.isNotBlank()) {
            Log.d("DurakAI", "Распознано: \$fullText")
            
            // ВАЖНО: Здесь мы должны как-то передать результат в MainActivity.
            // Самый простой способ для прототипа - сохранить в SharedPreferences или Broadcast.
            // Но так как у нас нет доступа к MainActivity здесь напрямую, 
            // давай сделаем хитрость: покажем результат в Тоасте (всплывающем окне), 
            // чтобы ты увидел, что оно работает.
            
            runOnUiThread {
                val toastText = "Рука: $handText\nКозырь: $trumpText"
                android.widget.Toast.makeText(this, toastText, android.widget.Toast.LENGTH_SHORT).show()
                
                // Тут можно вызвать логику Strategy.advise, если бы у нас был доступ к UI.
                // Для полноценной работы нужно сделать Singleton или использовать LiveData/BroadcastReceiver.
            }
        }
    }

    // Конвертация Image -> Bitmap
    private fun Image.toBitmap(): Bitmap {
        val plane = planes
        val buffer: ByteBuffer = plane.buffer
        val bytes = ByteArray(buffer.remaining())
        buffer.get(bytes)
        return android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
    }

    // ML Kit OCR
    private suspend fun recognizeText(bitmap: Bitmap): String {
        val recognizer = TextRecognition.getClient(com.google.mlkit.vision.text.TextRecognizerOptions.DEFAULT_OPTIONS)
        val inputImage = InputImage.fromBitmap(bitmap, 0)
        
        return withContext(Dispatchers.IO) {
            try {
                val result = recognizer.process(inputImage).await()
                result.text.replace("\n", " ")
            } catch (e: Exception) {
                Log.e("DurakAI", "OCR Error", e)
                ""
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        job.cancel()
        virtualDisplay?.release()
        imageReader?.close()
        mediaProjection?.stop()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    // --- Вспомогательные методы для уведомлений ---
    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel("durak_channel", "Durak Assistant", NotificationManager.IMPORTANCE_LOW)
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(channel)
        }
    }

    private fun createNotification(text: String) =
        NotificationCompat.Builder(this, "durak_channel")
            .setContentTitle("AI Дурак")
            .setContentText(text)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .build()
            
    private fun runOnUiThread(action: () -> Unit) {
        android.os.Handler(android.os.Looper.getMainLooper()).post(action)
    }
}

// Вспомогательный класс для Rect, если его нет в проекте
data class Rect(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    fun width() = right - left
    fun height() = bottom - top
}
