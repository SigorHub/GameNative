package app.gamenative.s24.runner

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.RelativeLayout
import android.widget.TextView
import app.gamenative.s24.display.DisplayScaleMode
import app.gamenative.s24.input.PadPrefs
import app.gamenative.s24.input.TouchPad
import app.gamenative.s24.session.S24State
import com.winlator.inputcontrols.Binding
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
    private val confirmKey: Binding = Binding.KEY_Z,
) {
    var scaleMode: DisplayScaleMode = initialScaleMode
        private set

    private var surfaceView: View? = null
    private var menuPill: View? = null
    private var rootContainer: ViewGroup? = null
    // 다른 실행 방식과 같은 화면 패드. 이 실행기들의 게임은 키보드로만 하므로 터치도 키로 바꾼다.
    private val pad by lazy {
        TouchPad(
            activity = activity,
            prefs = PadPrefs(activity, appId),
            keyboardOnly = true,
            confirm = confirmKey,
            mouse = null,
            send = { binding, down -> KEY_CODES[binding]?.let { onKeyInject(it, down) } },
            openMenu = { openMenu() },
        )
    }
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
        this.menuPill = menuPill
        overlay.addView(
            menuPill,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.CENTER_HORIZONTAL,
            ).apply { topMargin = dp(8) },
        )

        root.addView(overlay)
        updatePadVisibility()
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
        val show = controlsVisible && !autoHiddenForGamepad
        pad.setVisible(show)
        menuPill?.visibility = if (show) View.GONE else View.VISIBLE // 패드가 있으면 ☰로 연다.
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

    private fun pillDrawable(fillColor: Int, strokeColor: Int, radiusPx: Int): GradientDrawable =
        GradientDrawable().apply {
            setColor(fillColor)
            setStroke(dp(1), strokeColor)
            cornerRadius = radiusPx.toFloat()
        }

    private fun dp(v: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), activity.resources.displayMetrics).roundToInt()

    private companion object {
        val KEY_CODES = mapOf(
            Binding.KEY_UP to KeyEvent.KEYCODE_DPAD_UP,
            Binding.KEY_DOWN to KeyEvent.KEYCODE_DPAD_DOWN,
            Binding.KEY_LEFT to KeyEvent.KEYCODE_DPAD_LEFT,
            Binding.KEY_RIGHT to KeyEvent.KEYCODE_DPAD_RIGHT,
            Binding.KEY_Z to KeyEvent.KEYCODE_Z,
            Binding.KEY_X to KeyEvent.KEYCODE_X,
            Binding.KEY_C to KeyEvent.KEYCODE_C,
            Binding.KEY_ENTER to KeyEvent.KEYCODE_ENTER,
            Binding.KEY_ESC to KeyEvent.KEYCODE_ESCAPE,
            Binding.KEY_Q to KeyEvent.KEYCODE_Q,
            Binding.KEY_W to KeyEvent.KEYCODE_W,
            Binding.KEY_A to KeyEvent.KEYCODE_A,
            Binding.KEY_S to KeyEvent.KEYCODE_S,
            Binding.KEY_D to KeyEvent.KEYCODE_D,
            Binding.KEY_SPACE to KeyEvent.KEYCODE_SPACE,
            Binding.KEY_TAB to KeyEvent.KEYCODE_TAB,
            Binding.KEY_SHIFT_L to KeyEvent.KEYCODE_SHIFT_LEFT,
            Binding.KEY_CTRL_L to KeyEvent.KEYCODE_CTRL_LEFT,
            Binding.KEY_ALT_L to KeyEvent.KEYCODE_ALT_LEFT,
        )
    }
}
