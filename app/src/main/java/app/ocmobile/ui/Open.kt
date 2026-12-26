package app.ocmobile.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import app.ocmobile.Graph

/**
 * Hands [i] to another app. A phone may have none for it (no browser, a work profile that forbids it, a settings
 * page the maker removed): that closed the app; now it says so.
 */
fun Context.openIn(i: Intent): Boolean = runCatching { startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    .onFailure { Graph.chats.toasts.tryEmit("Nothing on this phone can open it") }.isSuccess

fun Context.openLink(url: String): Boolean = openIn(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
