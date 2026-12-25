package com.dovy.carlauncher.ui

/** Tiles that can fill the four slots on the home screen (Settings → Home screen). */
enum class HomeTile(val label: String, val weight: Float) {
    SPEED("Speed", 1f),
    HEADING("Heading & elevation", 1.15f),
    SPEED_HEADING("Speed + heading", 0.9f),
    MUSIC("Now playing", 1.45f),
    TIRES("Tires", 1f),
    ENGINE("Engine (Torque)", 1.3f),
    WEATHER("Weather", 1.3f),
    ;

    companion object {
        fun of(name: String) = values().firstOrNull { it.name == name } ?: SPEED
    }
}
