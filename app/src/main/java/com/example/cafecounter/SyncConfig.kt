package com.example.cafecounter

/**
 * 안드로이드 앱과 아이폰 웹 버전이 같이 쓰는 공유 저장소(Firebase Realtime Database) 주소.
 *
 * 여기에 결제 감지 기록을 올리고, 혼잡도를 계산할 때 전체 기록을 받아온다.
 * 그래야 "안드로이드로 결제한 사람"이 "아이폰으로 보는 사람"의 화면에도 반영된다.
 *
 * Firebase 콘솔 > Realtime Database 상단에 나오는 주소를 그대로 넣으면 된다.
 * 끝에 슬래시(/)는 붙이지 말 것.
 *
 * 비워 두면 공유 기능이 꺼지고, 이 폰에 쌓인 기록만으로 혼잡도를 계산한다
 * (앱 자체는 그대로 동작한다).
 */
object SyncConfig {

    const val DATABASE_URL = "https://cafe-counter-default-rtdb.asia-southeast1.firebasedatabase.app"

    /** 주소가 채워져 있는지. 비어 있으면 로컬 기록만 쓴다. */
    val isEnabled: Boolean
        get() = DATABASE_URL.isNotBlank()

    /** 감지 기록 1건을 올리는 주소. */
    val eventsUrl: String
        get() = "${DATABASE_URL.trimEnd('/')}/events.json"

    /** 한 번에 받아올 최근 기록 수. 30분 안에 이보다 많이 찍히는 일은 사실상 없다. */
    const val RECENT_LIMIT = 500

    /**
     * 최근 기록을 받아오는 주소.
     *
     * `orderBy="$key"` 로 정렬해 마지막 [RECENT_LIMIT] 건만 받는다.
     * Firebase 가 만드는 키는 만들어진 순서대로 정렬되므로, 이렇게 하면
     * "가장 최근 N건"이 된다. 시각으로 거르는 건 받아온 뒤에 앱에서 한다.
     *
     * 시각(t)으로 바로 거르지 않는 이유: 그러려면 DB 규칙에 .indexOn 을 넣어야
     * 하는데, 그 설정이 빠져 있으면 조회 자체가 실패한다. $key 는 별도 설정 없이
     * 항상 정렬 가능해서, 규칙을 건드리지 않아도 동작한다.
     */
    val recentEventsUrl: String
        get() = "${DATABASE_URL.trimEnd('/')}/events.json" +
                "?orderBy=%22%24key%22&limitToLast=$RECENT_LIMIT"
}
