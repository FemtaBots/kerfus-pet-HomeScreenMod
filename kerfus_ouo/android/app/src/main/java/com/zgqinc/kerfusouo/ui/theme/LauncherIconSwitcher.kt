package com.zgqinc.kerfusouo.ui.theme

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager

/**
 * Idempotently toggles between the fixed classic icon (no <monochrome>) and the
 * Material You dynamic/monochrome icon via <activity-alias>.
 */
object LauncherIconSwitcher {
    private const val CLASSIC_ALIAS = "com.zgqinc.kerfusouo.LauncherClassic"
    private const val DYNAMIC_ALIAS = "com.zgqinc.kerfusouo.LauncherDynamic"

    fun sync(context: Context, useDynamic: Boolean, applyWithClose: Boolean = false) {
        val pm = context.packageManager
        val enableDynamic = useDynamic && KerfusThemeConfig.isDynamicSupported
        val classicComp = ComponentName(context, CLASSIC_ALIAS)
        val dynamicComp = ComponentName(context, DYNAMIC_ALIAS)

        val targetClassic = if (enableDynamic) {
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        } else {
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED
        }
        val targetDynamic = if (enableDynamic) {
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED
        } else {
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        }

        val curClassic = pm.getComponentEnabledSetting(classicComp)
        val curDynamic = pm.getComponentEnabledSetting(dynamicComp)
        // Treat DEFAULT as the manifest values (Classic enabled, Dynamic disabled) to avoid a first-launch launcher refresh.
        val classicAlreadyMatches = if (enableDynamic) {
            curClassic == PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        } else {
            curClassic == PackageManager.COMPONENT_ENABLED_STATE_ENABLED ||
                curClassic == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
        }
        val dynamicAlreadyMatches = if (enableDynamic) {
            curDynamic == PackageManager.COMPONENT_ENABLED_STATE_ENABLED
        } else {
            curDynamic == PackageManager.COMPONENT_ENABLED_STATE_DISABLED ||
                curDynamic == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
        }

        // Passing 0 when disabling the old alias lets Android close the app so launchers refresh immediately.
        val disableFlags = if (applyWithClose) 0 else PackageManager.DONT_KILL_APP

        // Enable target alias BEFORE disabling the old one so launchers never drop the icon.
        if (enableDynamic) {
            if (!dynamicAlreadyMatches) {
                pm.setComponentEnabledSetting(dynamicComp, targetDynamic, PackageManager.DONT_KILL_APP)
            }
            if (!classicAlreadyMatches) {
                pm.setComponentEnabledSetting(classicComp, targetClassic, disableFlags)
            }
        } else {
            if (!classicAlreadyMatches) {
                pm.setComponentEnabledSetting(classicComp, targetClassic, PackageManager.DONT_KILL_APP)
            }
            if (!dynamicAlreadyMatches) {
                pm.setComponentEnabledSetting(dynamicComp, targetDynamic, disableFlags)
            }
        }
    }
}
