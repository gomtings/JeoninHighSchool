package com.jeoninhighschool.vstyle.ui

import android.content.Context
import android.view.accessibility.AccessibilityManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext

/** 토크백처럼 화면을 손가락으로 훑어 읽는 화면 읽기 프로그램(터치 탐색)이 켜져 있는지. */
fun isScreenReaderOn(context: Context): Boolean {
    val manager = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager ?: return false
    return manager.isEnabled && manager.isTouchExplorationEnabled
}

/** [isScreenReaderOn]의 현재 값. 사용자가 토크백을 켜거나 끄면 바로 바뀐다. */
@Composable
fun rememberScreenReaderOn(): State<Boolean> {
    val context = LocalContext.current
    val state = remember { mutableStateOf(isScreenReaderOn(context)) }
    DisposableEffect(context) {
        val manager = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager
        val touch = AccessibilityManager.TouchExplorationStateChangeListener { state.value = isScreenReaderOn(context) }
        val general = AccessibilityManager.AccessibilityStateChangeListener { state.value = isScreenReaderOn(context) }
        manager?.addTouchExplorationStateChangeListener(touch)
        manager?.addAccessibilityStateChangeListener(general)
        state.value = isScreenReaderOn(context)
        onDispose {
            manager?.removeTouchExplorationStateChangeListener(touch)
            manager?.removeAccessibilityStateChangeListener(general)
        }
    }
    return state
}
