package com.example.xrayrouting.apps

import android.content.Context
import android.util.Log

class AppResolver(private val context: Context) {
    fun resolve(uid: Int): ObservedApp? {
        Log.d(TAG, "resolve ENTER uid=$uid")
        val packages = context.packageManager.getPackagesForUid(uid)?.toList().orEmpty()
        Log.d(TAG, "packagesForUid uid=$uid packages=$packages")
        if (packages.isEmpty()) {
            Log.w(TAG, "no packages found for uid=$uid")
            return null
        }
        val appName = packages.firstNotNullOfOrNull { packageName ->
            runCatching {
                val info = context.packageManager.getApplicationInfo(packageName, 0)
                context.packageManager.getApplicationLabel(info).toString()
            }.onFailure {
                Log.e(TAG, "resolve FAILED uid=$uid exception=${it.javaClass.name}: ${it.message}")
            }.getOrNull()
        } ?: packages.first()
        Log.d(TAG, "resolved uid=$uid package=${packages.first()} appName=$appName")
        return ObservedApp(
            uid = uid,
            packageNames = packages,
            appName = appName,
            routingMode = com.example.xrayrouting.routing.RoutingMode.DIRECT,
            lastSeen = System.currentTimeMillis(),
            connectionCount = 1,
        )
    }

    companion object {
        private const val TAG = "AppResolver"
    }
}
