package com.stevenarai.launcher.data.repository

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.graphics.drawable.Drawable
import android.os.Build
import com.stevenarai.launcher.data.model.LauncherApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class InstalledAppsRepository(private val context: Context) {

    suspend fun loadInstalledApps(): List<LauncherApp> = withContext(Dispatchers.IO) {
        val pm = context.packageManager
        val selfPackage = context.packageName

        val leanbackIntent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER)
        }
        val standardIntent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
        }

        val leanbackResolved = queryActivitiesCompat(pm, leanbackIntent)
        val standardResolved = queryActivitiesCompat(pm, standardIntent)

        // Merge with Leanback activities taking priority when both exist for the same package
        val mergedByPackage = linkedMapOf<String, ResolveInfo>()
        for (info in leanbackResolved) {
            val pkg = info.activityInfo?.packageName ?: continue
            if (pkg == selfPackage) continue
            mergedByPackage.putIfAbsentCompat(pkg, info)
        }
        for (info in standardResolved) {
            val pkg = info.activityInfo?.packageName ?: continue
            if (pkg == selfPackage) continue
            mergedByPackage.putIfAbsentCompat(pkg, info)
        }

        mergedByPackage.values.mapIndexedNotNull { index, resolveInfo ->
            val activityInfo = resolveInfo.activityInfo ?: return@mapIndexedNotNull null
            val pkg = activityInfo.packageName
            val label = resolveInfo.loadLabel(pm)?.toString()?.trim().takeUnless { it.isNullOrBlank() }
                ?: pkg

            val bannerDrawable = resolveBannerDrawable(pm, resolveInfo)
            val iconDrawable = runCatching {
                activityInfo.loadIcon(pm) ?: activityInfo.applicationInfo.loadIcon(pm)
            }.getOrNull()

            LauncherApp(
                packageName = pkg,
                activityName = activityInfo.name,
                label = label,
                bannerDrawable = bannerDrawable,
                iconDrawable = iconDrawable,
                hasManifestBanner = bannerDrawable != null,
                orderIndex = index
            )
        }.sortedBy { it.label.lowercase() }
    }

    fun launchApp(app: LauncherApp): Boolean {
        val pm = context.packageManager
        val explicitIntent = Intent(Intent.ACTION_MAIN).apply {
            component = ComponentName(app.packageName, app.activityName)
            addCategory(Intent.CATEGORY_LAUNCHER)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        }
        val startedExplicit = runCatching {
            context.startActivity(explicitIntent)
            true
        }.getOrDefault(false)
        if (startedExplicit) return true

        val fallbackIntent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            pm.getLeanbackLaunchIntentForPackage(app.packageName)
                ?: pm.getLaunchIntentForPackage(app.packageName)
        } else {
            pm.getLaunchIntentForPackage(app.packageName)
        }

        return if (fallbackIntent != null) {
            fallbackIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching {
                context.startActivity(fallbackIntent)
                true
            }.getOrDefault(false)
        } else {
            false
        }
    }

    private fun resolveBannerDrawable(pm: PackageManager, info: ResolveInfo): Drawable? {
        val activityInfo = info.activityInfo ?: return null
        // Check explicit activity or application banner declared in AndroidManifest.xml (API 21+)
        return runCatching {
            val activityBanner = if (activityInfo.banner != 0) {
                activityInfo.loadBanner(pm)
            } else {
                null
            }
            activityBanner ?: if (activityInfo.applicationInfo.banner != 0) {
                activityInfo.applicationInfo.loadBanner(pm)
            } else {
                null
            }
        }.getOrNull()
    }

    @Suppress("DEPRECATION")
    private fun queryActivitiesCompat(pm: PackageManager, intent: Intent): List<ResolveInfo> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.queryIntentActivities(
                intent,
                PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_ALL.toLong())
            )
        } else {
            pm.queryIntentActivities(intent, 0)
        }
    }

    private fun <K, V> MutableMap<K, V>.putIfAbsentCompat(key: K, value: V) {
        if (!containsKey(key)) {
            put(key, value)
        }
    }
}
