package jp.bemani.remote

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import kotlin.math.hypot
import kotlin.math.min

internal class ControllerView(
    context: Context,
    private val sendKey: (String, String) -> Unit
) : View(context) {
    private data class Control(
        val id: String,
        val title: String,
        val lightKey: Boolean,
        val scratch: Boolean,
        var x: Float,
        var y: Float,
        var width: Float,
        var height: Float
    )

    private data class Point(val x: Float, val y: Float)
    private data class Pinch(val distance: Float, val width: Float, val height: Float)

    private val preferences = context.getSharedPreferences("controller-layout", Context.MODE_PRIVATE)
    private val models = listOf(
        Control("key1", "1", false, false, .17f, .34f, .12f, .44f),
        Control("key2", "2", false, false, .32f, .34f, .12f, .44f),
        Control("key3", "3", true, false, .13f, .68f, .12f, .44f),
        Control("key4", "4", true, false, .28f, .68f, .12f, .44f),
        Control("key5", "5", true, false, .43f, .68f, .12f, .44f),
        Control("scratch", "SCRATCH", false, true, .79f, .51f, .44f, .48f)
    )
    private val positionsByPointer = mutableMapOf<Int, String>()
    private val lastPoints = mutableMapOf<Int, Point>()
    private val pinchByControl = mutableMapOf<String, Pinch>()
    private val keyBindings = linkedMapOf(
        "key1" to "KeyD",
        "key2" to "KeyF",
        "key3" to "KeyJ",
        "key4" to "KeyK",
        "key5" to "KeyL",
        "scratch" to "Space"
    )
    private val backgroundPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(53, 54, 59)
        textAlign = Paint.Align.CENTER
        typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.BOLD)
    }
    private val rect = RectF()
    private var portrait = false
    private var layoutLoaded = false
    private val downControls = mutableSetOf<String>()
    private val pressedKeyCounts = mutableMapOf<String, Int>()
    var editMode = false
        set(value) {
            if (value && !field) releaseAll()
            field = value
            invalidate()
        }

    init {
        isClickable = true
        loadBindings()
    }

    fun setKeyBinding(id: String, code: String) {
        if (id in downControls) release(id)
        keyBindings[id] = code
        models.firstOrNull { it.id == id }?.let { control ->
            if (positionsByPointer.values.any { it == id }) press(control)
        }
        preferences.edit().putString("binding-$id", code).apply()
        invalidate()
    }

    fun releaseAll() {
        for (code in pressedKeyCounts.keys.toList()) sendKey("up", code)
        pressedKeyCounts.clear()
        downControls.clear()
        positionsByPointer.clear()
        lastPoints.clear()
        pinchByControl.clear()
        invalidate()
    }

    fun getKeyBinding(id: String): String = keyBindings[id] ?: "Space"

    fun getDisplayName(id: String): String = when (id) {
        "key1" -> "KEY 1"
        "key2" -> "KEY 2"
        "key3" -> "KEY 3"
        "key4" -> "KEY 4"
        "key5" -> "KEY 5"
        else -> "SCRATCH"
    }

    fun getControlIds(): List<String> = keyBindings.keys.toList()

    fun onOrientationChanged() {
        loadLayout()
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val nowPortrait = h > w
        if (!layoutLoaded || portrait != nowPortrait) {
            portrait = nowPortrait
            layoutLoaded = true
            loadLayout()
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val widthPx = width.toFloat()
        val heightPx = height.toFloat()
        if (widthPx <= 0f || heightPx <= 0f) return

        rect.set(6f, 6f, widthPx - 6f, heightPx - 6f)
        backgroundPaint.shader = android.graphics.LinearGradient(
            0f, 0f, widthPx, heightPx,
            intArrayOf(Color.rgb(211, 210, 202), Color.rgb(151, 152, 151), Color.rgb(120, 122, 125)),
            null,
            android.graphics.Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(rect, dp(18f), dp(18f), backgroundPaint)
        backgroundPaint.shader = null
        borderPaint.style = Paint.Style.STROKE
        borderPaint.strokeWidth = dp(2f)
        borderPaint.color = Color.argb(110, 255, 255, 255)
        rect.inset(dp(7f), dp(7f))
        canvas.drawRoundRect(rect, dp(14f), dp(14f), borderPaint)

        textPaint.textAlign = Paint.Align.LEFT
        textPaint.textSize = dp(11f)
        textPaint.color = Color.rgb(52, 53, 57)
        canvas.drawText("5 KEY MODE", dp(25f), dp(29f), textPaint)
        textPaint.textAlign = Paint.Align.RIGHT
        canvas.drawText(if (editMode) "EDIT · DRAG / PINCH" else "TOUCH TO PLAY", widthPx - dp(25f), dp(29f), textPaint)

        for (control in models) drawControl(canvas, control, widthPx, heightPx)
        borderPaint.style = Paint.Style.FILL
    }

    private fun drawControl(canvas: Canvas, control: Control, widthPx: Float, heightPx: Float) {
        val bounds = bounds(control, widthPx, heightPx)
        if (control.scratch) {
            val radius = min(bounds.width(), bounds.height()) / 2f
            val cx = bounds.centerX()
            val cy = bounds.centerY()
            backgroundPaint.setShadowLayer(dp(7f), 0f, dp(6f), 0x66000000)
            backgroundPaint.color = Color.rgb(208, 207, 201)
            canvas.drawCircle(cx, cy, radius, backgroundPaint)
            backgroundPaint.clearShadowLayer()
            backgroundPaint.style = Paint.Style.STROKE
            backgroundPaint.strokeWidth = dp(4f)
            backgroundPaint.color = Color.rgb(239, 52, 88)
            canvas.drawCircle(cx, cy, radius * .78f, backgroundPaint)
            backgroundPaint.strokeWidth = dp(1.5f)
            backgroundPaint.color = Color.rgb(89, 90, 94)
            var ringRadius = radius * .61f
            while (ringRadius > radius * .3f) {
                canvas.drawCircle(cx, cy, ringRadius, backgroundPaint)
                ringRadius -= dp(5f)
            }
            backgroundPaint.style = Paint.Style.FILL
            backgroundPaint.color = Color.rgb(36, 37, 41)
            canvas.drawCircle(cx, cy, radius * .29f, backgroundPaint)
            textPaint.textAlign = Paint.Align.CENTER
            textPaint.textSize = dp(8f)
            textPaint.color = Color.rgb(239, 236, 228)
            canvas.drawText("SCRATCH", cx, cy + dp(3f), textPaint)
            textPaint.textSize = dp(9f)
            canvas.drawText(displayBinding(keyBindings[control.id] ?: "Space"), cx, cy + radius * .55f, textPaint)
        } else {
            backgroundPaint.setShadowLayer(dp(5f), 0f, dp(5f), 0x66000000)
            backgroundPaint.color = if (control.lightKey) Color.rgb(239, 238, 231) else Color.rgb(47, 48, 52)
            canvas.drawRoundRect(bounds, dp(7f), dp(7f), backgroundPaint)
            backgroundPaint.clearShadowLayer()
            backgroundPaint.color = if (control.lightKey) Color.rgb(211, 210, 203) else Color.rgb(31, 32, 36)
            val inset = dp(5f)
            val insetBounds = RectF(bounds.left + inset, bounds.top + inset, bounds.right - inset, bounds.bottom - inset)
            canvas.drawRoundRect(insetBounds, dp(4f), dp(4f), backgroundPaint)
            textPaint.textAlign = Paint.Align.CENTER
            textPaint.textSize = dp(11f)
            textPaint.color = if (control.lightKey) Color.rgb(66, 67, 70) else Color.rgb(244, 243, 238)
            canvas.drawText(control.title, bounds.centerX(), bounds.bottom - dp(10f), textPaint)
            textPaint.textSize = dp(9f)
            canvas.drawText(displayBinding(keyBindings[control.id] ?: ""), bounds.centerX(), bounds.top + dp(16f), textPaint)
        }

        if (control.id in downControls) {
            borderPaint.style = Paint.Style.STROKE
            borderPaint.strokeWidth = dp(3f)
            borderPaint.color = Color.rgb(255, 49, 88)
            canvas.drawRoundRect(bounds, dp(9f), dp(9f), borderPaint)
            borderPaint.style = Paint.Style.FILL
        }
        if (editMode) {
            borderPaint.style = Paint.Style.STROKE
            borderPaint.strokeWidth = dp(1.5f)
            borderPaint.color = Color.rgb(255, 49, 88)
            canvas.drawRoundRect(bounds, dp(9f), dp(9f), borderPaint)
            borderPaint.style = Paint.Style.FILL
            textPaint.textAlign = Paint.Align.CENTER
            textPaint.textSize = dp(10f)
            textPaint.color = Color.WHITE
            canvas.drawText("↔", bounds.centerX(), bounds.top + dp(15f), textPaint)
        }
        textPaint.color = Color.rgb(53, 54, 59)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val index = event.actionIndex
                val pointerId = event.getPointerId(index)
                val x = event.getX(index)
                val y = event.getY(index)
                val control = hitTest(x, y) ?: if (editMode) hitTestExpanded(x, y) else null
                if (control != null) {
                    positionsByPointer[pointerId] = control.id
                    lastPoints[pointerId] = Point(x, y)
                    if (!editMode) press(control)
                    updatePinch(event, control)
                }
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                for (index in 0 until event.pointerCount) {
                    val pointerId = event.getPointerId(index)
                    val id = positionsByPointer[pointerId] ?: continue
                    val control = models.firstOrNull { it.id == id } ?: continue
                    val point = Point(event.getX(index), event.getY(index))
                    if (editMode) {
                        val pinch = pinchByControl[id]
                        val pair = positionsByPointer.entries.firstOrNull { it.key != pointerId && it.value == id }
                        if (pinch != null && pair != null) {
                            val otherIndex = event.findPointerIndex(pair.key)
                            if (otherIndex >= 0) {
                                val distance = distance(point.x, point.y, event.getX(otherIndex), event.getY(otherIndex))
                                val scale = (distance / pinch.distance).coerceIn(.35f, 2.5f)
                                control.width = (pinch.width * scale).coerceIn(.08f, .55f)
                                control.height = (pinch.height * scale).coerceIn(.08f, .8f)
                                control.x = control.x.coerceIn(control.width / 2f, 1f - control.width / 2f)
                                control.y = control.y.coerceIn(control.height / 2f, 1f - control.height / 2f)
                            }
                        } else {
                            val last = lastPoints[pointerId] ?: point
                            control.x = (control.x + (point.x - last.x) / width)
                                .coerceIn(control.width / 2f, 1f - control.width / 2f)
                            control.y = (control.y + (point.y - last.y) / height)
                                .coerceIn(control.height / 2f, 1f - control.height / 2f)
                            lastPoints[pointerId] = point
                        }
                        saveLayout()
                    }
                }
                invalidate()
                return true
            }
            MotionEvent.ACTION_POINTER_UP, MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val indices = if (event.actionMasked == MotionEvent.ACTION_CANCEL) {
                    positionsByPointer.keys.toList()
                } else {
                    listOf(event.getPointerId(event.actionIndex))
                }
                for (pointerId in indices) {
                    positionsByPointer.remove(pointerId)?.let { id ->
                        if (!editMode && positionsByPointer.values.none { it == id }) release(id)
                        if (positionsByPointer.values.none { it == id }) pinchByControl.remove(id)
                    }
                    lastPoints.remove(pointerId)
                }
                invalidate()
                if (event.actionMasked == MotionEvent.ACTION_UP) performClick()
                return true
            }
        }
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    private fun updatePinch(event: MotionEvent, control: Control) {
        val other = positionsByPointer.entries.firstOrNull { it.key != event.getPointerId(event.actionIndex) && it.value == control.id }
            ?: return
        val firstIndex = event.findPointerIndex(other.key)
        if (firstIndex < 0) return
        val currentIndex = event.actionIndex
        val gap = distance(event.getX(firstIndex), event.getY(firstIndex), event.getX(currentIndex), event.getY(currentIndex))
        if (gap > 1f) pinchByControl[control.id] = Pinch(gap, control.width, control.height)
    }

    private fun hitTest(x: Float, y: Float): Control? =
        models.asReversed().firstOrNull { control ->
            val bounds = bounds(control, width.toFloat(), height.toFloat())
            if (control.scratch) {
                val radius = min(bounds.width(), bounds.height()) / 2f
                distance(x, y, bounds.centerX(), bounds.centerY()) <= radius
            } else {
                bounds.contains(x, y)
            }
        }

    private fun hitTestExpanded(x: Float, y: Float): Control? =
        models.asReversed().firstOrNull { control ->
            val bounds = bounds(control, width.toFloat(), height.toFloat())
            val hitBounds = RectF(bounds).apply { inset(-dp(18f), -dp(18f)) }
            hitBounds.contains(x, y)
        }

    private fun bounds(control: Control, widthPx: Float, heightPx: Float): RectF =
        RectF(
            (control.x - control.width / 2f) * widthPx,
            (control.y - control.height / 2f) * heightPx,
            (control.x + control.width / 2f) * widthPx,
            (control.y + control.height / 2f) * heightPx
        )

    private fun press(control: Control) {
        if (!downControls.add(control.id)) return
        val code = keyBindings[control.id] ?: return
        val count = pressedKeyCounts[code] ?: 0
        pressedKeyCounts[code] = count + 1
        if (count == 0) sendKey("down", code)
    }

    private fun release(id: String) {
        if (!downControls.remove(id)) return
        val code = keyBindings[id] ?: return
        val count = pressedKeyCounts[code] ?: return
        if (count <= 1) {
            pressedKeyCounts.remove(code)
            sendKey("up", code)
        } else {
            pressedKeyCounts[code] = count - 1
        }
    }

    private fun loadBindings() {
        for (id in keyBindings.keys) {
            keyBindings[id] = preferences.getString("binding-$id", keyBindings.getValue(id)) ?: keyBindings.getValue(id)
        }
    }

    private fun loadLayout() {
        val suffix = if (portrait) "portrait" else "landscape"
        val defaults = if (portrait) {
            mapOf(
                "key1" to Control("key1", "", false, false, .23f, .40f, .20f, .17f),
                "key2" to Control("key2", "", false, false, .49f, .40f, .20f, .17f),
                "key3" to Control("key3", "", true, false, .12f, .60f, .20f, .17f),
                "key4" to Control("key4", "", true, false, .36f, .60f, .20f, .17f),
                "key5" to Control("key5", "", true, false, .60f, .60f, .20f, .17f),
                "scratch" to Control("scratch", "", false, true, .84f, .50f, .28f, .20f)
            )
        } else {
            mapOf(
                "key1" to Control("key1", "", false, false, .17f, .35f, .12f, .30f),
                "key2" to Control("key2", "", false, false, .32f, .35f, .12f, .30f),
                "key3" to Control("key3", "", true, false, .13f, .69f, .12f, .30f),
                "key4" to Control("key4", "", true, false, .28f, .69f, .12f, .30f),
                "key5" to Control("key5", "", true, false, .43f, .69f, .12f, .30f),
                "scratch" to Control("scratch", "", false, true, .79f, .51f, .44f, .48f)
            )
        }
        for (control in models) {
            val default = defaults.getValue(control.id)
            control.x = preferences.getFloat("$suffix-${control.id}-x", default.x)
            control.y = preferences.getFloat("$suffix-${control.id}-y", default.y)
            control.width = preferences.getFloat("$suffix-${control.id}-w", default.width)
            control.height = preferences.getFloat("$suffix-${control.id}-h", default.height)
        }
    }

    private fun saveLayout() {
        val suffix = if (portrait) "portrait" else "landscape"
        val editor = preferences.edit()
        for (control in models) {
            editor.putFloat("$suffix-${control.id}-x", control.x)
            editor.putFloat("$suffix-${control.id}-y", control.y)
            editor.putFloat("$suffix-${control.id}-w", control.width)
            editor.putFloat("$suffix-${control.id}-h", control.height)
        }
        editor.apply()
    }

    private fun distance(x1: Float, y1: Float, x2: Float, y2: Float): Float = hypot(x2 - x1, y2 - y1)

    private fun displayBinding(code: String): String = when {
        code == "Space" -> "SPACE"
        code.startsWith("Key") -> code.removePrefix("Key")
        code.startsWith("Digit") -> code.removePrefix("Digit")
        code.startsWith("Arrow") -> code.removePrefix("Arrow")
        else -> code
    }

    private fun dp(value: Float): Float = value * resources.displayMetrics.density
}
