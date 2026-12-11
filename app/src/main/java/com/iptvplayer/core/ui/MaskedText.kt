@file:Suppress("DEPRECATION")

package com.iptvplayer.core.ui

import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation

/**
 * Masking for password fields.
 *
 * Compose deprecated `VisualTransformation` in favour of the state-based
 * `SecureTextField`, but that field has no `readOnly`, and `readOnly` is what
 * keeps the television keyboard closed until the viewer presses OK. Until the
 * secure field can replace that flow, the deprecation is acknowledged here, in
 * one file, instead of at every field that needs a mask.
 */
internal fun passwordMask(): VisualTransformation = PasswordVisualTransformation()

/** The absence of a mask, named so no caller has to import the deprecated type. */
internal fun noMask(): VisualTransformation = VisualTransformation.None
