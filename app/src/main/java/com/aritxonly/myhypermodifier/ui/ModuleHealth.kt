package com.aritxonly.myhypermodifier

internal enum class ModuleHealthIndicator { Ready, Warning, Unavailable, Pending }

internal data class ModuleHealth(
    val indicator: ModuleHealthIndicator,
    val title: String,
    val summary: String,
)

