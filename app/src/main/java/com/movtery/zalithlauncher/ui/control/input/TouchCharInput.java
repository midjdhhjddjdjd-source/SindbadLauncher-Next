/*
 * Adapter, not their file.
 *
 * Their SdlImeController.java calls TouchCharInput.disableActiveInput() before it
 * hands text input to SDL. Their TouchCharInput is the Compose text-field widget of
 * their control layouts, which has no port here, so there is no active input to
 * disable. This is a stub on purpose: it does nothing and says so, rather than
 * pretending to close something.
 */
package com.movtery.zalithlauncher.ui.control.input;

public final class TouchCharInput {
    private TouchCharInput() {}

    public static void disableActiveInput() {
        // No control-layout text input exists in this port yet.
    }
}
