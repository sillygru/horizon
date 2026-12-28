package dev.horizon.android;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.system.ErrnoException;
import android.system.Os;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.function.Consumer;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * The launcher: the desktop launcher's pages for a phone, over its own commands
 * ({@link Launcher}), in its glass look ({@link Ui}).
 */
public final class MainActivity extends Activity {
    private static final int OPEN = 1;
    private static final int SAVE = 2;
    private static final int PAGE_WIDTH = 720;

    Ui ui;
    Launcher launcher;
    Setup setup;
    /** The launcher's instances, and the one the pages are about. */
    JSONArray instances = new JSONArray();
    JSONObject instance = new JSONObject();

    private Page[] pages;
    private int page;
    private ScrollView scroll;
    private SceneView scene;
    private LinearLayout nav;
    private boolean rail;
    private FrameLayout notice;
    private final Runnable quiet = () -> notice.removeAllViews();
    private FrameLayout place;
    private Consumer<File> opened;
    private File saving;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        scene = new SceneView(this);
        ui = new Ui(this, scene);
        launcher = new Launcher(this);
        setup = Setup.of(this);
        pages = new Page[] {
            new HomePage(this), new ModsPage(this), new SettingsPage(this),
        };

        frame();
        setup.changed = () -> pages[page].rebuild();
        open(state == null ? 0 : state.getInt("page"));
        refresh();
    }

    /** The scene, the bar and the place for a page, for the way the phone is held. */
    private void frame() {
        if (scene.getParent() != null) {
            ((ViewGroup) scene.getParent()).removeView(scene);
        }
        if (place != null) {
            place.removeAllViews();
        }
        FrameLayout root = new FrameLayout(this);
        root.addView(scene);
        // On its side the phone has the bar as a rail on the left, as the desktop's.
        rail = getResources().getDisplayMetrics().widthPixels
                > getResources().getDisplayMetrics().heightPixels;
        LinearLayout column = rail ? ui.row(0) : ui.column(0);
        scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        place = new FrameLayout(this);
        scroll.addView(place);
        nav = rail ? ui.column(0) : ui.row(0);
        nav.setPadding(ui.dp(6), ui.dp(6), ui.dp(6), ui.dp(6));
        ui.plate(nav, Ui.PANEL);
        if (rail) {
            LinearLayout.LayoutParams at = new LinearLayout.LayoutParams(
                    ui.dp(92), ViewGroup.LayoutParams.WRAP_CONTENT);
            at.gravity = Gravity.CENTER_VERTICAL;
            at.setMargins(ui.dp(12), 0, 0, 0);
            column.addView(nav, at);
            column.addView(scroll, new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.MATCH_PARENT, 1));
        } else {
            // The page goes on under the bar, and ends above it.
            FrameLayout over = new FrameLayout(this);
            scroll.setClipToPadding(false);
            scroll.setPadding(0, 0, 0, ui.dp(78));
            over.addView(scroll);
            FrameLayout.LayoutParams at = new FrameLayout.LayoutParams(
                    Math.min(ui.dp(520),
                            getResources().getDisplayMetrics().widthPixels - ui.dp(24)),
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
            at.bottomMargin = ui.dp(10);
            over.addView(nav, at);
            column.addView(over, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        }
        root.addView(column);
        notice = new FrameLayout(this);
        root.addView(notice, new FrameLayout.LayoutParams(
                Math.min(ui.dp(520), getResources().getDisplayMetrics().widthPixels),
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL));
        // The scene goes behind the system's bars; the pages stay between them.
        root.setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
        column.setOnApplyWindowInsetsListener((v, insets) -> {
            v.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
                    insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
            notice.setPadding(ui.dp(12), 0, ui.dp(12),
                    insets.getSystemWindowInsetBottom() + ui.dp(rail ? 12 : 86));
            return insets;
        });
        setContentView(root);
        column.requestApplyInsets();
    }

    @Override
    public void onConfigurationChanged(android.content.res.Configuration to) {
        super.onConfigurationChanged(to);
        frame();
        show();
    }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putInt("page", page);
    }

    @Override
    protected void onRestart() {
        super.onRestart();
        // The game may have ended: worlds, screenshots and the log are new.
        refresh();
    }

    @Override
    protected void onDestroy() {
        setup.changed = () -> { };
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        if (page != 0) {
            open(0);
        } else {
            super.onBackPressed();
        }
    }

    void open(int to) {
        page = to;
        show();
        pages[page].opened();
    }

    /** Draws the bar and puts the open page in its place. */
    private void show() {
        nav.removeAllViews();
        int[] icons = {R.drawable.glass_dashboard_square_01, R.drawable.glass_puzzle,
            R.drawable.glass_sliders_horizontal};
        int[] names = {R.string.home, R.string.mods, R.string.settings};
        for (int i = 0; i < icons.length; i++) {
            int target = i;
            boolean on = i == page;
            LinearLayout tab = ui.column(3);
            tab.setGravity(Gravity.CENTER);
            tab.addView(ui.icon(icons[i], 21, on ? Ui.ACCENT_SOFT : Ui.white(70)));
            android.widget.TextView label = ui.strong(getString(names[i]), 11.5f, on ? 100 : 70);
            tab.addView(label, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            tab.setSelected(on);
            ui.pressable(tab, on ? Ui.white(10) : 0, Ui.LARGE, () -> open(target));
            nav.addView(tab, rail
                    ? new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ui.dp(60))
                    : new LinearLayout.LayoutParams(0, ui.dp(54), 1));
        }
        place.removeAllViews();
        View view = pages[page].view;
        int width = getResources().getDisplayMetrics().widthPixels - (rail ? ui.dp(104) : 0);
        FrameLayout.LayoutParams at = new FrameLayout.LayoutParams(
                Math.min(width, ui.dp(PAGE_WIDTH)), ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        view.setPadding(ui.dp(16), ui.dp(18), ui.dp(16), ui.dp(18));
        place.addView(view, at);
        scroll.scrollTo(0, 0);
    }

    /** Reads the instances again, then the open page. */
    void refresh() {
        launcher.read((json, error) -> {
            if (error != null) {
                say(error);
                return;
            }
            instances = Page.array(json);
            for (int i = 0; i < instances.length(); i++) {
                JSONObject each = instances.optJSONObject(i);
                if (each.optBoolean("selected")) {
                    instance = each;
                }
            }
            pages[page].opened();
        }, "instance", "list");
    }

    void select(JSONObject each) {
        launcher.change((json, error) -> {
            if (error != null) {
                say(error);
            }
            refresh();
        }, line -> { }, "instance", "select", each.optString("id"));
    }

    String id() {
        return instance.optString("id", "horizon");
    }

    File home() {
        String home = instance.optString("home");
        return home.isEmpty() ? new File(getFilesDir(), "game") : new File(home);
    }

    /** Runs a command about the instance, says what went wrong, and reads the page again. */
    void change(int done, String... args) {
        launcher.change((json, error) -> {
            say(error != null ? error : getString(done));
            pages[page].opened();
        }, line -> { }, args);
    }

    /** Says something above the bar for as long as it takes to read. A tap copies a long one. */
    void say(CharSequence text) {
        notice(text);
        notice.postDelayed(quiet, 2500 + 70L * text.length());
    }

    /** Says what is being done, until the next {@link #say}. */
    void busy(CharSequence text) {
        notice(text);
    }

    private void notice(CharSequence text) {
        notice.removeCallbacks(quiet);
        notice.removeAllViews();
        LinearLayout box = ui.row(12);
        box.setPadding(ui.dp(16), ui.dp(14), ui.dp(16), ui.dp(14));
        box.setBackground(ui.round(0xff3a3553, Ui.LARGE));
        box.setElevation(ui.dp(8));
        box.addView(Ui.grow(ui.text(text, 14, 100)));
        if (text.length() > 60) {
            box.addView(ui.icon(R.drawable.glass_copy_01, 18, Ui.white(70)));
            box.setContentDescription(text);
            box.setOnClickListener(v -> copy(text));
        }
        notice.addView(box);
    }

    void copy(CharSequence text) {
        getSystemService(ClipboardManager.class)
                .setPrimaryClip(ClipData.newPlainText("Horizon", text));
        say(getString(R.string.copied));
    }

    void browse(String url) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (android.content.ActivityNotFoundException e) {
            copy(url);
        }
    }

    /**
     * Starts the game on the instance. The game reads {@code resources}, {@code game} and
     * {@code home} in one folder: for any instance but the first, that folder links to them.
     */
    void play() {
        Intent game = new Intent(this, GameActivity.class);
        File files = getFilesDir();
        if (!home().equals(new File(files, "game"))) {
            File folder = new File(files, "play/" + id());
            try {
                folder.mkdirs();
                link(new File(files, "resources"), new File(folder, "resources"));
                link(home(), new File(folder, "game"));
                link(new File(files, "home"), new File(folder, "home"));
            } catch (ErrnoException | IOException e) {
                say(e.toString());
                return;
            }
            game.putExtra(GameActivity.FILES, folder.getPath());
        }
        startActivity(game);
    }

    private static void link(File to, File at) throws ErrnoException, IOException {
        Files.deleteIfExists(at.toPath());
        Os.symlink(to.getPath(), at.getPath());
    }

    /** Lets the player pick a file; {@code then} gets a copy of it that the launcher can read. */
    void pick(Consumer<File> then) {
        opened = then;
        startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), OPEN);
    }

    /** Lets the player choose where a copy of {@code file} goes. */
    void save(File file, String type) {
        saving = file;
        startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE).setType(type)
                .putExtra(Intent.EXTRA_TITLE, file.getName()), SAVE);
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        Uri uri = result == RESULT_OK && data != null ? data.getData() : null;
        if (uri == null) {
            return;
        }
        Consumer<File> then = opened;
        File from = saving;
        new Thread(() -> {
            String error = null;
            File copy = null;
            try {
                if (request == OPEN) {
                    copy = new File(getCacheDir(), "picked/" + name(uri));
                    copy.getParentFile().mkdirs();
                    try (InputStream in = getContentResolver().openInputStream(uri)) {
                        Files.copy(in, copy.toPath(), StandardCopyOption.REPLACE_EXISTING);
                    }
                } else if (from != null) {
                    try (OutputStream out = getContentResolver().openOutputStream(uri)) {
                        Files.copy(from.toPath(), out);
                    }
                }
            } catch (IOException | RuntimeException e) {
                error = e.toString();
            }
            File picked = copy;
            String why = error;
            runOnUiThread(() -> {
                if (why != null) {
                    say(why);
                } else if (picked != null && then != null) {
                    then.accept(picked);
                } else {
                    say(getString(R.string.saved));
                }
            });
        }, "documents").start();
    }

    /** The picked file's own name, without any folder in it. */
    private String name(Uri uri) {
        try (Cursor c = getContentResolver().query(uri,
                new String[] {OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst() && c.getString(0) != null) {
                return new File(c.getString(0)).getName();
            }
        }
        return "file";
    }
}
