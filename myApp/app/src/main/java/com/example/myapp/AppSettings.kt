package com.example.myapp

import android.content.Context

// The crop guide choices. ratio is null for Off, which draws nothing.
enum class CropGuide(val label: String, val ratio: Float?) {
    OFF("Off", null),
    RATIO_16_9("16:9", 16f / 9f),
    RATIO_4_3("4:3", 4f / 3f),
    RATIO_2_35("2.35:1", 2.35f);

    companion object {
        fun fromName(name: String?): CropGuide = entries.firstOrNull { it.name == name } ?: OFF
    }
}

// Saves app settings between launches using SharedPreferences.
object AppSettings {
    private const val PREFS = "camprobe_settings"
    private const val KEY_CROP = "crop_guide"

    fun cropGuide(context: Context): CropGuide {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return CropGuide.fromName(prefs.getString(KEY_CROP, null))
    }

    fun setCropGuide(context: Context, guide: CropGuide) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_CROP, guide.name)
            .apply()
    }
}