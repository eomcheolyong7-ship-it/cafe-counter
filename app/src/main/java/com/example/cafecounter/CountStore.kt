package com.example.cafecounter

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import androidx.core.app.NotificationManagerCompat

/** 수집 방식. */
enum class CollectMode { AUTO, MANUAL }

/**
 * 카운트 값과 수집 방식 설정을 한 곳에서 관리한다.
 * 알림 리스너, 일반 화면, 관리자 화면이 모두 이걸 통해 읽고 쓴다.
 */
object CountStore {

    const val PREFS_NAME = "cafe_counter_prefs"
    const val ACTION_COUNT_UPDATED = "com.example.cafecounter.COUNT_UPDATED"

    private const val KEY_MODE = "collect_mode"

    /**
     * 중복 감지로 보는 시간 창(밀리초).
     *
     * 결제 한 건에 대해 알림이 여러 개 뜨는 경우가 있다.
     * (예: 동백전 앱 푸시 + 농협 결제 문자 — 같은 결제인데 알림은 2개)
     * 같은 가게 키워드가 이 시간 안에 다시 감지되면 같은 결제로 보고 세지 않는다.
     *
     * 값을 키우면 중복은 더 확실히 걸러지지만, 짧은 간격의 "진짜 두 번 결제"
     * (친구 것까지 연달아 결제하는 경우 등)도 한 번으로 세는 쪽으로 기울어진다.
     * 60초는 알림 도착 지연은 흡수하면서 연속 결제는 어느 정도 살리는 타협점.
     */
    const val DEDUP_WINDOW_MS = 60_000L

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private fun lastAutoKey(target: Target) = "last_auto_ts_${target.prefsKey}"

    // ---- 카운트 ----

    fun get(context: Context, target: Target): Int =
        prefs(context).getInt(target.prefsKey, 0)

    /**
     * 카운트를 delta 만큼 조정하고 감지 기록을 남긴다.
     * 0 밑으로는 내려가지 않는다.
     *
     * @param source "auto"(알림 감지) / "manual"(사용자 직접 기록) / "admin"(관리자 보정)
     */
    fun adjust(context: Context, target: Target, delta: Int, source: String) {
        val p = prefs(context)
        val next = (p.getInt(target.prefsKey, 0) + delta).coerceAtLeast(0)
        p.edit().putInt(target.prefsKey, next).apply()

        DetectionLog.append(context, target, source, delta)

        // 실제로 사람이 한 명 들어온 건만 공유 저장소로 보낸다.
        // admin(관리자 보정)은 실제 입장 시점과 무관하고, 음수 조정도 보낼 게 없다.
        if (delta > 0 && (source == "auto" || source == "manual")) {
            Sync.postDetection(context, target, System.currentTimeMillis())
        }

        notifyUpdated(context)
    }

    /**
     * 알림 감지로 들어온 1건을 중복 검사 후 반영한다.
     *
     * 같은 가게에 대해 [DEDUP_WINDOW_MS] 안에 이미 감지된 적이 있으면
     * 같은 결제에 대한 중복 알림으로 보고 카운트하지 않는다.
     * (세지 않은 건도 source "auto-dup", delta 0 으로 기록은 남겨 둔다 —
     *  나중에 중복이 실제로 얼마나 걸러졌는지 확인할 수 있게.)
     *
     * 중복으로 판정된 경우 마지막 감지 시각을 갱신하지 않는다.
     * 그래야 알림이 3개 이상 몰려 와도 창이 계속 밀리지 않고,
     * 첫 알림 기준 [DEDUP_WINDOW_MS] 가 지나면 다음 결제를 정상적으로 센다.
     *
     * @return 실제로 카운트에 반영됐으면 true, 중복으로 걸러졌으면 false
     */
    @Synchronized
    fun recordAutoDetection(
        context: Context,
        target: Target,
        now: Long = System.currentTimeMillis()
    ): Boolean {
        val p = prefs(context)
        val key = lastAutoKey(target)
        val last = p.getLong(key, 0L)

        // now < last 인 경우(기기 시계가 뒤로 조정된 상황)도 창 밖으로 본다.
        val withinWindow = last > 0L && now >= last && now - last < DEDUP_WINDOW_MS
        if (withinWindow) {
            DetectionLog.append(context, target, source = "auto-dup", delta = 0)
            return false
        }

        p.edit().putLong(key, now).apply()
        adjust(context, target, delta = 1, source = "auto")
        return true
    }

    fun resetAll(context: Context) {
        val editor = prefs(context).edit()
        for (target in Targets.ALL) {
            editor.putInt(target.prefsKey, 0)
            // 중복 판정 기준 시각도 같이 비운다.
            // 안 비우면 초기화 직후 들어온 결제가 중복으로 오인돼 누락될 수 있다.
            editor.remove(lastAutoKey(target))
        }
        editor.apply()
        // 카운트와 감지 기록이 어긋나지 않도록 기록도 같이 비운다.
        DetectionLog.clear(context)
        notifyUpdated(context)
    }

    fun notifyUpdated(context: Context) {
        val appContext = context.applicationContext
        appContext.sendBroadcast(
            Intent(ACTION_COUNT_UPDATED).setPackage(appContext.packageName)
        )
    }

    // ---- 수집 방식 ----

    /**
     * 실제로 적용되는 수집 방식.
     *
     * 사용자가 설정에서 직접 고른 적이 있으면 그 값을 쓴다.
     * 아직 고른 적이 없으면 알림 접근 권한 상태를 보고 정한다 —
     * 권한이 없으면 자동 감지가 불가능하므로 수동으로 시작한다.
     */
    fun mode(context: Context): CollectMode {
        val stored = prefs(context).getString(KEY_MODE, null)
        if (stored != null) {
            return runCatching { CollectMode.valueOf(stored) }.getOrDefault(CollectMode.MANUAL)
        }
        return if (isNotificationAccessGranted(context)) CollectMode.AUTO else CollectMode.MANUAL
    }

    fun setMode(context: Context, mode: CollectMode) {
        prefs(context).edit().putString(KEY_MODE, mode.name).apply()
    }

    /** 사용자가 설정에서 직접 방식을 고른 적이 있는지. */
    fun isModeChosenByUser(context: Context): Boolean =
        prefs(context).getString(KEY_MODE, null) != null

    /** 알림 접근 권한이 켜져 있는지. */
    fun isNotificationAccessGranted(context: Context): Boolean =
        NotificationManagerCompat.getEnabledListenerPackages(context.applicationContext)
            .contains(context.applicationContext.packageName)
}
