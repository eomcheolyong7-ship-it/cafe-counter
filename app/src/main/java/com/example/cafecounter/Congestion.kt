package com.example.cafecounter

import android.content.Context
import androidx.annotation.ColorRes
import androidx.annotation.StringRes
import kotlin.math.roundToInt

/** 혼잡도 단계. 색만으로 구분하지 않도록 항상 글자 라벨과 같이 쓴다. */
enum class CongestionLevel(
    @StringRes val labelRes: Int,
    @ColorRes val colorRes: Int
) {
    RELAXED(R.string.level_relaxed, R.color.level_relaxed),
    BUSY(R.string.level_busy, R.color.level_busy),
    CROWDED(R.string.level_crowded, R.color.level_crowded)
}

/**
 * 좌석 수 대비 현재 인원으로 혼잡도를 계산한다.
 *
 * 핵심: 누적 카운트가 아니라 **최근 [OCCUPANCY_WINDOW_MS] 안의 감지 건수**를 쓴다.
 * 누적 카운트는 초기화 이후 계속 쌓이기만 해서(며칠 지나면 좌석 수를 훌쩍 넘김)
 * "지금 혼잡한가"를 나타낼 수 없기 때문이다.
 */
object Congestion {

    /**
     * 좌석 점유 시간으로 보는 구간. 이 시간 안에 결제한 사람은 아직 식당에 있다고 본다.
     *
     * 학식 평균 식사 시간을 30분으로 잡았다. 길게 잡으면 이미 나간 사람까지 세어
     * 과대 추정되고, 짧게 잡으면 먹는 중인 사람이 빠져 과소 추정된다.
     */
    const val OCCUPANCY_WINDOW_MS = 30 * 60 * 1000L

    /** 이 비율을 "넘으면" 혼잡. */
    const val BUSY_RATIO = 1.0 / 2.0

    /** 이 비율을 "넘으면" 많이 혼잡. */
    const val CROWDED_RATIO = 2.0 / 3.0

    /**
     * 실제 이용자 중 이 앱으로 집계되는 사람의 비율 (0~1).
     *
     * 이 앱은 앱을 깐 사람의 결제만 센다. 100명이 먹어도 앱 사용자가 10명뿐이면
     * 10건만 잡히므로, 보정 없이는 막대가 항상 거의 비어 보인다.
     * 실제 이용자 수를 세어 보고 (앱 집계 건수 ÷ 실제 인원) 값을 넣으면
     * 추정 인원이 그만큼 보정된다. 1.0 이면 보정 없음.
     */
    const val PARTICIPATION_RATE = 1.0

    /** 가게 하나의 현재 혼잡 상태. */
    data class Status(
        val target: Target,
        /** 보정까지 끝난 현재 인원 추정치 */
        val estimatedPeople: Int,
        /** 좌석 수 대비 비율. 1.0 을 넘을 수도 있다(만석 초과). */
        val ratio: Double,
        val level: CongestionLevel,
        /**
         * 공유 저장소(모든 사람의 기록)를 기준으로 계산했는지.
         * false 면 이 폰에 쌓인 기록만 본 것이라 실제보다 한참 낮게 나온다.
         */
        val shared: Boolean
    )

    fun levelOf(ratio: Double): CongestionLevel = when {
        ratio > CROWDED_RATIO -> CongestionLevel.CROWDED
        ratio > BUSY_RATIO -> CongestionLevel.BUSY
        else -> CongestionLevel.RELAXED
    }

    /**
     * 가게별 현재 혼잡 상태를 [Targets.ALL] 순서대로 돌려준다.
     *
     * 먼저 공유 저장소에서 모든 사람의 기록을 받아오고(아이폰 웹 사용자 포함),
     * 실패하거나 설정이 없으면 이 폰의 기록만으로 계산한다.
     *
     * 네트워크와 파일을 쓰므로 UI 스레드에서 바로 부르지 말 것.
     */
    fun statuses(context: Context, now: Long = System.currentTimeMillis()): List<Status> {
        val since = now - OCCUPANCY_WINDOW_MS

        // 공유 저장소 기준 (키: Target.prefsKey)
        val sharedCounts = Sync.fetchRecentCounts(since)
        val isShared = sharedCounts != null

        // 로컬 기록 기준 (키: Target.displayName)
        val localCounts = if (isShared) {
            emptyMap()
        } else {
            DetectionLog.countsWithin(context, OCCUPANCY_WINDOW_MS, now)
        }

        return Targets.ALL.map { target ->
            val detected = if (isShared) {
                sharedCounts!![target.prefsKey] ?: 0
            } else {
                localCounts[target.displayName] ?: 0
            }
            val people = if (PARTICIPATION_RATE in 0.0..1.0 && PARTICIPATION_RATE > 0.0) {
                (detected / PARTICIPATION_RATE).roundToInt()
            } else {
                detected
            }
            val ratio = if (target.seats > 0) people.toDouble() / target.seats else 0.0
            Status(target, people, ratio, levelOf(ratio), isShared)
        }
    }
}
