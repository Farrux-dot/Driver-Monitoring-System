package com.example.dms

/** Describes the deliberately limited scope of the current Android milestone. */
data class FoundationStatus(
    val title: String,
    val milestone: String,
    val detail: String,
)

fun foundationStatus(): FoundationStatus = FoundationStatus(
    title = "Driver Monitoring System",
    milestone = "Android Milestone 5",
    detail = "Diagnostic EAR and MOR only — temporal driver monitoring is not active yet.",
)
