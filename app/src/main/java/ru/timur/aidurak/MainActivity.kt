package ru.timur.aidurak

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.widget.*

class MainActivity : Activity() {
    private val captureRequest = 7001
    private lateinit var handInput: EditText
    private lateinit var attackInput: EditText
    private lateinit var defenseInput: EditText
    private lateinit var trumpSpinner: Spinner
    private lateinit var result: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildUi()
    }

    private fun buildUi() {
        val scroll = ScrollView(this)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 28, 24, 24)
            setBackgroundColor(0xFF101820.toInt())
        }
        scroll.addView(root)
        fun label(text: String) = TextView(this).apply {
            this.text = text; textSize = 15f; setTextColor(0xFFEAF2F8.toInt())
            setPadding(0, 12, 0, 6)
        }
        fun edit(hint: String): EditText = EditText(this).apply {
            this.hint = hint; setSingleLine(false); textSize = 16f
            setTextColor(0xFFFFFFFF.toInt()); setHintTextColor(0xFF9AA7B2.toInt())
            setBackgroundColor(0xFF263746.toInt()); setPadding(12, 8, 12, 8)
        }
        root.addView(TextView(this).apply {
            text = "AI ДУРАК"; textSize = 27f; gravity = Gravity.CENTER
            setTextColor(0xFFFFFFFF.toInt())
        })
        root.addView(label("Карты на твоей руке"))
        handInput = edit("Например: 6♠ 9♥ В♦ Т♣")
        root.addView(handInput)
        root.addView(label("Карты атаки на столе (если есть)"))
        attackInput = edit("Например: 8♠ К♥")
        root.addView(attackInput)
        root.addView(label("Карты, которыми уже отбились"))
        defenseInput = edit("Например: 10♠")
        root.addView(defenseInput)
        root.addView(label("Козырь"))
        trumpSpinner = Spinner(this)
        trumpSpinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item,
            listOf("Пики ♠", "Трефы ♣", "Бубны ♦", "Червы ♥"))
        root.addView(trumpSpinner)
        val analyze = Button(this).apply {
            text = "ПОДСКАЗАТЬ ХОД"
            setOnClickListener { showAdvice() }
        }
        root.addView(analyze)
        result = TextView(this).apply {
            text = "Введи карты — подскажу наиболее разумный ход."
            textSize = 17f; setTextColor(0xFFFFFFFF.toInt()); setPadding(0, 20, 0, 20)
        }
        root.addView(result)
        root.addView(label("Режим поверх игры"))
        root.addView(Button(this).apply {
            text = "Разрешить отображение поверх других приложений"
            setOnClickListener {
                if (!Settings.canDrawOverlays(this@MainActivity)) {
                    startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:$packageName")))
                } else Toast.makeText(this@MainActivity, "Разрешение уже выдано", Toast.LENGTH_SHORT).show()
            }
        })
        root.addView(Button(this).apply {
            text = "Запустить анализ экрана"
            setOnClickListener { requestCapture() }
        })
        root.addView(Button(this).apply {
            text = "Остановить плавающее окно"
            setOnClickListener { stopService(Intent(this@MainActivity, ScreenAssistantService::class.java)) }
        })
        root.addView(label("Подсказка: формат карт — 6, 7, 8, 9, В, Д, К, Т и масть ♠ ♣ ♦ ♥."))
        setContentView(scroll)
    }

    private fun selectedTrump(): Suit = when (trumpSpinner.selectedItemPosition) {
        0 -> Suit.SPADES; 1 -> Suit.CLUBS; 2 -> Suit.DIAMONDS; else -> Suit.HEARTS
    }

    private fun saveGameState() {
        getSharedPreferences(PREFERENCES_NAME, MODE_PRIVATE).edit()
            .putString(HAND_KEY, handInput.text.toString())
            .putString(ATTACK_KEY, attackInput.text.toString())
            .putString(DEFENSE_KEY, defenseInput.text.toString())
            .putInt(TRUMP_KEY, trumpSpinner.selectedItemPosition)
            .apply()
    }

    private fun showAdvice() {
        saveGameState()
        val hand = Card.parseMany(handInput.text.toString())
        val attack = Card.parseMany(attackInput.text.toString())
        val defense = Card.parseMany(defenseInput.text.toString())
        val advice = Strategy.advise(hand, attack, defense, selectedTrump())
        result.text = "\${advice.title}\n\n\${advice.explanation}\n\nРаспознано в руке: \${hand.joinToString().ifBlank { "нет карт" }}"
    }

    private fun requestCapture() {
        saveGameState()
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "Сначала разреши отображение поверх приложений", Toast.LENGTH_LONG).show()
            return
        }
        val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        startActivityForResult(manager.createScreenCaptureIntent(), captureRequest)
    }

    @Deprecated("Deprecated in Android API")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == captureRequest && resultCode == RESULT_OK && data != null) {
            saveGameState()
            val service = Intent(this, ScreenAssistantService::class.java).apply {
                putExtra("resultCode", resultCode); putExtra("data", data)
            }
            startForegroundService(service)
            Toast.makeText(this, "Захват экрана запущен. Переключись в игру.", Toast.LENGTH_LONG).show()
        }
    }

    companion object {
        const val PREFERENCES_NAME = "durak_game_state"
        const val HAND_KEY = "hand"
        const val ATTACK_KEY = "attack"
        const val DEFENSE_KEY = "defense"
        const val TRUMP_KEY = "trump"
    }
}