package com.trackr.ui.components.map

import androidx.compose.ui.graphics.ImageBitmap

/** 将 PNG/JPG 瓦片字节解码为 [ImageBitmap]；平台不支持或解码失败返回 null。 */
expect fun decodeTileBitmap(bytes: ByteArray): ImageBitmap?
