package com.trackr.core.domain.platform

/*
 * 第 17 步从 `:androidApp` 下沉的平台能力接口：功能模块（`:feature:*`）看不到 `:androidApp`，
 * 要用的平台能力都经这里的接口注入，实现留在 `:androidApp` 或对应 feature 的 androidMain。
 */

/** 当前安装包的版本号（关于页「检查更新」比较用） */
data class AppVersionInfo(val code: Int, val name: String)
