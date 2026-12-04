package com.clearway.tv

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.media.tv.TvContract
import android.media.tv.TvInputInfo
import android.media.tv.TvInputManager
import android.net.Uri
import android.provider.Settings
import android.util.Log
import android.widget.Toast

data class HdmiInputInfo(val id: String, val label: String, val state: String)
data class LaunchableAppInfo(val packageName: String, val label: String, val canUninstall: Boolean = false)

object InputSwitcher {
    private const val TAG = "Clearway"
    private val HANDLERS = listOf(null, "com.mediatek.wwtv.tvcenter")

    private fun hdmiInputs(context: Context): List<TvInputInfo> {
        val tim = context.getSystemService(Context.TV_INPUT_SERVICE) as? TvInputManager
            ?: return emptyList()
        // parentId == null skips CEC child inputs and keeps physical HDMI ports.
        return tim.tvInputList.filter { it.type == TvInputInfo.TYPE_HDMI && it.parentId == null }
    }

    fun listHdmiInputs(context: Context): List<HdmiInputInfo> {
        val tim = context.getSystemService(Context.TV_INPUT_SERVICE) as? TvInputManager ?: return emptyList()
        return hdmiInputs(context).sortedBy { it.id }.map { info ->
            val st = try {
                when (tim.getInputState(info.id)) {
                    TvInputManager.INPUT_STATE_CONNECTED -> "connected"
                    TvInputManager.INPUT_STATE_CONNECTED_STANDBY -> "standby"
                    TvInputManager.INPUT_STATE_DISCONNECTED -> "disconnected"
                    else -> "unknown"
                }
            } catch (_: Exception) {
                "unknown"
            }
            HdmiInputInfo(info.id, info.loadLabel(context).toString().trim(), st)
        }
    }

    fun listLaunchableApps(context: Context): List<LaunchableAppInfo> {
        val pm = context.packageManager
        val selfPkg = context.packageName
        val found = LinkedHashMap<String, LaunchableAppInfo>()
        val intents = listOf(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER),
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER),
        )
        for (intent in intents) {
            val matches = runCatching { pm.queryIntentActivities(intent, 0) }.getOrDefault(emptyList())
            for (ri in matches) {
                val ai = ri.activityInfo ?: continue
                val pkg = ai.packageName ?: continue
                if (pkg == selfPkg || pkg in found) continue
                val label = runCatching { ri.loadLabel(pm).toString().trim() }.getOrNull().orEmpty().ifEmpty { pkg }
                val flags = ai.applicationInfo?.flags ?: 0
                val canUninstall = (flags and ApplicationInfo.FLAG_SYSTEM) == 0
                found[pkg] = LaunchableAppInfo(pkg, label, canUninstall)
            }
        }
        return found.values.sortedBy { it.label.lowercase() }
    }

    fun uninstallApp(context: Context, packageName: String) {
        val intent = Intent(Intent.ACTION_DELETE, Uri.parse("package:$packageName")).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(intent) }.onFailure {
            Log.w(TAG, "Uninstall launch failed for $packageName", it)
            Toast.makeText(context, "Uninstall not available on this device", Toast.LENGTH_SHORT).show()
        }
    }

    fun logInputs(context: Context) {
        val tim = context.getSystemService(Context.TV_INPUT_SERVICE) as? TvInputManager
        if (tim == null) {
            Log.w(TAG, "No TvInputManager on this device")
            return
        }
        tim.tvInputList.forEach {
            Log.i(
                TAG,
                "input id=${it.id} label='${it.loadLabel(context)}' type=${it.type} passthrough=${it.isPassthroughInput} parent=${it.parentId}",
            )
        }
    }

    internal fun resolveInputId(context: Context, hdmi: TileAction.Hdmi): String? {
        hdmi.inputIdOverride?.takeIf { it.isNotBlank() && !it.equals("null", ignoreCase = true) }?.let { return it }
        val inputs = hdmiInputs(context)
        val wanted = "hdmi${hdmi.port}"
        fun norm(info: TvInputInfo) = info.loadLabel(context).toString().lowercase().replace(" ", "")

        return inputs.firstOrNull { norm(it) == wanted }?.id
            ?: inputs.firstOrNull { norm(it).startsWith(wanted) }?.id
            ?: inputs.sortedBy { it.id }.getOrNull(hdmi.port - 1)?.id
    }

    fun switchTo(context: Context, hdmi: TileAction.Hdmi, label: String) {
        val inputId = resolveInputId(context, hdmi)
        if (inputId == null) {
            Log.w(TAG, "No input found for $label (HDMI ${hdmi.port})")
            toast(context, "Couldn't find $label")
            return
        }
        val uri = TvContract.buildChannelUriForPassthroughInput(inputId)
        for (pkg in HANDLERS) {
            val intent = Intent(Intent.ACTION_VIEW, uri).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                if (pkg != null) setPackage(pkg)
            }
            try {
                context.startActivity(intent)
                Log.i(TAG, "Switched to $label ($inputId) via ${pkg ?: "default"}")
                InputMonitor.activeInputId = inputId
                return
            } catch (e: ActivityNotFoundException) {
                Log.w(TAG, "No handler ${pkg ?: "(default)"} for $uri")
            } catch (e: SecurityException) {
                Log.w(TAG, "Handler ${pkg ?: "(default)"} refused $uri", e)
            }
        }
        toast(context, "Couldn't switch to $label")
    }

    fun launchApp(context: Context, packageName: String, label: String) {
        InputMonitor.markLeavingForNonInput()
        val pm = context.packageManager
        val intent = pm.getLeanbackLaunchIntentForPackage(packageName)
            ?: pm.getLaunchIntentForPackage(packageName)
        if (intent == null) {
            Log.w(TAG, "No launch intent for $packageName")
            toast(context, "Couldn't open $label")
            return
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(intent)
            Prefs.lastInputId = "app:$packageName"
            Log.i(TAG, "Launched app $label ($packageName)")
        } catch (e: Exception) {
            Log.w(TAG, "Failed to launch $packageName", e)
            toast(context, "Couldn't open $label")
        }
    }

    fun openSettings(context: Context) {
        InputMonitor.markLeavingForNonInput()
        try {
            context.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: ActivityNotFoundException) {
            toast(context, "Couldn't open Settings")
        }
    }

    private fun toast(context: Context, msg: String) =
        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
}
