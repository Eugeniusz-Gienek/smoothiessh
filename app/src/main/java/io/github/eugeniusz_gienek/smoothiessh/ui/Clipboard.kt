package io.github.eugeniusz_gienek.smoothiessh.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context

/** The text in the clipboard, or null if there's none */
fun Context.clipboard(): String? =
    getSystemService(ClipboardManager::class.java).primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)?.toString()?.ifEmpty { null }

fun Context.copy(text: String) = getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(null, text))
