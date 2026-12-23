package dev.grwallpaper.wallpaper

import android.app.WallpaperInfo
import android.app.WallpaperManager
import android.content.Context
import android.os.Build

object ActiveWallpaper {
    fun isShown(context: Context): Boolean {
        val manager = WallpaperManager.getInstance(context)
        return isOurs(context, manager.wallpaperInfo) || isOurs(context, lockInfo(manager))
    }

    fun isShownEverywhere(context: Context): Boolean {
        val manager = WallpaperManager.getInstance(context)
        val sharesLockScreen = manager.getWallpaperId(WallpaperManager.FLAG_LOCK) < 0
        return isOurs(context, manager.wallpaperInfo) && (sharesLockScreen || isOurs(context, lockInfo(manager)))
    }

    private fun lockInfo(manager: WallpaperManager): WallpaperInfo? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            manager.getWallpaperInfo(WallpaperManager.FLAG_LOCK)
        } else {
            null
        }

    private fun isOurs(context: Context, info: WallpaperInfo?) = info?.packageName == context.packageName
}
