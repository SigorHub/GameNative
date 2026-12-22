package app.gamenative.s24.runner

import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.RelativeLayout
import android.widget.TextView
import app.gamenative.s24.display.DisplayScaleMode
import app.gamenative.s24.session.S24State
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Shared lightweight Android View overlay for native RPG Maker runners (EasyRPG / mkxp-z).
 * Runs inside isolated `:easyrpg` / `:mkxpz` processes with zero Compose overhead.
 * Provides:
 * - S24U edge-to-edge immersive fullscreen + punch-hole cutout + 60Hz pacing
 * - Live Fit / Fill / Stretch surface scaling
 * - Ergonomic translucent virtual RPG gamepad (auto-hides on physical controller)
 * - Y91 Korean in-game menu (scale mode, virtual pad toggle, encoding, Wine fallback, exit)
 */
class NativeRunnerOverlay(
    private val activity: Activity,
    private val appId: String,
    private val gameTitle: String,
    private val runnerName: String,
    private val gameAspectW: Int,
    private val gameAspectH: Int,
    initialScaleMode: DisplayScaleMode,
    private val onKeyInject: (keyCode: Int, isDown: Boolean) -> Unit,
    private val onScaleModeApplied: ((DisplayScaleMode) -> Unit)? = null,
    private val onToggleFps: (() -> Unit)? = null,
    private val onEncodingSelected: ((String) -> Unit)? = null,
    private val onSwitchToWine: () -> Unit,
    private val onExitGame: () -> Unit,
) {
    var scaleMode: DisplayScaleMode = initialScaleMode
        private set

    private var surfaceView: View? = null
    private var rootContainer: ViewGroup? = null
    private var controlsLayer: FrameLayout? = null
    private var controlsVisible = true
    private var autoHiddenForGamepad = false

    fun applyImmersiveAndRefreshRate() {
        val w = activity.window
        w.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val lp = w.attributes
            lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            // RPG Maker games run at 60Hz; prefer 60Hz to avoid 120Hz judder or speed glitches
            lp.preferredRefreshRate = 60f
            w.attributes = lp
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            w.setDecorFitsSystemWindows(false)
            w.insetsController?.let { c ->
                c.hide(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
                c.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        } else {
            @Suppress("DEPRECATION")
            w.decorView.systemUiVisibility = (
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
                    View.SYSTEM_UI_FLAG_FULLSCREEN or
                    View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                    View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                    View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                    View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                )
        }
    }

    fun attach(root: ViewGroup, surface: View) {
        this.rootContainer = root
        this.surfaceView = surface
        root.setBackgroundColor(Color.BLACK)

        val overlay = FrameLayout(activity).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
            isClickable = false
            isFocusable = false
        }

        // Top-center subtle menu trigger pill (safe from S24U punch-hole and gesture edges)
        val menuPill = TextView(activity).apply {
            text = "Y91 메뉴"
            setTextColor(Color.argb(220, 240, 244, 248))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setPadding(dp(14), dp(6), dp(14), dp(6))
            background = pillDrawable(Color.argb(135, 18, 22, 30), Color.argb(90, 255, 255, 255), dp(16))
            setOnClickListener { openMenu() }
        }
        overlay.addView(
            menuPill,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.CENTER_HORIZONTAL,
            ).apply { topMargin = dp(8) },
        )

        val padLayer = FrameLayout(activity).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
            )
        }
        buildDpad(padLayer)
        buildActionButtons(padLayer)
        overlay.addView(padLayer)
        this.controlsLayer = padLayer

        root.addView(overlay)
        root.addOnLayoutChangeListener { _, l, t, r, b, oldL, oldT, oldR, oldB ->
            if ((r - l) != (oldR - oldL) || (b - t) != (oldB - oldT)) {
                applySurfaceScaling(r - l, b - t)
            }
        }
        root.post { applySurfaceScaling(root.width, root.height) }
    }

    fun applySurfaceScaling(containerW: Int, containerH: Int) {
        val surface = surfaceView ?: return
        if (containerW <= 0 || containerH <= 0) return

        val srcW = gameAspectW.toFloat().coerceAtLeast(1f)
        val srcH = gameAspectH.toFloat().coerceAtLeast(1f)
        val (dstW, dstH) = when (scaleMode) {
            DisplayScaleMode.STRETCH -> containerW to containerH
            DisplayScaleMode.FILL -> {
                val s = max(containerW / srcW, containerH / srcH)
                (srcW * s).roundToInt() to (srcH * s).roundToInt()
            }
            DisplayScaleMode.FIT -> {
                val s = min(containerW / srcW, containerH / srcH)
                (srcW * s).roundToInt() to (srcH * s).roundToInt()
            }
        }

        val left = (containerW - dstW) / 2
        val top = (containerH - dstH) / 2

        val lp = surface.layoutParams
        if (lp is RelativeLayout.LayoutParams) {
            lp.width = dstW
            lp.height = dstH
            lp.leftMargin = left
            lp.topMargin = top
            lp.addRule(RelativeLayout.CENTER_IN_PARENT, 0)
            surface.layoutParams = lp
        } else if (lp is FrameLayout.LayoutParams) {
            lp.width = dstW
            lp.height = dstH
            lp.gravity = Gravity.CENTER
            surface.layoutParams = lp
        } else {
            surface.layoutParams = ViewGroup.LayoutParams(dstW, dstH)
        }
        surface.requestLayout()
    }

    fun setScaleMode(mode: DisplayScaleMode) {
        scaleMode = mode
        rootContainer?.let { applySurfaceScaling(it.width, it.height) }
        onScaleModeApplied?.invoke(mode)
    }

    fun onPhysicalInput() {
        if (!autoHiddenForGamepad) {
            autoHiddenForGamepad = true
            updatePadVisibility()
        }
    }

    fun onTouchInput() {
        if (autoHiddenForGamepad) {
            autoHiddenForGamepad = false
            updatePadVisibility()
        }
    }

    private fun updatePadVisibility() {
        controlsLayer?.visibility = if (controlsVisible && !autoHiddenForGamepad) View.VISIBLE else View.GONE
    }

    fun openMenu() {
        val items = mutableListOf<Pair<String, () -> Unit>>()
        items += "화면 맞춤: ${scaleMode.labelKo} (눌러서 변경)" to {
            val modes = DisplayScaleMode.entries
            val labels = arrayOf(
                "맞춤 (비율 유지 · 기본)",
                "꽉 채움 (비율 유지 · 가장자리 잘림)",
                "늘리기 (화면 꽉 채움 · 잘림 없음)",
            )
            AlertDialog.Builder(activity, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("화면 맞춤")
                .setSingleChoiceItems(labels, modes.indexOf(scaleMode)) { d, which ->
                    setScaleMode(modes[which])
                    d.dismiss()
                }
                .setNegativeButton("닫기", null)
                .show()
        }
        items += (if (controlsVisible) "터치 버튼 숨기기" else "터치 버튼 보이기") to {
            controlsVisible = !controlsVisible
            autoHiddenForGamepad = false
            updatePadVisibility()
        }
        if (onToggleFps != null) {
            items += "FPS 표시 켜기 / 끄기" to { onToggleFps.invoke() }
        }
        if (onEncodingSelected != null) {
            items += "글자 깨짐 해결 (인코딩 변경)" to {
                val encodings = listOf("자동 감지 (추천)" to "auto", "한국어 (CP949)" to "949", "일본어 (Shift-JIS)" to "932")
                AlertDialog.Builder(activity, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                    .setTitle("게임 글자 인코딩 (재시작 후 적용)")
                    .setItems(encodings.map { it.first }.toTypedArray()) { _, idx ->
                        onEncodingSelected.invoke(encodings[idx].second)
                    }
                    .setNegativeButton("닫기", null)
                    .show()
            }
        }
        items += "안 될 때: 윈도우(Wine) 방식으로 전환" to {
            AlertDialog.Builder(activity, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Wine 방식으로 전환")
                .setMessage("이 게임을 전용 실행기 대신 윈도우(Wine) 방식으로 실행하도록 바꿉니다. 지금 종료하고 다시 실행할까요?")
                .setPositiveButton("전환하고 종료") { _, _ ->
                    S24State.requestWine(activity, appId)
                    onSwitchToWine()
                }
                .setNegativeButton("취소", null)
                .show()
        }
        items += "게임 종료" to { onExitGame() }

        AlertDialog.Builder(activity, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("$gameTitle · $runnerName")
            .setItems(items.map { it.first }.toTypedArray()) { _, which -> items[which].second() }
            .setNegativeButton("계속하기", null)
            .show()
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun buildDpad(parent: FrameLayout) {
        val btnSize = dp(52)
        val gap = dp(4)
        val total = btnSize * 3 + gap * 2

        val box = FrameLayout(activity)
        val specs = listOf(
            Triple("▲", KeyEvent.KEYCODE_DPAD_UP, Gravity.TOP or Gravity.CENTER_HORIZONTAL),
            Triple("▼", KeyEvent.KEYCODE_DPAD_DOWN, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL),
            Triple("◀", KeyEvent.KEYCODE_DPAD_LEFT, Gravity.START or Gravity.CENTER_VERTICAL),
            Triple("▶", KeyEvent.KEYCODE_DPAD_RIGHT, Gravity.END or Gravity.CENTER_VERTICAL),
        )
        for ((label, keyCode, grav) in specs) {
            val btn = makePadButton(label, keyCode, circle = false)
            box.addView(btn, FrameLayout.LayoutParams(btnSize, btnSize, grav))
        }

        // Offset safely away from punch-hole & bottom gesture bar
        parent.addView(
            box,
            FrameLayout.LayoutParams(total, total, Gravity.BOTTOM or Gravity.START).apply {
                leftMargin = dp(44)
                bottomMargin = dp(28)
            },
        )
    }

    private fun buildActionButtons(parent: FrameLayout) {
        val row = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.END
        }

        val topRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
        }
        topRow.addView(
            makePadButton("Shift", KeyEvent.KEYCODE_SHIFT_LEFT, circle = false),
            LinearLayout.LayoutParams(dp(64), dp(44)).apply { rightMargin = dp(10) },
        )
        topRow.addView(
            makePadButton("X", KeyEvent.KEYCODE_ESCAPE, circle = true),
            LinearLayout.LayoutParams(dp(58), dp(58)),
        )

        val bottomRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
        }
        bottomRow.addView(
            makePadButton("Z / 확인", KeyEvent.KEYCODE_ENTER, circle = true),
            LinearLayout.LayoutParams(dp(68), dp(68)).apply { topMargin = dp(10) },
        )

        row.addView(topRow)
        row.addView(bottomRow)

        parent.addView(
            row,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM or Gravity.END,
            ).apply {
                rightMargin = dp(44)
                bottomMargin = dp(28)
            },
        )
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun makePadButton(label: String, keyCode: Int, circle: Boolean): TextView {
        val idleBg = pillDrawable(Color.argb(95, 20, 26, 36), Color.argb(120, 210, 224, 245), if (circle) dp(40) else dp(12))
        val pressedBg = pillDrawable(Color.argb(175, 59, 130, 246), Color.argb(220, 255, 255, 255), if (circle) dp(40) else dp(12))
        return TextView(activity).apply {
            text = label
            gravity = Gravity.CENTER
            setTextColor(Color.argb(230, 245, 248, 255))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, if (label.length <= 2) 16f else 12f)
            background = idleBg
            setOnTouchListener { v, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        v.background = pressedBg
                        onKeyInject(keyCode, true)
                        true
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        v.background = idleBg
                        onKeyInject(keyCode, false)
                        true
                    }
                    else -> false
                }
            }
        }
    }

    private fun pillDrawable(fillColor: Int, strokeColor: Int, radiusPx: Int): GradientDrawable =
        GradientDrawable().apply {
            setColor(fillColor)
            setStroke(dp(1), strokeColor)
            cornerRadius = radiusPx.toFloat()
        }

    private fun dp(v: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), activity.resources.displayMetrics).roundToInt()
}
