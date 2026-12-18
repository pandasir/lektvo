package com.lektvo.reader.ui.reader

/**
 * 音量键在 Compose 里收不到，由 Activity 的 onKeyDown 转发到这里。
 * 只有注册了回调（阅读页在前台）时才消费事件。
 */
object VolumeKeys {
    var onVolumeDown: (() -> Unit)? = null
    var onVolumeUp: (() -> Unit)? = null

    fun shouldConsume(keyCode: Int): Boolean = when (keyCode) {
        android.view.KeyEvent.KEYCODE_VOLUME_DOWN -> onVolumeDown != null
        android.view.KeyEvent.KEYCODE_VOLUME_UP -> onVolumeUp != null
        else -> false
    }

    fun handle(keyCode: Int): Boolean {
        if (keyCode != android.view.KeyEvent.KEYCODE_VOLUME_DOWN &&
            keyCode != android.view.KeyEvent.KEYCODE_VOLUME_UP
        ) {
            return false
        }
        val handler = if (keyCode == android.view.KeyEvent.KEYCODE_VOLUME_DOWN) {
            onVolumeDown
        } else {
            onVolumeUp
        } ?: return false
        handler()
        return true
    }
}
