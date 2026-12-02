package com.myval.app.data

import android.content.Context
import android.util.Log
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import uniffi.myval_ffi.FfiException

/**
 * Periodically refreshes saved Riot SSO cookies and tokens in the background so sessions
 * leverage Riot's sliding `ssid`/`csid`/`tdid` cookie lifetime across days or weeks instead
 * of requiring frequent manual WebView re-logins.
 */
class SessionKeepAliveWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        return try {
            val store = SecureSessionStore(applicationContext)
            val vault = store.loadVault()
            if (vault.accounts.isEmpty()) return Result.success()

            val engine = EngineHolder.get(applicationContext)
            var shouldRetryTransient = false

            for (account in vault.accounts) {
                val cookies = account.ssoCookies?.takeIf { it.isNotBlank() } ?: continue
                if (account.needsReauth) continue

                val outcome = runCatching {
                    engine.refreshSessionStateless(
                        cookieHeader = cookies,
                        userAgent = vault.webUserAgent,
                        fallbackRegion = account.region,
                        fallbackShard = account.shard,
                    )
                }

                outcome.onSuccess { bundle ->
                    if (bundle.session.puuid.equals(account.puuid, ignoreCase = true)) {
                        store.updateRefreshedCredentials(
                            puuid = account.puuid,
                            summary = bundle.session,
                            sessionJson = bundle.sessionJson,
                            mergedCookies = bundle.mergedCookies,
                        )
                        Log.d("MyValKeepAlive", "Background refresh kept session alive for ${bundle.session.riotId}")
                    }
                }.onFailure { err ->
                    if (err is FfiException.Unauthorized) {
                        store.markAccountNeedsReauth(account.puuid, needsReauth = true)
                        Log.w("MyValKeepAlive", "Background refresh saw expired cookies for ${account.riotId}")
                    } else {
                        shouldRetryTransient = true
                        Log.w("MyValKeepAlive", "Transient error keeping session alive for ${account.riotId}: ${err.message}")
                    }
                }
            }

            if (shouldRetryTransient) Result.retry() else Result.success()
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Log.w("MyValKeepAlive", "Unexpected error in SessionKeepAliveWorker: ${t.message}")
            Result.retry()
        }
    }

    companion object {
        private const val UNIQUE_WORK_NAME = "myval_session_keep_alive"

        fun schedule(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val request = PeriodicWorkRequestBuilder<SessionKeepAliveWorker>(
                repeatInterval = 6L,
                repeatIntervalTimeUnit = TimeUnit.HOURS,
                flexTimeInterval = 45L,
                flexTimeIntervalUnit = TimeUnit.MINUTES,
            )
                .setConstraints(constraints)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15L, TimeUnit.MINUTES)
                .build()
            WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
                UNIQUE_WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request,
            )
        }

        fun cancel(context: Context) {
            WorkManager.getInstance(context.applicationContext).cancelUniqueWork(UNIQUE_WORK_NAME)
        }
    }
}
