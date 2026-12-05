package com.example.cafecounter

import android.content.Context
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/**
 * 감지 기록을 앱 내부 저장소에 조용히 쌓아 두는 곳.
 *
 * 화면에는 어디에도 표시하지 않는다 (관리자 모드에도 넣지 않음). 카운트 숫자만으로는
 * "언제 몰렸는지"를 알 수 없어서, 나중에 시간대별 혼잡도를 계산하려면 건별 시각이
 * 필요하기 때문에 남긴다.
 *
 * 알림 원문은 저장하지 않는다. 원문에는 금액·사람 이름 등 다른 앱의 알림 내용이
 * 섞여 들어오는데, 혼잡도 분석에 필요한 건 시각과 가게 이름뿐이다.
 *
 * source 로 들어온 경로를 구분해 둔다:
 *   "auto"     — 알림 감지
 *   "auto-dup" — 알림이 감지됐지만 같은 결제의 중복 알림으로 보고 세지 않은 건 (delta 0)
 *   "manual"   — 사용자가 직접 기록
 *   "admin"    — 관리자 모드에서 보정
 * 혼잡도를 계산할 때는 auto/manual 만 쓰면 된다.
 * auto-dup 은 delta 가 0 이라 카운트에 영향이 없고, 중복 제거가 실제로
 * 얼마나 걸러내고 있는지 확인하는 용도로만 남는다.
 *
 * 저장 위치: /data/data/com.example.cafecounter/files/detections.jsonl
 * (앱 전용 영역이라 다른 앱이 읽을 수 없고, 앱을 삭제하면 같이 지워진다)
 */
object DetectionLog {

    private const val FILE_NAME = "detections.jsonl"

    // 무한정 커지지 않도록 상한을 두고, 넘으면 최근 것만 남긴다.
    private const val MAX_LINES = 5000
    private const val TRIM_TO = 4000

    // 알림이 연달아 올 수 있으므로 파일 쓰기는 전용 스레드 하나에서 순서대로 처리한다.
    private val writer = Executors.newSingleThreadExecutor()

    private val timeFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.KOREA)

    /** 감지 1건을 기록한다. 호출한 쪽을 블로킹하지 않는다. */
    fun append(context: Context, target: Target, source: String, delta: Int = 1) {
        val now = System.currentTimeMillis()
        val appContext = context.applicationContext

        writer.execute {
            try {
                val line = buildString {
                    append("{\"ts\":").append(now)
                    append(",\"time\":\"").append(timeFormat.format(Date(now))).append('"')
                    append(",\"store\":\"").append(escape(target.displayName)).append('"')
                    append(",\"keyword\":\"").append(escape(target.keyword)).append('"')
                    append(",\"source\":\"").append(escape(source)).append('"')
                    append(",\"delta\":").append(delta)
                    append("}")
                }

                val file = File(appContext.filesDir, FILE_NAME)
                file.appendText(line + "\n")

                trimIfNeeded(file)
            } catch (e: Exception) {
                // 기록 실패가 카운트 동작을 막아서는 안 되므로 조용히 넘어간다.
            }
        }
    }

    /** 기록 전체를 돌려준다. 화면 표시용이 아니라, 나중에 혼잡도 계산용. */
    fun readAll(context: Context): List<String> {
        val file = File(context.applicationContext.filesDir, FILE_NAME)
        if (!file.exists()) return emptyList()
        return try {
            file.readLines().filter { it.isNotBlank() }
        } catch (e: Exception) {
            emptyList()
        }
    }

    /**
     * 최근 [windowMs] 밀리초 안에 들어온 감지 건수를 가게 이름별로 센다.
     *
     * 혼잡도 막대는 "지금 몇 명이 앉아 있나"를 보여줘야 하는데, 누적 카운트는
     * 초기화 이후 계속 쌓이기만 해서 그 용도로 쓸 수 없다. 그래서 카운트 대신
     * 이 기록에서 최근 구간만 잘라 쓴다. 식사 시간(=좌석 점유 시간)만큼의
     * 창을 잡으면, 그 안의 결제 건수가 현재 앉아 있는 인원의 추정치가 된다.
     *
     * 집계에 넣는 것:
     *   - source "auto"(알림 감지), "manual"(직접 기록) 의 delta 양수 건만
     * 빼는 것:
     *   - "auto-dup" (중복 알림, delta 0)
     *   - "admin" (관리자 보정 — 실제 입장 시점과 무관해서 현재 인원 추정에 부적합)
     *
     * 기록은 시간순으로 쌓이므로 뒤에서부터 읽다가 창을 벗어나는 순간 멈춘다.
     * 파일이 수천 줄이어도 최근 몇 건만 보고 끝난다.
     */
    fun countsWithin(
        context: Context,
        windowMs: Long,
        now: Long = System.currentTimeMillis()
    ): Map<String, Int> {
        val since = now - windowMs
        val counts = mutableMapOf<String, Int>()
        val lines = readAll(context)

        for (i in lines.indices.reversed()) {
            val obj = try {
                JSONObject(lines[i])
            } catch (e: Exception) {
                continue // 깨진 줄 하나 때문에 전체가 멈추지 않도록
            }

            val ts = obj.optLong("ts", 0L)
            if (ts < since) break      // 여기서부터 앞은 전부 더 오래된 기록
            if (ts > now) continue     // 기기 시계가 조정된 경우의 미래 기록은 건너뜀

            val delta = obj.optInt("delta", 0)
            if (delta <= 0) continue

            val source = obj.optString("source", "")
            if (source != "auto" && source != "manual") continue

            val store = obj.optString("store", "")
            if (store.isEmpty()) continue

            counts[store] = (counts[store] ?: 0) + delta
        }
        return counts
    }

    /** 기록을 모두 지운다. */
    fun clear(context: Context) {
        val appContext = context.applicationContext
        writer.execute {
            try {
                File(appContext.filesDir, FILE_NAME).delete()
            } catch (e: Exception) {
                // 무시
            }
        }
    }

    private fun trimIfNeeded(file: File) {
        val lines = file.readLines()
        if (lines.size <= MAX_LINES) return
        // 한 줄씩 깎지 않고, 상한을 넘을 때 한 번에 최근 TRIM_TO 건만 남긴다.
        val kept = lines.takeLast(TRIM_TO)
        file.writeText(kept.joinToString("\n", postfix = "\n"))
    }

    private fun escape(s: String): String =
        s.replace("\\", "\\\\").replace("\"", "\\\"")
}
