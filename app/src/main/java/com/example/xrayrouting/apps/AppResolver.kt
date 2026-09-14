package com.example.xrayrouting.apps

import android.content.Context

class AppResolver(private val context: Context) {
    fun resolve(uid: Int): ObservedApp? {
        val packages = context.packageManager.getPackagesForUid(uid)?.toList().orEmpty()
        if (packages.isEmpty()) return null
        val appName = packages.firstNotNullOfOrNull { packageName ->
            runCatching {
                val info = context.packageManager.getApplicationInfo(packageName, 0)
                context.packageManager.getApplicationLabel(info).toString()
            }.getOrNull()
        } ?: packages.first()
        return ObservedApp(
            uid = uid,
            packageNames = packages,
            appName = appName,
            routingMode = com.example.xrayrouting.routing.RoutingMode.DIRECT,
            lastSeen = System.currentTimeMillis(),
            connectionCount = 1,
        )
    }
}
