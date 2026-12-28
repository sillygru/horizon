package dev.horizon.android;

import android.app.Dialog;
import android.graphics.drawable.ColorDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import java.util.function.Consumer;

/** A sheet that comes up from the bottom: a title, what is put in it, Back or a tap to close. */
final class Sheet {
    final LinearLayout body;
    private final Ui ui;
    private final Dialog dialog;

    Sheet(Ui ui, CharSequence title, CharSequence note) {
        this.ui = ui;
        dialog = new Dialog(ui.activity, R.style.Sheet);
        body = ui.column(12);
        body.setPadding(ui.dp(20), ui.dp(22), ui.dp(20), ui.dp(20));
        body.addView(ui.heading(title));
        if (note != null) {
            body.addView(ui.text(note, 14, 70));
        }
        ScrollView scroll = new ScrollView(ui.activity);
        scroll.setBackground(ui.round(Ui.SHEET, 28));
        scroll.addView(body);
        LinearLayout around = ui.column(0);
        around.setPadding(ui.dp(8), ui.dp(8), ui.dp(8), ui.dp(8));
        around.setGravity(Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        around.setOnClickListener(v -> close());
        scroll.setClickable(true);
        around.addView(scroll, new LinearLayout.LayoutParams(
                Math.min(ui.dp(560), ui.activity.getResources().getDisplayMetrics().widthPixels
                        - ui.dp(16)), ViewGroup.LayoutParams.WRAP_CONTENT));
        around.setFitsSystemWindows(true);
        dialog.setContentView(around);
        Window window = dialog.getWindow();
        window.setBackgroundDrawable(new ColorDrawable(0));
        window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
    }

    Sheet add(View view) {
        body.addView(view);
        return this;
    }

    /** A menu row that closes the sheet and does something. */
    Sheet action(int icon, CharSequence name, boolean danger, Runnable pressed) {
        LinearLayout row = ui.row(14);
        row.setPadding(ui.dp(14), 0, ui.dp(14), 0);
        int ink = danger ? Ui.DANGER : Ui.white(100);
        row.addView(ui.icon(icon, 20, ink));
        android.widget.TextView label = ui.strong(name, 15, 100);
        label.setTextColor(ink);
        row.addView(label);
        ui.pressable(row, Ui.white(5), Ui.ROW, () -> {
            close();
            pressed.run();
        });
        ui.size(row, ViewGroup.LayoutParams.MATCH_PARENT, 50);
        return add(row);
    }

    Sheet show() {
        dialog.show();
        return this;
    }

    void close() {
        dialog.dismiss();
    }

    /** Asks before something is deleted. */
    static void confirm(Ui ui, CharSequence title, CharSequence note, int action, Runnable yes) {
        Sheet sheet = new Sheet(ui, title, note);
        sheet.buttons(ui.danger(R.drawable.glass_delete_02, ui.activity.getString(action), () -> {
            sheet.close();
            yes.run();
        }));
        sheet.show();
    }

    /** Asks for one line of text. */
    static void ask(Ui ui, int title, int hint, String value, int action, Consumer<String> done) {
        Sheet sheet = new Sheet(ui, ui.activity.getString(title), null);
        EditText field = ui.field(ui.activity.getString(hint));
        field.setText(value);
        field.setSelection(field.length());
        sheet.add(field);
        sheet.buttons(ui.solid(0, ui.activity.getString(action), () -> {
            String text = field.getText().toString().trim();
            if (!text.isEmpty()) {
                sheet.close();
                done.accept(text);
            }
        }));
        sheet.show();
    }

    /** Cancel on the left, {@code main} on the right. */
    void buttons(View main) {
        LinearLayout row = ui.row(10);
        row.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        row.setPadding(0, ui.dp(8), 0, 0);
        row.addView(ui.quiet(0, ui.activity.getString(R.string.cancel), this::close));
        row.addView(main);
        body.addView(Ui.wide(row));
    }
}
