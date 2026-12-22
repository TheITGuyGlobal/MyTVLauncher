package com.biskyt.mytvlauncher.core.watchnext

/**
 * How Continue watching shows its landscape cards (the owner, 2026-12-22: at full size, one takes the space of nearly
 * three posters). All but [FULL] are as wide as two posters, and as high as before, so the row stays even. Saved by
 * [key], so never change one.
 */
enum class WideCards(val key: String) {
    /** The card has the picture's 16:9 shape. */
    FULL("full"),

    /** The picture fills the card, and its sides are cut off. */
    CROP("crop"),

    /** The whole picture, with a blurred copy of it above and below, which its edges fade into. */
    BLUR("blur"),

    /** The whole picture, made narrower to fit. */
    SQUASH("squash");

    companion object {
        fun fromKey(key: String?): WideCards = entries.firstOrNull { it.key == key } ?: FULL
    }
}
