package com.elsayed.channels;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.ByteBuffer;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class MainActivity extends Activity {

    static final int REQ_OPEN = 42;
    static final int REQ_OPEN_TYPED = 43;
    static final int BG = 0xFF0E1220;
    static final int CARD = 0xFF1A2035;
    static final int TXT = 0xFFF2F5FF;
    static final int ACC = 0xFF4C7DF0;

    SharedPreferences prefs;
    ListView list;
    EditText search;
    TextView fileLabel;
    Button pickBtn, typedBtn, urlBtn, changeBtn;
    LinearLayout emptyBox;
    final List<Ch> all = new ArrayList<>();
    final List<Row> rows = new ArrayList<>();
    RowAdapter adapter;
    final Handler ui = new Handler(Looper.getMainLooper());

    static class Ch {
        String name, group, url;
    }

    static class Row {
        String header;
        Ch ch;
        boolean isHeader() { return header != null; }
    }

    static class Diag {
        long bytes = -1;
        int lines = 0;
        String l1 = "";
        String l2 = "";
        String err = null;
        String source = "";
    }

    Diag lastDiag = new Diag();

    Uri pendingView = null;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = getSharedPreferences("player", MODE_PRIVATE);
        setContentView(buildUi());
        Uri v = viewUriFrom(getIntent());
        String uri = prefs.getString("uri", null);
        String url = prefs.getString("url", null);
        boolean cached = prefs.getBoolean("cached", false);
        if (v != null) {
            pendingView = v;
            load();
        } else if (uri != null || url != null || cached) load();
        else showEmpty(true);
    }

    private Uri viewUriFrom(Intent i) {
        if (i == null) return null;
        String a = i.getAction();
        if (a == null) return null;
        if (!a.equals(Intent.ACTION_VIEW) && !a.equals(Intent.ACTION_SEND)) return null;
        Uri u = i.getData();
        if (u == null && i.getClipData() != null && i.getClipData().getItemCount() > 0)
            u = i.getClipData().getItemAt(0).getUri();
        return u;
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        setIntent(i);
        Uri v = viewUriFrom(i);
        if (v != null) {
            pendingView = v;
            search.setText("");
            load();
        }
    }

    private byte[] readFile(java.io.File f) throws Exception {
        java.io.FileInputStream in = new java.io.FileInputStream(f);
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[16384];
        int n;
        while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
        in.close();
        return bos.toByteArray();
    }

    private void saveCache(byte[] bytes) {
        try {
            java.io.FileOutputStream out = new java.io.FileOutputStream(new java.io.File(getFilesDir(), "last.m3u"));
            out.write(bytes);
            out.close();
            prefs.edit().putBoolean("cached", true).remove("uri").apply();
        } catch (Exception ignored) {}
    }

    private int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density); }

    private View buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(12), dp(14), dp(12), dp(8));
        TextView title = new TextView(this);
        title.setText("قنواتي");
        title.setTextColor(TXT);
        title.setTextSize(22);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        bar.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        changeBtn = new Button(this);
        changeBtn.setText("تغيير الملف");
        changeBtn.setTextSize(12);
        changeBtn.setOnClickListener(v -> pickFile());
        bar.addView(changeBtn);

        urlBtn = new Button(this);
        urlBtn.setText("رابط");
        urlBtn.setTextSize(12);
        urlBtn.setOnClickListener(v -> askUrl());
        bar.addView(urlBtn);
        root.addView(bar);

        fileLabel = new TextView(this);
        fileLabel.setTextColor(0xFF9FB0D0);
        fileLabel.setTextSize(12);
        fileLabel.setPadding(dp(14), 0, dp(14), dp(6));
        root.addView(fileLabel);

        search = new EditText(this);
        search.setHint("ابحث عن قناة");
        search.setHintTextColor(0xFF7C89A8);
        search.setTextColor(TXT);
        search.setTextSize(14);
        search.setSingleLine(true);
        search.setBackgroundColor(CARD);
        search.setPadding(dp(12), dp(6), dp(12), dp(6));
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sp.setMargins(dp(12), 0, dp(12), dp(8));
        root.addView(search, sp);
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            public void onTextChanged(CharSequence s, int a, int b, int c) { filter(s.toString()); }
            public void afterTextChanged(Editable s) {}
        });

        list = new ListView(this);
        list.setDividerHeight(0);
        list.setBackgroundColor(BG);
        adapter = new RowAdapter();
        list.setAdapter(adapter);
        list.setOnItemClickListener((AdapterView<?> p, View v, int pos, long id) -> {
            Row r = rows.get(pos);
            if (r.ch == null) return;
            Intent i = new Intent(MainActivity.this, PlayerActivity.class);
            i.putExtra("url", r.ch.url);
            i.putExtra("name", r.ch.name);
            startActivity(i);
        });
        root.addView(list, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        emptyBox = new LinearLayout(this);
        emptyBox.setOrientation(LinearLayout.VERTICAL);
        emptyBox.setGravity(Gravity.CENTER);
        emptyBox.setPadding(dp(24), dp(24), dp(24), dp(24));
        emptyBox.setBackgroundColor(BG);
        TextView emptyTitle = new TextView(this);
        emptyTitle.setText("اختار ملف قنواتك\n(m3u أو m3u8)");
        emptyTitle.setTextColor(TXT);
        emptyTitle.setTextSize(18);
        emptyTitle.setGravity(Gravity.CENTER);
        emptyBox.addView(emptyTitle);
        TextView sub = new TextView(this);
        sub.setText("هيفتح مستكشف الملفات، اختار الملف من التنزيلات أو من واتساب.");
        sub.setTextColor(0xFF9FB0D0);
        sub.setTextSize(13);
        sub.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams subp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        subp.setMargins(0, dp(10), 0, dp(18));
        emptyBox.addView(sub, subp);
        pickBtn = new Button(this);
        pickBtn.setText("افتح ملف القنوات");
        pickBtn.setTextSize(16);
        pickBtn.setBackgroundColor(ACC);
        pickBtn.setTextColor(Color.WHITE);
        pickBtn.setPadding(dp(28), dp(14), dp(28), dp(14));
        pickBtn.setOnClickListener(v -> pickFile());
        emptyBox.addView(pickBtn);

        typedBtn = new Button(this);
        typedBtn.setText("اختر من التنزيلات");
        typedBtn.setTextSize(14);
        typedBtn.setBackgroundColor(0xFF2A3350);
        typedBtn.setTextColor(TXT);
        typedBtn.setPadding(dp(24), dp(12), dp(24), dp(12));
        typedBtn.setOnClickListener(v -> pickFileTyped());
        LinearLayout.LayoutParams tbp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tbp.setMargins(0, dp(14), 0, 0);
        emptyBox.addView(typedBtn, tbp);

        root.addView(emptyBox, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        return root;
    }

    private void showEmpty(boolean e) {
        emptyBox.setVisibility(e ? View.VISIBLE : View.GONE);
        list.setVisibility(e ? View.GONE : View.VISIBLE);
        search.setVisibility(e ? View.GONE : View.VISIBLE);
        changeBtn.setVisibility(e ? View.GONE : View.VISIBLE);
    }

    private void pickFile() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        try {
            startActivityForResult(i, REQ_OPEN);
        } catch (Exception e) {
            Toast.makeText(this, "مفيش مستكشف ملفات", Toast.LENGTH_LONG).show();
        }
    }

    private void pickFileTyped() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        i.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{
                "audio/x-mpegurl", "application/x-mpegurl", "application/vnd.apple.mpegurl",
                "audio/mpegurl", "text/plain", "text/*", "application/octet-stream"});
        try {
            startActivityForResult(i, REQ_OPEN_TYPED);
        } catch (Exception e) {
            pickFile();
        }
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if ((req != REQ_OPEN && req != REQ_OPEN_TYPED) || res != RESULT_OK || data == null || data.getData() == null) return;
        Uri u = data.getData();
        try {
            getContentResolver().takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (Exception ignored) {}
        prefs.edit().putString("uri", u.toString()).remove("url").apply();
        load();
    }

    private void askUrl() {
        final EditText in = new EditText(this);
        in.setHint("https://example.com/list.m3u");
        in.setInputType(InputType.TYPE_TEXT_VARIATION_URI);
        in.setText(prefs.getString("url", ""));
        new AlertDialog.Builder(this)
                .setTitle("رابط قائمة القنوات")
                .setView(in)
                .setPositiveButton("تحميل", (d, w) -> {
                    String u = in.getText().toString().trim();
                    if (!u.matches("^[a-zA-Z][a-zA-Z0-9+.-]*://.*")) {
                        Toast.makeText(this, "الرابط لازم يبدأ بـ http", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    prefs.edit().putString("url", u).remove("uri").apply();
                    load();
                })
                .setNegativeButton("إلغاء", null)
                .show();
    }

    private String displayName(Uri u) {
        try {
            android.database.Cursor c = getContentResolver().query(u, null, null, null, null);
            if (c != null) {
                int idx = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME);
                if (c.moveToFirst() && idx >= 0) {
                    String n = c.getString(idx);
                    if (n != null && !n.trim().isEmpty()) { c.close(); return n.trim(); }
                }
                c.close();
            }
        } catch (Exception ignored) {}
        String p = u.getLastPathSegment();
        if (p != null && p.contains(".") && !p.startsWith("document")) return Uri.decode(p);
        return "قائمة القنوات";
    }

    private byte[] readAll(Uri u) throws Exception {
        InputStream is;
        try {
            is = getContentResolver().openInputStream(u);
        } catch (Exception e) {
            is = null;
        }
        if (is == null) {
            android.content.res.AssetFileDescriptor afd = getContentResolver().openAssetFileDescriptor(u, "r");
            if (afd == null) throw new IOException("البروفايدر مش بيرجّع ملف");
            is = afd.createInputStream();
        }
        if (is == null) throw new IOException("مش قادر أفتح الملف");
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[16384];
        int n;
        while ((n = is.read(buf)) > 0) bos.write(buf, 0, n);
        try { is.close(); } catch (Exception ignored) {}
        return bos.toByteArray();
    }

    private String decode(byte[] b) {
        if (b.length >= 3 && (b[0] & 0xFF) == 0xEF && (b[1] & 0xFF) == 0xBB && (b[2] & 0xFF) == 0xBF)
            return new String(b, 3, b.length - 3, StandardCharsets.UTF_8);
        if (b.length >= 2 && (b[0] & 0xFF) == 0xFF && (b[1] & 0xFF) == 0xFE)
            return new String(b, 2, b.length - 2, StandardCharsets.UTF_16LE);
        if (b.length >= 2 && (b[0] & 0xFF) == 0xFE && (b[1] & 0xFF) == 0xFF)
            return new String(b, 2, b.length - 2, StandardCharsets.UTF_16BE);
        try {
            CharsetDecoder d = StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT);
            return d.decode(ByteBuffer.wrap(b)).toString();
        } catch (Exception e1) {
            try {
                return new String(b, "windows-1256");
            } catch (Exception e2) {
                return new String(b, StandardCharsets.ISO_8859_1);
            }
        }
    }

    private void load() {
        showEmpty(false);
        fileLabel.setText("جارٍ تحميل القائمة...");
        final Uri forced = pendingView;
        final String uri = prefs.getString("uri", null);
        final String url = prefs.getString("url", null);
        final boolean cached = prefs.getBoolean("cached", false);
        new Thread(() -> {
            Diag diag = new Diag();
            String label = "قائمة القنوات";
            List<Ch> parsed = new ArrayList<>();
            try {
                String text;
                if (forced != null) {
                    label = displayName(forced);
                    byte[] bytes = readAll(forced);
                    diag.bytes = bytes.length;
                    diag.source = "مفتوح من تطبيق تاني";
                    text = decode(bytes);
                    saveCache(bytes);
                } else if (uri != null) {
                    Uri u = Uri.parse(uri);
                    label = displayName(u);
                    byte[] bytes = readAll(u);
                    diag.bytes = bytes.length;
                    diag.source = "ملف";
                    text = decode(bytes);
                } else if (cached) {
                    label = "آخر قائمة";
                    byte[] bytes = readFile(new java.io.File(getFilesDir(), "last.m3u"));
                    diag.bytes = bytes.length;
                    diag.source = "نسخة محفوظة";
                    text = decode(bytes);
                } else {
                    label = "قائمة من رابط";
                    HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
                    c.setConnectTimeout(15000);
                    c.setReadTimeout(20000);
                    c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android) AppleWebKit/537.36 Chrome/120 Mobile Safari/537.36");
                    c.setInstanceFollowRedirects(true);
                    ByteArrayOutputStream bos = new ByteArrayOutputStream();
                    InputStream in = c.getInputStream();
                    byte[] buf = new byte[16384];
                    int n;
                    while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
                    in.close();
                    byte[] bytes = bos.toByteArray();
                    diag.bytes = bytes.length;
                    diag.source = "رابط";
                    text = decode(bytes);
                    c.disconnect();
                }
                parsed = parse(text, diag);
            } catch (Exception e) {
                diag.err = (e.getMessage() == null ? e.toString() : e.getMessage());
            }
            final List<Ch> out = parsed;
            final String lab = label;
            final Diag dg = diag;
            ui.post(() -> {
                lastDiag = dg;
                if (!out.isEmpty()) {
                    all.clear();
                    all.addAll(out);
                    fileLabel.setText(lab + "  ·  " + out.size() + " قناة");
                    filter(search.getText().toString());
                } else {
                    fileLabel.setText(lab + "  ·  0 قناة");
                    if (all.isEmpty()) showEmpty(true);
                    showDiag(lab);
                }
            });
        }).start();
    }

    private void showDiag(String label) {
        Diag d = lastDiag;
        StringBuilder sb = new StringBuilder();
        sb.append("الملف: ").append(label).append("\n");
        sb.append("المصدر: ").append(d.source).append("\n");
        sb.append("البايتات: ").append(d.bytes).append("\n");
        sb.append("عدد السطور: ").append(d.lines).append("\n");
        if (d.err != null) sb.append("خطأ: ").append(d.err).append("\n");
        sb.append("\nأول سطرين:\n").append(d.l1).append("\n").append(d.l2);
        final String msg = sb.toString();
        new AlertDialog.Builder(this)
                .setTitle("مفيش قنوات في الملف")
                .setMessage(msg)
                .setPositiveButton("نسخ", (dd, w) -> {
                    android.content.ClipboardManager cm = (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                    cm.setPrimaryClip(android.content.ClipData.newPlainText("diag", msg));
                    Toast.makeText(this, "اتنسخ، ابعته", Toast.LENGTH_SHORT).show();
                })
                .setNeutralButton("ملف تاني", (dd, w) -> pickFileTyped())
                .setNegativeButton("إغلاق", null)
                .show();
    }

    private List<Ch> parse(String text, Diag diag) {
        List<Ch> out = new ArrayList<>();
        if (text == null) return out;
        text = text.replace("\r\n", "\n").replace('\r', '\n');
        if (text.startsWith("\uFEFF")) text = text.substring(1);
        String[] lines = text.split("\n", -1);
        diag.lines = lines.length;
        int seen = 0;
        for (String raw : lines) {
            String t = raw.trim();
            if (t.isEmpty()) continue;
            if (seen == 0) diag.l1 = clip(t);
            else if (seen == 1) { diag.l2 = clip(t); break; }
            seen++;
        }
        String pendingName = null, pendingGroup = null;
        for (String raw : lines) {
            String line = raw.trim();
            if (line.isEmpty()) continue;
            if (line.toUpperCase(Locale.ROOT).startsWith("#EXTINF")) {
                pendingGroup = attr(line, "group-title");
                pendingName = attr(line, "tvg-name");
                int c = line.lastIndexOf(',');
                String tail = c >= 0 ? line.substring(c + 1).trim() : "";
                if (!tail.isEmpty()) pendingName = tail;
                if (pendingName == null || pendingName.isEmpty()) pendingName = "قناة";
                continue;
            }
            if (line.startsWith("#")) continue;
            if (pendingName != null) {
                Ch ch = new Ch();
                ch.name = pendingName;
                ch.group = (pendingGroup == null || pendingGroup.isEmpty()) ? "قنوات أخرى" : pendingGroup;
                ch.url = line;
                out.add(ch);
                pendingName = null;
                pendingGroup = null;
            }
        }
        if (out.isEmpty()) {
            String prev = null;
            for (String raw : lines) {
                String line = raw.trim();
                if (line.isEmpty()) continue;
                if (line.startsWith("#")) {
                    if (line.toUpperCase(Locale.ROOT).startsWith("#EXTINF")) {
                        int c = line.lastIndexOf(',');
                        prev = c >= 0 ? line.substring(c + 1).trim() : null;
                    }
                    continue;
                }
                if (line.matches("^[a-zA-Z][a-zA-Z0-9+.-]*://.*")) {
                    Ch ch = new Ch();
                    ch.name = (prev == null || prev.isEmpty()) ? tailOf(line) : prev;
                    ch.group = "قنوات أخرى";
                    ch.url = line;
                    out.add(ch);
                }
                prev = null;
            }
        }
        return out;
    }

    private String tailOf(String u) {
        String s = u;
        int q = s.indexOf('?');
        if (q > 0) s = s.substring(0, q);
        int sl = s.lastIndexOf('/');
        String t = sl >= 0 ? s.substring(sl + 1) : s;
        if (t.isEmpty()) t = s;
        return t.length() > 40 ? t.substring(0, 40) : t;
    }

    private String clip(String t) {
        return t.length() > 160 ? t.substring(0, 160) + "…" : t;
    }

    private String attr(String line, String key) {
        String k = key + "=\"";
        int i = line.toLowerCase(Locale.ROOT).indexOf(k.toLowerCase(Locale.ROOT));
        if (i < 0) return null;
        int s = i + k.length();
        int e = line.indexOf('"', s);
        if (e < 0) return null;
        return line.substring(s, e).trim();
    }

    private void filter(String q) {
        q = q == null ? "" : q.trim().toLowerCase();
        rows.clear();
        Map<String, List<Ch>> byGroup = new LinkedHashMap<>();
        for (Ch c : all) {
            if (!q.isEmpty() && !c.name.toLowerCase().contains(q) && !c.group.toLowerCase().contains(q)) continue;
            List<Ch> l = byGroup.get(c.group);
            if (l == null) { l = new ArrayList<>(); byGroup.put(c.group, l); }
            l.add(c);
        }
        for (Map.Entry<String, List<Ch>> en : byGroup.entrySet()) {
            Row h = new Row();
            h.header = en.getKey() + "  (" + en.getValue().size() + ")";
            rows.add(h);
            for (Ch c : en.getValue()) { Row r = new Row(); r.ch = c; rows.add(r); }
        }
        adapter.notifyDataSetChanged();
        if (rows.isEmpty() && !q.isEmpty()) Toast.makeText(this, "مفيش نتيجة", Toast.LENGTH_SHORT).show();
    }

    class RowAdapter extends BaseAdapter {
        public int getCount() { return rows.size(); }
        public Object getItem(int p) { return rows.get(p); }
        public long getItemId(int p) { return p; }
        public int getViewTypeCount() { return 2; }
        public int getItemViewType(int p) { return rows.get(p).isHeader() ? 0 : 1; }
        public boolean isEnabled(int p) { return !rows.get(p).isHeader(); }
        public View getView(int p, View v, ViewGroup parent) {
            Row r = rows.get(p);
            if (r.isHeader()) {
                TextView t = new TextView(MainActivity.this);
                t.setText(r.header);
                t.setTextColor(0xFF8FB3FF);
                t.setTextSize(13);
                t.setTypeface(null, android.graphics.Typeface.BOLD);
                t.setPadding(dp(16), dp(14), dp(16), dp(6));
                return t;
            }
            LinearLayout box = new LinearLayout(MainActivity.this);
            box.setOrientation(LinearLayout.VERTICAL);
            box.setBackgroundColor(CARD);
            box.setPadding(dp(14), dp(12), dp(14), dp(12));
            TextView n = new TextView(MainActivity.this);
            n.setText(r.ch.name);
            n.setTextColor(TXT);
            n.setTextSize(15);
            TextView g = new TextView(MainActivity.this);
            g.setText(r.ch.group);
            g.setTextColor(0xFF8A97B8);
            g.setTextSize(11);
            box.addView(n);
            box.addView(g);
            LinearLayout wrap = new LinearLayout(MainActivity.this);
            wrap.setPadding(dp(10), dp(2), dp(10), dp(2));
            wrap.addView(box, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            return wrap;
        }
    }
}
