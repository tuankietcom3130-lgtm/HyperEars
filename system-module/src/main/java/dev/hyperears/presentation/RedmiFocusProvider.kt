// SPDX-License-Identifier: GPL-3.0-only
package dev.hyperears.presentation

import android.app.PendingIntent
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Intent
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import dev.hyperears.bridge.BroadcastIdentity
import dev.hyperears.bridge.ModuleContract

/** Creates a module-owned immutable PendingIntent for the non-exported quick panel. */
class RedmiFocusProvider : ContentProvider() {
    override fun onCreate() = true

    @Suppress("DEPRECATION")
    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        val ctx = context ?: return null
        if (method != RedmiFocusContract.PANEL ||
            !BroadcastIdentity.accepts(ctx, callingPackage, Binder.getCallingUid(), ModuleContract.NATIVE_HEADSET_PACKAGE)) return null
        val address = extras?.getString(RedmiFocusContract.ADDRESS)
        val session = extras?.getString(RedmiFocusContract.SESSION)
        if (!RedmiFocusContract.validIdentity(address, session)) return null
        val a = requireNotNull(address)
        val s = requireNotNull(session)
        val disconnect = extras?.getParcelable(RedmiFocusContract.DISCONNECT, PendingIntent::class.java)
            ?.takeIf { it.creatorPackage == ModuleContract.NATIVE_HEADSET_PACKAGE && it.isImmutable }
        val intent = Intent(ctx, RedmiFocusQuickActivity::class.java)
            .setIdentifier(RedmiFocusContract.panelId(a, s))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .putExtra(RedmiFocusContract.ADDRESS, a)
            .putExtra(RedmiFocusContract.SESSION, s)
            .putExtra(RedmiFocusContract.DISCONNECT, disconnect)
        return Bundle().apply {
            putParcelable(RedmiFocusContract.PANEL, PendingIntent.getActivity(ctx, 0, intent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        }
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?,
        selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0
}
