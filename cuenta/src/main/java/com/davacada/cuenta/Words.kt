package com.davacada.cuenta

/**
 * The things kids count, with their words.
 * Slovenian nouns change with the number: 1 jabolko · 2 jabolki · 3–4 jabolka · 5+ jabolk
 * (decided by the last two digits: 101 jabolko, 102 jabolki, 111 jabolk …).
 */
class Thing(val emoji: String, val sl: List<String>, val en: Pair<String, String>)

object Words {
    var slovene = true

    val THINGS = listOf(
        Thing("🍎", listOf("jabolko", "jabolki", "jabolka", "jabolk"), "apple" to "apples"),
        Thing("🍌", listOf("banana", "banani", "banane", "banan"), "banana" to "bananas"),
        Thing("🍓", listOf("jagoda", "jagodi", "jagode", "jagod"), "strawberry" to "strawberries"),
        Thing("🍊", listOf("pomaranča", "pomaranči", "pomaranče", "pomaranč"), "orange" to "oranges"),
        Thing("🍐", listOf("hruška", "hruški", "hruške", "hrušk"), "pear" to "pears"),
        Thing("🍒", listOf("češnja", "češnji", "češnje", "češenj"), "cherry" to "cherries"),
        Thing("🍋", listOf("limona", "limoni", "limone", "limon"), "lemon" to "lemons"),
        Thing("🍉", listOf("lubenica", "lubenici", "lubenice", "lubenic"), "watermelon" to "watermelons"),
        Thing("⚽", listOf("žoga", "žogi", "žoge", "žog"), "ball" to "balls"),
        Thing("⭐", listOf("zvezda", "zvezdi", "zvezde", "zvezd"), "star" to "stars"),
        Thing("🚗", listOf("avto", "avta", "avti", "avtov"), "car" to "cars"),
        Thing("🐟", listOf("ribica", "ribici", "ribice", "ribic"), "fish" to "fish"),
        Thing("🍪", listOf("piškot", "piškota", "piškoti", "piškotov"), "cookie" to "cookies"),
        Thing("🎈", listOf("balon", "balona", "baloni", "balonov"), "balloon" to "balloons"),
        Thing("🦆", listOf("raca", "raci", "race", "rac"), "duck" to "ducks"),
    )

    /** Which Slovenian form a number takes: 0 → 1, 1 → 2, 2 → 3–4, 3 → 5 and up (and 0). */
    fun slForm(n: Int): Int {
        val h = n % 100
        return when { n == 0 -> 3; h == 1 -> 0; h == 2 -> 1; h == 3 || h == 4 -> 2; else -> 3 }
    }

    fun count(n: Int, t: Thing): String =
        if (slovene) "$n ${t.sl[slForm(n)]}" else "$n ${if (n == 1) t.en.first else t.en.second}"

    // containers and place values, in both languages
    private val basket = listOf("košarica", "košarici", "košarice", "košaric") to ("basket" to "baskets")
    private val plateAcc = listOf("krožnik", "krožnika", "krožnike", "krožnikov") to ("plate" to "plates")
    private val hundred = listOf("stotica", "stotici", "stotice", "stotic") to ("hundred" to "hundreds")
    private val ten = listOf("desetica", "desetici", "desetice", "desetic") to ("ten" to "tens")
    private val one = listOf("enica", "enici", "enice", "enic") to ("one" to "ones")

    private fun word(n: Int, w: Pair<List<String>, Pair<String, String>>) =
        if (slovene) "$n ${w.first[slForm(n)]}" else "$n ${if (n == 1) w.second.first else w.second.second}"

    fun baskets(n: Int) = word(n, basket)
    fun plates(n: Int) = word(n, plateNom)
    private val plateNom = listOf("krožnik", "krožnika", "krožniki", "krožnikov") to ("plate" to "plates")

    // ---------------------------------------------------------------- sentences

    /** 7 > 5: which is bigger, by how much, and how to remember the sign. */
    fun compare(a: Int, b: Int) = when {
        a > b -> s("$a je več kot $b – v prvi skupini jih je ${a - b} več. ", "$a is greater than $b – the first group has ${a - b} more. ") + mouth
        a < b -> s("$a je manj kot $b – v drugi skupini jih je ${b - a} več. ", "$a is less than $b – the second group has ${b - a} more. ") + mouth
        else -> s("$a je enako $b – obe skupini sta enako veliki.", "$a equals $b – both groups are the same size.")
    }
    private val mouth get() = s("Odprti kljun je vedno obrnjen proti večjemu številu.", "The open mouth always faces the bigger number.")

    fun add(a: Int, b: Int, t: Thing) = if (slovene) "${count(a, t)} in ${count(b, t)} je skupaj ${count(a + b, t)}."
        else "${count(a, t)} and ${count(b, t)} make ${count(a + b, t)}."

    fun sub(a: Int, b: Int, t: Thing) = if (slovene) "Imamo: ${count(a, t)}. Pojemo: ${count(b, t)}. Ostane: ${count(a - b, t)}."
        else "We have ${count(a, t)}. We eat ${count(b, t)}. ${count(a - b, t).replaceFirstChar { it.uppercase() }} left."

    fun mul(a: Int, b: Int, t: Thing) = if (slovene) "${word(a, basket).replaceFirstChar { it.uppercase() }} po ${count(b, t)} je skupaj ${count(a * b, t)}."
        else "${word(a, basket).replaceFirstChar { it.uppercase() }} of ${count(b, t)} make ${count(a * b, t)}."

    fun div(a: Int, b: Int, t: Thing): String {
        val q = a / b; val r = a % b
        return if (slovene) "Imamo: ${count(a, t)}. Razdelimo na ${word(b, plateAcc)}. Na vsakem krožniku: ${count(q, t)}." +
                (if (r > 0) " Ostane: ${count(r, t)}." else " Nič ne ostane.")
            else "We share ${count(a, t)} on ${word(b, plateAcc)}. Each plate gets ${count(q, t)}." +
                (if (r > 0) " ${count(r, t).replaceFirstChar { it.uppercase() }} left over." else " Nothing is left over.")
    }

    /** 234 → "2 stotici, 3 desetice in 4 enice" */
    fun places(n: Int): String {
        val h = n / 100; val te = (n / 10) % 10; val o = n % 10
        val parts = listOfNotNull(if (h > 0) word(h, hundred) else null, if (te > 0) word(te, ten) else null, if (o > 0 || n == 0) word(o, one) else null)
        val and = if (slovene) " in " else " and "
        return if (parts.size <= 1) parts.joinToString("") else parts.dropLast(1).joinToString(", ") + and + parts.last()
    }

    // ---------------------------------------------------------------- screen words

    fun s(sl: String, en: String) = if (slovene) sl else en
    val notEnough get() = s("Ni dovolj! Ne moremo pojesti več, kot imamo.", "Not enough! We can't eat more than we have.")
    val noPlates get() = s("Na 0 krožnikov ne moremo deliti.", "We can't share on 0 plates.")
    val tooMany get() = s("Toliko jih ne gre na zaslon – tukaj je samo število.", "Too many to draw – here's just the number.")
    val typeSum get() = s("Vtipkaj račun, npr. 3 + 2", "Type a sum, like 3 + 2")
    val left get() = s("ostane", "left")
    val each get() = s("vsak", "each")

    // ---------------------------------------------------------------- quiz
    val quiz get() = s("Kviz", "Quiz")
    val calc get() = s("Račun", "Calc")
    val check get() = s("Preveri ✓", "Check ✓")
    val next get() = s("Naprej ▶", "Next ▶")
    val findNumber get() = s("Katero število manjka?", "Which number is missing?")
    val findSign get() = s("Kateri znak manjka: <, > ali =?", "Which sign is missing: <, > or =?")
    val tryAgain get() = s("Ni čisto prav – poskusi še enkrat!", "Not quite – try again!")
    val bravo get() = if (slovene) listOf("Bravo!", "Odlično!", "Super!", "Tako je!", "Mojster!").random()
        else listOf("Well done!", "Great!", "Super!", "That's right!", "Brilliant!").random()
    fun upTo(n: Int) = s("do $n", "to $n")

    /** A nudge towards the missing part. */
    fun hint(a: Int, b: Int, op: Char, hide: Int): String {
        val r = when (op) { '+' -> a + b; '−' -> a - b; '×' -> a * b; '÷' -> a / b; else -> 0 }
        val h = s("Namig: ", "Hint: ")
        return h + when {
            op == 'c' -> s("preštej obe skupini. Odprti kljun je obrnjen proti večjemu.", "count both groups. The open mouth faces the bigger one.")
            hide == 3 -> s("preštej na sliki.", "count them in the picture.")
            op == '+' -> if (hide == 1) "$r − $b = ?" else "$r − $a = ?"
            op == '−' -> if (hide == 1) "$r + $b = ?" else "$a − $r = ?"
            op == '×' -> if (hide == 1) "$r ÷ $b = ?" else "$r ÷ $a = ?"
            op == '÷' -> if (hide == 1) "$r × $b = ?" else "$a ÷ $r = ?"
            else -> ""
        }
    }
}
