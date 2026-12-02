package app.kilo.ui.components

import androidx.compose.ui.graphics.vector.ImageVector
import app.kilo.data.Meal
import app.kilo.ui.theme.KiloIcons

/** 早餐 sunrise, 午餐 sun, 晚餐 moon, 加餐 cookie. */
val Meal.icon: ImageVector
    get() = when (this) {
        Meal.BREAKFAST -> KiloIcons.Sunrise
        Meal.LUNCH -> KiloIcons.Sun
        Meal.DINNER -> KiloIcons.Moon
        Meal.SNACK -> KiloIcons.Cookie
    }
