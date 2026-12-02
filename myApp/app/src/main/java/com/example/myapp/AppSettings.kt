package com.example.myapp

import android.content.Context

// The crop guide choices. ratio is null for Off, which draws nothing.
enum class CropGuide(val label: String, val ratio: Float?) {
    OFF("Off", null),
    RATIO_16_9("16:9", 16f / 9f),
    RATIO_4_3("4:3", 4f / 3f),
    RATIO_1_1("1:1", 1f),
    RATIO_2_35("2.35:1", 2.35f);

    companion object {
        fun fromName(name: String?): CropGuide = entries.firstOrNull { it.name == name } ?: OFF
    }
}

// The frame rates the recording can use. fps is the value the camera and encoder are set to.
enum class FrameRate(val label: String, val fps: Int) {
    FPS_15("15 fps", 15),
    FPS_24("24 fps", 24),
    FPS_30("30 fps", 30);

    companion object {
        fun fromName(name: String?): FrameRate = entries.firstOrNull { it.name == name } ?: FPS_30
    }
}

// The composition overlay drawn on the live preview. Only one is shown at a time.
enum class CompositionGrid(val label: String) {
    RULE_OF_THIRDS("Rule of thirds"),
    GOLDEN_SPIRAL("Golden spiral"),
    GOLDEN_SPIRAL_FLIPPED("Golden spiral (flipped)"),
    GOLDEN_TRIANGLE("Golden triangle");

    companion object {
        fun fromName(name: String?): CompositionGrid =
            entries.firstOrNull { it.name == name } ?: RULE_OF_THIRDS
    }
}

// Saves app settings between launches using SharedPreferences.
object AppSettings {
    private const val PREFS = "camprobe_settings"
    private const val KEY_CROP = "crop_guide"
    private const val KEY_FRAME_RATE = "frame_rate"
    private const val KEY_COMPOSITION = "composition_grid"

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun cropGuide(context: Context): CropGuide =
        CropGuide.fromName(prefs(context).getString(KEY_CROP, null))

    fun setCropGuide(context: Context, guide: CropGuide) {
        prefs(context).edit().putString(KEY_CROP, guide.name).apply()
    }

    fun frameRate(context: Context): FrameRate =
        FrameRate.fromName(prefs(context).getString(KEY_FRAME_RATE, null))

    fun setFrameRate(context: Context, rate: FrameRate) {
        prefs(context).edit().putString(KEY_FRAME_RATE, rate.name).apply()
    }

    fun composition(context: Context): CompositionGrid =
        CompositionGrid.fromName(prefs(context).getString(KEY_COMPOSITION, null))

    fun setComposition(context: Context, grid: CompositionGrid) {
        prefs(context).edit().putString(KEY_COMPOSITION, grid.name).apply()
    }
}