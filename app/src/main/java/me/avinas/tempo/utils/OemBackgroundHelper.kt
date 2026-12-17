package me.avinas.tempo.utils

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import java.io.BufferedReader
import java.io.InputStreamReader

/**
 * OEM background process management helpers for battery-restriction bypasses across
 * Xiaomi/MIUI/HyperOS, Samsung, OnePlus, Oppo/Realme, Vivo/iQOO, Huawei/Honor, ASUS,
 * Tecno/Infinix/itel, and standard Android devices.
 * Reference: https://dontkillmyapp.com/
 */
object OemBackgroundHelper {
    
    private const val TAG = "OemBackgroundHelper"

    // Build.MANUFACTURER is e.g. "TECNO MOBILE LIMITED" or "INFINIX MOBILITY LIMITED", so match whole words.
    private val TRANSSION_NAMES = setOf("tecno", "infinix", "itel", "transsion")

    private fun isTranssionName(name: String): Boolean = name.split(Regex("[^a-z]+")).any { it in TRANSSION_NAMES }

    enum class OemVendor(
        val displayName: String,
        val dontKillSlug: String,
        val isAggressiveOem: Boolean
    ) {
        XIAOMI("Xiaomi / MIUI / HyperOS", "xiaomi", true),
        SAMSUNG("Samsung One UI", "samsung", true),
        ONEPLUS("OnePlus OxygenOS", "oneplus", true),
        OPPO_REALME("Oppo / Realme ColorOS", "oppo", true),
        VIVO("Vivo / iQOO FuntouchOS", "vivo", true),
        HUAWEI_HONOR("Huawei / Honor", "huawei", true),
        ASUS("ASUS ZenUI", "asus", true),
        TRANSSION("Tecno / Infinix / itel", "tecno", true),
        OTHER("Android", "", false)
    }

    /**
     * Detect the device OEM family for tailored background protection steps and deep links.
     */
    fun detectVendor(
        manufacturer: String = Build.MANUFACTURER,
        brand: String = Build.BRAND,
        model: String = Build.MODEL
    ): OemVendor {
        val m = manufacturer.lowercase()
        val b = brand.lowercase()
        val mod = model.lowercase()
        val combined = "$m $b $mod"

        return when {
            m in listOf("xiaomi", "redmi", "poco", "blackshark") ||
                b in listOf("xiaomi", "redmi", "poco", "blackshark") ||
                mod.startsWith("redmi") || mod.startsWith("poco") -> OemVendor.XIAOMI
            m == "samsung" || b == "samsung" -> OemVendor.SAMSUNG
            m == "oneplus" || b == "oneplus" -> OemVendor.ONEPLUS
            m in listOf("oppo", "realme", "oplus") || b in listOf("oppo", "realme", "oplus") -> OemVendor.OPPO_REALME
            m in listOf("vivo", "iqoo") || b in listOf("vivo", "iqoo") -> OemVendor.VIVO
            m in listOf("huawei", "honor") || b in listOf("huawei", "honor") || combined.contains("huawei") -> OemVendor.HUAWEI_HONOR
            m == "asus" || b == "asus" -> OemVendor.ASUS
            isTranssionName(m) || isTranssionName(b) -> OemVendor.TRANSSION
            else -> OemVendor.OTHER
        }
    }

    fun getDeviceDisplayName(): String {
        if (isXiaomiDevice()) {
            return getOsDisplayName() ?: "Xiaomi"
        }
        val vendor = detectVendor()
        val rawManufacturer = Build.MANUFACTURER.orEmpty().trim()
        val niceManufacturer = rawManufacturer.replaceFirstChar { it.uppercaseChar() }
        return when {
            vendor != OemVendor.OTHER -> vendor.displayName
            niceManufacturer.isNotBlank() -> "$niceManufacturer (Android ${Build.VERSION.RELEASE})"
            else -> "Android ${Build.VERSION.RELEASE}"
        }
    }

    fun isBatteryOptimizationExempt(context: Context): Boolean =
        PermissionUtils.isBatteryOptimizationDisabled(context)

    fun isBackgroundRestricted(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return false
        return try {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            am?.isBackgroundRestricted == true
        } catch (e: Exception) {
            Log.d(TAG, "isBackgroundRestricted check failed: ${e.message}")
            false
        }
    }

    fun getLastProcessExitReason(context: Context): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        return runCatching {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            val info = am?.getHistoricalProcessExitReasons(context.packageName, 0, 1)?.firstOrNull()
                ?: return@runCatching null
            when (info.reason) {
                ApplicationExitInfo.REASON_LOW_MEMORY -> "LOW_MEMORY"
                ApplicationExitInfo.REASON_USER_REQUESTED -> "USER_REQUESTED"
                ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "EXCESSIVE_RESOURCE_USAGE"
                ApplicationExitInfo.REASON_CRASH -> "CRASH"
                ApplicationExitInfo.REASON_CRASH_NATIVE -> "CRASH_NATIVE"
                ApplicationExitInfo.REASON_ANR -> "ANR"
                ApplicationExitInfo.REASON_SIGNALED -> "SIGNALED"
                ApplicationExitInfo.REASON_USER_STOPPED -> "USER_STOPPED"
                ApplicationExitInfo.REASON_FREEZER -> "FREEZER"
                ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> "INIT_FAILURE"
                ApplicationExitInfo.REASON_PERMISSION_CHANGE -> "PERMISSION_CHANGE"
                ApplicationExitInfo.REASON_EXIT_SELF -> "EXIT_SELF"
                ApplicationExitInfo.REASON_OTHER -> "OTHER"
                else -> "REASON_${info.reason}"
            }
        }.getOrNull()
    }

    fun needsBackgroundAttention(context: Context): Boolean {
        if (!isBatteryOptimizationExempt(context)) return true
        if (isBackgroundRestricted(context)) return true
        if (isXiaomiDevice() && getAutostartState(context) == AutostartState.DISABLED) return true
        return false
    }
    
    // Device Detection
    
    /**
     * Check if device is manufactured by Xiaomi (includes Redmi, POCO, Black Shark).
     *
     * Note: On Redmi phones, Build.MANUFACTURER = "Xiaomi" and Build.BRAND = "Redmi".
     * We check both to cover all sub-brands.
     */
    fun isXiaomiDevice(): Boolean {
        val manufacturer = Build.MANUFACTURER.lowercase()
        val brand = Build.BRAND.lowercase()
        val model = Build.MODEL.lowercase()
        return manufacturer in listOf("xiaomi", "redmi", "poco", "blackshark") ||
               brand in listOf("xiaomi", "redmi", "poco", "blackshark") ||
               // Fallback: some OEM variants identify by model prefix
               model.startsWith("redmi") || model.startsWith("poco")
    }
    
    /**
     * Get MIUI version string (e.g., "14", "13.0.5").
     * Returns null if not a MIUI device.
     */
    fun getMiuiVersion(): String? {
        return getSystemProperty("ro.miui.ui.version.name")
            ?: getSystemProperty("ro.miui.ui.version.code")
    }
    
    /**
     * Check if device runs HyperOS (Xiaomi's new OS replacing MIUI).
     */
    fun isHyperOS(): Boolean {
        val hyperOsVersion = getSystemProperty("ro.mi.os.version.name")
        return !hyperOsVersion.isNullOrBlank()
    }
    
    /**
     * Get HyperOS version string if available.
     */
    fun getHyperOSVersion(): String? {
        return getSystemProperty("ro.mi.os.version.name")
    }
    
    /**
     * Get display name for the OS (MIUI or HyperOS).
     * Falls back to brand name when system properties are unavailable (Android 10+ restriction).
     */
    fun getOsDisplayName(): String? {
        if (!isXiaomiDevice()) return null
        // Try to detect HyperOS first (newer Xiaomi OS replacing MIUI)
        val hyperOs = getHyperOSVersion()
        if (!hyperOs.isNullOrBlank()) return "HyperOS $hyperOs".trim()
        // Try MIUI
        val miui = getMiuiVersion()
        if (!miui.isNullOrBlank()) return "MIUI $miui"
        // Fallback: system properties unavailable (Android 10+ restriction on getprop)
        // Use a friendly brand name based on Build fields
        val brand = Build.BRAND.let {
            it.replaceFirstChar { c -> c.uppercaseChar() }
        }
        return brand // e.g. "Redmi", "Poco", "Xiaomi"
    }
    
    // Autostart State Detection
    
    enum class AutostartState {
        ENABLED,
        DISABLED,
        UNKNOWN  // Can't determine (not Xiaomi or API not available)
    }
    
    /**
     * Check autostart permission state.
     *
     * Uses reflection to access MIUI/HyperOS internal AppOps.
     * OP codes vary across MIUI versions:
     *   - MIUI (older): 10008
     *   - HyperOS / MIUI 14+: may also be 10021 or checked differently
     * Falls back to content provider if reflection fails.
     */
    fun getAutostartState(context: Context): AutostartState {
        if (!isXiaomiDevice()) return AutostartState.UNKNOWN

        // Try reflection with multiple known OP codes for MIUI/HyperOS autostart
        val autostartOpCodes = listOf(10008, 10021)
        for (opCode in autostartOpCodes) {
            val state = checkAutostartViaReflection(context, opCode)
            if (state != AutostartState.UNKNOWN) return state
        }

        // Fallback: content provider (works on some MIUI versions)
        return getAutostartStateFromProvider(context)
    }

    /**
     * Attempt to read autostart state via AppOps reflection for a given op code.
     */
    private fun checkAutostartViaReflection(context: Context, opCode: Int): AutostartState {
        return try {
            val appOps = context.getSystemService(Context.APP_OPS_SERVICE)
            val appOpsClass = Class.forName("android.app.AppOpsManager")
            // Signature: checkOpNoThrow(int op, int uid, String packageName)
            val checkOpMethod = appOpsClass.getMethod(
                "checkOpNoThrow",
                Integer.TYPE,
                Integer.TYPE,
                String::class.java
            )
            val result = checkOpMethod.invoke(
                appOps,
                opCode,
                android.os.Process.myUid(),
                context.packageName
            ) as Int
            Log.d(TAG, "Autostart op=$opCode result=$result")
            // MODE_ALLOWED = 0, anything else = not allowed
            if (result == 0) AutostartState.ENABLED else AutostartState.DISABLED
        } catch (e: Exception) {
            Log.d(TAG, "Reflection check for op=$opCode failed: ${e.message}")
            AutostartState.UNKNOWN
        }
    }

    /**
     * Fallback method using MIUI's content provider.
     *
     * Status column semantics on MIUI content provider:
     *   1 = enabled/allowed, 0 or other = disabled
     * (Note: This is the OPPOSITE of AppOps MODE_ALLOWED=0 convention)
     */
    private fun getAutostartStateFromProvider(context: Context): AutostartState {
        return try {
            val uri = Uri.parse("content://com.miui.securitycenter.provider/autostart")
            context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                while (cursor.moveToNext()) {
                    val pkg = cursor.getString(cursor.getColumnIndexOrThrow("package_name"))
                    if (pkg == context.packageName) {
                        val status = cursor.getInt(cursor.getColumnIndexOrThrow("status"))
                        // In MIUI's content provider: status=1 means autostart ENABLED
                        Log.d(TAG, "Autostart content-provider status=$status for $pkg")
                        return@use if (status == 1) AutostartState.ENABLED else AutostartState.DISABLED
                    }
                }
                AutostartState.UNKNOWN
            } ?: AutostartState.UNKNOWN
        } catch (e: Exception) {
            Log.d(TAG, "Content provider fallback failed: ${e.message}")
            AutostartState.UNKNOWN
        }
    }
    
    // Settings Launchers
    
    /**
     * Open MIUI Autostart settings.
     * Returns true if launched successfully.
     */
    fun openAutostartSettings(context: Context): Boolean {
        val intents = listOf(
            // MIUI 14+ path
            Intent().apply {
                component = ComponentName(
                    "com.miui.securitycenter",
                    "com.miui.permcenter.autostart.AutoStartManagementActivity"
                )
            },
            // Alternative path
            Intent().apply {
                component = ComponentName(
                    "com.miui.securitycenter",
                    "com.miui.permcenter.permissions.PermissionsEditorActivity"
                )
            },
            // HyperOS path
            Intent().apply {
                component = ComponentName(
                    "com.miui.securitycenter",
                    "com.miui.permcenter.MainAc498500Activity"
                )
            }
        )
        return tryLaunchIntents(context, intents)
    }
    
    /**
     * Open Battery Saver settings for the app.
     */
    fun openBatterySaverSettings(context: Context): Boolean {
        val intents = listOf(
            // MIUI Battery saver
            Intent().apply {
                component = ComponentName(
                    "com.miui.powerkeeper",
                    "com.miui.powerkeeper.ui.HiddenAppsConfigActivity"
                )
                putExtra("package_name", context.packageName)
                putExtra("package_label", "Tempo")
            },
            // Security Center battery
            Intent().apply {
                component = ComponentName(
                    "com.miui.securitycenter",
                    "com.miui.powercenter.PowerMainActivity"
                )
            },
            // Standard Android battery settings
            Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
        )
        return tryLaunchIntents(context, intents)
    }
    
    /**
     * Open App Lock / Boost Speed settings.
     */
    fun openAppLockSettings(context: Context): Boolean {
        val intents = listOf(
            // Boost speed lock apps
            Intent().apply {
                component = ComponentName(
                    "com.miui.securitycenter",
                    "com.miui.securitycenter.MainActivity"
                )
                putExtra("target_fragment", "BoostSpeedFragment")
            },
            // Security center main
            Intent().apply {
                component = ComponentName(
                    "com.miui.securitycenter",
                    "com.miui.securitycenter.MainActivity"
                )
            }
        )
        return tryLaunchIntents(context, intents)
    }
    
    /**
     * Open Developer Options (for MIUI Optimizations toggle).
     */
    fun openDeveloperOptions(context: Context): Boolean {
        return try {
            context.startActivity(
                Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            true
        } catch (e: Exception) {
            Log.e(TAG, "Could not open developer options", e)
            false
        }
    }
    
    /**
     * Open app's specific battery settings page.
     */
    fun openAppBatterySettings(context: Context): Boolean {
        return try {
            val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.parse("package:${context.packageName}")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        } catch (e: Exception) {
            Log.e(TAG, "Could not open app settings", e)
            false
        }
    }
    
    /**
     * Open dontkillmyapp.com Xiaomi page in browser.
     */
    fun openDontKillMyAppPage(context: Context) {
        openDontKillMyAppForDevice(context)
    }

    fun openSamsungBatterySettings(context: Context): Boolean {
        val intents = listOf(
            Intent().apply {
                component = ComponentName(
                    "com.samsung.android.lool",
                    "com.samsung.android.sm.battery.ui.BatteryActivity"
                )
            },
            Intent().apply {
                component = ComponentName(
                    "com.samsung.android.lool",
                    "com.samsung.android.sm.ui.battery.BatteryActivity"
                )
            },
            Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
        )
        return tryLaunchIntents(context, intents)
    }

    fun openOemAutostartSettings(context: Context): Boolean {
        return when (detectVendor()) {
            OemVendor.XIAOMI -> openAutostartSettings(context)
            OemVendor.OPPO_REALME -> tryLaunchIntents(
                context,
                listOf(
                    Intent().setComponent(
                        ComponentName("com.coloros.safecenter", "com.coloros.safecenter.permission.startup.StartupAppListActivity")
                    ),
                    Intent().setComponent(
                        ComponentName("com.oppo.safe", "com.oppo.safe.permission.startup.StartupAppListActivity")
                    ),
                    Intent().setComponent(
                        ComponentName("com.coloros.safecenter", "com.coloros.safecenter.startupapp.StartupAppListActivity")
                    )
                )
            )
            OemVendor.ONEPLUS -> tryLaunchIntents(
                context,
                listOf(
                    Intent().setComponent(
                        ComponentName("com.oneplus.security", "com.oneplus.security.chainlaunch.view.ChainLaunchAppListActivity")
                    ),
                    Intent().setComponent(
                        ComponentName("com.oplus.battery", "com.oplus.powermanager.fuelgaue.PowerControlActivity")
                    )
                )
            )
            OemVendor.VIVO -> tryLaunchIntents(
                context,
                listOf(
                    Intent().setComponent(
                        ComponentName("com.iqoo.secure", "com.iqoo.secure.ui.phoneoptimize.AddWhiteListActivity")
                    ),
                    Intent().setComponent(
                        ComponentName("com.vivo.permissionmanager", "com.vivo.permissionmanager.activity.BgStartUpManagerActivity")
                    ),
                    Intent().setComponent(
                        ComponentName("com.iqoo.secure", "com.iqoo.secure.ui.phoneoptimize.BgStartUpManager")
                    )
                )
            )
            OemVendor.HUAWEI_HONOR -> tryLaunchIntents(
                context,
                listOf(
                    Intent().setComponent(
                        ComponentName("com.huawei.systemmanager", "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity")
                    ),
                    Intent().setComponent(
                        ComponentName("com.huawei.systemmanager", "com.huawei.systemmanager.appcontrol.activity.StartupAppControlActivity")
                    ),
                    Intent().setComponent(
                        ComponentName("com.huawei.systemmanager", "com.huawei.systemmanager.optimize.process.ProtectActivity")
                    )
                )
            )
            OemVendor.ASUS -> tryLaunchIntents(
                context,
                listOf(
                    Intent().setComponent(
                        ComponentName("com.asus.mobilemanager", "com.asus.mobilemanager.autostart.AutoStartActivity")
                    ),
                    Intent().setComponent(
                        ComponentName("com.asus.mobilemanager", "com.asus.mobilemanager.entry.FunctionActivity")
                    )
                )
            )
            OemVendor.TRANSSION -> tryLaunchIntents(
                context,
                listOf(
                    Intent().setComponent(
                        ComponentName("com.transsion.phonemaster", "com.cyin.himgr.autostart.AutoStartActivity")
                    ),
                    Intent().setComponent(
                        ComponentName("com.transsion.phonemaster", "com.transsion.phonemaster.startupmanager.StartupManagerActivity")
                    )
                )
            )
            OemVendor.SAMSUNG -> openSamsungBatterySettings(context)
            OemVendor.OTHER -> openAppBatterySettings(context)
        }
    }

    fun openOemBatterySettings(context: Context): Boolean {
        return when (detectVendor()) {
            OemVendor.XIAOMI -> openBatterySaverSettings(context)
            OemVendor.SAMSUNG -> openSamsungBatterySettings(context)
            OemVendor.OPPO_REALME, OemVendor.ONEPLUS -> tryLaunchIntents(
                context,
                listOf(
                    Intent().setComponent(
                        ComponentName("com.oplus.battery", "com.oplus.powermanager.fuelgaue.PowerUsageModelActivity")
                    ),
                    Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                )
            )
            OemVendor.VIVO -> tryLaunchIntents(
                context,
                listOf(
                    Intent().setComponent(
                        ComponentName("com.vivo.abe", "com.vivo.applicationbehaviorengine.ui.ExcessivePowerManagerActivity")
                    ),
                    Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                )
            )
            OemVendor.HUAWEI_HONOR -> tryLaunchIntents(
                context,
                listOf(
                    Intent().setComponent(
                        ComponentName("com.huawei.systemmanager", "com.huawei.systemmanager.power.ui.HwPowerManagerActivity")
                    ),
                    Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                )
            )
            else -> {
                PermissionUtils.requestBatteryOptimizationExemption(context)
                true
            }
        }
    }

    fun openDontKillMyAppForDevice(context: Context) {
        val slug = detectVendor().dontKillSlug
        val url = if (slug.isNotEmpty()) {
            "https://dontkillmyapp.com/$slug"
        } else {
            "https://dontkillmyapp.com/"
        }
        try {
            val intent = Intent(Intent.ACTION_VIEW).apply {
                data = Uri.parse(url)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } catch (e: Exception) {
            Log.e(TAG, "Could not open browser", e)
        }
    }
    
    // Utilities
    
    private fun tryLaunchIntents(context: Context, intents: List<Intent>): Boolean {
        for (intent in intents) {
            try {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
                return true
            } catch (e: ActivityNotFoundException) {
                continue
            } catch (e: SecurityException) {
                continue
            }
        }
        // Last resort: open app settings
        return openAppBatterySettings(context)
    }
    
    private fun getSystemProperty(key: String): String? {
        return try {
            // BUG FIX: Pass as array to avoid the shell treating "getprop key" as a single
            // command name on Android 10+ (where Runtime.exec(String) splits on spaces
            // inconsistently across OEM kernels). Using array form is always safe.
            val process = Runtime.getRuntime().exec(arrayOf("getprop", key))
            BufferedReader(InputStreamReader(process.inputStream)).use { reader ->
                reader.readLine()?.takeIf { it.isNotBlank() }
            }
        } catch (e: Exception) {
            Log.d(TAG, "getSystemProperty($key) failed: ${e.message}")
            null
        }
    }
}
