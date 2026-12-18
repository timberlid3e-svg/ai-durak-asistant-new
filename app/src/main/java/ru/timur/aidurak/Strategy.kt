package ru.timur.aidurak

data class Advice(val title: String, val explanation: String, val cards: List<Card>)

object Strategy {
    fun advise(hand: List<Card>, tableAttack: List<Card>, tableDefense: List<Card>, trump: Suit): Advice {
        if (hand.isEmpty()) return Advice("Добавь свои карты", "Укажи карты на руке в формате 6♠ 10♥ Д♦.", emptyList())

        val uncovered = tableAttack.filterIndexed { i, _ -> i >= tableDefense.size }
        if (uncovered.isNotEmpty()) {
            val target = uncovered.first()
            val possible = hand.filter { it.beats(target, trump) }
                .sortedWith(compareBy<Card> { if (it.suit == trump) 1 else 0 }.thenBy { it.rank })
            if (possible.isEmpty()) {
                return Advice("Лучше взять", "В руке нет карты, которая бьёт ${target}. Не трать карты впустую.", emptyList())
            }
            val chosen = possible.first()
            return Advice("Отбей ${target} картой $chosen",
                if (chosen.suit == trump) "Это козырь. По возможности сохрани его, если есть другой вариант." else "Самая дешёвая подходящая карта по текущей оценке.", listOf(chosen))
        }

        val tableRanks = (tableAttack + tableDefense).map { it.rank }.toSet()
        val matching = hand.filter { it.rank in tableRanks }
        if (matching.isNotEmpty()) {
            val chosen = matching.minWith(compareBy<Card> { if (it.suit == trump) 1 else 0 }.thenBy { it.rank })
            return Advice("Подкинь $chosen", "Карта совпадает по достоинству с картой на столе. Не подкидывай лишнее, если это рискованно.", listOf(chosen))
        }

        val nonTrump = hand.filter { it.suit != trump }
        val low = nonTrump.minWithOrNull(compareBy<Card> { it.rank })
        if (low != null) return Advice("Ходи $low", "Начни с младшей некозырной карты, сохраняя козыри.", listOf(low))
        val chosen = hand.minBy { it.rank }
        return Advice("Ходи $chosen", "В руке остались козыри. Выбран младший по достоинству.", listOf(chosen))
    }
}
