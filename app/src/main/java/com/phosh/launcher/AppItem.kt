package com.phosh.launcher

import android.content.ComponentName
import android.graphics.drawable.Drawable
import android.os.UserHandle

data class AppItem(
    val label: String,
    val packageName: String,
    val componentName: ComponentName,
    val userHandle: UserHandle,
    val userSerial: Long,
    val isWorkProfile: Boolean,
    val icon: Drawable
) {
    fun uniqueKey(): String = "$packageName|${componentName.className}|$userSerial"
}
