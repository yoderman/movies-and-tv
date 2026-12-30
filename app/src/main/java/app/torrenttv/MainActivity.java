package app.torrenttv;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.text.TextUtils;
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
import java.util.HashSet;
import java.util.Set;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

public class MainActivity extends Activity {
  private static final String SAMPLE = "magnet:?xt=urn:btih:08ada5a7a6183aae1e09d831df6748d566095a10&dn=Sintel"
      + "&tr=udp%3A%2F%2Ftracker.opentrackr.org%3A1337%2Fannounce&tr=udp%3A%2F%2Fopen.demonii.com%3A1337%2Fannounce"
      + "&ws=https%3A%2F%2Fwebtorrent.io%2Ftorrents%2F&xs=https%3A%2F%2Fwebtorrent.io%2Ftorrents%2Fsintel.torrent";

  private ScrollView scroll;
  private LinearLayout rows;
  private Button first;
  private final Set<String> looking = new HashSet<>();
  private boolean badKeyShown;
  private PhoneServer phone;
  private AlertDialog phoneDialog, progress;
  private int job;

  @Override public void onCreate(Bundle state) {
    super.onCreate(state);
    LinearLayout root = new LinearLayout(this);
    root.setOrientation(LinearLayout.VERTICAL);
    root.setBackgroundColor(Color.rgb(16, 18, 26));
    root.setPadding(dp(36), dp(20), dp(36), dp(12));
    LinearLayout bar = new LinearLayout(this);
    bar.setGravity(Gravity.CENTER_VERTICAL);
    TextView name = text("Torrent TV", 20, Color.WHITE);
    name.setPadding(0, 0, dp(16), 0);
    bar.addView(name);
    first = button(bar, "Add from phone", v -> showPhone(false));
    button(bar, "Add link", v -> askLink());
    button(bar, "Open file", v -> pickFile());
    button(bar, "Test video", v -> open(SAMPLE, null));
    button(bar, "Artwork key", v -> keyMenu());
    button(bar, "Clear", v -> confirmClear());
    root.addView(bar);
    scroll = new ScrollView(this);
    scroll.setVerticalScrollBarEnabled(false);
    rows = new LinearLayout(this);
    rows.setOrientation(LinearLayout.VERTICAL);
    scroll.addView(rows);
    root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
    root.addView(text("Hold OK on a poster to fix its match or remove it.  •  This product uses the TMDB API "
        + "but is not endorsed or certified by TMDB.", 11, Color.GRAY));
    setContentView(root);
    first.requestFocus();
    if (state == null) handle(getIntent());
  }

  @Override protected void onNewIntent(Intent i) { super.onNewIntent(i); handle(i); }

  @Override protected void onStart() { super.onStart(); Engine.shown(); refresh(); }

  @Override protected void onStop() { super.onStop(); closePhone(); Engine.hidden(); }

  @Override public void onBackPressed() {
    if (rows.hasFocus()) { scroll.scrollTo(0, 0); first.requestFocus(); } else super.onBackPressed();
  }

  private void handle(Intent i) {
    Uri u = i == null ? null : i.getData();
    if (u == null || !Intent.ACTION_VIEW.equals(i.getAction())) return;
    closePhone();
    if ("magnet".equals(u.getScheme())) open(u.toString(), null); else readFile(u);
  }

  // ---- Poster rows

  private void refresh() {
    View focused = rows.findFocus();
    Object keep = focused == null ? null : focused.getTag();
    rows.removeAllViews();
    List<JSONObject> all = History.all(this), going = new ArrayList<>();
    for (JSONObject o : all) if (o.optLong("position") > 0) going.add(o);
    addRow("Continue watching", going, true, keep);
    addRow("Your library", all, false, keep);
    if (all.isEmpty()) {
      TextView none = text("Nothing here yet. Add a magnet link or a .torrent file.", 16, Color.LTGRAY);
      none.setPadding(0, dp(24), 0, 0);
      rows.addView(none);
    }
    if (keep != null && rows.findFocus() == null) first.requestFocus();
    lookUp(all);
  }

  private void addRow(String label, List<JSONObject> items, boolean wide, Object keep) {
    if (items.isEmpty()) return;
    TextView t = text(label, 15, Color.WHITE);
    t.setPadding(dp(6), dp(12), 0, dp(2));
    rows.addView(t);
    HorizontalScrollView across = new HorizontalScrollView(this);
    across.setHorizontalScrollBarEnabled(false);
    LinearLayout line = new LinearLayout(this);
    line.setPadding(dp(3), dp(3), dp(3), dp(3));
    across.addView(line);
    rows.addView(across);
    for (JSONObject o : items) {
      View card = card(o, wide);
      card.setTag((wide ? "w" : "p") + o.optString("hash"));
      LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(wide ? 190 : 104), dp(wide ? 108 : 156));
      lp.setMargins(dp(3), dp(3), dp(9), dp(3));
      line.addView(card, lp);
      if (card.getTag().equals(keep)) card.requestFocus();
    }
  }

  private View card(JSONObject o, boolean wide) {
    JSONObject meta = o.optJSONObject("meta");
    FrameLayout card = new FrameLayout(this);
    card.setFocusable(true);
    card.setClickable(true);
    card.setBackgroundColor(Color.rgb(40, 46, 70));
    card.setPadding(dp(2), dp(2), dp(2), dp(2));
    String title = meta == null ? o.optString("title", "Untitled") : meta.optString("title");
    String art = meta == null ? "" : meta.optString(wide ? "backdrop" : "poster");
    TextView words = text(title, 13, Color.WHITE);
    words.setGravity(Gravity.BOTTOM);
    words.setMaxLines(4);
    words.setEllipsize(TextUtils.TruncateAt.END);
    words.setPadding(dp(7), dp(7), dp(7), dp(10));
    ImageView image = new ImageView(this);
    image.setScaleType(ImageView.ScaleType.CENTER_CROP);
    if (art.isEmpty()) card.addView(words);
    card.addView(image, new FrameLayout.LayoutParams(-1, -1));
    if (!art.isEmpty()) {
      Tmdb.show(image, art, wide ? "w780" : "w342");
      // Backdrops carry no name, so the wide cards say which title they are.
      if (wide) {
        words.setShadowLayer(6, 0, 1, Color.BLACK);
        words.setMaxLines(1);
        card.addView(words);
      }
    }
    card.setContentDescription(title);
    long pos = o.optLong("position"), dur = o.optLong("duration");
    if (pos > 0 && dur > 0) {
      View done = new View(this);
      done.setBackgroundColor(Color.rgb(46, 160, 110));
      int across = dp(wide ? 186 : 100);
      card.addView(done, new FrameLayout.LayoutParams((int) Math.min(across, across * pos / dur), dp(4), Gravity.BOTTOM));
    }
    GradientDrawable ring = new GradientDrawable();
    ring.setStroke(dp(3), Color.WHITE);
    StateListDrawable states = new StateListDrawable();
    states.addState(new int[] {android.R.attr.state_focused}, ring);
    card.setForeground(states);
    card.setOnClickListener(v -> resume(o.optString("hash")));
    card.setOnLongClickListener(v -> { itemMenu(o); return true; });
    return card;
  }

  // ---- Artwork from TMDB

  private void lookUp(List<JSONObject> all) {
    String key = Tmdb.key(this);
    if (key.isEmpty()) return;
    for (JSONObject o : all) {
      String hash = o.optString("hash");
      if (o.has("meta") || o.optBoolean("noMatch") || !looking.add(hash)) continue;
      String release = o.optString("release", o.optString("title"));
      Engine.IO.execute(() -> {
        try {
          JSONObject found = Tmdb.match(key, release);
          Engine.UI.post(() -> { looking.remove(hash); setMatch(hash, found); });
        } catch (Tmdb.BadKey e) {
          Engine.UI.post(() -> {
            looking.remove(hash);
            if (!badKeyShown) toast(e.getMessage());
            badKeyShown = true;
          });
        } catch (Exception e) {
          Engine.UI.post(() -> looking.remove(hash)); // Offline: try again next time.
        }
      });
    }
  }

  private void setMatch(String hash, JSONObject meta) {
    JSONObject item = History.get(this, hash);
    if (!item.has("hash") || isDestroyed()) return;
    try {
      if (meta == null) item.put("noMatch", true); else { item.put("meta", meta); item.remove("noMatch"); }
    } catch (Exception e) { return; }
    History.put(this, hash, item);
    refresh();
  }

  private void itemMenu(JSONObject o) {
    JSONObject meta = o.optJSONObject("meta");
    String title = meta == null ? o.optString("title") : meta.optString("title") + "  " + meta.optString("year");
    new AlertDialog.Builder(this).setTitle(title)
        .setItems(new String[] {"Fix match", "Remove from history"}, (d, i) -> {
          if (i == 0) fixMatch(o); else confirmRemove(o);
        }).show();
  }

  private void fixMatch(JSONObject o) {
    if (Tmdb.key(this).isEmpty()) { toast("Add your artwork key first"); return; }
    EditText e = new EditText(this);
    e.setSingleLine(true);
    e.setText(Names.parse(o.optString("release", o.optString("title"))).title);
    new AlertDialog.Builder(this).setTitle("Search TMDB for").setView(e)
        .setPositiveButton("Movies", (d, w) -> searchFor(o, "movie", e.getText().toString()))
        .setNeutralButton("TV shows", (d, w) -> searchFor(o, "tv", e.getText().toString()))
        .setNegativeButton("Cancel", null).show();
  }

  private void searchFor(JSONObject o, String kind, String words) {
    String key = Tmdb.key(this);
    Engine.IO.execute(() -> {
      try {
        JSONArray found = Tmdb.search(key, kind, words.trim(), 0);
        Engine.UI.post(() -> {
          if (isFinishing()) return;
          if (found.length() == 0) { toast("Nothing found"); return; }
          String[] names = new String[found.length()];
          for (int i = 0; i < names.length; i++)
            names[i] = found.optJSONObject(i).optString("title") + "  " + found.optJSONObject(i).optString("year");
          new AlertDialog.Builder(this).setTitle("Which one?")
              .setItems(names, (d, i) -> setMatch(o.optString("hash"), found.optJSONObject(i))).show();
        });
      } catch (Exception ex) {
        Engine.UI.post(() -> toast(String.valueOf(ex.getMessage())));
      }
    });
  }

  private void keyMenu() {
    String status = Tmdb.key(this).isEmpty() ? "No key yet" : "A key is saved";
    new AlertDialog.Builder(this).setTitle("TMDB artwork key: " + status)
        .setItems(new String[] {"Send from phone", "Type it here", "Remove key"}, (d, i) -> {
          if (i == 0) showPhone(true);
          else if (i == 1) {
            EditText e = new EditText(this);
            e.setSingleLine(true);
            e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
            new AlertDialog.Builder(this).setTitle("TMDB API key").setView(e)
                .setPositiveButton("Save", (x, w) -> useKey(e.getText().toString()))
                .setNegativeButton("Cancel", null).show();
          } else { Tmdb.saveKey(this, ""); toast("Key removed"); }
        }).show();
  }

  private void useKey(String typed) {
    String key = typed.trim();
    if (key.isEmpty()) return;
    Engine.IO.execute(() -> {
      try {
        Tmdb.check(key);
        Engine.UI.post(() -> {
          Tmdb.saveKey(this, key);
          badKeyShown = false;
          // Give titles that found nothing before another chance.
          for (JSONObject o : History.all(this)) {
            o.remove("noMatch");
            History.put(this, o.optString("hash"), o);
          }
          toast("Key saved. Fetching artwork…");
          refresh();
        });
      } catch (Exception e) {
        Engine.UI.post(() -> toast(String.valueOf(e.getMessage())));
      }
    });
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

  private void showPhone(boolean forKey) {
    closePhone();
    try {
      phone = new PhoneServer((link, bytes) -> Engine.UI.post(() -> {
        closePhone();
        if (forKey) useKey(link); else if (bytes != null) open(null, bytes); else submit(link);
      }), forKey);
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
    phoneDialog = new AlertDialog.Builder(this).setTitle(forKey ? "Send your artwork key" : "Add from phone").setView(box)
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
        JSONObject biggest = null;
        for (int i = 0; i < Engine.files(s).length(); i++) {
          JSONObject f = Engine.files(s).getJSONObject(i);
          if (biggest == null || f.optLong("length") > biggest.optLong("length")) biggest = f;
        }
        String file = biggest.optString("path");
        file = file.substring(file.lastIndexOf('/') + 1);
        // A season pack's title names the show better than one of its episodes.
        item.put("release", Names.parse(title).tv || Names.parse(title).year > 0 ? title : file);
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
        .setPositiveButton("Remove", (d, w) -> { History.remove(this, o.optString("hash")); first.requestFocus(); refresh(); })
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
