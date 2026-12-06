package com.example.cafecounter

import android.content.Context
import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import java.util.UUID
import java.util.concurrent.Executors

/**
 * 공유 저장소(Firebase)와 주고받는 부분.
 *
 * 올리는 것: 결제 감지 1건 = { s: 가게id, t: 시각, d: 기기id }
 * 받는 것:   최근 구간의 전체 기록 (모든 사람 것) → 혼잡도 계산에 사용
 *
 * 설계 메모
 * - 알림 원문이나 금액은 올리지 않는다. 어느 가게에서 언제 결제가 있었는지만 보낸다.
 * - 기기 id 는 설치할 때 한 번 만든 임의의 값이다. 계정이나 전화번호와 무관하고,
 *   같은 사람이 중복으로 세어지는지 확인하는 용도로만 쓴다.
 * - 네트워크가 끊겨 있으면 보낼 기록을 파일에 쌓아 두었다가 다음 기회에 같이 보낸다.
 *   학식당 지하나 엘리베이터에서 결제하면 전송이 실패하는데, 그 건을 잃지 않기 위함.
 */
object Sync {

    private const val PREFS_DEVICE_ID = "sync_device_id"
    private const val OUTBOX_FILE = "sync_outbox.jsonl"
    private const val TIMEOUT_MS = 8000

    // 전송은 순서대로, 한 번에 하나씩. 알림이 연달아 와도 섞이지 않게.
    private val sender = Executors.newSingleThreadExecutor()

    /** 이 설치본의 임의 식별자. 처음 호출할 때 만들어 저장한다. */
    fun deviceId(context: Context): String {
        val prefs = context.applicationContext
            .getSharedPreferences(CountStore.PREFS_NAME, Context.MODE_PRIVATE)
        val existing = prefs.getString(PREFS_DEVICE_ID, null)
        if (existing != null) return existing

        val fresh = UUID.randomUUID().toString()
        prefs.edit().putString(PREFS_DEVICE_ID, fresh).apply()
        return fresh
    }

    /**
     * 감지 1건을 공유 저장소로 보낸다. 호출한 쪽을 블로킹하지 않는다.
     * 실패하면 보낼 목록(outbox)에 쌓아 두고 다음에 다시 시도한다.
     */
    fun postDetection(context: Context, target: Target, timestamp: Long) {
        if (!SyncConfig.isEnabled) return

        val appContext = context.applicationContext
        val body = JSONObject()
            .put("s", target.prefsKey)
            .put("t", timestamp)
            .put("d", deviceId(appContext))
            .put("v", 1)
            .toString()

        sender.execute {
            if (!send(body)) {
                appendOutbox(appContext, body)
            } else {
                // 전송에 성공했다는 건 지금 네트워크가 된다는 뜻이니,
                // 밀려 있던 것도 이 참에 같이 보낸다.
                flushOutbox(appContext)
            }
        }
    }

    /**
     * 관리자 모드에서 쓰는 보정 기록.
     *
     * 1건=+1 이 아니라 임의의 값([delta], 음수 가능)을 올려서, 다음 집계 때
     * 모두의 "최근 30분" 합계에 그만큼 더하거나 뺀다. 과거 기록을 고치는 게
     * 아니라 지금 시각으로 보정 기록 하나를 새로 추가하는 방식이라, 이 보정도
     * 시간이 지나면(30분 뒤) 다른 기록처럼 자연히 창에서 빠진다.
     *
     * [onDone] 은 전송 성공/실패와 무관하게 메인 스레드에서 한 번 불린다
     * (호출한 쪽에서 화면을 다시 그리는 용도).
     */
    fun postCorrection(context: Context, target: Target, delta: Int, onDone: () -> Unit = {}) {
        val appContext = context.applicationContext
        val main = Handler(Looper.getMainLooper())

        if (!SyncConfig.isEnabled) {
            main.post(onDone)
            return
        }

        val body = JSONObject()
            .put("s", target.prefsKey)
            .put("t", System.currentTimeMillis())
            .put("d", deviceId(appContext))
            .put("v", delta)
            .toString()

        sender.execute {
            if (!send(body)) {
                appendOutbox(appContext, body)
            } else {
                flushOutbox(appContext)
            }
            main.post(onDone)
        }
    }

    /** 밀려 있던 기록을 다시 보낸다. 앱을 열 때 호출한다. */
    fun retryPending(context: Context) {
        if (!SyncConfig.isEnabled) return
        val appContext = context.applicationContext
        sender.execute { flushOutbox(appContext) }
    }

    /**
     * [sinceTs] 이후의 전체 기록을 가게별로 세어 돌려준다.
     * 키는 Target.prefsKey.
     *
     * 네트워크를 쓰므로 반드시 백그라운드 스레드에서 호출할 것.
     * 실패하면 null 을 돌려준다 (호출한 쪽에서 로컬 기록으로 대체).
     */
    fun fetchRecentCounts(sinceTs: Long): Map<String, Int>? {
        if (!SyncConfig.isEnabled) return null

        return try {
            val text = httpGet(SyncConfig.recentEventsUrl) ?: return null
            // 결과가 없으면 Firebase 는 "null" 을 돌려준다.
            if (text.isBlank() || text.trim() == "null") return emptyMap()

            val root = JSONObject(text)
            val counts = mutableMapOf<String, Int>()
            val keys = root.keys()
            while (keys.hasNext()) {
                val event = root.optJSONObject(keys.next()) ?: continue
                val store = event.optString("s", "")
                if (store.isEmpty()) continue
                // 최근 N건을 받아온 것이므로, 30분 구간으로 거르는 건 여기서 한다.
                if (event.optLong("t", 0L) < sinceTs) continue
                // v 가 없는 옛 기록은 감지 1건=+1 로 본다. 관리자 보정은 음수일 수 있다.
                val delta = event.optInt("v", 1)
                counts[store] = (counts[store] ?: 0) + delta
            }
            counts.mapValues { (_, v) -> v.coerceAtLeast(0) }
        } catch (e: Exception) {
            null
        }
    }

    // ---- 내부 ----

    private fun send(body: String): Boolean {
        return try {
            val conn = (URL(SyncConfig.eventsUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = TIMEOUT_MS
                readTimeout = TIMEOUT_MS
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }
            conn.outputStream.use { it.write(body.toByteArray(StandardCharsets.UTF_8)) }
            val ok = conn.responseCode in 200..299
            conn.disconnect()
            ok
        } catch (e: Exception) {
            false
        }
    }

    private fun httpGet(url: String): String? {
        return try {
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = TIMEOUT_MS
                readTimeout = TIMEOUT_MS
            }
            val text = if (conn.responseCode in 200..299) {
                conn.inputStream.bufferedReader(StandardCharsets.UTF_8).use { it.readText() }
            } else {
                null
            }
            conn.disconnect()
            text
        } catch (e: Exception) {
            null
        }
    }

    private fun outboxFile(context: Context) = File(context.filesDir, OUTBOX_FILE)

    private fun appendOutbox(context: Context, body: String) {
        try {
            val file = outboxFile(context)
            // 한없이 쌓이지 않도록 상한을 둔다.
            if (file.exists() && file.length() > 256 * 1024) return
            file.appendText(body.replace("\n", " ") + "\n")
        } catch (e: Exception) {
            // 쌓아 두기에 실패해도 앱 동작을 막지는 않는다.
        }
    }

    /**
     * 밀려 있던 것을 하나씩 보내고, 성공한 것만 목록에서 뺀다.
     * 중간에 다시 실패하면 남은 것은 그대로 두고 멈춘다 (다음 기회에 재시도).
     */
    private fun flushOutbox(context: Context) {
        val file = outboxFile(context)
        if (!file.exists()) return

        val lines = try {
            file.readLines().filter { it.isNotBlank() }
        } catch (e: Exception) {
            return
        }
        if (lines.isEmpty()) {
            file.delete()
            return
        }

        val remaining = mutableListOf<String>()
        var stopped = false
        for (line in lines) {
            if (stopped) {
                remaining.add(line)
                continue
            }
            if (!send(line)) {
                stopped = true
                remaining.add(line)
            }
        }

        try {
            if (remaining.isEmpty()) file.delete()
            else file.writeText(remaining.joinToString("\n", postfix = "\n"))
        } catch (e: Exception) {
            // 무시
        }
    }
}
