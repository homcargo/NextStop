package com.trackr.ui.components.map

import androidx.compose.ui.graphics.ImageBitmap

/** iOS 阶段 G 已冻结：空壳返回 null，轨迹页自动使用矢量网格底图 */
actual fun decodeTileBitmap(bytes: ByteArray): ImageBitmap? = null
