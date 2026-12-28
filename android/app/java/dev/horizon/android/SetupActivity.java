package dev.horizon.android;

import android.app.Activity;
import android.app.ActivityManager;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/**
 * The first screen: runs the setup program (horizon-android-setup) until the game's files are
 * ready, then starts the game. The work is the program's; this shows its lines.
 */
public final class SetupActivity extends Activity {
    private static final int LOG_LINES = 400;
    /** Below this much memory the preparation runs one Java at a time, not three. */
    private static final long ROOMY_BYTES = 10L << 30;

    private TextView title;
    private TextView detail;
    private ProgressBar bar;
    private Button action;
    private final ArrayDeque<String> log = new ArrayDeque<>();
    private volatile java.lang.Process running;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        int gap = Math.round(24 * getResources().getDisplayMetrics().density);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setGravity(Gravity.CENTER);
        page.setPadding(gap, gap, gap, gap);
        title = new TextView(this);
        title.setTextSize(18);
        title.setGravity(Gravity.CENTER);
        bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(1000);
        detail = new TextView(this);
        detail.setGravity(Gravity.CENTER);
        action = new Button(this);
        Button copy = new Button(this);
        copy.setText(R.string.copy_log);
        copy.setOnClickListener(v -> copyLog());
        for (View view : Arrays.asList(title, bar, detail, action, copy)) {
            LinearLayout.LayoutParams place = new LinearLayout.LayoutParams(
                    view == bar ? LinearLayout.LayoutParams.MATCH_PARENT
                            : LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            place.topMargin = gap / 2;
            page.addView(view, place);
        }
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.addView(page);
        setContentView(scroll);
        check();
    }

    private void check() {
        show(R.string.checking, 0, null);
        run(true, (code, error) -> {
            if (code == 0) {
                show(R.string.ready, R.string.play, this::play);
            } else {
                show(R.string.intro, R.string.install, this::install);
            }
        });
    }

    private void install() {
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        show(R.string.starting, 0, null);
        bar.setProgress(0);
        bar.setVisibility(View.VISIBLE);
        run(false, (code, error) -> {
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            if (code == 0) {
                show(R.string.ready, R.string.play, this::play);
            } else {
                show(R.string.retry, R.string.retry, this::install);
                title.setText(getString(R.string.failed,
                        error != null ? error : getString(R.string.stopped, code)));
            }
        });
    }

    private void play() {
        startActivity(new Intent(this, GameActivity.class));
    }

    /** One message, and one button unless {@code button} is 0. */
    private void show(int message, int button, Runnable pressed) {
        title.setText(message);
        detail.setText("");
        bar.setVisibility(View.GONE);
        action.setVisibility(button == 0 ? View.GONE : View.VISIBLE);
        if (button != 0) {
            action.setText(button);
            action.setOnClickListener(v -> pressed.run());
        }
    }

    private interface Done {
        void ended(int code, String error);
    }

    /** Runs the setup program on a thread of its own; {@code done} is called on the UI thread. */
    private void run(boolean check, Done done) {
        String libraries = getApplicationInfo().nativeLibraryDir;
        File files = getFilesDir();
        List<String> command = new ArrayList<>(Arrays.asList(
                libraries + "/libhorizon_setup.so",
                "--files", files.getPath(),
                "--apk", getApplicationInfo().sourceDir));
        if (check) {
            command.add("--check");
        }
        ProcessBuilder builder =
                new ProcessBuilder(command).directory(files).redirectErrorStream(true);
        Map<String, String> env = builder.environment();
        env.put("HOME", files.getPath());
        env.put("TMPDIR", getCacheDir().getPath());
        // The Java runtime leaves the C++ library to the app; setup adds the runtime's own.
        env.put("LD_LIBRARY_PATH", libraries);
        env.remove("JAVA_HOME");
        ActivityManager.MemoryInfo memory = new ActivityManager.MemoryInfo();
        getSystemService(ActivityManager.class).getMemoryInfo(memory);
        if (memory.totalMem < ROOMY_BYTES) {
            env.put("HORIZON_PREPARE_JOBS", "1");
        }
        new Thread(() -> {
            String error = null;
            int code = -1;
            try {
                java.lang.Process process = builder.start();
                running = process;
                BufferedReader lines = new BufferedReader(
                        new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8));
                for (String line; (line = lines.readLine()) != null; ) {
                    String shown = line;
                    if (line.startsWith("error ")) {
                        error = line.substring(6);
                    }
                    runOnUiThread(() -> line(shown));
                }
                code = process.waitFor();
            } catch (IOException | InterruptedException e) {
                error = e.toString();
            }
            running = null;
            int ended = code;
            String why = error;
            runOnUiThread(() -> {
                if (!isDestroyed()) {
                    done.ended(ended, why);
                }
            });
        }, "setup").start();
    }

    private void line(String line) {
        int space = line.indexOf(' ');
        String kind = space < 0 ? line : line.substring(0, space);
        String text = space < 0 ? "" : line.substring(space + 1);
        switch (kind) {
            case "progress":
                bar.setProgress(Integer.parseInt(text));
                return;
            case "step":
                title.setText(step(text));
                detail.setText("");
                break;
            case "log":
                detail.setText(text);
                break;
            default:
                break;
        }
        log.add(line);
        if (log.size() > LOG_LINES) {
            log.remove();
        }
    }

    private static int step(String name) {
        switch (name) {
            case "minecraft":
                return R.string.step_minecraft;
            case "java":
                return R.string.step_java;
            case "prepare":
                return R.string.step_prepare;
            default:
                return R.string.step_clean;
        }
    }

    /** The setup's lines, how the game ended, its newest crash report and the end of its log. */
    private void copyLog() {
        StringBuilder text = new StringBuilder(String.join("\n", log));
        text.append(CrashRecord.read(this));
        File home = new File(getFilesDir(), "home");
        File[] reports = new File(home, "crash-reports").listFiles();
        if (reports != null && reports.length > 0) {
            append(text, Collections.max(Arrays.asList(reports),
                    Comparator.comparingLong(File::lastModified)));
        }
        append(text, new File(home, "logs/latest.log"));
        getSystemService(ClipboardManager.class)
                .setPrimaryClip(ClipData.newPlainText("Horizon", text));
        Toast.makeText(this, R.string.log_copied, Toast.LENGTH_SHORT).show();
    }

    private static void append(StringBuilder text, File file) {
        try {
            List<String> lines = Files.readAllLines(file.toPath());
            text.append("\n--- ").append(file.getName()).append('\n').append(String.join("\n",
                    lines.subList(Math.max(0, lines.size() - LOG_LINES), lines.size())));
        } catch (IOException e) {
            // The game has not run yet.
        }
    }

    @Override
    protected void onDestroy() {
        java.lang.Process process = running;
        if (process != null) {
            process.destroy();
        }
        super.onDestroy();
    }
}
