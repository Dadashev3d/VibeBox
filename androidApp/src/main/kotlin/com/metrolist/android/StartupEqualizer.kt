package com.metrolist.android

import android.app.Activity
import android.graphics.drawable.Animatable
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.ImageView

/**
 * The system plays the start picture by itself only since Android 12. Older versions show its first pose,
 * so the same picture lies over the content and moves there while [keep] is true.
 * The render thread moves it, also while the content is being composed. The content stays invisible until then:
 * it is laid out and can take the focus, but drawing it under the picture made the start noticeably longer.
 * Refusing the frames in a pre-draw listener is no way to hide it, every refused frame also stops the picture.
 * [onShown] is called after the first frame. The content should be composed only then, or the picture waits for it.
 */
internal fun Activity.playStartupEqualizer(
    keep: () -> Boolean,
    onShown: () -> Unit,
) {
    val picture = getDrawable(R.drawable.splash_equalizer)
    val view =
        ImageView(this).apply {
            setBackgroundColor(getColor(R.color.splash_background))
            scaleType = ImageView.ScaleType.CENTER
            setImageDrawable(picture)
            isClickable = true
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
    val decor = window.decorView as ViewGroup
    val content = decor.findViewById<View>(android.R.id.content)
    content.visibility = View.INVISIBLE
    decor.addView(view, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
    (picture as? Animatable)?.start()
    view.viewTreeObserver.addOnPreDrawListener(
        object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                view.viewTreeObserver.removeOnPreDrawListener(this)
                view.postOnAnimation(onShown)
                return true
            }
        },
    )
    view.postOnAnimation(
        object : Runnable {
            override fun run() {
                if (keep()) {
                    view.postOnAnimation(this)
                    return
                }
                // One frame changes the picture for the content. A fade would only make the start longer, the backgrounds are the same.
                content.visibility = View.VISIBLE
                view.visibility = View.INVISIBLE
                view.post { decor.removeView(view) }
            }
        },
    )
}
