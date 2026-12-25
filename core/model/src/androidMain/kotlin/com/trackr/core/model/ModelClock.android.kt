package com.trackr.core.model

/**
 * Android / JVM 上直接用 [System.currentTimeMillis]，避免纯 JVM 单测在 Robolectric
 * 沙盒之外经 `kotlin.time.Clock.System` 反射触发 `android.os.Build$VERSION` 类初始化失败。
 */
actual fun defaultNowMillis(): Long = System.currentTimeMillis()
