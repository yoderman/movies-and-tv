package app.torrenttv;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.*;
import java.io.*;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

public class MainActivity extends Activity {
  private static final String SAMPLE = "magnet:?xt=urn:btih:08ada5a7a6183aae1e09d831df6748d566095a10&dn=Sintel"
      + "&tr=udp%3A%2F%2Ftracker.opentrackr.org%3A1337%2Fannounce&tr=udp%3A%2F%2Fopen.demonii.com%3A1337%2Fannounce"
      + "&ws=https%3A%2F%2Fwebtorrent.io%2Ftorrents%2F&xs=https%3A%2F%2Fwebtorrent.io%2Ftorrents%2Fsintel.torrent";

  private ListView list;
  private TextView empty;
  private Button first;
  private final List<JSONObject> items = new ArrayList<>();
  private PhoneServer phone;
  private AlertDialog phoneDialog, progress;
  private int job;

  @Override public void onCreate(Bundle state) {
    super.onCreate(state);
    LinearLayout root = new LinearLayout(this);
    root.setOrientation(LinearLayout.VERTICAL);
    root.setBackgroundColor(Color.rgb(16, 18, 24));
    root.setPadding(dp(48), dp(27), dp(48), dp(27));
    root.addView(text("Torrent TV", 28, Color.WHITE));
    LinearLayout bar = new LinearLayout(this);
    bar.setPadding(0, dp(12), 0, dp(12));
    first = button(bar, "Add from phone", v -> showPhone());
    button(bar, "Paste or type link", v -> askLink());
    button(bar, "Open .torrent file", v -> pickFile());
    button(bar, "Play test video", v -> open(SAMPLE, null));
    button(bar, "Clear history", v -> confirmClear());
    root.addView(bar);
    empty = text("Nothing here yet. Add a magnet link or a .torrent file.", 16, Color.LTGRAY);
    root.addView(empty);
    list = new ListView(this);
    list.setOnItemClickListener((p, v, i, id) -> resume(items.get(i).optString("hash")));
    list.setOnItemLongClickListener((p, v, i, id) -> { confirmRemove(items.get(i)); return true; });
    root.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));
    root.addView(text("Hold OK on an item to remove it. Other peers can see your IP address unless a VPN is on.", 12, Color.GRAY));
    setContentView(root);
    first.requestFocus();
    if (state == null) handle(getIntent());
  }

  @Override protected void onNewIntent(Intent i) { super.onNewIntent(i); handle(i); }

  @Override protected void onStart() { super.onStart(); Engine.shown(); refresh(); }

  @Override protected void onStop() { super.onStop(); closePhone(); Engine.hidden(); }

  @Override public void onBackPressed() {
    if (list.hasFocus()) { list.setSelection(0); first.requestFocus(); } else super.onBackPressed();
  }

  private void handle(Intent i) {
    Uri u = i == null ? null : i.getData();
    if (u == null || !Intent.ACTION_VIEW.equals(i.getAction())) return;
    closePhone();
    if ("magnet".equals(u.getScheme())) open(u.toString(), null); else readFile(u);
  }

  private void refresh() {
    items.clear();
    items.addAll(History.all(this));
    List<String> rows = new ArrayList<>();
    for (JSONObject o : items) {
      long pos = o.optLong("position"), dur = o.optLong("duration");
      String at = dur > 0 && pos > 0 ? "   (" + Math.min(100, pos * 100 / dur) + "% watched)" : "";
      rows.add(o.optString("title", "Untitled") + at);
    }
    list.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_list_item_1, rows));
    empty.setVisibility(items.isEmpty() ? View.VISIBLE : View.GONE);
  }

  private void askLink() {
    EditText e = new EditText(this);
    e.setHint("magnet:?…  or  https://…/file.torrent");
    e.setSingleLine(true);
    e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
    e.setImeOptions(EditorInfo.IME_ACTION_GO);
    AlertDialog d = new AlertDialog.Builder(this).setTitle("Torrent link").setView(e)
        .setPositiveButton("Play", (x, w) -> submit(e.getText().toString()))
        .setNegativeButton("Cancel", null).create();
    e.setOnEditorActionListener((v, a, ev) -> {
      if (a != EditorInfo.IME_ACTION_GO) return false;
      d.dismiss();
      submit(e.getText().toString());
      return true;
    });
    d.show();
  }

  private void submit(String link) {
    link = link.trim();
    if (link.matches("(?i)[0-9a-f]{40}")) link = "magnet:?xt=urn:btih:" + link;
    if (link.matches("(?i)(magnet:|https?://).+")) open(link, null);
    else toast("Enter a magnet link or a .torrent URL");
  }

  private void pickFile() {
    Intent i = new Intent(Intent.ACTION_GET_CONTENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE);
    try { startActivityForResult(i, 1); } catch (ActivityNotFoundException e) {
      new AlertDialog.Builder(this).setTitle("No file picker on this box")
          .setMessage("Open the .torrent from a file manager and choose Torrent TV, or use Add from phone.")
          .setPositiveButton("OK", null).show();
    }
  }

  @Override protected void onActivityResult(int request, int result, Intent data) {
    if (request == 1 && result == RESULT_OK && data != null && data.getData() != null) readFile(data.getData());
  }

  private void readFile(Uri u) {
    Engine.IO.execute(() -> {
      try {
        byte[] bytes = Engine.readAll(getContentResolver().openInputStream(u), 8 << 20);
        Engine.UI.post(() -> open(null, bytes));
      } catch (Exception e) {
        Engine.UI.post(() -> toast("Could not read that file: " + e.getMessage()));
      }
    });
  }

  private void showPhone() {
    closePhone();
    try {
      phone = new PhoneServer((link, bytes) -> Engine.UI.post(() -> {
        closePhone();
        if (bytes != null) open(null, bytes); else submit(link);
      }));
    } catch (IOException e) { toast("Could not start: " + e.getMessage()); return; }
    String url = phone.url();
    if (url == null) { closePhone(); toast("Connect the box to your home network first"); return; }
    LinearLayout box = new LinearLayout(this);
    box.setOrientation(LinearLayout.VERTICAL);
    box.setGravity(Gravity.CENTER_HORIZONTAL);
    box.setPadding(dp(24), dp(12), dp(24), dp(12));
    ImageView qr = new ImageView(this);
    qr.setImageBitmap(Qr.bitmap(url, dp(220)));
    box.addView(qr, new LinearLayout.LayoutParams(dp(220), dp(220)));
    box.addView(text("Scan with your phone on the same Wi-Fi, or visit\n" + url, 16, Color.WHITE));
    phoneDialog = new AlertDialog.Builder(this).setTitle("Add from phone").setView(box)
        .setNegativeButton("Close", null).create();
    phoneDialog.setOnDismissListener(d -> { if (phone != null) phone.close(); phone = null; });
    phoneDialog.show();
  }

  private void closePhone() {
    if (phoneDialog != null) phoneDialog.dismiss();
    if (phone != null) phone.close();
    phone = null;
    phoneDialog = null;
  }

  private void resume(String hash) { start(hash, null, null); }

  private void open(String link, byte[] torrent) { start(null, link, torrent); }

  /** Loads a torrent (saved, link or file), waits for its file list, then asks which video to play. */
  private void start(String saved, String link, byte[] torrent) {
    int mine = ++job;
    if (progress != null) progress.dismiss();
    progress = new AlertDialog.Builder(this).setTitle("Loading torrent")
        .setMessage("Looking for peers…").setNegativeButton("Cancel", (d, w) -> job++)
        .setOnCancelListener(d -> job++).create();
    progress.show();
    Engine.IO.execute(() -> {
      try {
        Engine.ensure(getApplicationContext());
        JSONObject s = saved != null ? History.load(this, saved) : torrent != null ? Engine.upload(torrent) : Engine.add(link);
        String hash = s.getString("hash");
        for (int i = 0; i < 90 && Engine.files(s).length() == 0; i++) {
          if (mine != job) { Engine.drop(hash); return; }
          Thread.sleep(1000);
          s = Engine.get(hash);
        }
        if (Engine.files(s).length() == 0) throw new IOException("No peers answered with the file list");
        JSONObject item = History.get(this, hash);
        item.put("hash", hash).put("updated", System.currentTimeMillis());
        String title = s.optString("title");
        if (title.isEmpty()) title = s.optString("name", hash);
        item.put("title", title);
        if (torrent != null) {
          try (OutputStream o = new FileOutputStream(History.torrentFile(this, hash))) { o.write(torrent); }
        } else if (link != null) item.put("link", link);
        History.put(this, hash, item);
        JSONArray files = Engine.files(s);
        Engine.UI.post(() -> {
          if (mine != job || isFinishing()) return;
          progress.dismiss();
          refresh();
          choose(hash, files, item.optInt("file", -1));
        });
      } catch (Exception e) {
        Engine.UI.post(() -> {
          if (mine != job || isFinishing()) return;
          progress.dismiss();
          new AlertDialog.Builder(this).setTitle("Could not load torrent").setMessage(String.valueOf(e.getMessage()))
              .setPositiveButton("OK", null).show();
        });
      }
    });
  }

  private void choose(String hash, JSONArray files, int last) {
    List<JSONObject> videos = new ArrayList<>();
    for (int i = 0; i < files.length(); i++) {
      JSONObject f = files.optJSONObject(i);
      if (f.optString("path").matches("(?i).*\\.(mp4|m4v|mkv|webm|avi|mov|ts|m2ts|mpg|mpeg|flv|3gp)$")) videos.add(f);
    }
    if (videos.isEmpty()) { Engine.drop(hash); toast("No playable video in this torrent"); return; }
    videos.sort((a, b) -> a.optString("path").compareToIgnoreCase(b.optString("path")));
    if (videos.size() == 1) { play(hash, videos.get(0).optInt("id")); return; }
    String[] names = new String[videos.size()];
    int checked = 0;
    for (int i = 0; i < names.length; i++) {
      JSONObject f = videos.get(i);
      String p = f.optString("path");
      names[i] = p.substring(p.lastIndexOf('/') + 1) + "   (" + f.optLong("length") / (1 << 20) + " MB)";
      if (f.optInt("id") == last) { checked = i; names[i] = "▶ " + names[i]; }
    }
    AlertDialog d = new AlertDialog.Builder(this).setTitle("Choose a video")
        .setItems(names, (x, i) -> play(hash, videos.get(i).optInt("id"))).create();
    d.show();
    d.getListView().setSelection(checked);
  }

  private void play(String hash, int id) {
    startActivity(new Intent(this, PlayerActivity.class).putExtra("hash", hash).putExtra("file", id));
  }

  private void confirmRemove(JSONObject o) {
    new AlertDialog.Builder(this).setTitle("Remove from history?").setMessage(o.optString("title"))
        .setPositiveButton("Remove", (d, w) -> { History.remove(this, o.optString("hash")); refresh(); first.requestFocus(); })
        .setNegativeButton("Cancel", null).show();
  }

  private void confirmClear() {
    new AlertDialog.Builder(this).setTitle("Clear all history?")
        .setPositiveButton("Clear", (d, w) -> {
          for (JSONObject o : History.all(this)) History.remove(this, o.optString("hash"));
          refresh();
        }).setNegativeButton("Cancel", null).show();
  }

  private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }

  private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

  private TextView text(String s, int size, int color) {
    TextView t = new TextView(this);
    t.setText(s);
    t.setTextSize(size);
    t.setTextColor(color);
    return t;
  }

  private Button button(ViewGroup parent, String label, View.OnClickListener click) {
    Button b = new Button(this);
    b.setText(label);
    b.setAllCaps(false);
    b.setOnClickListener(click);
    parent.addView(b);
    return b;
  }
}
