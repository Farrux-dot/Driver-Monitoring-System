package com.example.dms

/** Describes the deliberately limited scope of Android Milestone 1. */
data class FoundationStatus(
    val title: String,
    val milestone: String,
    val detail: String,
)

fun foundationStatus(): FoundationStatus = FoundationStatus(
    title = "Driver Monitoring System",
    milestone = "Android Milestone 1",
    detail = "Toolchain foundation only — camera and monitoring are not implemented yet.",
)
