package com.hatkid.mkxpz;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.system.Os;
import android.util.Log;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.widget.Toast;

import app.gamenative.s24.display.DisplayAutoConfig;
import app.gamenative.s24.display.DisplayScaleMode;
import app.gamenative.s24.locale.SfntNames;
import app.gamenative.s24.runner.NativeRunnerOverlay;
import app.gamenative.s24.runner.SmartRunnerRouter;
import app.gamenative.utils.ContainerUtils;
import com.winlator.container.Container;
import org.json.JSONArray;
import org.json.JSONObject;
import org.libsdl.app.SDLActivity;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Locale;

/**
 * Y91 embedded mkxp-z Activity (RPG Maker XP / VX / VX Ace).
 * Runs in isolated process ":mkxpz" using SDL2 + libmkxp-z.so (1.0.2).
 * Preserves the exact JNI class, field, and method names invoked by libmkxp-z.so.
 */
public class MainActivity extends SDLActivity {
    private static final String TAG = "Y91MkxpZ";

    /** Read directly from native code (main.cpp) via GetStaticFieldID. */
    private static String GAME_PATH = "";
    private static String CONFIG_PATH = null;

    private String appId = "";
    private String gameTitle = "RPG Maker";
    private int rgssVersion = 3;
    private NativeRunnerOverlay overlay;

    @Override
    protected String[] getLibraries() {
        return new String[] {
            "SDL2",
            "SDL2_image",
            "SDL2_ttf",
            "SDL2_sound",
            "openal",
            "ruby",
            "mkxp-z"
        };
    }

    @Override
    protected String[] getArguments() {
        ArrayList<String> args = new ArrayList<>();
        if (CONFIG_PATH != null && !CONFIG_PATH.isEmpty()) {
            args.add("--conf=" + CONFIG_PATH);
        }
        return args.toArray(new String[0]);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        Intent intent = getIntent();
        DisplayScaleMode initialMode = DisplayScaleMode.FIT;
        if (intent != null) {
            String path = intent.getStringExtra(SmartRunnerRouter.EXTRA_GAME_PATH);
            if (path != null) GAME_PATH = path;
            String id = intent.getStringExtra(SmartRunnerRouter.EXTRA_APP_ID);
            if (id != null) appId = id;
            String title = intent.getStringExtra(SmartRunnerRouter.EXTRA_GAME_TITLE);
            if (title != null && !title.isEmpty()) gameTitle = title;
            rgssVersion = intent.getIntExtra(SmartRunnerRouter.EXTRA_RGSS_VERSION, 3);
            initialMode = DisplayScaleMode.Companion.fromId(
                intent.getStringExtra(SmartRunnerRouter.EXTRA_SCALE_MODE)
            );
        }

        // Config file MUST exist before SDLActivity.onCreate loads native libraries and starts SDL thread.
        CONFIG_PATH = writeConfig(initialMode);
        captureNativeOutput();
        try {
            // A game folder with Korean (non-ASCII) letters: after mkxp-z switches Ruby to UTF-8, every require converts the path,
            // which requires this converter, which converts the path... until the stack overflows. Load it before the switch.
            Os.setenv("RUBYOPT", "-renc/trans/single_byte", true);
        } catch (Exception e) {
            Log.w(TAG, "Could not set RUBYOPT", e);
        }

        super.onCreate(savedInstanceState);
        if (mBrokenLibraries || mLayout == null) {
            Toast.makeText(this, "mkxp-z 라이브러리를 불러오지 못했습니다. Wine으로 전환해 주세요.", Toast.LENGTH_LONG).show();
            finish();
            return;
        }

        // Standard RGSS aspect: XP = 640x480 (4:3), VX/VXAce = 544x416 (~4:3)
        int aspectW = (rgssVersion == 1) ? 640 : 544;
        int aspectH = (rgssVersion == 1) ? 480 : 416;

        overlay = new NativeRunnerOverlay(
            this,
            appId,
            gameTitle,
            "mkxp-z (RGSS" + rgssVersion + ")",
            aspectW,
            aspectH,
            initialMode,
            (keyCode, isDown) -> {
                if (isDown) SDLActivity.onNativeKeyDown(keyCode);
                else SDLActivity.onNativeKeyUp(keyCode);
                return kotlin.Unit.INSTANCE;
            },
            mode -> {
                persistContainerExtra(container -> DisplayAutoConfig.INSTANCE.setScaleMode(container, mode));
                return kotlin.Unit.INSTANCE;
            },
            null,
            null,
            () -> {
                finish();
                return kotlin.Unit.INSTANCE;
            },
            () -> {
                finish();
                return kotlin.Unit.INSTANCE;
            },
            rgssVersion == 1 ? com.winlator.inputcontrols.Binding.KEY_C : com.winlator.inputcontrols.Binding.KEY_Z
        );

        overlay.applyImmersiveAndRefreshRate();
        if (mSurface != null) {
            overlay.attach(mLayout, mSurface);
        }
    }

    private String writeConfig(DisplayScaleMode scaleMode) {
        try {
            File confDir = new File(getCacheDir(), "y91_mkxpz");
            if (!confDir.exists()) confDir.mkdirs();

            // Unpack bundled Win32API compatibility shim so Windows RGSS scripts work on Android
            File win32Shim = new File(confDir, "win32api.rb");
            if (!win32Shim.isFile()) {
                copyAssetIfExists("mkxpz/patches/win32api.rb", win32Shim);
            }

            JSONObject cfg = new JSONObject();
            cfg.put("gameFolder", GAME_PATH);
            cfg.put("rgssVersion", rgssVersion);
            cfg.put("fixedAspectRatio", scaleMode != DisplayScaleMode.STRETCH);
            cfg.put("smoothScaling", 1);
            cfg.put("vsync", true);
            cfg.put("frameSkip", false);
            cfg.put("enableBlitting", true);
            // Otherwise mkxp-z draws at the size of a PC window, in the bottom left corner of the surface.
            cfg.put("fullscreen", true);
            cfg.put("anyAltToggleFS", false);
            cfg.put("allowSymlinks", true);

            File fontPatch = new File(confDir, "y91_fonts.rb");
            copyAssetIfExists("mkxpz/patches/y91_fonts.rb", fontPatch);

            JSONArray preload = new JSONArray();
            if (win32Shim.isFile()) preload.put(win32Shim.getAbsolutePath());
            if (fontPatch.isFile()) preload.put(fontPatch.getAbsolutePath());
            if (preload.length() > 0) cfg.put("preloadScript", preload);

            // Korean / Japanese system font substitution so CJK RPG Maker text never shows boxes
            File fontRoot = new File(confDir, "system");
            String cjkFont = linkSystemCjkFont(fontRoot);
            if (cjkFont != null) {
                JSONArray fontSub = new JSONArray();
                String[] winFonts = {
                    "Gulim", "Dotum", "Batang", "Malgun Gothic", "굴림", "돋움", "맑은 고딕",
                    "MS Gothic", "MS PGothic", "MS Mincho", "Meiryo", "VL Gothic", "UmePlus Gothic", "Arial"
                };
                for (String wf : winFonts) {
                    fontSub.put(wf + ">" + cjkFont);
                }
                cfg.put("fontSub", fontSub);
            }

            // RTP auto-discovery under Documents/Y91/RTP/<Standard|RPGVX|RPGVXAce>
            JSONArray rtp = new JSONArray();
            String rtpName = (rgssVersion == 3) ? "RPGVXAce" : (rgssVersion == 2 ? "RPGVX" : "Standard");
            File docs = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS);
            File rtpDir = new File(docs, "Y91/RTP/" + rtpName);
            if (new File(rtpDir, "Graphics").isDirectory()) {
                rtp.put(rtpDir.getAbsolutePath());
            }
            if (cjkFont != null) rtp.put(fontRoot.getAbsolutePath());
            if (rtp.length() > 0) {
                cfg.put("RTP", rtp);
            }

            File confFile = new File(confDir, "mkxp.json");
            try (FileOutputStream fos = new FileOutputStream(confFile)) {
                fos.write(cfg.toString(2).getBytes(StandardCharsets.UTF_8));
            }
            return confFile.getAbsolutePath();
        } catch (Exception e) {
            Log.w(TAG, "Failed to write mkxp.json", e);
            return null;
        }
    }

    /** Ruby reports script errors and crashes on stdout/stderr, which Android throws away: keep the last run. */
    private void captureNativeOutput() {
        try (FileOutputStream out = new FileOutputStream(new File(getCacheDir(), "y91_mkxpz/last_run.log"))) {
            Os.dup2(out.getFD(), 1);
            Os.dup2(out.getFD(), 2);
        } catch (Exception e) {
            Log.w(TAG, "Could not capture native output", e);
        }
    }

    /**
     * mkxp-z finds fonts by family name among the files in "Fonts" of the game and of its RTP folders, so the phone's
     * font is linked into such a folder. Returns its family name, also handed to y91_fonts.rb.
     */
    private String linkSystemCjkFont(File root) {
        String[] candidates = {
            "/system/fonts/NotoSansCJK-Regular.ttc",
            "/system/fonts/NotoSerifCJK-Regular.ttc",
            "/system/fonts/SamsungKorean-Regular.ttf",
            "/system/fonts/DroidSansFallback.ttf"
        };
        for (String c : candidates) {
            try {
                File font = new File(c);
                if (!font.isFile()) continue;
                String family = SfntNames.INSTANCE.families(font).get(0);
                if (family == null) continue;
                File link = new File(root, "Fonts/y91-system.ttf");
                link.getParentFile().mkdirs();
                link.delete();
                Os.symlink(c, link.getAbsolutePath());
                Os.setenv("Y91_FONT", family, true);
                return family;
            } catch (Exception e) {
                Log.w(TAG, "Could not use font " + c, e);
            }
        }
        return null;
    }

    private void copyAssetIfExists(String assetPath, File outFile) {
        try (InputStream in = getAssets().open(assetPath);
             OutputStream out = new FileOutputStream(outFile)) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        } catch (Exception ignored) {}
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (overlay != null) overlay.applyImmersiveAndRefreshRate();
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (event.getKeyCode() == KeyEvent.KEYCODE_BACK) {
            if (event.getAction() == KeyEvent.ACTION_UP && overlay != null) {
                overlay.openMenu();
            }
            return true;
        }
        if (overlay != null && event.getDevice() != null && !event.getDevice().isVirtual()
                && event.getKeyCode() != KeyEvent.KEYCODE_VOLUME_UP
                && event.getKeyCode() != KeyEvent.KEYCODE_VOLUME_DOWN) {
            overlay.onPhysicalInput();
        }
        return super.dispatchKeyEvent(event);
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        if (overlay != null) overlay.onTouchInput();
        return super.dispatchTouchEvent(ev);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        // Ruby VM cannot be re-initialized in the same process; safe because we run in ":mkxpz".
        System.exit(0);
    }

    private void persistContainerExtra(java.util.function.Consumer<Container> updater) {
        if (appId == null || appId.isEmpty()) return;
        new Thread(() -> {
            try {
                if (ContainerUtils.INSTANCE.hasContainer(getApplicationContext(), appId)) {
                    Container c = ContainerUtils.INSTANCE.getContainer(getApplicationContext(), appId);
                    updater.accept(c);
                }
            } catch (Throwable ignored) {}
        }, "y91-mkxpz-save-pref").start();
    }

    // -------------------------------------------------------------------------
    // Static JNI hooks invoked by libmkxp-z.so — do not rename or strip!
    // -------------------------------------------------------------------------

    @SuppressWarnings("unused")
    private static String getSystemLanguage() {
        return Locale.getDefault().toString();
    }

    @SuppressWarnings("unused")
    public static String getUserName() {
        return "Y91";
    }

    @SuppressWarnings("unused")
    public static byte[] bridge(String cmd, byte[] arg) {
        return new byte[0];
    }

    @SuppressWarnings("unused")
    private static boolean hasVibrator() {
        Context ctx = getContext();
        if (ctx == null) return false;
        Vibrator vib = (Vibrator) ctx.getSystemService(Context.VIBRATOR_SERVICE);
        return vib != null && vib.hasVibrator();
    }

    @SuppressWarnings({"unused", "deprecation"})
    public static void vibrate(int duration) {
        Context ctx = getContext();
        if (ctx == null) return;
        Vibrator vib = (Vibrator) ctx.getSystemService(Context.VIBRATOR_SERVICE);
        if (vib == null) return;
        if (Build.VERSION.SDK_INT >= 26) {
            vib.vibrate(VibrationEffect.createOneShot(duration, VibrationEffect.DEFAULT_AMPLITUDE));
        } else {
            vib.vibrate(duration);
        }
    }

    @SuppressWarnings("unused")
    private static void vibrateStop() {
        Context ctx = getContext();
        if (ctx == null) return;
        Vibrator vib = (Vibrator) ctx.getSystemService(Context.VIBRATOR_SERVICE);
        if (vib != null) vib.cancel();
    }

    @SuppressWarnings("unused")
    private static boolean inMultiWindow(Activity activity) {
        return Build.VERSION.SDK_INT >= 24 && activity != null && activity.isInMultiWindowMode();
    }
}
