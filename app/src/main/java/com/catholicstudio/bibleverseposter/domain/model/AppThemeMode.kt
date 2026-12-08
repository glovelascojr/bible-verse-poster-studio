package com.catholicstudio.bibleverseposter.domain.model

enum class AppThemeMode {
    SYSTEM,
    LIGHT,
    DARK;

    companion object {
        fun fromStoredValue(value: String?): AppThemeMode {
            return entries.firstOrNull { it.name == value } ?: SYSTEM
        }
    }
}
