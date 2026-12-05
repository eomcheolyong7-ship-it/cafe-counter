package com.example.cafecounter

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/**
 * 기기에 뜨는 모든 알림의 텍스트를 읽어, Targets.ALL 의 키워드가 포함돼 있으면
 * 해당 가게의 카운트를 1 올린다.
 *
 * 설정 > 앱 > 특수 접근 권한 > 알림 접근 에서 이 앱을 수동으로 켜야 동작한다.
 * (런타임 권한 팝업으로는 받을 수 없는 권한)
 *
 * 수집 방식이 수동(MANUAL)으로 설정돼 있으면, 권한이 켜져 있어도 세지 않는다.
 * 수동 기록과 자동 감지가 겹쳐서 이중으로 세는 것을 막기 위함.
 *
 * 결제 한 건에 알림이 여러 개 뜨는 경우(결제 앱 푸시 + 카드사/은행 문자 등)는
 * CountStore.recordAutoDetection 의 시간 창 검사로 1건으로 합쳐진다.
 */
class NotificationListener : NotificationListenerService() {

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        super.onNotificationPosted(sbn)

        if (CountStore.mode(this) != CollectMode.AUTO) return

        val extras = sbn.notification.extras
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString().orEmpty()

        val fullText = "$title $text $bigText"
        if (fullText.isBlank()) return

        for (target in Targets.ALL) {
            if (Targets.matches(target, fullText)) {
                // 중복 검사 + 카운트 증가 + 내부 기록 + 화면 갱신까지 CountStore 가 처리한다.
                // 결제 한 건에 알림이 여러 개 뜨는 경우(동백전 푸시 + 농협 문자 등)는
                // 여기서 1건으로 합쳐진다.
                CountStore.recordAutoDetection(this, target)
            }
        }
    }
}
