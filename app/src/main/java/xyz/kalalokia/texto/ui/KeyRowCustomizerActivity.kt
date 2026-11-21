package xyz.kalalokia.texto.ui

import android.graphics.Color
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.materialswitch.MaterialSwitch
import xyz.kalalokia.texto.R
import xyz.kalalokia.texto.data.SettingsStore

class KeyRowCustomizerActivity : AppCompatActivity() {

    private lateinit var settingsStore: SettingsStore
    private lateinit var keyRowPreviewContainer: LinearLayout
    private lateinit var rvKeyRowSettings: RecyclerView
    private lateinit var adapter: KeyRowSettingsAdapter

    private val activeKeys = mutableListOf<String>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_key_row_customizer)

        val root = findViewById<View>(R.id.keyRowRoot)
        val topBar = findViewById<View>(R.id.keyRowTopBar)
        val topBarBaseHeight = dpToPx(52)
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val sysInsets = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            topBar.setPadding(
                topBar.paddingLeft,
                sysInsets.top,
                topBar.paddingRight,
                topBar.paddingBottom
            )
            topBar.layoutParams.height = topBarBaseHeight + sysInsets.top
            root.setPadding(sysInsets.left, 0, sysInsets.right, sysInsets.bottom)
            insets
        }

        settingsStore = SettingsStore(this)
        activeKeys.clear()
        activeKeys.addAll(settingsStore.keyRowKeys)

        val btnBack = findViewById<ImageButton>(R.id.btnKeyRowBack)
        btnBack.setOnClickListener { finish() }

        val btnReset = findViewById<Button>(R.id.btnResetKeyRow)
        btnReset.setOnClickListener {
            activeKeys.clear()
            activeKeys.addAll(SettingsStore.DEFAULT_KEY_ROW_KEYS)
            settingsStore.keyRowKeys = activeKeys.toList()
            adapter.notifyDataSetChanged()
            updatePreview()
        }

        keyRowPreviewContainer = findViewById(R.id.keyRowPreviewContainer)
        rvKeyRowSettings = findViewById(R.id.rvKeyRowSettings)

        adapter = KeyRowSettingsAdapter(
            allKeys = SettingsStore.ALL_AVAILABLE_KEYS,
            isKeyActive = { activeKeys.contains(it) },
            onKeyToggle = { key, isEnabled ->
                if (isEnabled) {
                    if (!activeKeys.contains(key)) {
                        activeKeys.add(key)
                    }
                } else {
                    activeKeys.remove(key)
                }
                settingsStore.keyRowKeys = activeKeys.toList()
                updatePreview()
            }
        )

        rvKeyRowSettings.layoutManager = LinearLayoutManager(this)
        rvKeyRowSettings.adapter = adapter

        updatePreview()
    }

    private fun updatePreview() {
        keyRowPreviewContainer.removeAllViews()
        for (key in activeKeys) {
            val btn = Button(this, null, android.R.attr.buttonStyleSmall).apply {
                text = key
                textSize = 12f
                isAllCaps = false
                setTextColor(Color.parseColor("#DDDDDD"))
                setBackgroundColor(Color.parseColor("#2A2A2A"))
                minHeight = 0
                minimumHeight = dpToPx(32)
                setPadding(dpToPx(8), 0, dpToPx(8), 0)
                isClickable = false
                isFocusable = false

                val lp = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    dpToPx(32)
                ).apply {
                    marginEnd = dpToPx(4)
                }
                layoutParams = lp
            }
            keyRowPreviewContainer.addView(btn)
        }
    }

    private fun dpToPx(dp: Int): Int = (dp * resources.displayMetrics.density).toInt()

    class KeyRowSettingsAdapter(
        private val allKeys: List<String>,
        private val isKeyActive: (String) -> Boolean,
        private val onKeyToggle: (String, Boolean) -> Unit
    ) : RecyclerView.Adapter<KeyRowSettingsAdapter.ViewHolder>() {

        class ViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
            val tvLabel: TextView = itemView.findViewById(R.id.tvKeyLabel)
            val switchEnabled: MaterialSwitch = itemView.findViewById(R.id.switchKeyEnabled)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
            val view = LayoutInflater.from(parent.context)
                .inflate(R.layout.item_key_row_setting, parent, false)
            return ViewHolder(view)
        }

        override fun onBindViewHolder(holder: ViewHolder, position: Int) {
            val key = allKeys[position]
            holder.tvLabel.text = key

            holder.switchEnabled.setOnCheckedChangeListener(null)
            holder.switchEnabled.isChecked = isKeyActive(key)
            holder.switchEnabled.setOnCheckedChangeListener { _, isChecked ->
                onKeyToggle(key, isChecked)
            }
        }

        override fun getItemCount(): Int = allKeys.size
    }
}
