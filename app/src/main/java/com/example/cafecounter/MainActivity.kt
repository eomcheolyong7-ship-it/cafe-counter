package com.example.cafecounter

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import java.util.concurrent.Executors

/**
 * 일반 사용자 화면.
 *
 * 가게별 혼잡도 막대가 본체다. 좌석 수 대비 현재 추정 인원을 막대로 보여주고,
 * 여유 / 혼잡 / 많이 혼잡 세 단계로 색과 글자를 같이 바꾼다.
 *
 * 누적 카운트 숫자와 감지 기록 자체는 여기에 표시하지 않는다 (관리자 모드 전용).
 * 막대는 "지금 얼마나 찼는지"만 보여주고, 몇 건이 집계됐는지는 드러내지 않는다.
 *
 * 수동 모드일 때만 가게별 "기록" 버튼이 나온다.
 */
class MainActivity : AppCompatActivity() {

    private lateinit var tvStatus: TextView
    private lateinit var tvWarning: TextView
    private lateinit var manualContainer: LinearLayout
    private lateinit var congestionContainer: LinearLayout
    private lateinit var tvCongSub: TextView

    // 혼잡도 계산은 기록 파일을 읽으므로 UI 스레드에서 하지 않는다.
    private val worker = Executors.newSingleThreadExecutor()

    /** 수동 기록 등으로 카운트가 바뀌면 막대를 즉시 다시 그린다. */
    private val updateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            renderCongestion()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        tvStatus = findViewById(R.id.tvStatus)
        tvWarning = findViewById(R.id.tvWarning)
        manualContainer = findViewById(R.id.manualContainer)
        congestionContainer = findViewById(R.id.congestionContainer)
        tvCongSub = findViewById(R.id.tvCongSub)

        findViewById<Button>(R.id.btnSettings).setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }

        tvWarning.setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }

        findViewById<Button>(R.id.btnMenu).setOnClickListener {
            startActivity(Intent(this, MenuActivity::class.java))
        }
    }

    override fun onResume() {
        super.onResume()
        ContextCompat.registerReceiver(
            this,
            updateReceiver,
            IntentFilter(CountStore.ACTION_COUNT_UPDATED),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        // 네트워크가 끊겨서 못 보낸 기록이 있으면 이 참에 다시 보낸다.
        Sync.retryPending(this)

        // 설정 화면에서 방식을 바꾸고 돌아올 수 있으므로 매번 다시 그린다.
        render()
        renderCongestion()
    }

    override fun onPause() {
        super.onPause()
        unregisterReceiver(updateReceiver)
    }

    private fun render() {
        val mode = CountStore.mode(this)
        val granted = CountStore.isNotificationAccessGranted(this)

        when (mode) {
            CollectMode.AUTO -> {
                tvStatus.setText(R.string.status_auto)
                manualContainer.visibility = View.GONE
                // 자동인데 권한이 꺼져 있으면 아무것도 안 세이므로 반드시 알려야 한다.
                tvWarning.visibility = if (granted) View.GONE else View.VISIBLE
            }
            CollectMode.MANUAL -> {
                tvStatus.setText(R.string.status_manual)
                tvWarning.visibility = View.GONE
                manualContainer.visibility = View.VISIBLE
                buildManualButtons()
            }
        }
    }

    /**
     * 가게별 혼잡도 막대를 그린다.
     *
     * 계산(기록 파일 읽기)은 백그라운드에서 하고, 화면 갱신만 UI 스레드로 돌아온다.
     */
    private fun renderCongestion() {
        worker.execute {
            val statuses = Congestion.statuses(this)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                bindCongestion(statuses)
            }
        }
    }

    private fun bindCongestion(statuses: List<Congestion.Status>) {
        congestionContainer.removeAllViews()
        val inflater = LayoutInflater.from(this)

        // 공유 저장소를 못 읽었으면 이 폰 기록만 본 것이므로 실제보다 낮게 나온다.
        // 숫자를 그냥 믿지 않도록 어디 기준인지 밝혀 둔다.
        val shared = statuses.firstOrNull()?.shared ?: false
        tvCongSub.setText(
            if (shared) R.string.congestion_subtitle_shared
            else R.string.congestion_subtitle_local
        )

        for (status in statuses) {
            val row = inflater.inflate(R.layout.item_congestion, congestionContainer, false)

            row.findViewById<TextView>(R.id.tvStoreName).text =
                getString(R.string.store_with_seats, status.target.displayName, status.target.seats)

            val color = ContextCompat.getColor(this, status.level.colorRes)

            row.findViewById<TextView>(R.id.tvLevel).apply {
                setText(status.level.labelRes)
                setTextColor(color)
            }

            // 막대: 채운 쪽 weight = 비율, 남은 쪽 weight = 1 - 비율.
            // 만석을 넘겨도 막대가 넘치지 않도록 1.0 에서 자른다.
            val filled = status.ratio.coerceIn(0.0, 1.0).toFloat()

            val barFill = row.findViewById<View>(R.id.barFill)
            val barRest = row.findViewById<View>(R.id.barRest)

            (barFill.layoutParams as LinearLayout.LayoutParams).weight = filled
            (barRest.layoutParams as LinearLayout.LayoutParams).weight = 1f - filled
            barFill.requestLayout()
            barRest.requestLayout()

            // 같은 drawable 리소스를 공유하므로 mutate() 로 복사본에 색을 입힌다.
            // 안 하면 마지막에 칠한 색이 모든 막대에 함께 적용된다.
            barFill.background = barFill.background.mutate().apply { setTint(color) }

            congestionContainer.addView(row)
        }
    }

    /** Targets.ALL 목록대로 "기록" 버튼을 만든다. */
    private fun buildManualButtons() {
        manualContainer.removeAllViews()

        for (target in Targets.ALL) {
            val button = Button(this).apply {
                text = getString(R.string.manual_log_button, target.displayName)
                setOnClickListener {
                    CountStore.adjust(this@MainActivity, target, delta = 1, source = "manual")
                    // 숫자는 알려주지 않고, 기록됐다는 사실만 알린다.
                    Toast.makeText(
                        this@MainActivity,
                        getString(R.string.manual_logged, target.displayName),
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
            val params = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = (12 * resources.displayMetrics.density).toInt()
                gravity = Gravity.CENTER_HORIZONTAL
            }
            manualContainer.addView(button, params)
        }
    }
}
