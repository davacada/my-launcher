package com.davacada.forma

import org.json.JSONObject

/** A food, per 100 g, with an optional usual portion (e.g. 1 egg = 55 g). */
class Food(val name: String, val kcal: Float, val p: Float, val c: Float, val f: Float, val serveG: Float = 0f, val serveName: String = "") {
    fun toJson() = JSONObject().put("n", name).put("k", kcal.toDouble()).put("p", p.toDouble()).put("c", c.toDouble()).put("f", f.toDouble())
        .put("sg", serveG.toDouble()).put("sn", serveName)
    fun entry(grams: Float, meal: Int) = FoodEntry(name, grams, kcal * grams / 100f, p * grams / 100f, c * grams / 100f, f * grams / 100f, meal)
    companion object {
        fun from(j: JSONObject) = Food(j.optString("n"), j.optDouble("k").toFloat(), j.optDouble("p").toFloat(), j.optDouble("c").toFloat(),
            j.optDouble("f").toFloat(), j.optDouble("sg", 0.0).toFloat(), j.optString("sn", ""))
    }
}

/** Typical values per 100 g (cooked where it says so). Close enough for tracking; add your own for packaged foods. */
object Foods {
    private const val RAW = """
Egg|143|12.6|0.7|9.5|55|1 egg
Egg white|52|10.9|0.7|0.2|33|1 white
Scrambled eggs|149|10|1.6|11|120|2 eggs
Chicken breast, cooked|165|31|0|3.6|150|1 breast
Chicken thigh, cooked|209|26|0|10.9|100|1 thigh
Turkey breast, cooked|135|30|0|1|150|portion
Turkey ham slices|105|18|2|3|20|1 slice
Beef steak, cooked|250|26|0|15|180|steak
Minced beef 10%, cooked|217|26|0|12|125|portion
Pork loin, cooked|196|29|0|8|150|portion
Pork schnitzel, breaded|260|20|14|14|150|schnitzel
Kranjska klobasa|300|14|1|27|180|1 sausage
Hot dog sausage|290|11|2|26|50|1 sausage
Prosciutto (pršut)|250|26|0|16|15|1 slice
Salami|400|22|1|34|10|1 slice
Bacon, cooked|540|37|1.4|42|10|1 rasher
Salmon, cooked|206|22|0|13|150|fillet
Tuna, canned in water|116|26|0|1|120|1 can
Tuna, canned in oil|198|29|0|8|120|1 can
White fish, cooked|105|23|0|1|150|fillet
Shrimp, cooked|99|24|0.2|0.3|100|portion
Sardines in oil|208|25|0|11|90|1 can
Tofu|144|15|3|9|100|portion
Lentils, cooked|116|9|20|0.4|150|portion
Chickpeas, cooked|164|9|27|2.6|150|portion
Beans, cooked|127|8.7|22.8|0.5|150|portion
Hummus|166|8|14|10|30|2 tbsp
Milk 3.5%|64|3.3|4.8|3.5|250|1 glass
Milk 1.5%|46|3.4|4.8|1.5|250|1 glass
Oat milk|46|1|6.5|1.5|250|1 glass
Greek yogurt 0%|59|10|3.6|0.4|170|1 pot
Greek yogurt 10%|133|6|4|10|170|1 pot
Plain yogurt|61|3.5|4.7|3.3|180|1 pot
Skyr|63|11|4|0.2|150|1 pot
Cottage cheese|98|11|3.4|4.3|100|portion
Quark (skuta)|72|12.6|4|0.3|100|portion
Kefir|55|3.4|4|3|250|1 glass
Mozzarella|280|22|2|20|30|slice
Cheese (Gouda, Edam)|356|25|2|27|25|1 slice
Parmesan|431|38|4|29|10|1 tbsp grated
Feta|264|14|4|21|30|portion
Butter|717|0.9|0.1|81|10|1 tsp
Olive oil|884|0|0|100|10|1 tbsp
Sunflower oil|884|0|0|100|10|1 tbsp
Mayonnaise|680|1|1|75|15|1 tbsp
Ketchup|112|1.3|26|0.2|15|1 tbsp
Pesto|450|5|6|45|15|1 tbsp
Peanut butter|588|25|20|50|15|1 tbsp
Almonds|579|21|22|50|30|handful
Walnuts|654|15|14|65|30|handful
Hazelnuts|628|15|17|61|30|handful
Cashews|553|18|30|44|30|handful
Pumpkin seeds|559|30|11|49|20|1 tbsp
Pumpkin seed oil (bučno olje)|884|0|0|100|10|1 tbsp
Chia seeds|486|17|42|31|15|1 tbsp
White bread|265|9|49|3.2|35|1 slice
Wholegrain bread|247|13|41|3.4|40|1 slice
Rye bread|259|8.5|48|3.3|40|1 slice
Bread roll (žemlja)|275|9|55|1.5|60|1 roll
Croissant|406|8|46|21|60|1 croissant
Toast bread|270|8|50|4|25|1 slice
Wrap / tortilla|310|8|52|7|60|1 wrap
Oats|379|13|67|6.5|50|portion
Muesli|360|9|66|6|50|portion
Granola|471|10|64|20|50|portion
Cornflakes|357|7|84|0.4|30|portion
Rice, cooked|130|2.7|28|0.3|180|portion
Brown rice, cooked|123|2.7|26|1|180|portion
Pasta, cooked|158|5.8|31|0.9|200|portion
Wholegrain pasta, cooked|149|6|30|1.7|200|portion
Potatoes, boiled|87|1.9|20|0.1|200|portion
Sweet potato, baked|90|2|21|0.2|200|portion
French fries|312|3.4|41|15|150|portion
Mashed potatoes|106|2|16|4|200|portion
Buckwheat (ajda), cooked|92|3.4|20|0.6|180|portion
Ajdovi žganci|130|3.5|26|1.5|200|portion
Polenta, cooked|85|2|18|0.5|200|portion
Couscous, cooked|112|3.8|23|0.2|180|portion
Quinoa, cooked|120|4.4|21|1.9|180|portion
Gnocchi|133|3.5|30|0.3|200|portion
Pizza, margherita|266|11|33|10|300|half pizza
Pizza slice|266|11|33|10|110|1 slice
Burek, cheese|300|9|28|17|250|1 piece
Burek, meat|320|11|27|19|250|1 piece
Hamburger|295|17|24|14|220|1 burger
Kebab in pita|215|12|20|10|350|1 kebab
Lasagne|135|8|12|6|350|portion
Spaghetti bolognese|130|7|16|4|400|plate
Risotto|145|4|22|4|300|plate
Goulash (golaž)|110|9|5|6|300|plate
Jota|85|4|9|3.5|350|bowl
Chicken soup|40|3|3|1.5|300|bowl
Minestrone|45|2|7|1|300|bowl
Sushi roll|150|5|29|1|30|1 piece
Caesar salad|190|8|7|15|250|bowl
Mixed salad, no dressing|20|1.2|3|0.2|150|bowl
Salad dressing|300|1|8|29|20|1 tbsp
Potica|360|7|48|16|70|1 slice
Štrudelj (apple strudel)|274|3|38|12|120|1 piece
Cake slice|380|5|50|18|100|1 slice
Pancake (palačinka)|227|6|28|10|70|1 pancake
Waffle|291|8|33|14|75|1 waffle
Donut|452|5|51|25|60|1 donut
Chocolate, milk|535|7.7|59|30|25|row
Chocolate, dark 70%|598|7.8|46|43|25|row
Biscuits|480|6|68|20|10|1 biscuit
Ice cream|207|3.5|24|11|70|1 scoop
Chips (crisps)|536|7|53|35|30|handful
Popcorn|387|13|78|4.5|30|bowl
Protein bar|360|30|35|12|60|1 bar
Whey protein|380|78|6|5|30|1 scoop
Honey|304|0.3|82|0|10|1 tsp
Jam|250|0.4|60|0.1|15|1 tbsp
Nutella|539|6|57|31|15|1 tbsp
Sugar|400|0|100|0|5|1 tsp
Apple|52|0.3|14|0.2|180|1 apple
Banana|89|1.1|23|0.3|120|1 banana
Orange|47|0.9|12|0.1|150|1 orange
Mandarin|53|0.8|13|0.3|80|1 mandarin
Pear|57|0.4|15|0.1|180|1 pear
Grapes|69|0.7|18|0.2|100|bunch
Strawberries|32|0.7|7.7|0.3|150|bowl
Blueberries|57|0.7|14|0.3|100|bowl
Raspberries|52|1.2|12|0.7|100|bowl
Kiwi|61|1.1|15|0.5|75|1 kiwi
Pineapple|50|0.5|13|0.1|150|portion
Watermelon|30|0.6|8|0.2|300|slice
Peach|39|0.9|10|0.3|150|1 peach
Plums|46|0.7|11|0.3|60|1 plum
Dates|282|2.5|75|0.4|8|1 date
Raisins|299|3|79|0.5|30|handful
Avocado|160|2|9|15|100|half
Tomato|18|0.9|3.9|0.2|120|1 tomato
Cucumber|15|0.7|3.6|0.1|150|half
Carrot|41|0.9|10|0.2|80|1 carrot
Bell pepper|26|1|6|0.3|150|1 pepper
Broccoli|34|2.8|7|0.4|150|portion
Cauliflower|25|1.9|5|0.3|150|portion
Spinach|23|2.9|3.6|0.4|100|portion
Green beans|31|1.8|7|0.2|150|portion
Courgette|17|1.2|3.1|0.3|150|portion
Mushrooms|22|3.1|3.3|0.3|100|portion
Onion|40|1.1|9|0.1|80|1 onion
Sauerkraut (kislo zelje)|19|0.9|4.3|0.1|150|portion
Pickled turnip (kisla repa)|20|0.8|4|0.1|150|portion
Corn, sweet|86|3.3|19|1.4|100|portion
Peas|81|5.4|14|0.4|100|portion
Lettuce|15|1.4|2.9|0.2|50|portion
Orange juice|45|0.7|10|0.2|250|1 glass
Apple juice|46|0.1|11|0.1|250|1 glass
Cola|42|0|10.6|0|330|1 can
Cola zero|0.3|0|0|0|330|1 can
Beer|43|0.5|3.6|0|500|1 pint
Wine, red|85|0.1|2.6|0|150|1 glass
Wine, white|82|0.1|2.6|0|150|1 glass
Spritzer (špricer)|42|0|1.3|0|250|1 glass
Spirits (schnapps)|230|0|0|0|30|1 shot
Coffee, black|2|0.3|0|0|150|1 cup
Cappuccino|42|2.2|3.6|2|180|1 cup
Latte|54|2.9|4.6|2.6|250|1 glass
Tea|1|0|0.2|0|250|1 cup
Energy drink|45|0|11|0|250|1 can
Smoothie|55|0.8|13|0.3|300|1 glass
Sports drink|26|0|6.4|0|500|1 bottle
"""

    val all: List<Food> by lazy {
        RAW.trim().lines().mapNotNull { l ->
            val p = l.split('|')
            if (p.size < 5) null
            else Food(p[0], p[1].toFloat(), p[2].toFloat(), p[3].toFloat(), p[4].toFloat(), p.getOrNull(5)?.toFloatOrNull() ?: 0f, p.getOrNull(6) ?: "")
        }
    }
}
