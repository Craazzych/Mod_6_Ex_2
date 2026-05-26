package com.example.ex2

import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.Spinner
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.engine.android.Android
import io.ktor.client.plugins.logging.DEFAULT
import io.ktor.client.plugins.logging.LogLevel
import io.ktor.client.plugins.logging.Logger
import io.ktor.client.plugins.logging.Logging
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.statement.bodyAsText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

class MainActivity : AppCompatActivity() {
    private val client = HttpClient(Android) {
        install(Logging) {
            logger = Logger.DEFAULT
            level = LogLevel.INFO
        }
    }
    private val repository = NobelRepository(client)
    private var laureates: List<NobelLaureate> = emptyList()
    private val categories = listOf(
        "Все" to null,
        "Физика" to "phy",
        "Химия" to "che",
        "Медицина" to "med",
        "Литература" to "lit",
        "Мир" to "pea",
        "Экономика" to "eco"
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        renderListShell()
        loadLaureates()
    }

    private fun renderListShell() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(16, 16, 16, 16)
        }
        root.addView(TextView(this).apply {
            text = "Нобелевские лауреаты"
            textSize = 24f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        })
        val filters = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val yearInput = EditText(this).apply {
            hint = "Год"
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
        }
        val categorySpinner = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, categories.map { it.first })
        }
        filters.addView(yearInput, LinearLayout.LayoutParams(0, -2, 1f))
        filters.addView(categorySpinner, LinearLayout.LayoutParams(0, -2, 1f))
        filters.addView(Button(this).apply {
            text = "Найти"
            setOnClickListener {
                val year = yearInput.text.toString().takeIf { it.isNotBlank() }
                val category = categories[categorySpinner.selectedItemPosition].second
                loadLaureates(year, category)
            }
        })
        root.addView(filters)
        root.addView(Frame(this).apply { id = R.id.main }, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
    }

    private fun loadLaureates(year: String? = null, category: String? = null) {
        val content = findViewById<Frame>(R.id.main) ?: return
        content.showCentered(ProgressBar(this))
        lifecycleScope.launch {
            runCatching { withContext(Dispatchers.IO) { repository.loadLaureates(year, category) } }
                .onSuccess {
                    laureates = it
                    renderItems()
                }
                .onFailure { renderError(it.message ?: "Не удалось загрузить лауреатов", year, category) }
        }
    }

    private fun renderItems() {
        findViewById<Frame>(R.id.main).removeAllViews()
        findViewById<Frame>(R.id.main).addView(RecyclerView(this).apply {
            layoutManager = LinearLayoutManager(this@MainActivity)
            adapter = NobelAdapter(laureates) { renderDetail(it) }
        })
    }

    private fun renderError(message: String, year: String?, category: String?) {
        findViewById<Frame>(R.id.main).showCentered(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            addView(TextView(this@MainActivity).apply {
                text = "Ошибка: $message"
                textSize = 18f
                gravity = Gravity.CENTER
            })
            addView(Button(this@MainActivity).apply {
                text = "Повторить"
                setOnClickListener { loadLaureates(year, category) }
            })
        })
    }

    private fun renderDetail(item: NobelLaureate) {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(20, 20, 20, 20)
        }
        root.addView(Button(this).apply {
            text = "Назад"
            setOnClickListener {
                renderListShell()
                renderItems()
            }
        })
        if (item.portraitUrl != null) {
            root.addView(ImageView(this).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                Glide.with(this@MainActivity).load(item.portraitUrl).into(this)
            }, LinearLayout.LayoutParams(-1, 520))
        }
        root.addView(TextView(this).apply {
            text = "${item.fullName}\n${item.year}, ${item.category}\n\n${item.motivation}\n\nСтрана/место: ${item.birthPlace ?: "нет данных"}"
            textSize = 18f
            setPadding(0, 16, 0, 0)
        })
        setContentView(root)
    }
}

class Frame(context: android.content.Context) : android.widget.FrameLayout(context) {
    fun showCentered(view: View) {
        removeAllViews()
        addView(LinearLayout(context).apply {
            gravity = Gravity.CENTER
            addView(view)
        }, LayoutParams(-1, -1))
    }
}

class NobelRepository(private val client: HttpClient) {
    suspend fun loadLaureates(year: String?, category: String?): List<NobelLaureate> {
        val jsonText = client.get("https://api.nobelprize.org/2.1/nobelPrizes") {
            parameter("limit", 25)
            parameter("offset", 0)
            if (year != null) parameter("nobelPrizeYear", year)
            if (category != null) parameter("nobelPrizeCategory", category)
        }.bodyAsText()
        val root = JSONObject(jsonText)
        val prizes = root.optJSONArray("nobelPrizes") ?: return emptyList()
        val result = mutableListOf<NobelLaureate>()
        for (i in 0 until prizes.length()) {
            val prize = prizes.getJSONObject(i)
            val awardYear = prize.optString("awardYear")
            val categoryName = prize.optJSONObject("category")?.optString("en") ?: prize.optString("category")
            val laureateArray = prize.optJSONArray("laureates") ?: continue
            for (j in 0 until laureateArray.length()) {
                val item = laureateArray.getJSONObject(j)
                val fullName = item.optJSONObject("fullName")?.optString("en")
                    ?: item.optJSONObject("knownName")?.optString("en")
                    ?: item.optString("orgName", "Unknown")
                val motivation = item.optJSONObject("motivation")?.optString("en") ?: "Описание отсутствует"
                val birth = listOfNotNull(
                    item.optJSONObject("birth")?.optJSONObject("place")?.optJSONObject("city")?.optString("en"),
                    item.optJSONObject("birth")?.optJSONObject("place")?.optJSONObject("country")?.optString("en")
                ).filter { it.isNotBlank() }.joinToString(", ").ifBlank { null }
                val portrait = item.optString("portraitUrl").takeIf { it.startsWith("http") }
                result += NobelLaureate(fullName, awardYear, categoryName, motivation, birth, portrait)
            }
        }
        return result
    }
}

data class NobelLaureate(
    val fullName: String,
    val year: String,
    val category: String,
    val motivation: String,
    val birthPlace: String?,
    val portraitUrl: String?
) {
    val shortMotivation: String get() = motivation.take(100) + if (motivation.length > 100) "..." else ""
}

class NobelAdapter(
    private val items: List<NobelLaureate>,
    private val onClick: (NobelLaureate) -> Unit
) : RecyclerView.Adapter<NobelAdapter.Holder>() {
    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val view = TextView(parent.context).apply {
            textSize = 16f
            setPadding(18, 18, 18, 18)
            background = parent.context.getDrawable(android.R.drawable.dialog_holo_light_frame)
        }
        return Holder(view)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val item = items[position]
        (holder.itemView as TextView).text = "${item.year} • ${item.category}\n${item.fullName}\n${item.shortMotivation}"
        holder.itemView.setOnClickListener { onClick(item) }
    }

    override fun getItemCount() = items.size

    class Holder(view: View) : RecyclerView.ViewHolder(view)
}
