package com.mas.satipmas.activator

/**
 * الخطط المتفق عليها لـ SATipMAS.
 *
 * - كل الخطط بالمشاهدة، مفيش خطة تحكم فقط.
 * - المدة والأيام جزء من الخطة نفسها، فالغلط فيها مش ممكن.
 * - السعر بالجنيه المصري.
 */
data class Plan(
    val id: Int,
    val name: String,
    val short: String,
    val days: Int,
    val viewing: Boolean,
    val price: Int
) {
    val durationLabel: String get() = if (days == 0) "دائم" else "$days يوم"
    val priceLabel: String get() = if (price == 0) "مجاناً" else "$price جنيه"
}

/** رقم خطة كود التمديد في License.kt — بيضيف أيامه على المتبقي. */
const val PLAN_EXTEND = 9

val PLANS: List<Plan> = listOf(
    Plan(1, "تجربة أسبوع مجاناً", "تجربة", 7, true, 0),
    Plan(2, "3 شهور", "3 شهور", 90, true, 10),
    Plan(3, "6 شهور", "6 شهور", 180, true, 20),
    Plan(4, "سنة", "سنة", 365, true, 30),
    Plan(5, "دائم", "دائم", 0, true, 40),
    Plan(PLAN_EXTEND, "تمديد أسبوع", "تمديد", 7, true, 0)
)

fun planById(id: Int): Plan = PLANS.firstOrNull { it.id == id } ?: PLANS.first()
