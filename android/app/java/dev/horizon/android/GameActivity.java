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
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;

/** The game: loads libhorizon_android.so, whose android_main plays it (horizon-android). */
public final class GameActivity extends NativeActivity {
    /** The folder with the instance's resources, game and home ({@link MainActivity#play}). */
    static final String FILES = "dev.horizon.android.FILES";

    /**
     * The game's thread is a Rust thread, 2 MiB by default. Mods run on it, and need what
     * horizon-guest-stack asks for: 136 MiB, of which only what is used takes memory.
     */
    private static final int STACK_BYTES = 144 << 20;

    @Override
    protected void onCreate(Bundle state) {
        File files = getFilesDir();
        String instance = getIntent().getStringExtra(FILES);
        try {
            // Before super.onCreate, which starts the game's thread.
            Os.setenv("RUST_MIN_STACK", Integer.toString(STACK_BYTES), true);
            Os.setenv("HORIZON_ANDROID_FILES",
                    instance != null ? instance : files.getPath(), true);
            Os.setenv("HORIZON_ANDROID_PROGRAM", program(files).getPath(), true);
            Os.setenv("HORIZON_ANDROID_COMPILER",
                    getApplicationInfo().nativeLibraryDir + "/libhorizon_setup.so", true);
            Os.setenv("HOME", files.getPath(), true);
            Os.setenv("TMPDIR", getCacheDir().getPath(), true);
        } catch (ErrnoException | IOException e) {
            throw new IllegalStateException(e);
        }
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            getWindow().getAttributes().layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        }
        super.onCreate(state);
    }

    /**
     * What stands for the game's executable, whose folder has the files that come with the game:
     * written anew after each update of the app.
     */
    private File program(File files) throws IOException {
        File program = new File(files, "program/horizon");
        String build = getApplicationInfo().sourceDir + " "
                + new File(getApplicationInfo().sourceDir).lastModified();
        if (program.isFile() && build.equals(new String(
                Files.readAllBytes(program.toPath()), StandardCharsets.UTF_8))) {
            return program;
        }
        program.getParentFile().mkdirs();
        try (InputStream in = getAssets().open("horizon-wasm-std.wasm")) {
            Files.copy(in, new File(files, "program/horizon-wasm-std.wasm").toPath(),
                    StandardCopyOption.REPLACE_EXISTING);
        }
        Files.write(program.toPath(), build.getBytes(StandardCharsets.UTF_8));
        return program;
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
