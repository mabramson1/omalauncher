package dev.omalauncher.linux

import android.content.Context
import dev.omalauncher.storage.LauncherData
import java.io.File

fun launcherBinds(context: Context): List<Pair<String, File>> = LauncherData.guestDataDirs(context).map { (path, dir) -> "${Proot.GUEST_HOME}/$path" to dir }
