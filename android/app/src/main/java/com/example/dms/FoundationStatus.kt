package com.example.dms

/** Describes the deliberately limited scope of the current Android milestone. */
data class FoundationStatus(
    val title: String,
    val milestone: String,
    val detail: String,
)

fun foundationStatus(): FoundationStatus = FoundationStatus(
    title = "Driver Monitoring System",
    milestone = "Android Milestone 8",
    detail = "Pixel-corrected eye geometry and rate-limited prototype alerts — no session logging yet.",
)
