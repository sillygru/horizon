package dev.horizon.android;

import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import java.text.NumberFormat;
import java.util.HashSet;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONObject;

/** The mod browser: Horizon's registry and Modrinth. */
final class ModsPage extends Page {
    private static final String[] KINDS = {"mod", "modpack", "resource", "shader", "datapack"};
    /** What one search answers at most. */
    private static final int PAGE = 20;
    /** Few of the registry's mods load here, and it is one file: look through all of it at once. */
    private static final int REGISTRY = 10000;

    private final EditText search;
    private int kind;
    private boolean modrinth;
    /** Leave out what the game on Android can't load yet. */
    private boolean works = true;
    private JSONArray found;
    private String failed;
    private boolean more;
    private boolean loading;
    private int offset;
    private int asked;
    private final Set<String> installed = new HashSet<>();
    private String installing;

    ModsPage(MainActivity app) {
        super(app);
        search = ui.field("");
        search.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        search.setOnEditorActionListener((v, action, event) -> {
            find();
            v.clearFocus();
            return false;
        });
    }

    @Override
    void opened() {
        app.launcher.read((json, error) -> {
            installed.clear();
            for (int i = 0; i < array(json).length(); i++) {
                installed.add(array(json).optJSONObject(i).optString("project"));
            }
            rebuild();
        }, "mods", "list", "--instance", app.id());
        if (found == null) {
            find();
        } else {
            rebuild();
        }
    }

    private void find() {
        found = null;
        offset = 0;
        next();
    }

    private void next() {
        int ask = ++asked;
        failed = null;
        loading = true;
        int from = offset;
        int size = works && !modrinth ? REGISTRY : PAGE;
        rebuild();
        app.launcher.read((json, error) -> {
            if (ask != asked) {
                return;
            }
            loading = false;
            failed = error;
            if (error != null) {
                rebuild();
                return;
            }
            JSONArray got = array(json);
            more = got.length() >= size;
            offset = from + got.length();
            JSONArray all = found == null ? new JSONArray() : found;
            for (int i = 0; i < got.length(); i++) {
                JSONObject each = got.optJSONObject(i);
                // The registry's "(assets)" halves do nothing without their native mod.
                boolean loads = text(each, "code").isEmpty()
                        && !text(each, "title").endsWith("(assets)");
                if (!works || loads) {
                    all.put(each);
                }
            }
            found = all;
            // A page of mods this phone can't load says nothing: go on to the next.
            if (more && all.length() < 8) {
                next();
            } else {
                rebuild();
            }
        }, "mods", "search", "--source", source(), "--kind", KINDS[kind], "--offset",
                Integer.toString(from), "--limit", Integer.toString(size), "--instance", app.id(), "--",
                search.getText().toString());
    }

    /** Horizon has no data packs to install into a world, and Modrinth's shaders are Java's. */
    private String source() {
        return modrinth ? "modrinth" : "horizon";
    }

    @Override
    void build() {
        view.addView(ui.title(s(R.string.mods)));
        view.addView(ui.text(s(R.string.mods_note,
                app.instance.optString("name", s(R.string.app_name))), 14, 75));
        view.addView(tabs(new int[] {R.string.mods, R.string.modpacks, R.string.resource_packs,
            R.string.shaders, R.string.data_packs}, kind, i -> {
                kind = i;
                find();
            }));
        LinearLayout card = ui.card(8);
        view.addView(Ui.wide(card));
        search.setHint(s(modrinth ? R.string.search_modrinth : R.string.search_horizon));
        if (search.getParent() != null) {
            ((LinearLayout) search.getParent()).removeView(search);
        }
        card.addView(search);
        LinearLayout filters = ui.row(6);
        for (boolean each : new boolean[] {false, true}) {
            android.widget.TextView pick = Ui.oneLine(ui.strong(each ? "Modrinth" : "Horizon", 13,
                    each == modrinth ? 100 : 65));
            pick.setGravity(Gravity.CENTER);
            pick.setPadding(ui.dp(10), 0, ui.dp(10), 0);
            ui.pressable(pick, each == modrinth ? Ui.white(12) : 0, Ui.CONTROL, () -> {
                modrinth = each;
                find();
            });
            filters.addView(ui.size(pick, -2, 40));
        }
        if (!modrinth && kind == 0) {
            android.widget.TextView label = Ui.oneLine(ui.text(s(R.string.works_here), 12.5f, 75));
            label.setGravity(Gravity.END);
            filters.addView(Ui.grow(label));
            filters.addView(ui.toggle(works, s(R.string.works_here), () -> {
                works = !works;
                find();
            }));
        }
        card.addView(Ui.wide(filters));
        if (failed != null) {
            card.addView(note(failed));
            card.addView(ui.quiet(R.drawable.glass_refresh, s(R.string.retry), this::next));
        }
        for (int i = 0; found != null && i < found.length(); i++) {
            card.addView(row(found.optJSONObject(i)));
        }
        if (loading) {
            card.addView(note(s(R.string.searching)));
        } else if (found != null && found.length() == 0 && !more && failed == null) {
            card.addView(note(s(R.string.nothing_found)));
        } else if (found != null && more && failed == null) {
            card.addView(ui.quiet(0, s(R.string.show_more), this::next));
        }
    }

    private View row(JSONObject mod) {
        String id = text(mod, "id");
        ImageView icon = ui.icon(R.drawable.glass_puzzle, 44, Ui.white(50));
        icon.setPadding(ui.dp(11), ui.dp(11), ui.dp(11), ui.dp(11));
        icon.setBackground(ui.round(Ui.white(6), Ui.CONTROL));
        Pictures.round(icon, ui.dp(Ui.CONTROL));
        if (!text(mod, "icon").isEmpty()) {
            Pictures.into(icon, text(mod, "icon"), ui.dp(44));
        }
        View state = null;
        if (id.equals(installing)) {
            state = chip(R.string.installing, Ui.ACCENT_SOFT);
        } else if (installed.contains(id)) {
            state = chip(R.string.installed, Ui.LIVE);
        } else if (!text(mod, "code").isEmpty()) {
            state = chip(R.string.not_yet, Ui.WARN);
        }
        return ui.listRow(icon, text(mod, "title"), text(mod, "summary"), state,
                () -> details(mod));
    }

    private View chip(int name, int color) {
        android.widget.TextView chip = ui.dotted(s(name), color);
        LinearLayout.LayoutParams at = new LinearLayout.LayoutParams(-2, -2);
        at.rightMargin = ui.dp(8);
        chip.setLayoutParams(at);
        return chip;
    }

    private void details(JSONObject mod) {
        String id = text(mod, "id");
        Sheet sheet = new Sheet(ui, text(mod, "title"), text(mod, "summary"));
        sheet.add(ui.text(s(R.string.mod_line, text(mod, "author"),
                NumberFormat.getInstance().format(mod.optLong("downloads")),
                text(mod, "license")), 13, 60));
        String code = text(mod, "code");
        if (!code.isEmpty()) {
            android.widget.TextView why = ui.text(
                    s(code.equals("native") ? R.string.native_note : R.string.wasm_note), 13.5f, 100);
            why.setTextColor(Ui.WARN);
            sheet.add(why);
        } else if (!text(mod, "reason").isEmpty()) {
            sheet.add(ui.text(text(mod, "reason"), 13.5f, 75));
        }
        sheet.action(R.drawable.glass_link_01, s(R.string.open_page), false,
                () -> app.browse(text(mod, "page")));
        if (installed.contains(id)) {
            sheet.action(R.drawable.glass_delete_02, s(R.string.remove), true, () ->
                    app.change(R.string.removed, "mods", "remove", "--instance", app.id(), id));
        } else if (code.isEmpty() && !text(mod, "support").equals("No")) {
            sheet.buttons(ui.solid(R.drawable.glass_download_04, s(R.string.install_mod), () -> {
                sheet.close();
                if (KINDS[kind].equals("datapack")) {
                    chooseWorld(id);
                } else {
                    install(id);
                }
            }));
        }
        sheet.show();
    }

    private void chooseWorld(String id) {
        app.launcher.read((json, error) -> {
            JSONArray worlds = array(json);
            if (worlds.length() == 0) {
                app.say(error != null ? error : s(R.string.no_worlds));
                return;
            }
            Sheet sheet = new Sheet(ui, s(R.string.which_world), null);
            for (int i = 0; i < worlds.length(); i++) {
                JSONObject world = worlds.optJSONObject(i);
                sheet.action(R.drawable.glass_earth, text(world, "name"), false,
                        () -> install(id, "--world", text(world, "folder")));
            }
            sheet.show();
        }, "worlds", "list", "--instance", app.id());
    }

    private void install(String id, String... more) {
        installing = id;
        rebuild();
        String[] base = {"mods", "install", id, "--source", source(), "--instance", app.id()};
        String[] all = java.util.Arrays.copyOf(base, base.length + more.length);
        System.arraycopy(more, 0, all, base.length, more.length);
        app.launcher.change((json, error) -> {
            installing = null;
            app.say(error != null ? error : s(R.string.installed));
            if (KINDS[kind].equals("modpack")) {
                app.refresh();
            } else {
                opened();
            }
        }, line -> { }, all);
    }
}
