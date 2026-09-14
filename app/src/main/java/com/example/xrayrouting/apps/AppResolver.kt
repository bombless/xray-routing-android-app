package com.example.xrayrouting.apps

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.util.Log

class AppResolver(private val context: Context) {
    private val packageManager = context.packageManager

    @Volatile
    private var uidToPackages: Map<Int, List<String>>? = null

    fun resolve(uid: Int): ObservedApp? {
        Log.d(TAG, "resolve ENTER uid=$uid")

        val packages = resolvePackages(uid)
        Log.d(TAG, "APP_RESOLVE_PACKAGES uid=$uid packages=$packages")
        if (packages.isEmpty()) {
            Log.w(TAG, "APP_RESOLVE_FAILED uid=$uid reason=NO_PACKAGE_FOR_UID")
            return null
        }

        val appName = packages.firstNotNullOfOrNull { packageName ->
            runCatching {
                val info = packageManager.getApplicationInfo(packageName, 0)
                packageManager.getApplicationLabel(info).toString()
            }.onFailure {
                Log.e(
                    TAG,
                    "APP_RESOLVE_PACKAGE_INFO_FAILED uid=$uid package=$packageName " +
                        "exception=${it.javaClass.name}: ${it.message}",
                )
            }.getOrNull()
        } ?: packages.first()

        Log.i(
            TAG,
            "APP_RESOLVE_SUCCESS uid=$uid package=${packages.joinToString(",")} appName=$appName",
        )
        return ObservedApp(
            uid = uid,
            packageNames = packages,
            appName = appName,
            routingMode = com.example.xrayrouting.routing.RoutingMode.DIRECT,
            lastSeen = System.currentTimeMillis(),
            connectionCount = 1,
        )
    }

    private fun resolvePackages(uid: Int): List<String> {
        val direct = runCatching {
            packageManager.getPackagesForUid(uid)?.toList().orEmpty()
        }.onFailure {
            Log.e(
                TAG,
                "APP_RESOLVE_PACKAGES_QUERY_FAILED uid=$uid " +
                    "exception=${it.javaClass.name}: ${it.message}",
            )
        }.getOrDefault(emptyList())

        if (direct.isNotEmpty()) {
            Log.d(TAG, "APP_RESOLVE_DIRECT_HIT uid=$uid packages=$direct")
            return direct
        }

        Log.w(TAG, "APP_RESOLVE_DIRECT_MISS uid=$uid; rebuilding installed-app UID index")
        val index = uidToPackages ?: synchronized(this) {
            uidToPackages ?: buildUidIndex().also { uidToPackages = it }
        }
        return index[uid].orEmpty()
    }

    private fun buildUidIndex(): Map<Int, List<String>> {
        val applications = runCatching {
            packageManager.getInstalledApplications(PackageManager.MATCH_ALL)
        }.onFailure {
            Log.e(
                TAG,
                "APP_RESOLVE_INDEX_BUILD_FAILED exception=${it.javaClass.name}: ${it.message}",
            )
        }.getOrDefault(emptyList())

        val index = applications
            .asSequence()
            .filter { it.uid >= 0 && !it.packageName.isNullOrBlank() }
            .groupBy(ApplicationInfo::uid) { it.packageName }
            .mapValues { (_, packages) -> packages.distinct().sorted() }

        Log.i(
            TAG,
            "APP_RESOLVE_INDEX_READY applications=${applications.size} uids=${index.size}",
        )
        return index
    }

    companion object {
        private const val TAG = "AppResolver"
    }
}
