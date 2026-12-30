package com.mas.satlive.activator

data class Plan(
    val id: Int,
    val name: String,
    val short: String,
    val days: Int,
    val viewing: Boolean,
    val price: Int
)

/** نفس خطط الأداة القديمة. */
val PLANS: List<Plan> = listOf(
    Plan(1, "تجربة أسبوع", "تجربة", 7, true, 0),
    Plan(2, "٣ شهور", "٣ شهور", 90, false, 20),
    Plan(3, "٦ شهور", "٦ شهور", 180, false, 30),
    Plan(4, "سنة", "سنة", 365, true, 50),
    Plan(5, "دائم", "دائم", 0, true, 100),
    // كود تمديد: بيضيف أسبوع على المتبقي (تجربة أو اشتراك) وما بيلغيش الاشتراك الحالي
    Plan(9, "تمديد أسبوع", "تمديد", 7, true, 0)
)

fun planById(id: Int): Plan = PLANS.firstOrNull { it.id == id } ?: PLANS.first()
