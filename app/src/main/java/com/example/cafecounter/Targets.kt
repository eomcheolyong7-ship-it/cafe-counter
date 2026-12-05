package com.example.cafecounter

/**
 * 알림에서 찾을 키워드와, 화면에 표시할 가게 이름의 짝.
 *
 * @param keyword     결제 알림 본문에 찍히는 상호명 (가맹점명)
 * @param displayName 앱 화면에 보여줄 이름
 * @param prefsKey    카운트를 저장할 SharedPreferences 키 (서로 겹치지 않게)
 * @param seats       좌석 수. 혼잡도 막대의 100% 기준이 된다.
 */
data class Target(
    val keyword: String,
    val displayName: String,
    val prefsKey: String,
    val seats: Int
)

object Targets {

    /**
     * 가게를 추가하려면 이 목록에 한 줄만 더하면 된다.
     * prefsKey는 기존 것과 겹치지 않는 값으로 지정할 것.
     */
    val ALL = listOf(
        Target(keyword = "건강한 재단", displayName = "다래락", prefsKey = "count_daeraerak", seats = 378),
        Target(keyword = "부경대 소비자생활협동조합", displayName = "라일락", prefsKey = "count_lilac", seats = 242),
        Target(keyword = "타보로", displayName = "타보로", prefsKey = "count_tavoro", seats = 97)
    )

    /**
     * 공백을 모두 지운 상태로 비교한다.
     * 카드사/페이 앱마다 "부경대 소비자생활협동조합", "부경대소비자생활협동조합" 처럼
     * 띄어쓰기가 다르게 찍히는 경우가 있어서, 공백 차이로 놓치는 것을 막기 위함.
     */
    fun matches(target: Target, text: String): Boolean {
        val flatText = text.replace(" ", "")
        val flatKeyword = target.keyword.replace(" ", "")
        return flatText.contains(flatKeyword)
    }
}
