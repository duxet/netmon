package io.github.duxet.netmon.ui.components

import androidx.compose.runtime.staticCompositionLocalOf
import io.github.duxet.netmon.Connection

/** What pages can do about the app's sign-in, wherever they are. */
data class AuthActions(
    /** Signs in again after netmon stopped accepting the session or token. */
    val reauthenticate: () -> Unit = {},
)

val LocalAuthActions = staticCompositionLocalOf { AuthActions() }

/** The server the pages show. */
val LocalConnection = staticCompositionLocalOf<Connection> { error("No connection") }
