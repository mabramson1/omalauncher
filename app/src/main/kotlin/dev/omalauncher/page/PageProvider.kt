package dev.omalauncher.page

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.os.IBinder
import android.os.Process
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

class PageProvider : ContentProvider() {
    override fun onCreate() = true

    override fun call(
        method: String,
        arg: String?,
        extras: Bundle?,
    ): Bundle? {
        if (Binder.getCallingUid() != Process.SHELL_UID || method != HAND) return null
        val binder = extras?.getBinder(HELPER) ?: return null
        val apk = context?.applicationInfo?.sourceDir ?: return null
        if (extras.getString(APK) == apk) taken(binder)
        return Bundle().apply {
            putBinder(APP, alive)
            putString(APK, apk)
        }
    }

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor? = null

    override fun getType(uri: Uri): String? = null

    override fun insert(
        uri: Uri,
        values: ContentValues?,
    ): Uri? = null

    override fun delete(
        uri: Uri,
        selection: String?,
        selectionArgs: Array<out String>?,
    ) = 0

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?,
    ) = 0

    internal companion object {
        const val SUFFIX = ".page"
        const val HAND = "hand"
        const val HELPER = "helper"
        const val APP = "app"
        const val APK = "apk"

        private val alive = Binder()
        private val given = MutableStateFlow<IPageHelper?>(null)
        val helper: StateFlow<IPageHelper?> get() = given

        @Synchronized
        private fun taken(binder: IBinder) {
            val now = IPageHelper.Stub.asInterface(binder)
            if (runCatching { binder.linkToDeath({ given.compareAndSet(now, null) }, 0) }.isFailure) return
            val before = given.value
            given.value = now
            if (before != null && before.asBinder() !== binder) runCatching { before.end() }
        }
    }
}
