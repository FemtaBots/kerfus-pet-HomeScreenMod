package com.zgqinc.kerfusouo

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager

/**
 * Switches between the fixed classic launcher icon and the Material You dynamic/monochrome icon
 * via <activity-alias>. Calling sync() is idempotent so unchanged theme taps avoid PM churn.
 */
object LauncherIconSwitcher {
    private const val CLASSIC_ALIAS = "com.zgqinc.kerfusouo.LauncherClassic"
    private const val DYNAMIC_ALIAS = "com.zgqinc.kerfusouo.LauncherDynamic"

    fun sync(context: Context, useDynamic: Boolean) {
        val pm = context.packageManager
        val enableDynamic = useDynamic && KerfusTheme.isDynamicSupported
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

        // Enable target alias BEFORE disabling the old one so launchers never drop the icon.
        if (enableDynamic) {
            if (curDynamic != targetDynamic) {
                pm.setComponentEnabledSetting(dynamicComp, targetDynamic, PackageManager.DONT_KILL_APP)
            }
            if (curClassic != targetClassic) {
                pm.setComponentEnabledSetting(classicComp, targetClassic, PackageManager.DONT_KILL_APP)
            }
        } else {
            if (curClassic != targetClassic) {
                pm.setComponentEnabledSetting(classicComp, targetClassic, PackageManager.DONT_KILL_APP)
            }
            if (curDynamic != targetDynamic) {
                pm.setComponentEnabledSetting(dynamicComp, targetDynamic, PackageManager.DONT_KILL_APP)
            }
        }
    }
}
