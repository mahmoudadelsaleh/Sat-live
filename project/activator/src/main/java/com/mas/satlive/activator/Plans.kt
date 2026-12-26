package com.mas.satlive.activator

data class Plan(
    val id: Int,
    val name: String,
    val days: Int,
    val viewing: Boolean,
    val price: Int
)

/** نفس خطط الأداة القديمة. */
val PLANS: List<Plan> = listOf(
    Plan(1, "تجربة يومين", 2, true, 0),
    Plan(2, "٣ شهور", 90, false, 20),
    Plan(3, "٦ شهور", 180, false, 30),
    Plan(4, "سنة", 365, true, 50),
    Plan(5, "دائم", 0, true, 100)
)

fun planById(id: Int): Plan = PLANS.firstOrNull { it.id == id } ?: PLANS.first()
