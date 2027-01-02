/*
 * Adapter, not their file.
 *
 * Their SDLActivity.java calls `NativeThemeUtilsKt.createThemed(builder)` to show
 * SDL's message box. Their real NativeThemeUtils.kt is a dynamic-colour engine
 * (Material3 schemes, CorePalette/Hct, their FullScreenAppCompatActivity) that has
 * no port here. This keeps the call site compiling and returns the plain dialog:
 * their colour tinting is a look, not behaviour, and nothing on the launch path
 * depends on it.
 */
package com.movtery.zalithlauncher.ui.theme

import androidx.appcompat.app.AlertDialog
import com.google.android.material.dialog.MaterialAlertDialogBuilder

fun MaterialAlertDialogBuilder.createThemed(): AlertDialog = create()
