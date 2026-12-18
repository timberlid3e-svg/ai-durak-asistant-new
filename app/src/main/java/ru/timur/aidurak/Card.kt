package ru.timur.aidurak

enum class Suit(val symbol: String, val label: String) {
    SPADES("♠", "пики"), CLUBS("♣", "трефы"), DIAMONDS("♦", "бубны"), HEARTS("♥", "черви");

    companion object {
        fun fromToken(token: String): Suit? = when (token.lowercase()) {
            "♠", "s", "spades", "пики" -> SPADES
            "♣", "c", "clubs", "трефы" -> CLUBS
            "♦", "d", "diamonds", "бубны" -> DIAMONDS
            "♥", "h", "hearts", "черви" -> HEARTS
            else -> null
        }
    }
}

data class Card(val rank: Int, val suit: Suit) {

    fun beats(other: Card, trump: Suit): Boolean =
        (suit == other.suit && rank > other.rank) || (suit == trump && other.suit != trump)

    override fun toString(): String = "${rankLabel(rank)}${suit.symbol}"

    companion object {

        fun rankLabel(rank: Int) = when (rank) {
            11 -> "В"; 12 -> "Д"; 13 -> "К"; 14 -> "Т"; else -> rank.toString()
        }

        fun parseMany(raw: String): List<Card> {
            val normalized = raw.uppercase()
                .replace("ВАЛЕТ", "В")
                .replace("ДАМА", "Д")
                .replace("КОРОЛЬ", "К")
                .replace("ТУЗ", "Т")
                .replace("JACK", "J")
                .replace("ВАЛЕТ", "В")
                .replace("QUEEN", "Q")
                .replace("KING", "K")
                .replace("ACE", "A")

            val regex = Regex("(10|[6-9JQKAVДКТ])\\s*([♠♣♦♥SCDH])")

            return regex.findAll(normalized)
                .mapNotNull { m ->
                    val rank = when (m.groupValues[1]) {
                        "10" -> 10; "J", "В" -> 11; "Q", "Д" -> 12; "K", "К" -> 13; "A", "Т" -> 14
                        else -> m.groupValues[1].toIntOrNull() ?: return@mapNotNull null
                    }
                    val suit = Suit.fromToken(m.groupValues[2]) ?: return@mapNotNull null
                    Card(rank, suit)
                }
                .distinct()
                .toList()
        }
    }
}
