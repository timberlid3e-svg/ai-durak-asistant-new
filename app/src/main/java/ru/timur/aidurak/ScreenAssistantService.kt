package ru.timur.aidurak

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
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
import android.os.SystemClock
import android.util.Log
import android.widget.Toast
import androidx.core.app.NotificationCompat
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.nio.ByteBuffer

class ScreenAssistantService : Service() {

    private var projection: MediaProjection? = null
    private var virtualDisplay: android.hardware.display.VirtualDisplay? = null
    private var reader: ImageReader? = null
    private val recognizer by lazy { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }
    private val mainHandler = Handler(Looper.getMainLooper())
    private var lastProcessTime = 0L

    override fun onCreate() {
        super.onCreate()
        // Создаем канал уведомлений для Android O+
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                "durak_channel",
                "AI Дурак",
                NotificationManager.IMPORTANCE_LOW
            )
            channel.description = "Канал уведомлений ассистента"
            getSystemService(NotificationManager::class.java)
                .createNotificationChannel(channel)
        }

        // Запускаем сервис в foreground режиме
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

        // Создаем ImageReader для захвата кадров экрана
        // Формат YUV_420_888 нативно поддерживается ML Kit, конвертация не нужна!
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

        // Настраиваем слушатель новых кадров
        reader?.setOnImageAvailableListener({ reader ->
            processImage(reader)
        }, Handler(Looper.getMainLooper()))

        return START_STICKY
    }

    private fun processImage(reader: ImageReader) {
        val image = reader.acquireLatestImage() ?: return
        
        // Защита от слишком частых вызовов (раз в 1 секунду)
        val now = SystemClock.uptimeMillis()
        if (now - lastProcessTime < 1000) {
            image.close()
            return
        }
        lastProcessTime = now

        // Передаем изображение напрямую в ML Kit. 
        // ML Kit сам умеет работать с форматом YUV_420_888.
        // Это решает все проблемы с конвертацией в Bitmap и ошибками типов.
        val inputImage = InputImage.fromMediaImage(image, 0)

        recognizer.process(inputImage)
            .addOnSuccessListener { text ->
                val result = text.text
                Log.d("ScreenAssistant", "Распознано: \$result")
                
                // Показываем результат в Toast (для теста)
                mainHandler.post {
                    Toast.makeText(this, "Текст: \$result", Toast.LENGTH_SHORT).show()
                }
                
                // Здесь можно добавить логику отправки текста в MainActivity
            }
            .addOnFailureListener { e ->
                Log.e("ScreenAssistant", "Ошибка распознавания", e)
            }
            .addOnCompleteListener {
                image.close() // Обязательно закрываем изображение, иначе будет утечка памяти
            }
    }

    override fun onDestroy() {
        super.onDestroy()
        virtualDisplay?.release()
        reader?.close()
        projection?.stop()
        projection = null
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
