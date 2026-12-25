package com.trackr.core.model

import kotlin.time.Clock

actual fun defaultNowMillis(): Long = Clock.System.now().toEpochMilliseconds()
