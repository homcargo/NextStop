package com.trackr.buildlogic

import com.android.build.api.dsl.CommonExtension
import org.gradle.api.JavaVersion
import org.gradle.api.Project
import org.gradle.api.plugins.JavaPluginExtension
import org.gradle.jvm.toolchain.JavaLanguageVersion
import org.gradle.kotlin.dsl.configure
import org.jetbrains.kotlin.compose.compiler.gradle.ComposeCompilerGradlePluginExtension

/** 全工程统一的 SDK / JDK 版本。 */
internal object TrackrVersions {
    const val COMPILE_SDK = 37
    const val MIN_SDK = 26
    const val TARGET_SDK = 36

    /** Gradle 编译用的 JDK 工具链。 */
    const val JDK_TOOLCHAIN = 21

    /** 产物的 Java 字节码版本。 */
    val JAVA_TARGET = JavaVersion.VERSION_17

    /** 单元测试（含 Robolectric）的堆上限。 */
    const val TEST_MAX_HEAP = "2048m"
}

/**
 * SDK 37 删除了 `InputManager.getInstance()`，Espresso < 3.8 在初始化时反射这个方法会直接抛
 * NoSuchMethodException；Compose UI 测试（Espresso.onIdle）因此在 SDK 37 上全部失败。
 * 只在测试配置里抬到已改用 `Context.getSystemService` 的版本，不影响正式包。
 */
internal fun Project.forceSdk37CompatibleEspresso() {
    configurations.configureEach {
        resolutionStrategy.eachDependency {
            if (requested.group == "androidx.test.espresso" && requested.name == "espresso-core") {
                useVersion("3.8.0-alpha03")
                because("Espresso < 3.8 reflects InputManager.getInstance(), removed in SDK 37")
            }
        }
    }
}

internal fun Project.configureJavaToolchain() {
    extensions.configure<JavaPluginExtension> {
        toolchain.languageVersion.set(JavaLanguageVersion.of(TrackrVersions.JDK_TOOLCHAIN))
    }
}

/** `com.android.application`（`:androidApp`）的通用配置；KMP 库的 Android 目标在 `KmpLibraryConventionPlugin` 里配。 */
internal fun Project.configureAndroidCommon(android: CommonExtension) {
    android.compileSdk = TrackrVersions.COMPILE_SDK
    android.defaultConfig.minSdk = TrackrVersions.MIN_SDK
    android.compileOptions.sourceCompatibility = TrackrVersions.JAVA_TARGET
    android.compileOptions.targetCompatibility = TrackrVersions.JAVA_TARGET
    android.testOptions.unitTests.isIncludeAndroidResources = true
    // 纯 JVM 的 commonTest 可能先碰到 android.os.Build（例如 kotlin.time.Clock.System 探测 SDK）；
    // 桩方法必须返回默认值，否则类初始化失败会污染同一 JVM 里的 Robolectric 测试
    android.testOptions.unitTests.isReturnDefaultValues = true
    android.testOptions.unitTests.all {
        it.maxHeapSize = TrackrVersions.TEST_MAX_HEAP
        // Robolectric 4.17 + SDK 37 的 ApplicationSharedMemory 要反射 jdk.internal.access
        it.jvmArgs("--add-exports", "java.base/jdk.internal.access=ALL-UNNAMED")
        it.jvmArgs("--add-opens", "java.base/java.io=ALL-UNNAMED")
    }
    forceSdk37CompatibleEspresso()
    configureJavaToolchain()
}

/**
 * Compose 编译器：稳定性配置 + 按需输出 reports/metrics（重构计划 §4.1）。
 * 生成报告：./gradlew :androidApp:compileReleaseKotlin -PcomposeReports --rerun
 * （报告目录不算编译任务的输入，编译已是最新时不加 --rerun 不会生成）
 */
internal fun Project.configureComposeCompiler() {
    extensions.configure<ComposeCompilerGradlePluginExtension> {
        stabilityConfigurationFiles.add(
            rootProject.layout.projectDirectory.file("compose_stability.conf"),
        )
        if (providers.gradleProperty("composeReports").isPresent) {
            reportsDestination.set(layout.buildDirectory.dir("compose_reports"))
            metricsDestination.set(layout.buildDirectory.dir("compose_metrics"))
        }
    }
}

/** `:core:model` -> `com.trackr.core.model`；模块里显式写了 namespace 就以模块为准。 */
internal fun Project.defaultNamespace(): String =
    "com.trackr" + path.replace(':', '.')
