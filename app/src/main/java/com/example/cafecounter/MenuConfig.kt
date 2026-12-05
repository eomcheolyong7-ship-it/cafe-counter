package com.example.cafecounter

/**
 * 식단표를 받아올 주소.
 *
 * GitHub Actions(.github/workflows/update-menu.yml)가 매주 menu/menu.json을
 * 갱신해서 저장소에 커밋해 두면, 앱은 그 raw 파일을 그대로 받아서 보여준다.
 *
 * 저장소 주소가 바뀌면 아래 세 값만 고치면 된다.
 */
object MenuConfig {
    private const val OWNER = "eomcheolyong7-ship-it"
    private const val REPO = "cafe-counter"
    private const val BRANCH = "main"

    val MENU_JSON_URL: String
        get() = "https://raw.githubusercontent.com/$OWNER/$REPO/$BRANCH/menu/menu.json"

    /** 위 값을 아직 안 바꿨는지 확인 (까먹고 그대로 빌드하는 걸 막기 위함). */
    val isConfigured: Boolean
        get() = OWNER.isNotBlank() && REPO.isNotBlank()
}
