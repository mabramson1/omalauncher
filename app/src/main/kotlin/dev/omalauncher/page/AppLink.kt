package dev.omalauncher.page

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Browser

internal fun linkInto(
    pkg: String,
    address: String,
): Intent =
    Intent(Intent.ACTION_VIEW, Uri.parse(address))
        .addCategory(Intent.CATEGORY_BROWSABLE)
        .setPackage(pkg)
        .putExtra(Browser.EXTRA_APPLICATION_ID, SAME_TAB)

private const val SAME_TAB = "dev.omalauncher.live"

internal fun opensLink(
    context: Context,
    pkg: String,
    address: String,
): Boolean = context.packageManager.queryIntentActivities(linkInto(pkg, address), 0).any { it.activityInfo.exported }

internal fun startRefusal(output: String): String? =
    output
        .lines()
        .map { it.trim() }
        .firstOrNull { !it.startsWith("Starting:") && ("Error" in it || "Exception" in it) }
        ?.take(200)
