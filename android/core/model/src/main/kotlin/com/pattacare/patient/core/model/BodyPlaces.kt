package com.pattacare.patient.core.model

/** The places this app has a picture for. A question with any other places cannot be shown. */
object BodyPlaces {
    val BELLY =
        listOf(
            "belly_upper_right",
            "belly_upper_middle",
            "belly_upper_left",
            "belly_lower_right",
            "belly_navel",
            "belly_lower_left",
        )
    val FRONT_AND_SIDES =
        listOf(
            "head",
            "chest",
            "shoulder_right",
            "shoulder_left",
            "arm_right",
            "arm_left",
            "leg_right",
            "leg_left",
        )
    val BACK = listOf("back_upper", "back_lower")

    val ALL = BELLY + FRONT_AND_SIDES + BACK
}
