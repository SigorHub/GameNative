package app.gamenative.ui.component.dialog

import android.content.res.Configuration
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import app.gamenative.R
import app.gamenative.s24.ui.Y91Colors
import app.gamenative.ui.component.RingTextButton
import app.gamenative.ui.theme.PluviaTheme
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/**
 * Y91 Theme A Loading Dialog with clear 0%~100% progress readout and elapsed timer.
 * @param progress A value between 0 and 1 (inclusive); if below 0, displays an indeterminate bar
 */
@Composable
fun LoadingDialog(
    visible: Boolean,
    onDismissRequest: () -> Unit = {},
    progress: Float,
    message: String = "준비 중...",
    onSkip: (() -> Unit)? = null,
) {
    if (!visible) return

    var elapsedSeconds by remember(visible) { mutableIntStateOf(0) }
    LaunchedEffect(visible) {
        elapsedSeconds = 0
        while (true) {
            delay(1000)
            elapsedSeconds++
        }
    }

    val clamped = if (progress >= 0f) progress.coerceIn(0f, 1f) else -1f
    val animatedProgress by animateFloatAsState(
        targetValue = if (clamped >= 0f) clamped else 0f,
        animationSpec = tween(durationMillis = 240),
        label = "loadingDialogProgress",
    )
    val pct = if (clamped >= 0f) (animatedProgress * 100f).roundToInt().coerceIn(0, 100) else -1

    Dialog(onDismissRequest = onDismissRequest) {
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = Y91Colors.Surface,
            border = BorderStroke(1.dp, Y91Colors.SurfaceBorder),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 22.dp, vertical = 22.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "Y91 실행 준비",
                        color = Y91Colors.TextSecondary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    if (elapsedSeconds >= 1) {
                        Text(
                            text = "%02d:%02d".format(elapsedSeconds / 60, elapsedSeconds % 60),
                            color = Y91Colors.TextMuted,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }

                if (pct >= 0) {
                    Text(
                        text = "$pct%",
                        color = Y91Colors.Accent,
                        fontSize = 34.sp,
                        fontWeight = FontWeight.ExtraBold,
                    )
                }

                if (clamped >= 0f) {
                    LinearProgressIndicator(
                        progress = { animatedProgress },
                        color = Y91Colors.Accent,
                        trackColor = Y91Colors.SurfaceElevated,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(8.dp)
                            .clip(RoundedCornerShape(4.dp)),
                    )
                } else {
                    LinearProgressIndicator(
                        color = Y91Colors.Accent,
                        trackColor = Y91Colors.SurfaceElevated,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(8.dp)
                            .clip(RoundedCornerShape(4.dp)),
                    )
                }

                Text(
                    text = message,
                    color = Y91Colors.TextPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    textAlign = TextAlign.Center,
                )

                if (onSkip != null) {
                    Spacer(modifier = Modifier.height(2.dp))
                    RingTextButton(
                        onClick = onSkip,
                        modifier = Modifier.align(Alignment.End),
                    ) {
                        Text(stringResource(R.string.launch_skip), color = Y91Colors.Accent)
                    }
                }
            }
        }
    }
}

@Preview(uiMode = Configuration.UI_MODE_NIGHT_YES or Configuration.UI_MODE_TYPE_NORMAL)
@Composable
private fun Preview_LoadingDialog() {
    PluviaTheme {
        LoadingDialog(
            visible = true,
            progress = .75f,
            message = "컨테이너 준비 중...",
        )
    }
}

@Preview(uiMode = Configuration.UI_MODE_NIGHT_YES or Configuration.UI_MODE_TYPE_NORMAL)
@Composable
private fun Preview_LoadingDialog_Skip() {
    PluviaTheme {
        LoadingDialog(
            visible = true,
            progress = .4f,
            message = "실행 파일 및 런타임 확인 중...",
            onSkip = {},
        )
    }
}
