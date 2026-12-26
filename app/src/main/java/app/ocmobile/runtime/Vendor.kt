package app.ocmobile.runtime

import android.content.ComponentName
import android.content.Context
import android.content.Intent

/**
 * Xiaomi, Infinix, Oppo, Vivo, Huawei and others stop background apps by a switch of their own ("Autostart"), which
 * Android's battery exemption doesn't touch: the server died with the screen off however the usual settings were set.
 * The switch can't be read or turned on from here, only its page opened.
 */
object Vendor {
    private val pages = listOf(
        // Xiaomi, Redmi, POCO
        "com.miui.securitycenter" to "com.miui.permcenter.autostart.AutoStartManagementActivity",
        // Infinix, Tecno, itel
        "com.transsion.phonemaster" to "com.cyin.himgr.autostart.AutoStartActivity",
        // Oppo, realme, OnePlus
        "com.coloros.safecenter" to "com.coloros.safecenter.permission.startup.StartupAppListActivity",
        "com.coloros.safecenter" to "com.coloros.safecenter.startupapp.StartupAppListActivity",
        "com.oppo.safe" to "com.oppo.safe.permission.startup.StartupAppListActivity",
        "com.oneplus.security" to "com.oneplus.security.chainlaunch.view.ChainLaunchAppListActivity",
        // Vivo, iQOO
        "com.vivo.permissionmanager" to "com.vivo.permissionmanager.activity.BgStartUpManagerActivity",
        "com.iqoo.secure" to "com.iqoo.secure.ui.phoneoptimize.BgStartUpManager",
        // Huawei, Honor
        "com.huawei.systemmanager" to "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity",
        "com.hihonor.systemmanager" to "com.hihonor.systemmanager.startupmgr.ui.StartupNormalAppListActivity",
        // Meizu, Asus
        "com.meizu.safe" to "com.meizu.safe.permission.SmartBGActivity",
        "com.asus.mobilemanager" to "com.asus.mobilemanager.autostart.AutoStartActivity",
    )

    private fun intents(ctx: Context) = pages.map { (p, a) -> Intent().setComponent(ComponentName(p, a)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
        .filter { runCatching { ctx.packageManager.resolveActivity(it, 0)?.activityInfo?.exported == true }.getOrDefault(false) }

    /** This phone has such a page. */
    fun has(ctx: Context): Boolean = intents(ctx).isNotEmpty()

    /** Opens it, or the app's own page in Android settings when the maker closed it. */
    fun open(ctx: Context) {
        if (intents(ctx).any { runCatching { ctx.startActivity(it) }.isSuccess }) return
        runCatching {
            ctx.startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:${ctx.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
}
