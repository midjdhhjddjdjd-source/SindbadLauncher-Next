package com.sindbad.launcher.next.game

import android.annotation.SuppressLint
import android.content.Context
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import com.movtery.zalithlauncher.bridge.ZLBridge

/**
 * The Surface the game draws into, and the only place touch reaches the game.
 *
 * EGL is handed the Surface as soon as it exists and told when it goes away, which is
 * the whole contract the native side needs: `setupBridgeWindow` converts the Surface to
 * an ANativeWindow and marks the window created, `releaseBridgeWindow` drops it. A
 * surface that comes back (the activity returning to the front) is a new window, and the
 * native side treats it as one rather than reusing a dead handle.
 *
 * Touch is translated into the input bridge's own event types. Minecraft reads the mouse
 * position and the buttons, not Android's motion events, so a drag is a cursor position
 * and a tap is a button press and release - the same shape the old tree sent.
 */
@SuppressLint("ViewConstructor")
class GameSurfaceView(
    context: Context,
    private val onReady: () -> Unit,
) : SurfaceView(context), SurfaceHolder.Callback {

    init {
        holder.addCallback(this)
        isFocusable = true
        isFocusableInTouchMode = true
    }

    override fun surfaceCreated(holder: SurfaceHolder) {
        ZLBridge.setupBridgeWindow(holder.surface)
        // The bridge has the window now; the launch screen may start the JVM.
        onReady()
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        // The size is the game's business: it reads the window it was given. What the
        // bridge needs to know is that the window is still there.
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        ZLBridge.releaseBridgeWindow()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                ZLBridge.sendMousePos(event.x.toInt(), event.y.toInt())
                ZLBridge.sendMousePress(LEFT_BUTTON, true)
            }
            MotionEvent.ACTION_MOVE -> ZLBridge.sendMousePos(event.x.toInt(), event.y.toInt())
            MotionEvent.ACTION_UP -> {
                ZLBridge.sendMousePos(event.x.toInt(), event.y.toInt())
                ZLBridge.sendMousePress(LEFT_BUTTON, false)
            }
            MotionEvent.ACTION_CANCEL -> ZLBridge.sendMousePress(LEFT_BUTTON, false)
        }
        return true
    }

    private companion object {
        /** AWT's BUTTON1_DOWN_MASK, which is what the input bridge turns into a press. */
        const val LEFT_BUTTON = 1 shl 10
    }
}
