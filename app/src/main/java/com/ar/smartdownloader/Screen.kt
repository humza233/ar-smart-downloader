package com.ar.smartdownloader

import android.view.View

/** One page of the app (Home, Downloads, ...). The view is built the first time it is needed. */
abstract class Screen(protected val act: MainActivity) {

    protected val ui: Ui get() = act.ui
    protected val p: Palette get() = act.palette

    private val viewHolder = lazy { build() }
    val view: View get() = viewHolder.value
    val isBuilt: Boolean get() = viewHolder.isInitialized()

    protected abstract fun build(): View

    /** The page was opened. */
    open fun onShow() {}

    /** The download list changed (called on the main thread, only if the page is built). */
    open fun onDownloadsChanged() {}
}
