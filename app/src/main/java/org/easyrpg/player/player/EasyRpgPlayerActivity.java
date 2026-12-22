package org.easyrpg.player.player;

import android.content.Intent;
import android.content.res.AssetManager;
import android.os.Bundle;
import android.os.Environment;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.widget.Toast;

import app.gamenative.s24.display.DisplayAutoConfig;
import app.gamenative.s24.display.DisplayScaleMode;
import app.gamenative.s24.runner.NativeRunnerOverlay;
import app.gamenative.s24.runner.SmartRunnerRouter;
import app.gamenative.utils.ContainerUtils;
import com.winlator.container.Container;
import org.libsdl.app.SDLActivity;

import java.io.File;
import java.util.ArrayList;

/**
 * Y91 embedded EasyRPG Player Activity (RPG Maker 2000 / 2003).
 * Runs in isolated process ":easyrpg" using SDL2 + libeasyrpg_android.so (0.8.1.1).
 * Preserves the exact JNI class/method names invoked by libeasyrpg_android.so.
 */
public class EasyRpgPlayerActivity extends SDLActivity {
    private String appId = "";
    private String gamePath = "";
    private String gameTitle = "RPG Maker 2000/2003";
    private String encoding = "auto";
    private NativeRunnerOverlay overlay;

    @Override
    protected String[] getLibraries() {
        return new String[] {
            "SDL2",
            "easyrpg_android"
        };
    }

    @Override
    protected String[] getArguments() {
        ArrayList<String> args = new ArrayList<>();
        if (gamePath != null && !gamePath.isEmpty()) {
            args.add("--project-path");
            args.add(gamePath);
            args.add("--save-path");
            args.add(gamePath);
        }
        if (encoding != null && !encoding.isEmpty() && !"auto".equalsIgnoreCase(encoding)) {
            args.add("--encoding");
            args.add(encoding);
        } else {
            args.add("--encoding");
            args.add("auto");
        }
        return args.toArray(new String[0]);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        Intent intent = getIntent();
        if (intent != null) {
            String p = intent.getStringExtra(SmartRunnerRouter.EXTRA_GAME_PATH);
            if (p != null) gamePath = p;
            String id = intent.getStringExtra(SmartRunnerRouter.EXTRA_APP_ID);
            if (id != null) appId = id;
            String t = intent.getStringExtra(SmartRunnerRouter.EXTRA_GAME_TITLE);
            if (t != null && !t.isEmpty()) gameTitle = t;
            String enc = intent.getStringExtra(SmartRunnerRouter.EXTRA_ENCODING);
            if (enc != null && !enc.isEmpty()) encoding = enc;
        }

        super.onCreate(savedInstanceState);
        if (mBrokenLibraries || mLayout == null) {
            Toast.makeText(this, "EasyRPG 라이브러리를 불러오지 못했습니다. Wine으로 전환해 주세요.", Toast.LENGTH_LONG).show();
            finish();
            return;
        }

        DisplayScaleMode initialMode = DisplayScaleMode.Companion.fromId(
            intent != null ? intent.getStringExtra(SmartRunnerRouter.EXTRA_SCALE_MODE) : null
        );

        overlay = new NativeRunnerOverlay(
            this,
            appId,
            gameTitle,
            "EasyRPG",
            320,
            240,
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
            () -> {
                try { toggleFps(); } catch (Throwable ignored) {}
                return kotlin.Unit.INSTANCE;
            },
            newEnc -> {
                encoding = newEnc;
                persistContainerExtra(container -> {
                    container.putExtra("y91.easyrpgEncoding", newEnc);
                    container.saveData();
                });
                Toast.makeText(this, "인코딩이 저장되었습니다. 게임을 다시 실행하면 적용됩니다.", Toast.LENGTH_SHORT).show();
                return kotlin.Unit.INSTANCE;
            },
            () -> {
                quitCleanly();
                return kotlin.Unit.INSTANCE;
            },
            () -> {
                quitCleanly();
                return kotlin.Unit.INSTANCE;
            },
            com.winlator.inputcontrols.Binding.KEY_Z
        );

        overlay.applyImmersiveAndRefreshRate();
        if (mSurface != null) {
            overlay.attach(mLayout, mSurface);
        }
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

    private void quitCleanly() {
        try { endGame(); } catch (Throwable ignored) {}
        finish();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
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
        }, "y91-easyrpg-save-pref").start();
    }

    // -------------------------------------------------------------------------
    // JNI hooks invoked by libeasyrpg_android.so — do not rename or strip!
    // -------------------------------------------------------------------------

    public static native void openSettings();
    public static native void endGame();
    public static native void resetGame();
    public static native void toggleFps();

    public String getRtpPath() {
        File docs = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS);
        File rtp = new File(docs, "Y91/RTP");
        return rtp.isDirectory() ? rtp.getAbsolutePath() : "";
    }

    public static SafFile getHandleForPath(String path) {
        return SafFile.fromPath(getContext(), path);
    }

    public static AssetManager getAssetManager() {
        return getContext().getAssets();
    }
}
