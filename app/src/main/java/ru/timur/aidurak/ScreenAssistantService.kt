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
import android.os.SystemClock
import android.util.Log
import android.widget.Toast
import androidx.core.app.NotificationCompat
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions

class ScreenAssistantService : Service() {

    private var projection: MediaProjection? = null
    private var virtualDisplay: android.hardware.display.VirtualDisplay? = null
    private var reader: ImageReader? = null
    private val recognizer by lazy { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }
    private val mainHandler = Handler(Looper.getMainLooper())
    private var lastProcess = 0L

    override fun onCreate() {
        super.onCreate()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                "durak_channel", "AI Дурак", NotificationManager.IMPORTANCE_LOW
            )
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
        @Suppress("DEPRECATION")
        val data: Intent = intent.getParcelableExtra("data") ?: return START_NOT_STICKY

        val metrics = resources.displayMetrics
        val width = metrics.widthPixels
        val height = metrics.heightPixels

        projection = (getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager)
            .getMediaProjection(resultCode, data)

        reader = ImageReader.newInstance(width, height, ImageFormat.RGBA_8888, 2)
        reader?.setOnImageAvailableListener({ r ->
            val now = SystemClock.elapsedRealtime()
            if (now - lastProcess < 2000) {
                r.acquireLatestImage()?.close()
                return@setOnImageAvailableListener
            }
            lastProcess = now

            val image = r.acquireLatestImage() ?: return@setOnImageAvailableListener
            val bitmap = try {
                image.toBitmap(width, height)
            } finally {
                image.close()
            }
            analyze(bitmap, width, height)
        }, mainHandler)

        virtualDisplay = projection?.createVirtualDisplay(
            "DurakAssistant", width, height, metrics.densityDpi,
            android.hardware.display.DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            reader?.surface, null, null
        )

        return START_STICKY
    }

    private fun analyze(full: Bitmap, screenW: Int, screenH: Int) {
        // Зоны: 25% снизу (рука), 12% сверху (козырь)
        val bottomH = (screenH * 0.25f).toInt()
        val topH = (screenH * 0.12f).toInt()

        val handBitmap = Bitmap.createBitmap(full, 0, screenH - bottomH, screenW, bottomH)
        val topBitmap = Bitmap.createBitmap(full, 0, 0, screenW, topH)

        // Распознаем сначала руку, потом козырь
        recognize(handBitmap) { handText ->
            recognize(topBitmap) { topText ->
                val handCards = Card.parseMany(handText)
                mainHandler.post {
                    Toast.makeText(
                        applicationContext,
                        "Низ: «${handText.take(120)}»\nКарты: ${handCards.joinToString().ifBlank { "не распознаны" }}",
                        Toast.LENGTH_LONG
                    ).show()
                    Log.d("DurakAI", "hand=$handText | top=$topText | cards=\$handCards")
                }
            }
        }
    }

    private fun recognize(bitmap: Bitmap, onDone: (String) -> Unit) {
        recognizer.process(InputImage.fromBitmap(bitmap, 0))
            .addOnSuccessListener { result ->
                onDone(result.text.replace("\n", " "))
            }
            .addOnFailureListener { e ->
                Log.e("DurakAI", "OCR failed", e)
                onDone("")
            }
    }

    private fun Image.toBitmap(w: Int, h: Int): Bitmap {
        val plane = planes
        val buffer = plane.buffer
        val pixelStride = plane.pixelStride
        val rowStride = plane.rowStride
        val rowPadding = rowStride - pixelStride * w

        val bitmap = Bitmap.createBitmap(
            w + rowPadding / pixelStride, h, Bitmap.Config.ARGB_8888
        )
        bitmap.copyPixelsFromBuffer(buffer)
        return Bitmap.createBitmap(bitmap, 0, 0, w, h)
    }

    override fun onDestroy() {
        virtualDisplay?.release()
        reader?.close()
        projection?.stop()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
