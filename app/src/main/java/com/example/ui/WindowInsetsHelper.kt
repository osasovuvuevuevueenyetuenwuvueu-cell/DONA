package com.example.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

/**
 * Encapsulates reliable window insets for status bars and navigation bars,
 * providing accurate spacing even inside Dialogs and Fullscreen overlays
 * where standard Compose window insets evaluate to zero.
 */
data class WindowInsetsMetrics(
    val statusBarTop: Dp,
    val navBarBottom: Dp
)

fun Context.findActivity(): Activity? {
    var current = this
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return null
}

@Composable
fun rememberWindowInsetsMetrics(): WindowInsetsMetrics {
    val context = LocalContext.current
    val density = LocalDensity.current

    return remember(context, density) {
        val activity = context.findActivity()
        val decorView = activity?.window?.decorView
        val insetsCompat = decorView?.let { ViewCompat.getRootWindowInsets(it) }

        val navBarPx = insetsCompat?.getInsets(WindowInsetsCompat.Type.navigationBars())?.bottom ?: 0
        val statusBarTopPx = insetsCompat?.getInsets(WindowInsetsCompat.Type.statusBars())?.top ?: 0

        // Android system resource dimension fallbacks
        val resNavId = context.resources.getIdentifier("navigation_bar_height", "dimen", "android")
        val resNavBarPx = if (resNavId > 0) {
            try {
                context.resources.getDimensionPixelSize(resNavId)
            } catch (_: Exception) {
                0
            }
        } else {
            0
        }

        val resStatusId = context.resources.getIdentifier("status_bar_height", "dimen", "android")
        val resStatusBarPx = if (resStatusId > 0) {
            try {
                context.resources.getDimensionPixelSize(resStatusId)
            } catch (_: Exception) {
                0
            }
        } else {
            0
        }

        // Calculate bottom navigation bar height with reliable fallback for 3-button navigation
        val calculatedBottomPx = if (navBarPx > 0) {
            navBarPx
        } else if (resNavBarPx > 0) {
            resNavBarPx
        } else {
            with(density) { 56.dp.roundToPx() }
        }

        val calculatedTopPx = if (statusBarTopPx > 0) {
            statusBarTopPx
        } else if (resStatusBarPx > 0) {
            resStatusBarPx
        } else {
            with(density) { 32.dp.roundToPx() }
        }

        val bottomDp = with(density) { calculatedBottomPx.toDp() }
        val topDp = with(density) { calculatedTopPx.toDp() }

        // Guarantee at least 48.dp bottom clearance to prevent overlapping 3-button navigation
        val safeBottom = maxOf(bottomDp, 48.dp)
        val safeTop = maxOf(topDp, 28.dp)

        WindowInsetsMetrics(
            statusBarTop = safeTop,
            navBarBottom = safeBottom
        )
    }
}
