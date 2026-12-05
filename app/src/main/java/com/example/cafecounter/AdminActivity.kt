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

/**
 * 관리자 모드.
 *
 * 설정 화면의 "앱 정보" 버튼을 7번 연타해야 들어올 수 있다.
 * 여기서만 카운트 숫자를 볼 수 있고, 증감 보정과 전체 초기화를 할 수 있다.
 *
 * 감지 기록(건별 시각)은 여기에도 표시하지 않는다.
 */
class AdminActivity : AppCompatActivity() {

    private lateinit var rowContainer: LinearLayout
    private val countLabels = mutableListOf<TextView>()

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
                    refresh()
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
                    CountStore.adjust(this@AdminActivity, target, delta = -1, source = "admin")
                    refresh()
                }
            }
            row.addView(minus)

            val plus = Button(this).apply {
                text = getString(R.string.plus)
                setOnClickListener {
                    CountStore.adjust(this@AdminActivity, target, delta = 1, source = "admin")
                    refresh()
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
        for ((i, target) in Targets.ALL.withIndex()) {
            countLabels[i].text = getString(
                R.string.count_format,
                target.displayName,
                CountStore.get(this, target)
            )
        }
    }

    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
    }
}
