package com.example.cafecounter

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import java.util.concurrent.Executors

/**
 * 관리자 모드.
 *
 * 설정 화면의 "앱 정보" 버튼을 7번 연타해야 들어올 수 있다.
 *
 * 여기 보이는 숫자는 "최근 30분" 기준 **공유** 추정치 — 혼잡도 화면에 실제로
 * 쓰이는 바로 그 숫자다 (공유 저장소 연결이 안 된 경우는 이 폰 기록만).
 * [-]/[+] 는 그 추정치에 보정 기록을 하나 올려서 다음 새로고침부터 아이폰 쪽을
 * 포함한 모두의 화면에 반영되게 한다. 과거 기록 자체를 고치는 게 아니라
 * 지금 시각으로 보정값을 추가하는 방식이라, 이 보정도 다른 기록처럼 30분 뒤
 * 자연히 창에서 빠진다.
 */
class AdminActivity : AppCompatActivity() {

    private lateinit var rowContainer: LinearLayout
    private val countLabels = mutableListOf<TextView>()
    private val worker = Executors.newSingleThreadExecutor()

    // 마지막으로 받아온 공유 추정치 (전체 초기화 때 보정량 계산용).
    private var lastEstimate: Map<Target, Int> = emptyMap()

    private val updateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            refresh()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_admin)

        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        title = getString(R.string.admin_title)

        rowContainer = findViewById(R.id.rowContainer)
        buildRows()

        findViewById<Button>(R.id.btnResetAll).setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle(R.string.reset_confirm_title)
                .setMessage(R.string.reset_confirm_message)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.reset) { _, _ ->
                    CountStore.resetAll(this)
                    // 지금 보이는 만큼을 반대로 보정해서 공유 추정치도 0으로 만든다.
                    val targets = lastEstimate.toList()
                    var remaining = targets.size
                    if (remaining == 0) {
                        refresh()
                    } else {
                        for ((target, current) in targets) {
                            if (current == 0) {
                                remaining -= 1
                                if (remaining == 0) refresh()
                                continue
                            }
                            Sync.postCorrection(this, target, -current) {
                                remaining -= 1
                                if (remaining == 0) refresh()
                            }
                        }
                    }
                }
                .show()
        }
    }

    /** Targets.ALL 목록대로 [가게명 n건] [-] [+] 한 줄씩 만든다. */
    private fun buildRows() {
        rowContainer.removeAllViews()
        countLabels.clear()

        val density = resources.displayMetrics.density

        for (target in Targets.ALL) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }

            val label = TextView(this).apply {
                textSize = 18f
            }
            row.addView(
                label,
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            )
            countLabels.add(label)

            val minus = Button(this).apply {
                text = getString(R.string.minus)
                setOnClickListener {
                    isEnabled = false
                    Sync.postCorrection(this@AdminActivity, target, -1) {
                        isEnabled = true
                        refresh()
                    }
                }
            }
            row.addView(minus)

            val plus = Button(this).apply {
                text = getString(R.string.plus)
                setOnClickListener {
                    isEnabled = false
                    Sync.postCorrection(this@AdminActivity, target, 1) {
                        isEnabled = true
                        refresh()
                    }
                }
            }
            row.addView(plus)

            val rowParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = (12 * density).toInt()
            }
            rowContainer.addView(row, rowParams)
        }
    }

    override fun onResume() {
        super.onResume()
        refresh()
        ContextCompat.registerReceiver(
            this,
            updateReceiver,
            IntentFilter(CountStore.ACTION_COUNT_UPDATED),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
    }

    override fun onPause() {
        super.onPause()
        unregisterReceiver(updateReceiver)
    }

    private fun refresh() {
        worker.execute {
            val statuses = Congestion.statuses(this)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                lastEstimate = statuses.associate { it.target to it.estimatedPeople }
                for ((i, target) in Targets.ALL.withIndex()) {
                    val n = statuses.firstOrNull { it.target == target }?.estimatedPeople ?: 0
                    countLabels[i].text = getString(R.string.count_format, target.displayName, n)
                }
            }
        }
    }

    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
    }
}
