package dev.horizon.android;

import android.app.NativeActivity;
import android.os.Build;
import android.os.Bundle;
import android.os.Process;
import android.system.ErrnoException;
import android.system.Os;
import android.view.View;
import android.view.WindowManager;
import java.io.File;

/** The game: loads libhorizon_android.so, whose android_main plays it (horizon-android). */
public final class GameActivity extends NativeActivity {
    /** The folder with the instance's resources, game and home ({@link MainActivity#play}). */
    static final String FILES = "dev.horizon.android.FILES";

    /** The game's thread is a Rust thread, 2 MiB by default; its main thread on iOS has this much. */
    private static final int STACK_BYTES = 64 << 20;

    @Override
    protected void onCreate(Bundle state) {
        File files = getFilesDir();
        String instance = getIntent().getStringExtra(FILES);
        try {
            // Before super.onCreate, which starts the game's thread.
            Os.setenv("RUST_MIN_STACK", Integer.toString(STACK_BYTES), true);
            Os.setenv("HORIZON_ANDROID_FILES",
                    instance != null ? instance : files.getPath(), true);
            Os.setenv("HOME", files.getPath(), true);
            Os.setenv("TMPDIR", getCacheDir().getPath(), true);
        } catch (ErrnoException e) {
            throw new IllegalStateException(e);
        }
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            getWindow().getAttributes().layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        }
        super.onCreate(state);
    }

    @Override
    public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (focused) {
            getWindow().getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                            | View.SYSTEM_UI_FLAG_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                            | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                            | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
        }
    }

    /** The game gets Back as Escape from the native input queue; it never closes the activity. */
    @Override
    public void onBackPressed() {}

    /**
     * Ends the process: the game returned, or the player swiped the app away, when the world was
     * saved as the game left the screen. super.onDestroy would wait for a game that isn't ending.
     */
    @Override
    protected void onDestroy() {
        Process.killProcess(Process.myPid());
        super.onDestroy();
    }
}
