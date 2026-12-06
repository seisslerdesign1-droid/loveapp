package de.herzverbindung.liste;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.text.InputFilter;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.List;

public class MainActivity extends Activity implements Sync.Listener {
    private static final int BG = Color.rgb(16, 24, 28);
    private static final int ACCENT = Color.rgb(38, 166, 154);
    private static final int BAR = Color.rgb(24, 38, 44);

    private Store store;
    private Sync sync;
    private FrameLayout frame;

    /** Id der geöffneten Liste, null = Übersicht. */
    private String openList = null;
    private TextView titleView;
    private LinearLayout rowsBox;
    private EditText addInput;
    private boolean pendingRefresh = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        store = Store.get(this);
        frame = new FrameLayout(this);
        frame.setBackgroundColor(BG);
        setContentView(frame);
    }

    @Override
    protected void onResume() {
        super.onResume();
        sync = new Sync(store, this);
        if (!store.getCode().isEmpty()) sync.start();
        render();
    }

    @Override
    protected void onPause() {
        if (sync != null) sync.stop();
        super.onPause();
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        if (openList != null) {
            openList = null;
            render();
        } else {
            super.onBackPressed();
        }
    }

    @Override
    public void onRemoteChange() {
        if (openList != null) refreshList();
        else if (!store.getCode().isEmpty()) render();
    }

    // ---------- Bildschirme ----------

    private void render() {
        hideKeyboard();
        frame.removeAllViews();
        titleView = null;
        rowsBox = null;
        addInput = null;
        if (store.getCode().isEmpty()) {
            openList = null;
            frame.addView(pairingView());
        } else if (openList == null || store.snapshotList(openList) == null) {
            openList = null;
            frame.addView(homeView());
        } else {
            frame.addView(listView());
        }
    }

    private View pairingView() {
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        LinearLayout root = column();
        root.setPadding(dp(20), dp(40), dp(20), dp(24));
        scroll.addView(root, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        root.addView(label("Listen", 34, ACCENT));
        root.addView(label("Gemeinsame Listen für euch zwei.\nEiner erstellt einen Code, der andere gibt ihn ein.",
                16, Color.WHITE), margins(0, 12, 0, 28));

        Button create = button("Neuen Code erstellen");
        create.setOnClickListener(v -> {
            store.setCode(Store.generateCode());
            sync = new Sync(store, this);
            sync.start();
            render();
        });
        root.addView(create, matchWrap());

        root.addView(label("oder Code vom Partner eingeben", 14, Color.LTGRAY), margins(0, 28, 0, 8));

        final EditText input = new EditText(this);
        input.setHint("XXXX-XXXX-XXXX");
        input.setHintTextColor(Color.GRAY);
        input.setTextColor(Color.WHITE);
        input.setGravity(Gravity.CENTER);
        input.setTextSize(22);
        input.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        root.addView(input, matchWrap());

        Button join = button("Verbinden");
        join.setOnClickListener(v -> {
            String code = Store.normalize(input.getText().toString());
            if (!Store.isValid(code)) {
                toast("Der Code hat 12 Zeichen, zum Beispiel ABCD-EFGH-JK23");
                return;
            }
            store.setCode(code);
            sync = new Sync(store, this);
            sync.start();
            render();
        });
        root.addView(join, margins(0, 8, 0, 0));
        return scroll;
    }

    private View homeView() {
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.addView(topBar("Listen", false, false), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(56)));

        ScrollView scroll = new ScrollView(this);
        LinearLayout root = column();
        root.setPadding(dp(16), dp(12), dp(16), dp(24));
        scroll.addView(root, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        page.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        Button neu = button("＋  Neue Liste");
        neu.setOnClickListener(v -> showNewListDialog());
        root.addView(neu, margins(0, 0, 0, 12));

        List<Store.Lst> all = store.snapshotLists();
        if (all.isEmpty()) {
            root.addView(label("Noch keine Liste.\nTippe auf „Neue Liste“.", 16, Color.LTGRAY),
                    margins(0, 24, 0, 24));
        }
        for (final Store.Lst l : all) {
            String kind = l.type == Store.ITEMS ? "Artikelliste" : "Namensliste";
            int n = l.items.size();
            Button b = button(l.name + "\n" + kind + " · " + n + (n == 1 ? " Eintrag" : " Einträge"));
            b.setOnClickListener(v -> {
                openList = l.id;
                render();
            });
            root.addView(b, matchWrap());
        }

        final String code = store.getCode();
        root.addView(label("Euer Code", 13, Color.LTGRAY), margins(0, 28, 0, 0));
        root.addView(label(Store.pretty(code), 24, Color.WHITE));

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        Button share = button("Code teilen");
        share.setOnClickListener(v -> {
            Intent i = new Intent(Intent.ACTION_SEND);
            i.setType("text/plain");
            i.putExtra(Intent.EXTRA_TEXT, "Unser Listen-Code: " + Store.pretty(code));
            startActivity(Intent.createChooser(i, "Code senden"));
        });
        Button copy = button("Kopieren");
        copy.setOnClickListener(v -> {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            cm.setPrimaryClip(ClipData.newPlainText("Listen-Code", Store.pretty(code)));
            toast("Code kopiert");
        });
        LinearLayout.LayoutParams half = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        row.addView(share, half);
        row.addView(copy, half);
        root.addView(row, margins(0, 8, 0, 0));

        Button unpair = button("Verbindung trennen");
        unpair.setOnClickListener(v -> builder()
                .setTitle("Verbindung trennen?")
                .setMessage("Alle Listen werden auf diesem Handy gelöscht. Auf dem Handy deines Partners bleiben sie erhalten.")
                .setPositiveButton("Trennen", (d, w) -> {
                    sync.stop();
                    store.clearAll();
                    render();
                })
                .setNegativeButton("Abbrechen", null)
                .show());
        root.addView(unpair, margins(0, 24, 0, 0));
        return page;
    }

    private View listView() {
        Store.Lst l = store.snapshotList(openList);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);

        FrameLayout bar = topBar(l.name, true, true);
        titleView = (TextView) bar.getTag();
        page.addView(bar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(56)));

        ScrollView scroll = new ScrollView(this);
        rowsBox = column();
        rowsBox.setPadding(dp(12), dp(8), dp(12), dp(8));
        scroll.addView(rowsBox, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        page.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // Eingabeleiste unten
        LinearLayout add = new LinearLayout(this);
        add.setOrientation(LinearLayout.HORIZONTAL);
        add.setGravity(Gravity.CENTER_VERTICAL);
        add.setBackgroundColor(BAR);
        add.setPadding(dp(12), dp(6), dp(8), dp(6));
        addInput = new EditText(this);
        addInput.setHint(l.type == Store.ITEMS ? "Neuer Artikel" : "Neuer Name");
        addInput.setHintTextColor(Color.GRAY);
        addInput.setTextColor(Color.WHITE);
        addInput.setSingleLine(true);
        addInput.setImeOptions(EditorInfo.IME_ACTION_DONE);
        addInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        addInput.setFilters(new InputFilter[]{new InputFilter.LengthFilter(Store.MAX_TEXT)});
        add.addView(addInput, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Button plus = button("＋");
        plus.setOnClickListener(v -> addFromInput());
        add.addView(plus, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        addInput.setOnEditorActionListener((v, actionId, event) -> {
            addFromInput();
            return true;
        });
        page.addView(add, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        fillRows(l);
        return page;
    }

    private void addFromInput() {
        String t = Store.clip(addInput.getText().toString(), Store.MAX_TEXT);
        if (t.isEmpty() || openList == null) return;
        store.addItem(openList, t, 1);
        addInput.setText("");
        sync.changed();
        refreshList();
    }

    /** Baut nur den Listeninhalt neu, damit Tastatur und Eingabe offen bleiben. */
    private void refreshList() {
        Store.Lst l = openList == null ? null : store.snapshotList(openList);
        if (l == null) {
            render();
            return;
        }
        if (rowsBox == null) return;
        View f = getCurrentFocus();
        if (f != null && f != addInput && isInside(rowsBox, f)) {
            pendingRefresh = true; // gerade wird eine Zahl getippt
            return;
        }
        pendingRefresh = false;
        titleView.setText(l.name);
        fillRows(l);
    }

    private static boolean isInside(View parent, View child) {
        ViewParent p = child.getParent();
        while (p != null) {
            if (p == parent) return true;
            p = p.getParent();
        }
        return false;
    }

    private void fillRows(final Store.Lst l) {
        rowsBox.removeAllViews();
        if (l.items.isEmpty()) {
            rowsBox.addView(label("Noch leer.\nSchreib unten etwas hinein.", 16, Color.LTGRAY),
                    margins(0, 32, 0, 0));
        }
        for (final Store.Item it : l.items) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(4), dp(2), dp(4), dp(2));

            TextView text = new TextView(this);
            text.setText(it.text);
            text.setTextSize(18);
            text.setTextColor(Color.WHITE);
            text.setPadding(dp(8), dp(12), dp(8), dp(12));
            text.setOnClickListener(v -> showEditTextDialog(l.id, it));
            row.addView(text, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            if (l.type == Store.ITEMS) {
                final int[] cur = {it.count};
                final EditText num = new EditText(this);
                num.setText(String.valueOf(it.count));
                num.setTextColor(Color.WHITE);
                num.setTextSize(18);
                num.setGravity(Gravity.CENTER);
                num.setSingleLine(true);
                num.setImeOptions(EditorInfo.IME_ACTION_DONE);
                num.setInputType(InputType.TYPE_CLASS_NUMBER);
                num.setFilters(new InputFilter[]{new InputFilter.LengthFilter(4)});
                num.setSelectAllOnFocus(true);

                final Runnable commit = () -> {
                    int v = parse(num.getText().toString(), cur[0]);
                    v = Math.max(0, Math.min(Store.MAX_COUNT, v));
                    if (v != cur[0]) {
                        cur[0] = v;
                        store.setCount(l.id, it.id, v);
                        sync.changed();
                    }
                    num.setText(String.valueOf(cur[0]));
                };

                Button minus = smallButton("−");
                minus.setOnClickListener(v -> {
                    cur[0] = Math.max(0, parse(num.getText().toString(), cur[0]) - 1);
                    num.setText(String.valueOf(cur[0]));
                    store.setCount(l.id, it.id, cur[0]);
                    sync.changed();
                });
                Button plus = smallButton("+");
                plus.setOnClickListener(v -> {
                    cur[0] = Math.min(Store.MAX_COUNT, parse(num.getText().toString(), cur[0]) + 1);
                    num.setText(String.valueOf(cur[0]));
                    store.setCount(l.id, it.id, cur[0]);
                    sync.changed();
                });
                num.setOnEditorActionListener((v, actionId, event) -> {
                    commit.run();
                    num.clearFocus();
                    hideKeyboard();
                    return true;
                });
                num.setOnFocusChangeListener((v, has) -> {
                    if (!has) {
                        commit.run();
                        if (pendingRefresh) refreshList();
                    }
                });

                row.addView(minus, new LinearLayout.LayoutParams(dp(44), dp(44)));
                row.addView(num, new LinearLayout.LayoutParams(dp(64),
                        ViewGroup.LayoutParams.WRAP_CONTENT));
                row.addView(plus, new LinearLayout.LayoutParams(dp(44), dp(44)));
            }

            Button del = smallButton("✕");
            del.setOnClickListener(v -> {
                store.deleteItem(l.id, it.id);
                sync.changed();
                refreshList();
            });
            row.addView(del, new LinearLayout.LayoutParams(dp(44), dp(44)));
            rowsBox.addView(row, matchWrap());
        }
    }

    private static int parse(String s, int fallback) {
        try {
            return Integer.parseInt(s.trim());
        } catch (Exception e) {
            return fallback;
        }
    }

    // ---------- Dialoge ----------

    private void showNewListDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(24), dp(8), dp(24), 0);

        final RadioGroup group = new RadioGroup(this);
        final RadioButton names = new RadioButton(this);
        names.setText("Namensliste – nur Namen");
        names.setId(View.generateViewId());
        final RadioButton items = new RadioButton(this);
        items.setText("Artikelliste – mit Anzahl (− Zahl +)");
        items.setId(View.generateViewId());
        group.addView(names);
        group.addView(items);
        group.check(names.getId());
        box.addView(group);

        final EditText name = new EditText(this);
        name.setHint("Name der Liste");
        name.setSingleLine(true);
        name.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        name.setFilters(new InputFilter[]{new InputFilter.LengthFilter(Store.MAX_NAME)});
        box.addView(name);

        builder()
                .setTitle("Neue Liste")
                .setView(box)
                .setPositiveButton("Erstellen", (d, w) -> {
                    String n = Store.clip(name.getText().toString(), Store.MAX_NAME);
                    if (n.isEmpty()) {
                        toast("Bitte gib der Liste einen Namen");
                        return;
                    }
                    int type = group.getCheckedRadioButtonId() == items.getId()
                            ? Store.ITEMS : Store.NAMES;
                    openList = store.createList(type, n);
                    sync.changed();
                    render();
                })
                .setNegativeButton("Abbrechen", null)
                .show();
    }

    private void showListMenu() {
        final String id = openList;
        if (id == null) return;
        builder()
                .setItems(new String[]{"Liste umbenennen", "Liste löschen"}, (d, which) -> {
                    if (which == 0) showRenameDialog(id);
                    else confirmDeleteList(id);
                })
                .show();
    }

    private void showRenameDialog(final String id) {
        Store.Lst l = store.snapshotList(id);
        if (l == null) return;
        final EditText in = new EditText(this);
        in.setText(l.name);
        in.setSingleLine(true);
        in.setSelection(in.getText().length());
        in.setFilters(new InputFilter[]{new InputFilter.LengthFilter(Store.MAX_NAME)});
        builder()
                .setTitle("Name der Liste")
                .setView(in)
                .setPositiveButton("Speichern", (d, w) -> {
                    store.renameList(id, in.getText().toString());
                    sync.changed();
                    refreshList();
                })
                .setNegativeButton("Abbrechen", null)
                .show();
    }

    private void confirmDeleteList(final String id) {
        builder()
                .setTitle("Liste löschen?")
                .setMessage("Die Liste wird bei euch beiden gelöscht.")
                .setPositiveButton("Löschen", (d, w) -> {
                    store.deleteList(id);
                    sync.changed();
                    openList = null;
                    render();
                })
                .setNegativeButton("Abbrechen", null)
                .show();
    }

    private void showEditTextDialog(final String listId, final Store.Item it) {
        final EditText in = new EditText(this);
        in.setText(it.text);
        in.setSingleLine(true);
        in.setSelection(in.getText().length());
        in.setFilters(new InputFilter[]{new InputFilter.LengthFilter(Store.MAX_TEXT)});
        builder()
                .setTitle("Eintrag ändern")
                .setView(in)
                .setPositiveButton("Speichern", (d, w) -> {
                    store.setText(listId, it.id, in.getText().toString());
                    sync.changed();
                    refreshList();
                })
                .setNegativeButton("Abbrechen", null)
                .show();
    }

    // ---------- Helfer ----------

    /** Obere Leiste mit Titel in der Mitte. Der Titel-TextView steckt im Tag der Leiste. */
    private FrameLayout topBar(String title, boolean back, boolean menu) {
        FrameLayout bar = new FrameLayout(this);
        bar.setBackgroundColor(BAR);

        TextView t = new TextView(this);
        t.setText(title);
        t.setTextSize(20);
        t.setTextColor(Color.WHITE);
        t.setTypeface(null, android.graphics.Typeface.BOLD);
        t.setGravity(Gravity.CENTER);
        t.setSingleLine(true);
        t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        FrameLayout.LayoutParams tp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        tp.setMargins(dp(56), 0, dp(56), 0);
        bar.addView(t, tp);
        bar.setTag(t);

        if (back) {
            Button b = smallButton("‹");
            b.setTextSize(24);
            b.setOnClickListener(v -> {
                openList = null;
                render();
            });
            bar.addView(b, new FrameLayout.LayoutParams(dp(52), dp(52), Gravity.CENTER_VERTICAL | Gravity.START));
        }
        if (menu) {
            Button m = smallButton("⋮");
            m.setTextSize(22);
            m.setOnClickListener(v -> showListMenu());
            bar.addView(m, new FrameLayout.LayoutParams(dp(52), dp(52), Gravity.CENTER_VERTICAL | Gravity.END));
        }
        return bar;
    }

    private LinearLayout column() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setGravity(Gravity.CENTER_HORIZONTAL);
        return l;
    }

    private TextView label(String text, int sp, int color) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setGravity(Gravity.CENTER);
        return t;
    }

    private Button button(String text) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        return b;
    }

    private Button smallButton(String text) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        b.setPadding(0, 0, 0, 0);
        return b;
    }

    private LinearLayout.LayoutParams matchWrap() {
        return new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    private LinearLayout.LayoutParams margins(int l, int t, int r, int b) {
        LinearLayout.LayoutParams p = matchWrap();
        p.setMargins(dp(l), dp(t), dp(r), dp(b));
        return p;
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }

    /** Dialoge immer hell, damit Text und Eingabefelder gut lesbar sind. */
    private AlertDialog.Builder builder() {
        return new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Light_Dialog_Alert);
    }

    private void hideKeyboard() {
        View f = getCurrentFocus();
        if (f != null) {
            InputMethodManager im = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
            if (im != null) im.hideSoftInputFromWindow(f.getWindowToken(), 0);
        }
    }
}
