package com.example.cafecounter

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import java.util.concurrent.Executors

/**
 * 이번 주 식단표 화면.
 *
 * GitHub Actions가 매주 갱신해 두는 menu.json(MenuConfig.MENU_JSON_URL)을 받아와
 * 보여준다. 네트워크가 안 되거나 받아오기 전이면, 마지막으로 성공했던 내용을
 * 앱 내부 캐시 파일에서 읽어 보여준다.
 */
class MenuActivity : AppCompatActivity() {

    private lateinit var progress: ProgressBar
    private lateinit var tvError: TextView
    private lateinit var content: LinearLayout
    private lateinit var tvWeekLabel: TextView

    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_menu)

        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        title = getString(R.string.menu_title)

        progress = findViewById(R.id.progress)
        tvError = findViewById(R.id.tvError)
        content = findViewById(R.id.content)
        tvWeekLabel = findViewById(R.id.tvWeekLabel)

        findViewById<Button>(R.id.btnRefresh).setOnClickListener { load(forceNetwork = true) }

        load(forceNetwork = false)
    }

    private fun load(forceNetwork: Boolean) {
        progress.visibility = View.VISIBLE
        tvError.visibility = View.GONE

        if (!MenuConfig.isConfigured) {
            progress.visibility = View.GONE
            showError(getString(R.string.menu_not_configured))
            renderCachedIfAny()
            return
        }

        executor.execute {
            try {
                val json = fetchMenuJson()
                cacheMenuJson(json)
                mainHandler.post {
                    progress.visibility = View.GONE
                    render(JSONObject(json))
                }
            } catch (e: Exception) {
                mainHandler.post {
                    progress.visibility = View.GONE
                    showError(getString(R.string.menu_fetch_failed))
                    renderCachedIfAny()
                }
            }
        }
    }

    private fun fetchMenuJson(): String {
        val url = URL(MenuConfig.MENU_JSON_URL)
        val conn = url.openConnection() as HttpURLConnection
        conn.connectTimeout = 10_000
        conn.readTimeout = 10_000
        conn.requestMethod = "GET"
        try {
            if (conn.responseCode != HttpURLConnection.HTTP_OK) {
                throw RuntimeException("HTTP ${conn.responseCode}")
            }
            return conn.inputStream.readBytes().toString(StandardCharsets.UTF_8)
        } finally {
            conn.disconnect()
        }
    }

    private fun cacheFile(): File = File(filesDir, "menu_cache.json")

    private fun cacheMenuJson(json: String) {
        try { cacheFile().writeText(json) } catch (e: Exception) { /* 캐시 실패는 무시 */ }
    }

    private fun renderCachedIfAny() {
        try {
            val file = cacheFile()
            if (file.exists()) {
                render(JSONObject(file.readText()))
                tvError.append("\n" + getString(R.string.menu_showing_cached))
                tvError.visibility = View.VISIBLE
            }
        } catch (e: Exception) {
            // 캐시도 깨져 있으면 그냥 에러 메시지만 보여준다.
        }
    }

    private fun showError(message: String) {
        tvError.text = message
        tvError.visibility = View.VISIBLE
    }

    private fun render(data: JSONObject) {
        content.removeAllViews()
        tvWeekLabel.text = data.optString("weekLabel", "")

        val stores = data.optJSONArray("stores") ?: JSONArray()
        for (i in 0 until stores.length()) {
            content.addView(buildStoreCard(stores.getJSONObject(i)))
        }
    }

    private fun buildStoreCard(store: JSONObject): View {
        val density = resources.displayMetrics.density
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((16 * density).toInt(), (16 * density).toInt(), (16 * density).toInt(), (16 * density).toInt())
        }
        val cardParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = (20 * density).toInt() }
        card.layoutParams = cardParams

        val title = TextView(this).apply {
            text = "${store.optString("name")} · ${store.optString("location")}"
            textSize = 17f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        }
        card.addView(title)

        val hours = store.optString("hours", "")
        if (hours.isNotBlank()) {
            card.addView(TextView(this).apply {
                text = getString(R.string.menu_hours, hours)
                textSize = 13f
                setPadding(0, (4 * density).toInt(), 0, (8 * density).toInt())
            })
        }

        if (store.optBoolean("changesWeekly", false)) {
            val days = store.optJSONArray("days") ?: JSONArray()
            for (d in 0 until days.length()) {
                card.addView(buildDayBlock(days.getJSONObject(d)))
            }
        } else {
            val sections = store.optJSONArray("sections") ?: JSONArray()
            for (s in 0 until sections.length()) {
                card.addView(buildSectionBlock(sections.getJSONObject(s)))
            }
        }

        return card
    }

    private fun buildDayBlock(day: JSONObject): View {
        val density = resources.displayMetrics.density
        val block = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, (8 * density).toInt(), 0, (8 * density).toInt())
        }
        block.addView(TextView(this).apply {
            text = day.optString("label")
            textSize = 15f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        })
        val items = day.optJSONObject("items") ?: JSONObject()
        val keys = items.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            block.addView(TextView(this).apply {
                text = "  $key: ${items.optString(key)}"
                textSize = 14f
            })
        }
        return block
    }

    private fun buildSectionBlock(section: JSONObject): View {
        val density = resources.displayMetrics.density
        val block = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, (8 * density).toInt(), 0, (8 * density).toInt())
        }
        block.addView(TextView(this).apply {
            text = section.optString("name")
            textSize = 15f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        })
        val items = section.optJSONArray("items") ?: JSONArray()
        for (i in 0 until items.length()) {
            val item = items.getJSONObject(i)
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            row.addView(TextView(this).apply {
                text = item.optString("menu")
                textSize = 14f
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            row.addView(TextView(this).apply {
                text = item.optString("price")
                textSize = 14f
                gravity = Gravity.END
            })
            block.addView(row)
        }
        return block
    }

    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
    }
}
