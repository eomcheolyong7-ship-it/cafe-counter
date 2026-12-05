package com.example.cafecounter

import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.RadioButton
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity

/**
 * 설정 화면.
 *
 * - 수집 방식(자동 감지 / 수동 기록) 변경
 * - 알림 접근 권한 설정 화면으로 이동
 * - "앱 정보" 버튼을 연타하면 관리자 모드로 진입 (휴대폰 개발자 모드와 같은 방식)
 */
class SettingsActivity : AppCompatActivity() {

    private lateinit var rbAuto: RadioButton
    private lateinit var rbManual: RadioButton
    private lateinit var tvPermissionState: TextView

    private var infoTapCount = 0
    private val requiredTaps = 7

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)

        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        title = getString(R.string.settings_title)

        rbAuto = findViewById(R.id.rbAuto)
        rbManual = findViewById(R.id.rbManual)
        tvPermissionState = findViewById(R.id.tvPermissionState)

        rbAuto.setOnClickListener { chooseMode(CollectMode.AUTO) }
        rbManual.setOnClickListener { chooseMode(CollectMode.MANUAL) }

        findViewById<Button>(R.id.btnGrantAccess).setOnClickListener {
            // 알림 접근 권한은 시스템 설정 화면에서만 켤 수 있다.
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }

        findViewById<Button>(R.id.btnAppInfo).setOnClickListener { onInfoTapped() }
    }

    override fun onResume() {
        super.onResume()
        // 시스템 설정에서 권한을 켜고 돌아올 수 있으므로 매번 다시 확인한다.
        infoTapCount = 0
        render()
    }

    private fun render() {
        val mode = CountStore.mode(this)
        rbAuto.isChecked = mode == CollectMode.AUTO
        rbManual.isChecked = mode == CollectMode.MANUAL

        val granted = CountStore.isNotificationAccessGranted(this)
        tvPermissionState.setText(
            if (granted) R.string.permission_on else R.string.permission_off
        )
    }

    private fun chooseMode(mode: CollectMode) {
        // 권한이 없으면 자동 감지는 아무것도 세지 못하므로, 고르더라도 안내한다.
        if (mode == CollectMode.AUTO && !CountStore.isNotificationAccessGranted(this)) {
            Toast.makeText(this, R.string.auto_needs_permission, Toast.LENGTH_LONG).show()
        }
        CountStore.setMode(this, mode)
        render()
    }

    private fun onInfoTapped() {
        infoTapCount++
        val remaining = requiredTaps - infoTapCount

        when {
            remaining <= 0 -> {
                infoTapCount = 0
                startActivity(Intent(this, AdminActivity::class.java))
            }
            // 처음 몇 번은 조용히 넘기고, 가까워지면 안내한다 (개발자 모드와 동일).
            remaining <= 3 -> Toast.makeText(
                this,
                getString(R.string.admin_taps_remaining, remaining),
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
    }
}
