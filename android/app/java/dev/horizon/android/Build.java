package dev.horizon.android;

import android.content.Context;
import android.view.WindowManager;
import android.widget.TextView;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.util.HashSet;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Native mods: Rust code that the launcher compiles on the phone, as on a desktop, against the mod
 * kit in the APK (horizon-android-launcher's kit.rs). The result is a folder with the game and its
 * mods as libraries, which {@link GameActivity} starts instead of the APK's own game.
 */
final class Build {
    /** Where an instance keeps them, beside the list of its mods. */
    private static final String FOLDER = "horizon-native-mods";
    private static final String LIST = "horizon-mods.txt";
    private static final String TRUSTED = "native-mods-trusted";
    /** The compiler, the mod kit and one build. */
    private static final long NEEDED_BYTES = 3500L << 20;

    private final MainActivity app;
    private Sheet sheet;
    private TextView said;

    Build(MainActivity app) {
        this.app = app;
    }

    /** Whether this APK can build them, and this phone: an older Android ends the compiler. */
    static boolean possible(Context context) {
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.S) {
            return false;
        }
        try (InputStream in = context.getAssets().open("mod-kit.txt")) {
            return in.read() >= 0;
        } catch (IOException e) {
            return false;
        }
    }

    /** Whether the instance at {@code home} has one turned on. */
    static boolean needed(File home) {
        File[] mods = new File(home, FOLDER).listFiles();
        if (mods == null || mods.length == 0) {
            return false;
        }
        Set<String> on = new HashSet<>();
        try {
            on.addAll(Files.readAllLines(new File(home, LIST).toPath()));
        } catch (IOException e) {
            return false;
        }
        for (File mod : mods) {
            String id = mod.getName();
            id = id.endsWith(".hmod") ? id.substring(0, id.length() - 5) : id;
            if (on.contains("mod." + id + ":true")) {
                return true;
            }
        }
        return false;
    }

    /**
     * Puts a mod's file into the instance at {@code home} and turns it on, as a player on a desktop
     * does by hand. The launcher and the game check the package before they use it.
     */
    static void add(File file, File home) throws IOException {
        String manifest;
        try (java.util.zip.ZipFile zip = new java.util.zip.ZipFile(file)) {
            java.util.zip.ZipEntry entry = zip.getEntry("horizon-mod.toml");
            if (entry == null) {
                throw new IOException(file.getName() + ": no horizon-mod.toml");
            }
            java.io.ByteArrayOutputStream text = new java.io.ByteArrayOutputStream();
            try (InputStream in = zip.getInputStream(entry)) {
                byte[] part = new byte[8192];
                for (int n; (n = in.read(part)) > 0 && text.size() < 1 << 20; ) {
                    text.write(part, 0, n);
                }
            }
            manifest = text.toString("UTF-8");
        }
        java.util.regex.Matcher id = java.util.regex.Pattern.compile(
                "(?m)^id\\s*=\\s*\"([a-z0-9_-]+)\"").matcher(manifest);
        if (!id.find()) {
            throw new IOException(file.getName() + ": no id");
        }
        boolean isNative = java.util.regex.Pattern.compile("(?m)^\\[native").matcher(manifest)
                .find();
        File folder = new File(home, isNative ? FOLDER : "horizon-mods");
        folder.mkdirs();
        Files.copy(file.toPath(), new File(folder, id.group(1) + ".hmod").toPath(),
                java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        java.nio.file.Path list = new File(home, LIST).toPath();
        java.util.List<String> lines = Files.isRegularFile(list)
                ? new java.util.ArrayList<>(Files.readAllLines(list)) : new java.util.ArrayList<>();
        lines.removeIf(line -> line.startsWith("mod." + id.group(1) + ":"));
        lines.add("mod." + id.group(1) + ":true");
        Files.write(list, lines);
    }

    /** Asks once: native mods are not kept apart from the app's files, as the others are. */
    void trusted(Runnable then) {
        android.content.SharedPreferences asked =
                app.getSharedPreferences("app", Context.MODE_PRIVATE);
        if (asked.getBoolean(TRUSTED, false)) {
            then.run();
            return;
        }
        Sheet ask = new Sheet(app.ui, app.getString(R.string.native_trust),
                app.getString(R.string.native_trust_note));
        ask.buttons(app.ui.solid(0, app.getString(R.string.native_allow), () -> {
            asked.edit().putBoolean(TRUSTED, true).apply();
            ask.close();
            then.run();
        }));
        ask.show();
    }

    /** Builds what changed, then starts the game with it. */
    void play() {
        long free = app.getFilesDir().getUsableSpace();
        if (free < NEEDED_BYTES && !new File(Launcher.home(app), "rust").isDirectory()) {
            app.say(app.getString(R.string.native_space,
                    android.text.format.Formatter.formatShortFileSize(app, free)));
            return;
        }
        String id = app.id();
        said = app.ui.text(app.getString(R.string.working), 14, 100);
        sheet = new Sheet(app.ui, app.getString(R.string.building_mods),
                app.getString(R.string.building_mods_note));
        sheet.add(said).lock();
        sheet.buttons(app.ui.quiet(0, app.getString(R.string.stop), app.launcher::stop));
        sheet.show();
        app.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        Working.on(app, R.string.building_mods, app.getString(R.string.working), -1);
        app.launcher.change((json, error) -> {
            if (error != null) {
                done(error);
            } else {
                start(id);
            }
        }, line -> {
            if (!line.startsWith("WARNING:") && !line.startsWith("error:")) {
                said.setText(line);
                Working.on(app, R.string.building_mods, line, -1);
            }
        }, "native-build", "--instance", id, "--trust-native-code");
    }

    private void start(String id) {
        app.launcher.read((json, error) -> {
            JSONArray all = Page.array(json);
            for (int i = 0; i < all.length(); i++) {
                JSONObject each = all.optJSONObject(i);
                if (each.optString("id").equals(id)) {
                    File built = new File(Launcher.home(app),
                            "versions/" + each.optString("version"));
                    boolean whole = new File(built, "native-mods.json").isFile();
                    done(whole ? null : app.getString(R.string.build_lost));
                    if (whole) {
                        // Android starts nothing for an app that the player has left.
                        app.once(() -> app.start(built));
                    }
                    return;
                }
            }
            done(error);
        }, "instance", "list");
    }

    private void done(String error) {
        app.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        sheet.close();
        Working.off(app);
        if (!MainActivity.shown) {
            Working.done(app, error == null ? R.string.mods_built : R.string.build_failed,
                    error == null ? app.getString(R.string.tap_to_play) : error);
        }
        if (error == null) {
            return;
        }
        Sheet why = new Sheet(app.ui, app.getString(R.string.build_failed), null);
        why.add(app.ui.text(error, 13.5f, 85));
        why.buttons(app.ui.solid(0, app.getString(R.string.play_without), () -> {
            why.close();
            app.start(null);
        }), R.string.copy_log, () -> app.copy(error));
        why.show();
    }
}
