package io.github.rickybrent.minimal_symlayer_keyboard

data class Emoji(
    val character: String,
    val category: String,
    val subCategory: String,
    val name: String,
    val tags: List<String>,
    /** Korean name and keywords from Unicode CLDR, spelled out as jamo for [HangulSearch]. */
    val koNameJamo: String = "",
    val koTagsJamo: List<String> = emptyList(),
)
