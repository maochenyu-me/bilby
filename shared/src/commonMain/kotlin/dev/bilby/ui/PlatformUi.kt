package dev.bilby.ui

/** 界面层平台标记。只在 Android 提供的操作入口据此隐藏，不改动桌面端既有界面。 */
internal expect val isAndroidUi: Boolean
