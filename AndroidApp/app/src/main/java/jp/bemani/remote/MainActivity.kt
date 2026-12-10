package jp.bemani.remote

import android.app.Activity
import android.app.AlertDialog
import android.content.res.Configuration
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {
    private lateinit var controller: ControllerView
    private lateinit var connectionLabel: TextView
    private lateinit var editButton: Button
    private lateinit var keyClient: UsbKeyClient
    private var editing = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.statusBarColor = Color.rgb(16, 18, 22)
        window.navigationBarColor = Color.rgb(16, 18, 22)

        controller = ControllerView(this) { action, code -> keyClient.send(action, code) }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(8), dp(12), dp(10))
            setBackgroundColor(Color.rgb(16, 18, 22))
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val title = TextView(this).apply {
            text = "BEAT KEY"
            textSize = 17f
            setTextColor(Color.rgb(244, 242, 235))
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            letterSpacing = .12f
        }
        connectionLabel = TextView(this).apply {
            text = "● PC未接続"
            textSize = 11f
            setTextColor(Color.rgb(235, 88, 106))
            gravity = Gravity.CENTER
        }
        editButton = makeButton("配置")
        editButton.setOnClickListener {
            editing = !editing
            controller.editMode = editing
            editButton.text = if (editing) "配置 完了" else "配置"
        }
        val settingsButton = makeButton("キー設定")
        settingsButton.setOnClickListener { showBindings() }
        header.addView(title, LinearLayout.LayoutParams(0, dp(44), 1f))
        header.addView(connectionLabel, LinearLayout.LayoutParams(dp(86), dp(44)))
        header.addView(editButton, LinearLayout.LayoutParams(dp(76), dp(42)).apply { marginStart = dp(4) })
        header.addView(settingsButton, LinearLayout.LayoutParams(dp(80), dp(42)).apply { marginStart = dp(4) })
        root.addView(header)

        root.addView(controller, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
        ).apply {
            topMargin = dp(4)
            bottomMargin = dp(4)
        })

        val footer = TextView(this).apply {
            text = "USB接続はPCアプリから自動設定　·　配置: ドラッグ / ピンチ"
            textSize = 10f
            setTextColor(Color.rgb(159, 160, 164))
            gravity = Gravity.CENTER
            setPadding(0, dp(4), 0, dp(4))
        }
        root.addView(footer)
        setContentView(root)
        keyClient = UsbKeyClient { connected ->
            runOnUiThread {
                connectionLabel.text = if (connected) "● USB接続中" else "● PC未接続"
                connectionLabel.setTextColor(if (connected) Color.rgb(93, 231, 162) else Color.rgb(235, 88, 106))
            }
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        controller.onOrientationChanged()
    }

    override fun onPause() {
        controller.releaseAll()
        super.onPause()
    }

    override fun onDestroy() {
        keyClient.close()
        super.onDestroy()
    }

    private fun showBindings() {
        val ids = controller.getControlIds()
        val labels = ids.map { "${controller.getDisplayName(it)}　·　${displayKey(controller.getKeyBinding(it))}" }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("キーバインド")
            .setItems(labels) { _, selected -> showKeyChoices(ids[selected]) }
            .setPositiveButton("閉じる", null)
            .show()
    }

    private fun showKeyChoices(id: String) {
        val keys = buildList {
            addAll(('A'..'Z').map { "Key$it" })
            addAll(('0'..'9').map { "Digit$it" })
            add("Space")
            add("Enter")
            add("Tab")
            add("Escape")
            add("ArrowLeft")
            add("ArrowUp")
            add("ArrowRight")
            add("ArrowDown")
            addAll((1..12).map { "F$it" })
        }
        AlertDialog.Builder(this)
            .setTitle("${controller.getDisplayName(id)} のキーを選択")
            .setItems(keys.map(::displayKey).toTypedArray()) { _, selected ->
                controller.setKeyBinding(id, keys[selected])
                Toast.makeText(this, "${controller.getDisplayName(id)}: ${displayKey(keys[selected])}", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("戻る", null)
            .show()
    }

    private fun displayKey(code: String): String = when (code) {
        "Space" -> "SPACE"
        "Enter" -> "ENTER"
        "Tab" -> "TAB"
        "Escape" -> "ESC"
        "ArrowLeft" -> "←"
        "ArrowUp" -> "↑"
        "ArrowRight" -> "→"
        "ArrowDown" -> "↓"
        else -> code.removePrefix("Key").removePrefix("Digit")
    }

    private fun makeButton(label: String) = Button(this).apply {
        text = label
        textSize = 11f
        isAllCaps = false
        minHeight = 0
        minimumHeight = 0
        setTextColor(Color.rgb(244, 242, 235))
        setBackgroundColor(Color.rgb(39, 41, 47))
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
