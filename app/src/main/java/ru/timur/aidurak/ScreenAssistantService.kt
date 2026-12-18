package ru.timur.aidurak

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.graphics.Color
import android.graphics.ImageFormat
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.Gravity
import android.view.WindowManager
import android.widget.TextView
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
    private var lastProcessTime = 0L
    private var windowManager: WindowManager? = null
    private var overlayText: TextView? = null

    override fun onCreate() {
        super.onCreate()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                "durak_channel",
                "AI Дурак",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Канал уведомлений ассистента"
            }
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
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

        createOverlay()
        refreshOverlay()

        val manager = getSystemService(MediaProjectionManager::class.java)
        projection = manager.getMediaProjection(resultCode, data)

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

        reader?.setOnImageAvailableListener({ imageReader ->
            processImage(imageReader)
        }, mainHandler)

        return START_STICKY
    }

    private fun createOverlay() {
        if (overlayText != null) return
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        val textView = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 14f
            setPadding(16, 12, 16, 12)
            background = GradientDrawable().apply {
                setColor(0xE6202933.toInt())
                cornerRadius = 18f
                setStroke(1, 0xFF91A4B7.toInt())
            }
            text = "AI Дурак\nПодготавливаю анализ экрана…"
            setOnClickListener { stopSelf() }
        }
        val params = WindowManager.LayoutParams(
            (resources.displayMetrics.widthPixels * 0.82f).toInt(),
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 16
            y = 110
        }

        try {
            windowManager?.addView(textView, params)
            overlayText = textView
        } catch (e: Exception) {
            Log.e("ScreenAssistant", "Не удалось показать плавающее окно", e)
        }
    }

    private fun processImage(imageReader: ImageReader) {
        val image = imageReader.acquireLatestImage() ?: return
        val now = SystemClock.uptimeMillis()
        if (now - lastProcessTime < 1000) {
            image.close()
            return
        }
        lastProcessTime = now

        val frameWidth = image.width
        val frameHeight = image.height
        val inputImage = try {
            InputImage.fromMediaImage(image, 0)
        } catch (e: Exception) {
            image.close()
            Log.e("ScreenAssistant", "Не удалось подготовить кадр", e)
            return
        }

        recognizer.process(inputImage)
            .addOnSuccessListener { result ->
                val recognizedText = result.text
                val diagnostics = result.textBlocks
                    .flatMap { it.lines }
                    .take(8)
                    .joinToString("\n") { line ->
                        val box = line.boundingBox
                        if (box == null) {
                            line.text.take(55)
                        } else {
                            val x = box.left * 100 / frameWidth
                            val y = box.top * 100 / frameHeight
                            "x=${x}%, y=${y}% ${line.text.take(55)}"
                        }
                    }
                Log.d("ScreenAssistant", "Распознано: $recognizedText")
                refreshOverlay(recognizedText, "Кадр ${frameWidth}×${frameHeight}\n$diagnostics")
            }
            .addOnFailureListener { e ->
                Log.e("ScreenAssistant", "Ошибка распознавания", e)
                refreshOverlay("Ошибка распознавания текста")
            }
            .addOnCompleteListener {
                image.close()
            }
    }

    private fun refreshOverlay(recognizedText: String? = null, diagnostics: String? = null) {
        val preferences = getSharedPreferences(MainActivity.PREFERENCES_NAME, MODE_PRIVATE)
        val hand = Card.parseMany(preferences.getString(MainActivity.HAND_KEY, "").orEmpty())
        val attack = Card.parseMany(preferences.getString(MainActivity.ATTACK_KEY, "").orEmpty())
        val defense = Card.parseMany(preferences.getString(MainActivity.DEFENSE_KEY, "").orEmpty())
        val trump = when (preferences.getInt(MainActivity.TRUMP_KEY, 0)) {
            0 -> Suit.SPADES
            1 -> Suit.CLUBS
            2 -> Suit.DIAMONDS
            else -> Suit.HEARTS
        }
        val advice = Strategy.advise(hand, attack, defense, trump)
        val recognizedCards = Card.parseMany(recognizedText.orEmpty())
        val visibleText = recognizedText?.take(350)?.ifBlank { "Текст на экране не распознан." }

        val message = buildString {
            appendLine("AI Дурак")
            appendLine(advice.title)
            appendLine(advice.explanation)
            appendLine()
            if (recognizedText == null) {
                appendLine("Слежу за текстом на экране…")
            } else {
                appendLine("Карты, найденные в тексте: ${recognizedCards.joinToString().ifBlank { "не найдены" }}")
                appendLine("Распознанный текст: $visibleText")
                appendLine()
                appendLine("Положение строк:")
                appendLine(diagnostics ?: "координаты недоступны")
            }
            append("Нажми на окно, чтобы остановить анализ.")
        }
        mainHandler.post { overlayText?.text = message }
    }

    override fun onDestroy() {
        super.onDestroy()
        reader?.setOnImageAvailableListener(null, null)
        virtualDisplay?.release()
        reader?.close()
        projection?.stop()
        projection = null
        recognizer.close()
        overlayText?.let { view ->
            try {
                windowManager?.removeView(view)
            } catch (_: Exception) {
            }
        }
        overlayText = null
        windowManager = null
    }

    override fun onBind(intent: Intent?): IBinder? = null
}