package ru.timur.aidurak

enum class Suit(val symbol: String, val label: String) {
    SPADES("♠", "пики"), CLUBS("♣", "трефы"), DIAMONDS("♦", "бубны"), HEARTS("♥", "червы");

    companion object {
        fun fromToken(token: String): Suit? = when (token.lowercase()) {
            "♠", "s", "spades", "пики" -> SPADES
            "♣", "c", "clubs", "трефы" -> CLUBS
            "♦", "d", "diamonds", "бубны" -> DIAMONDS
            "♥", "h", "hearts", "червы" -> HEARTS
            else -> null
        }
    }
}

data class Card(val rank: Int, val suit: Suit) {
    fun beats(other: Card, trump: Suit): Boolean =
        (suit == other.suit && rank > other.rank) || (suit == trump && other.suit != trump)

    override fun toString(): String = "${rankLabel(rank)}${suit.symbol}"

    companion object {
    // Возвращаем Sequence для ленивости, но можно поменять на List, если нужно
    fun parseMany(raw: String): Sequence<Card> {
        val normalized = raw.uppercase()
            .replace("ВАЛЕТ", "В").replace("ДАМА", "Д")
            .replace("КОРОЛЬ", "К").replace("ТУЗ", "Т")
        
        // Исправленный regex: ищем ранг и символ масти
        val regex = Regex("(10|[6-9]|B|Д|К|Т)\\s*([♠♣♦♥])")
        
        return regex.findAll(normalized).mapNotNull { m ->
            val rank = when (m.groupValues) {
                "10" -> 10; "В" -> 11; "Д" -> 12; "К" -> 13; "Т" -> 14
                else -> m.groupValues.toIntOrNull() ?: return@mapNotNull null
            }
            // fromToken ожидает строковое представление масти. 
            // Если в regex мы поймали символ (♠), нужно его мапить на токен для fromToken,
            // либо изменить fromToken, чтобы он принимал символы.
            // Самый простой путь: передаем символ напрямую, если fromToken его поймет,
            // или делаем маппинг здесь.
            
            val symbol = m.groupValues
            val suitToken = when (symbol) {
                "♠" -> "s"
                "♣" -> "c"
                "♦" -> "d"
                "♥" -> "h"
                else -> null
            } ?: return@mapNotNull null
            
            Suit.fromToken(suitToken)?.let { suit ->
                Card(rank, suit)
            }
        }.distinct()
    }
}
