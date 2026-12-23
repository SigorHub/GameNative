package app.gamenative.s24.input

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.SparseIntArray
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.winlator.inputcontrols.Binding
import java.util.EnumMap
import kotlin.math.hypot
import kotlin.math.min

/**
 * 터치를 마우스로 보내는 길. [send]는 (MotionEvent 동작, 화면 x, 화면 y, 오른쪽 버튼인지)를 받는다.
 * [nativeLeft]면 게임 화면이 터치를 왼쪽 클릭으로 직접 알아듣는 것이라 왼쪽일 때는 끼어들지 않는다.
 */
class PadMouse(val nativeLeft: Boolean, val send: (Int, Float, Float, Boolean) -> Unit)

/**
 * RPG용 화면 패드. 터치가 기본이고 패드는 보조다.
 *
 * 화면 전체를 덮는 뷰 하나로 만들면 방향키를 누른 채 게임을 터치할 때 그 손가락까지 패드가 가져간다. 그래서
 * 필요한 자리에만 작은 뷰를 따로 붙이고, 나머지 손가락은 안드로이드가 아래의 게임 화면으로 나눠 보내게 한다.
 */
class TouchPad(
    private val activity: Activity,
    private val prefs: PadPrefs,
    private val keyboardOnly: Boolean,
    private val confirm: Binding,
    private val mouse: PadMouse?,
    private val send: (Binding, Boolean) -> Unit,
    private val openMenu: () -> Unit,
) {
    private val root: FrameLayout = activity.findViewById(android.R.id.content)
    private val keys = KeySender(if (keyboardOnly) RUNNER_MIN_PRESS_MS else MIN_PRESS_MS, send)
    private val views = mutableListOf<View>()
    private val latched = mutableSetOf<Binding>()
    private var settingsOpen = false
    private var visible = false
    private var rightClick = false

    private val density = activity.resources.displayMetrics.density
    private fun dp(value: Number): Int = (value.toFloat() * density).toInt()
    private fun scaled(value: Int): Int = dp(value * prefs.size / 100f)

    private val gestures get() = prefs.gestures ?: keyboardOnly

    fun setVisible(show: Boolean) {
        if (visible == show) return
        visible = show
        if (!show) settingsOpen = false
        rebuild()
    }

    fun release() {
        visible = false
        rebuild()
    }

    private fun rebuild() {
        keys.releaseAll()
        latched.clear()
        views.forEach(root::removeView)
        views.clear()
        if (!visible) return

        // 맨 아래에 깔아야 버튼이 먼저 터치를 받는다.
        when {
            gestures -> add(GestureView(activity), Gravity.CENTER, MATCH, MATCH, marginV = 0, marginH = 0)
            mouse != null && (rightClick || !mouse.nativeLeft) -> add(MouseView(activity, mouse), Gravity.CENTER, MATCH, MATCH, marginV = 0, marginH = 0)
        }
        val left = if (prefs.swapped) Gravity.END else Gravity.START
        val right = if (prefs.swapped) Gravity.START else Gravity.END
        val barView = toolbar()
        if (prefs.hasToolbarPos) {
            add(barView, Gravity.TOP or Gravity.START, WRAP, WRAP, marginV = 0, marginH = 0)
            barView.post {
                val maxX = (root.width - barView.width).coerceAtLeast(0).toFloat()
                val maxY = (root.height - barView.height).coerceAtLeast(0).toFloat()
                barView.x = prefs.toolbarX.coerceIn(0f, maxX)
                barView.y = prefs.toolbarY.coerceIn(0f, maxY)
            }
        } else {
            add(barView, Gravity.TOP or right, WRAP, WRAP, marginV = 6)
        }
        if (prefs.collapsed) return
        add(DirectionView(activity), Gravity.BOTTOM or left, scaled(148), scaled(148), marginV = 18)
        add(ActionView(activity), Gravity.BOTTOM or right, scaled(158), scaled(158), marginV = 10)
        if (settingsOpen) add(settings(), Gravity.CENTER, dp(300), WRAP, marginV = 0, marginH = 0)
    }

    private fun add(view: View, gravity: Int, width: Int, height: Int, marginV: Int, marginH: Int = 8) {
        root.addView(
            view,
            FrameLayout.LayoutParams(width, height, gravity).apply { setMargins(dp(marginH), dp(marginV), dp(marginH), dp(marginV)) },
        )
        views += view
    }

    // ---- 오른쪽 위 세로 버튼과 펼침 (드래그 이동 + 4번째 커스텀 단축키 지원) ----

    @SuppressLint("ClickableViewAccessibility")
    private fun toolbar(): View {
        val container = row()
        val bar = column()
        val dragSlop = dp(10).toFloat()

        fun attachDragOrClick(btn: TextView, onTap: () -> Unit) {
            var downRawX = 0f
            var downRawY = 0f
            var startX = 0f
            var startY = 0f
            var dragged = false
            btn.setOnTouchListener { v, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        downRawX = event.rawX
                        downRawY = event.rawY
                        startX = container.x
                        startY = container.y
                        dragged = false
                        true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val dx = event.rawX - downRawX
                        val dy = event.rawY - downRawY
                        if (!dragged && hypot(dx.toDouble(), dy.toDouble()) >= dragSlop) {
                            dragged = true
                        }
                        if (dragged) {
                            val maxX = (root.width - container.width).coerceAtLeast(0).toFloat()
                            val maxY = (root.height - container.height).coerceAtLeast(0).toFloat()
                            container.x = (startX + dx).coerceIn(0f, maxX)
                            container.y = (startY + dy).coerceIn(0f, maxY)
                        }
                        true
                    }
                    MotionEvent.ACTION_UP -> {
                        if (dragged) {
                            prefs.toolbarX = container.x
                            prefs.toolbarY = container.y
                        } else {
                            tick(v)
                            onTap()
                        }
                        true
                    }
                    MotionEvent.ACTION_CANCEL -> true
                    else -> false
                }
            }
        }

        fun attachDragOrKey(btn: TextView, key: Binding) {
            var downRawX = 0f
            var downRawY = 0f
            var startX = 0f
            var startY = 0f
            var dragged = false
            var keyDown = false
            btn.setOnTouchListener { v, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        downRawX = event.rawX
                        downRawY = event.rawY
                        startX = container.x
                        startY = container.y
                        dragged = false
                        keyDown = true
                        keys.press(key)
                        tick(v)
                        paintChip(btn, true)
                        true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val dx = event.rawX - downRawX
                        val dy = event.rawY - downRawY
                        if (!dragged && hypot(dx.toDouble(), dy.toDouble()) >= dragSlop) {
                            dragged = true
                            if (keyDown) {
                                keyDown = false
                                paintChip(btn, false)
                                keys.release(key)
                            }
                        }
                        if (dragged) {
                            val maxX = (root.width - container.width).coerceAtLeast(0).toFloat()
                            val maxY = (root.height - container.height).coerceAtLeast(0).toFloat()
                            container.x = (startX + dx).coerceIn(0f, maxX)
                            container.y = (startY + dy).coerceIn(0f, maxY)
                        }
                        true
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        if (dragged) {
                            prefs.toolbarX = container.x
                            prefs.toolbarY = container.y
                        }
                        if (keyDown) {
                            keyDown = false
                            paintChip(btn, false)
                            keys.release(key)
                        }
                        true
                    }
                    else -> false
                }
            }
        }

        fun tool(label: String, active: Boolean = false, onClick: () -> Unit) {
            val btn = chip(label, 32, width = 48, active = active)
            attachDragOrClick(btn, onClick)
            bar.addView(btn)
        }

        tool("☰") { openMenu() }
        if (gestures || mouse != null) tool(if (rightClick) "우클릭" else "좌클릭", active = rightClick) { rightClick = !rightClick; rebuild() }
        if (prefs.collapsed) {
            tool("버튼") { prefs.collapsed = false; rebuild() }
        } else {
            tool(if (prefs.extraKeys) "키 −" else "키 +", active = prefs.extraKeys) { prefs.extraKeys = !prefs.extraKeys; rebuild() }
            tool("⚙", active = settingsOpen) { settingsOpen = !settingsOpen; rebuild() }
            tool("숨김") { prefs.collapsed = true; settingsOpen = false; rebuild() }
        }
        // [Y91] 4th customizable quick shortcut button (default: Space) — tap/hold to send key, drag to move bar
        val quickBtn = chip(prefs.quickKeyLabel, 32, width = 48, active = false)
        attachDragOrKey(quickBtn, prefs.quickKeyBinding)
        bar.addView(quickBtn)

        val panel = if (prefs.extraKeys && !prefs.collapsed) extraKeys() else null
        if (panel != null && !prefs.swapped) container.addView(panel)
        container.addView(bar)
        if (panel != null && prefs.swapped) container.addView(panel)
        return container
    }

    private fun extraKeys(): View = column().apply {
        listOf(
            listOf("Q" to Binding.KEY_Q, "W" to Binding.KEY_W, "Shift" to Binding.KEY_SHIFT_L),
            listOf("A" to Binding.KEY_A, "S" to Binding.KEY_S, "Space" to Binding.KEY_SPACE),
            listOf("D" to Binding.KEY_D, "Tab" to Binding.KEY_TAB, "Alt" to Binding.KEY_ALT_L),
        ).forEach { line ->
            addView(row().apply { line.forEach { (label, key) -> addView(keyChip(label, key)) } })
        }
        addView(
            row().apply {
                addView(latchChip("Ctrl", Binding.KEY_CTRL_L))
                addView(latchChip("달리기", Binding.KEY_SHIFT_L))
            },
        )
    }

    private fun settings(): View {
        val list = column().apply {
            setPadding(dp(14), dp(10), dp(14), dp(10))
            background = GradientDrawable().apply {
                cornerRadius = dp(16).toFloat()
                setColor(PANEL)
                setStroke(dp(1), BORDER)
            }
            isClickable = true // 빈 곳을 눌러도 게임으로 새지 않게 한다.
        }
        fun stepper(title: String, value: String, change: (Int) -> Unit) = list.addView(
            settingRow("$title  $value").apply {
                addView(chip("−", 38, width = 46) { change(-10); rebuild() })
                addView(chip("+", 38, width = 46) { change(10); rebuild() })
            },
        )
        fun toggle(title: String, on: Boolean, change: (Boolean) -> Unit) = list.addView(
            settingRow(title).apply { addView(chip(if (on) "켬" else "끔", 38, width = 60, active = on) { change(!on); rebuild() }) },
        )
        stepper("크기", "${prefs.size}%") { prefs.size += it }
        stepper("진하기", "${prefs.opacity}%") { prefs.opacity += it }
        toggle("화면 터치로 조작", gestures) { prefs.gestures = it }
        if (gestures) {
            list.addView(
                TextView(activity).apply {
                    text = "톡 치면 확인(우클릭이면 취소) · 두 손가락은 취소 · 끌면 이동"
                    setTextColor(LINE)
                    textSize = 12f
                },
            )
        }
        toggle("십자키 대신 스틱 (대각선)", prefs.stick) { prefs.stick = it }
        toggle("왼손잡이 (좌우 바꾸기)", prefs.swapped) { prefs.swapped = it }
        toggle("확인 버튼 연타", prefs.turbo) { prefs.turbo = it }
        toggle("누를 때 진동", prefs.haptic) { prefs.haptic = it }
        list.addView(
            settingRow("빠른 단축키 (${prefs.quickKeyLabel})").apply {
                addView(
                    chip("바꾸기", 38, width = 66, active = true) {
                        val opts = PadPrefs.QUICK_KEY_OPTIONS
                        val cur = opts.indexOfFirst { it.first == prefs.quickKeyBinding }.coerceAtLeast(0)
                        val next = opts[(cur + 1) % opts.size]
                        prefs.quickKeyName = next.first.name
                        rebuild()
                    },
                )
            },
        )
        list.addView(
            settingRow("").apply {
                addView(chip("처음대로", 38) { prefs.resetLook(); rebuild() })
                addView(chip("닫기", 38, active = true) { settingsOpen = false; rebuild() })
            },
        )
        return ScrollView(activity).apply { addView(list) }
    }

    private fun settingRow(title: String) = row().apply {
        gravity = Gravity.CENTER_VERTICAL
        addView(
            TextView(activity).apply {
                text = title
                setTextColor(TEXT)
                textSize = 14f
            },
            LinearLayout.LayoutParams(0, WRAP, 1f),
        )
    }

    private fun row() = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
    private fun column() = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }

    private fun chip(label: String, height: Int, width: Int? = null, active: Boolean = false, onClick: (() -> Unit)? = null) =
        TextView(activity).apply {
            text = label
            gravity = Gravity.CENTER
            textSize = 12f
            if (width == null) setPadding(dp(8), 0, dp(8), 0)
            if (width == null) minWidth = dp(40)
            paintChip(this, active)
            layoutParams = LinearLayout.LayoutParams(width?.let(::dp) ?: WRAP, dp(height)).apply { setMargins(dp(2), dp(2), dp(2), dp(2)) }
            if (onClick != null) {
                setOnClickListener {
                    tick(this)
                    onClick()
                }
            }
        }

    private fun paintChip(view: TextView, active: Boolean) {
        view.setTextColor(if (active) ACCENT else TEXT)
        view.background = GradientDrawable().apply {
            cornerRadius = dp(10).toFloat()
            setColor(CHIP)
            setStroke(dp(1), if (active) ACCENT else BORDER)
        }
        view.alpha = if (settingsOpen) 1f else (prefs.opacity / 100f + 0.15f).coerceAtMost(1f)
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun keyChip(label: String, key: Binding) = chip(label, 36, width = 48).apply {
        setPadding(0, 0, 0, 0)
        setOnTouchListener { view, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    keys.press(key)
                    tick(view)
                    paintChip(this, true)
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    paintChip(this, false)
                    keys.release(key)
                }
            }
            true
        }
    }

    /** 한 번 누르면 눌린 채로 있고, 다시 누르면 풀린다. */
    private fun latchChip(label: String, key: Binding) = chip(label, 36, width = 48).apply {
        setPadding(0, 0, 0, 0)
        setOnClickListener {
            tick(this)
            val on = latched.add(key)
            if (on) keys.press(key) else { latched.remove(key); keys.release(key) }
            paintChip(this, on)
        }
    }

    private fun tick(view: View) {
        if (prefs.haptic) view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
    }

    // ---- 그리는 버튼 ----

    private abstract inner class PadView(context: Context) : View(context) {
        protected val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val edge = listOf(Rect())

        init {
            alpha = prefs.opacity / 100f
            isFocusable = false
        }

        // 화면 끝에서 미는 동작이 "뒤로 가기"로 먹히지 않게 한다.
        override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
            edge[0].set(0, 0, width, height)
            systemGestureExclusionRects = edge
        }

        protected fun disc(canvas: Canvas, x: Float, y: Float, radius: Float, pressed: Boolean) {
            paint.style = Paint.Style.FILL
            paint.color = if (pressed) PRESSED else FILL
            canvas.drawCircle(x, y, radius, paint)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = dp(1.5f).toFloat()
            paint.color = if (pressed) ACCENT else LINE
            canvas.drawCircle(x, y, radius - paint.strokeWidth, paint)
        }
    }

    private inner class DirectionKeys {
        var mask = 0
            private set

        /** 새로 눌린 방향이 있으면 true. */
        fun apply(next: Int): Boolean {
            val fresh = next and mask.inv() != 0
            // 뗄 것을 먼저 떼야 좌우를 빠르게 바꿀 때 둘 다 눌린 순간이 없다.
            DIRECTIONS.forEach { (bit, key) -> if (mask and bit != 0 && next and bit == 0) keys.release(key, now = true) }
            DIRECTIONS.forEach { (bit, key) -> if (next and bit != 0 && mask and bit == 0) keys.press(key) }
            mask = next
            return fresh
        }
    }

    /**
     * 마우스를 모르는 게임에서 터치를 키로 바꾼다. 톡 치면 확인, 두 손가락은 취소, 끌면 그 자리가 스틱이 된다.
     * 끄는 중에 다른 손가락으로 톡 치면 확인이다.
     */
    private inner class GestureView(context: Context) : View(context) {
        private val directions = DirectionKeys()
        private val reach = dp(56).toFloat()
        private var pointer = -1
        private var startX = 0f
        private var startY = 0f
        private var moved = false
        private var second = false

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(event: MotionEvent): Boolean {
            if (event.actionMasked == MotionEvent.ACTION_DOWN) requestUnbufferedDispatch(event) // 화면 주기에 묶어 두지 않고 바로 받는다.
            val index = event.actionIndex
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    pointer = event.getPointerId(0)
                    startX = event.x
                    startY = event.y
                    moved = false
                    second = false
                }
                MotionEvent.ACTION_POINTER_DOWN -> {
                    second = true
                    tap(if (moved) confirm else Binding.KEY_X)
                }
                MotionEvent.ACTION_MOVE -> event.findPointerIndex(pointer).takeIf { it >= 0 }?.let { move(event.getX(it), event.getY(it)) }
                MotionEvent.ACTION_POINTER_UP -> if (event.getPointerId(index) == pointer) stop()
                MotionEvent.ACTION_UP -> {
                    if (!moved && !second) tap(if (rightClick) Binding.KEY_X else confirm)
                    stop()
                }
                MotionEvent.ACTION_CANCEL -> stop()
            }
            return true
        }

        private fun move(x: Float, y: Float) {
            if (second && !moved) return // 두 손가락 취소는 조금 움직여도 이동이 아니다.
            val far = hypot(x - startX, y - startY)
            if (far > reach) {
                // 중심이 손가락을 따라와야 되돌릴 때 바로 반대로 간다.
                startX = x - (x - startX) * reach / far
                startY = y - (y - startY) * reach / far
            }
            val next = PadLogic.cross(x - startX, y - startY, reach, directions.mask)
            if (next != 0) moved = true
            directions.apply(next)
        }

        private fun stop() {
            pointer = -1
            directions.apply(0)
        }

        private fun tap(key: Binding) {
            keys.press(key)
            keys.release(key)
            tick(this)
        }
    }

    private inner class DirectionView(context: Context) : PadView(context) {
        private var pointer = -1
        private val directions = DirectionKeys()
        private val mask get() = directions.mask
        private var knobX = 0f
        private var knobY = 0f
        private val arrow = Path()
        private val cross = Path()
        private val bar = Path()

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(event: MotionEvent): Boolean {
            if (event.actionMasked == MotionEvent.ACTION_DOWN) requestUnbufferedDispatch(event) // 화면 주기에 묶어 두지 않고 바로 받는다.
            val index = event.actionIndex
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    val x = event.x - width / 2f
                    val y = event.y - height / 2f
                    pointer = event.getPointerId(index)
                    move(x, y)
                }
                MotionEvent.ACTION_MOVE -> event.findPointerIndex(pointer).takeIf { it >= 0 }?.let {
                    move(event.getX(it) - width / 2f, event.getY(it) - height / 2f)
                }
                MotionEvent.ACTION_POINTER_UP -> if (event.getPointerId(index) == pointer) stop()
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> stop()
            }
            return true
        }

        private fun move(x: Float, y: Float) {
            val reach = width * 0.28f
            val far = hypot(x, y)
            val limit = if (far > reach) reach / far else 1f
            knobX = x * limit
            knobY = y * limit
            apply(if (prefs.stick) PadLogic.directions(x, y, width / 2f) else PadLogic.cross(x, y, width / 2f, mask))
        }

        private fun stop() {
            pointer = -1
            knobX = 0f
            knobY = 0f
            apply(0)
        }

        private fun apply(next: Int) {
            if (directions.apply(next)) tick(this)
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            val c = width / 2f
            if (prefs.stick) {
                disc(canvas, c, c, c, pressed = false)
                disc(canvas, c + knobX, c + knobY, width * 0.21f, pressed = pointer >= 0)
                return
            }
            val arm = width * 0.17f // 십자 막대의 절반 폭
            val end = c - dp(2)
            cross.reset()
            cross.addRoundRect(c - arm, c - end, c + arm, c + end, arm * 0.35f, arm * 0.35f, Path.Direction.CW)
            bar.reset()
            bar.addRoundRect(c - end, c - arm, c + end, c + arm, arm * 0.35f, arm * 0.35f, Path.Direction.CW)
            cross.op(bar, Path.Op.UNION)
            paint.style = Paint.Style.FILL
            paint.color = FILL
            canvas.drawPath(cross, paint)
            DIRECTIONS.forEachIndexed { i, (bit, _) ->
                canvas.save()
                canvas.rotate(90f * i, c, c)
                val on = mask and bit != 0
                if (on) {
                    paint.color = PRESSED
                    canvas.drawRoundRect(c - arm, c - end, c + arm, c - arm, arm * 0.35f, arm * 0.35f, paint)
                }
                paint.color = if (on) Color.WHITE else LINE
                arrow.reset()
                arrow.moveTo(c, width * 0.08f)
                arrow.lineTo(c - width * 0.08f, width * 0.21f)
                arrow.lineTo(c + width * 0.08f, width * 0.21f)
                arrow.close()
                canvas.drawPath(arrow, paint)
                canvas.restore()
            }
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = dp(1.5f).toFloat()
            paint.color = LINE
            canvas.drawPath(cross, paint)
        }
    }

    private inner class ActionView(context: Context) : PadView(context) {
        private inner class Button(val label: String, val sub: String, val key: Binding, val x: Float, val y: Float, val r: Float)

        // 위치와 크기는 뷰 너비에 대한 비율. 엄지가 닿는 아래쪽에 자주 쓰는 확인을 크게 둔다.
        private val buttons = listOf(
            Button("확인", confirm.name.removePrefix("KEY_"), confirm, 0.74f, 0.74f, 0.25f),
            Button("취소", "X", Binding.KEY_X, 0.24f, 0.80f, 0.20f),
            Button("Enter", "", Binding.KEY_ENTER, 0.78f, 0.25f, 0.20f),
            Button("Esc", "", Binding.KEY_ESC, 0.33f, 0.36f, 0.18f),
        ).map { if (prefs.swapped) Button(it.label, it.sub, it.key, 1f - it.x, it.y, it.r) else it }
        private val held = SparseIntArray()
        private val turbo = Runnable { repeatConfirm() }
        private var turboDown = false

        private fun hit(x: Float, y: Float): Int = buttons.indices
            .minByOrNull { hypot(x - buttons[it].x * width, y - buttons[it].y * width) / buttons[it].r }
            ?.takeIf { hypot(x - buttons[it].x * width, y - buttons[it].y * width) <= buttons[it].r * width * 1.2f } ?: -1

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(event: MotionEvent): Boolean {
            if (event.actionMasked == MotionEvent.ACTION_DOWN) requestUnbufferedDispatch(event) // 화면 주기에 묶어 두지 않고 바로 받는다.
            val index = event.actionIndex
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                    val target = hit(event.getX(index), event.getY(index))
                    if (target < 0) return event.actionMasked != MotionEvent.ACTION_DOWN
                    change(event.getPointerId(index), target)
                }
                // 손가락을 떼지 않고 옆 버튼으로 미끄러져도 눌린다.
                MotionEvent.ACTION_MOVE -> for (i in 0 until event.pointerCount) {
                    val target = hit(event.getX(i), event.getY(i))
                    if (target >= 0) change(event.getPointerId(i), target)
                }
                MotionEvent.ACTION_POINTER_UP -> change(event.getPointerId(index), -1)
                MotionEvent.ACTION_UP -> change(event.getPointerId(index), -1)
                MotionEvent.ACTION_CANCEL -> while (held.size() > 0) change(held.keyAt(0), -1)
            }
            return true
        }

        private fun isHeld(button: Int) = held.indexOfValue(button) >= 0

        private fun change(pointer: Int, target: Int) {
            val before = held.get(pointer, -1)
            if (before == target) return
            held.delete(pointer)
            if (before >= 0 && !isHeld(before)) up(before)
            if (target >= 0) {
                val fresh = !isHeld(target)
                held.put(pointer, target)
                if (fresh) down(target)
            }
            invalidate()
        }

        private fun down(button: Int) {
            keys.press(buttons[button].key)
            tick(this)
            if (button == 0 && prefs.turbo) {
                turboDown = true
                postDelayed(turbo, TURBO_START_MS)
            }
        }

        private fun up(button: Int) {
            if (button == 0) removeCallbacks(turbo)
            keys.release(buttons[button].key)
        }

        private fun repeatConfirm() {
            turboDown = !turboDown
            if (turboDown) keys.press(buttons[0].key) else keys.release(buttons[0].key, now = true)
            postDelayed(turbo, TURBO_STEP_MS)
        }

        override fun onDetachedFromWindow() {
            removeCallbacks(turbo)
            super.onDetachedFromWindow()
        }

        override fun onDraw(canvas: Canvas) {
            paint.textAlign = Paint.Align.CENTER
            buttons.forEachIndexed { i, b ->
                val x = b.x * width
                val y = b.y * width
                val r = b.r * width
                disc(canvas, x, y, r, isHeld(i))
                paint.style = Paint.Style.FILL
                paint.color = Color.WHITE
                paint.textSize = min(r * 0.52f, r * 1.5f / b.label.length)
                canvas.drawText(b.label, x, y + r * (if (b.sub.isEmpty()) 0.18f else 0.08f), paint)
                paint.color = LINE
                paint.textSize = r * 0.32f
                canvas.drawText(b.sub, x, y + r * 0.52f, paint)
            }
        }
    }

    /** 터치한 자리를 마우스로 누른다. 톡 치면 클릭, 누른 채 움직이면 드래그다. */
    private inner class MouseView(context: Context, private val mouse: PadMouse) : View(context) {
        private var pointer = -1
        private var right = false
        private var since = 0L
        private var x = 0f
        private var y = 0f
        private val lift = Runnable { up() }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    requestUnbufferedDispatch(event)
                    finish()
                    pointer = event.getPointerId(0)
                    right = rightClick
                    since = SystemClock.uptimeMillis()
                    send(MotionEvent.ACTION_DOWN, event, 0)
                }
                MotionEvent.ACTION_MOVE -> event.findPointerIndex(pointer).takeIf { it >= 0 }?.let { send(MotionEvent.ACTION_MOVE, event, it) }
                MotionEvent.ACTION_POINTER_UP -> if (event.getPointerId(event.actionIndex) == pointer) release()
                MotionEvent.ACTION_UP -> release()
                MotionEvent.ACTION_CANCEL -> finish()
            }
            return true
        }

        private fun send(action: Int, event: MotionEvent, index: Int) {
            x = event.getRawX(index)
            y = event.getRawY(index)
            mouse.send(action, x, y, right)
        }

        private fun release() {
            if (pointer < 0) return
            val wait = since + MIN_PRESS_MS - SystemClock.uptimeMillis()
            if (wait > 0) postDelayed(lift, wait) else up()
        }

        private fun up() {
            pointer = -1
            mouse.send(MotionEvent.ACTION_UP, x, y, right)
        }

        /** 누른 채로 남은 버튼이 있으면 지금 뗀다. */
        private fun finish() {
            removeCallbacks(lift)
            if (pointer >= 0) up()
        }

        override fun onDetachedFromWindow() {
            finish()
            super.onDetachedFromWindow()
        }
    }

    /** 같은 키를 여러 버튼이 눌러도 마지막 손가락이 떨어질 때 뗀다. 너무 짧은 터치도 게임이 읽을 만큼은 눌러 둔다. */
    private class KeySender(private val minPressMs: Long, private val send: (Binding, Boolean) -> Unit) {
        private val handler = Handler(Looper.getMainLooper())
        private val count = EnumMap<Binding, Int>(Binding::class.java)
        private val since = EnumMap<Binding, Long>(Binding::class.java)
        private val pending = EnumMap<Binding, Runnable>(Binding::class.java)

        fun press(key: Binding) {
            // 빠르게 두 번 누르면 미뤄 둔 떼기를 먼저 보내야 두 번째도 새로 누른 것이 된다.
            pending.remove(key)?.let {
                handler.removeCallbacks(it)
                drop(key)
            }
            val n = (count[key] ?: 0) + 1
            count[key] = n
            if (n == 1) {
                since[key] = SystemClock.uptimeMillis()
                send(key, true)
            }
        }

        fun release(key: Binding, now: Boolean = false) {
            val wait = (since[key] ?: 0L) + minPressMs - SystemClock.uptimeMillis()
            if (now || wait <= 0 || (count[key] ?: 0) > 1) {
                drop(key)
                return
            }
            val task = Runnable {
                pending.remove(key)
                drop(key)
            }
            pending[key] = task
            handler.postDelayed(task, wait)
        }

        private fun drop(key: Binding) {
            val n = (count[key] ?: return) - 1
            if (n > 0) {
                count[key] = n
            } else {
                count.remove(key)
                send(key, false)
            }
        }

        fun releaseAll() {
            handler.removeCallbacksAndMessages(null)
            pending.clear()
            count.keys.toList().forEach { send(it, false) }
            count.clear()
        }
    }

    private companion object {
        const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
        const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
        const val MIN_PRESS_MS = 40L // 60fps에서 두 프레임 남짓. 게임이 프레임마다 한 번만 키를 읽는다.
        const val RUNNER_MIN_PRESS_MS = 70L // mkxp-z는 40ms로 누르면 놓치고 60ms부터 받는다(실측).
        const val TURBO_START_MS = 250L
        const val TURBO_STEP_MS = 70L
        val DIRECTIONS = listOf(
            PadLogic.UP to Binding.KEY_UP,
            PadLogic.RIGHT to Binding.KEY_RIGHT,
            PadLogic.DOWN to Binding.KEY_DOWN,
            PadLogic.LEFT to Binding.KEY_LEFT,
        )
        val ACCENT = Color.rgb(56, 189, 248)
        val TEXT = Color.rgb(241, 245, 249)
        val LINE = Color.argb(200, 226, 232, 240)
        val FILL = Color.argb(110, 20, 25, 35)
        val PRESSED = Color.argb(150, 56, 189, 248)
        val CHIP = Color.argb(190, 20, 25, 35)
        val PANEL = Color.argb(240, 11, 14, 20)
        val BORDER = Color.rgb(58, 74, 100)
    }
}
