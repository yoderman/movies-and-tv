package app.torrenttv;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputType;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.*;
import java.io.*;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONObject;

public class MainActivity extends Activity {
  private static final int HOME = 0, SETTINGS = 1, SHOW = 2, PHONE = 3, DETAILS = 4, BROWSE = 5;

  private int screen = HOME, season = -2, job, returnTo = HOME, detailsFrom = HOME;
  private Free.Film film; // The free film on the details page, or null for one of your own.
  private String showKey;
  private FrameLayout root;
  private LinearLayout page;
  private Loading loading;
  private TextView vpn;
  private ScrollView scroll;
  private View firstFocus;
  private Object beforeLoading;
  private PhoneServer phone;
  private final Set<String> looking = new HashSet<>();
  private boolean badKeyShown;
  // Set while adding a link from a show's page, so the new torrent joins that show.
  private JSONObject pendingMeta;
  private int[] pendingEpisode;

  private final ConnectivityManager.NetworkCallback network = new ConnectivityManager.NetworkCallback() {
    @Override public void onCapabilitiesChanged(Network n, NetworkCapabilities c) { Engine.UI.post(MainActivity.this::showVpn); }
    @Override public void onLost(Network n) { Engine.UI.post(MainActivity.this::showVpn); }
  };

  @Override public void onCreate(Bundle state) {
    super.onCreate(state);
    root = new FrameLayout(this);
    root.setBackground(Ui.page());
    page = new LinearLayout(this);
    page.setOrientation(LinearLayout.VERTICAL);
    root.addView(page);
    loading = new Loading(this);
    loading.setBackground(Ui.page());
    loading.setVisibility(View.GONE);
    loading.setClickable(true);
    loading.setFocusable(true);
    root.addView(loading);
    setContentView(root);
    render();
    ForSitch.save(this);
    if (state == null) handle(getIntent());
  }

  @Override protected void onNewIntent(Intent i) { super.onNewIntent(i); handle(i); }

  @Override protected void onStart() {
    super.onStart();
    Engine.shown();
    getSystemService(ConnectivityManager.class).registerDefaultNetworkCallback(network);
    render();
  }

  @Override protected void onStop() {
    super.onStop();
    getSystemService(ConnectivityManager.class).unregisterNetworkCallback(network);
    if (screen == PHONE) go(returnTo);
    Engine.hidden();
  }

  @Override public void onBackPressed() {
    if (loading.getVisibility() == View.VISIBLE) { cancelLoading(); return; }
    if (screen == PHONE) go(returnTo);
    else if (screen == DETAILS && detailsFrom == BROWSE) {
      go(BROWSE);
      View card = browseFocus == null ? null : page.findViewWithTag(browseFocus);
      if (card != null) card.post(card::requestFocus);
    }
    else if (screen != HOME) go(HOME);
    else if (scroll != null && scroll.getScrollY() > 0) { scroll.scrollTo(0, 0); firstFocus.requestFocus(); }
    else super.onBackPressed();
  }

  private void handle(Intent i) {
    Uri u = i == null ? null : i.getData();
    if (u == null || !Intent.ACTION_VIEW.equals(i.getAction())) return;
    pendingMeta = null;
    pendingEpisode = null;
    go(HOME);
    if ("magnet".equals(u.getScheme())) open(u.toString(), null); else readFile(u);
  }

  // ---- Screens

  private void go(int next) {
    if (screen == PHONE && phone != null) { phone.close(); phone = null; }
    screen = next;
    page.removeAllViews();
    render();
  }

  /** Rebuilds the current screen, keeping the focus where it was. */
  private void render() {
    if (screen == PHONE && page.getChildCount() > 0) return;
    View focused = page.findFocus();
    Object keep = focused == null ? null : focused.getTag();
    int scrolled = scroll == null ? 0 : scroll.getScrollY();
    page.removeAllViews();
    scroll = null;
    firstFocus = null;
    if (screen == SETTINGS) settings();
    else if (screen == SHOW) show();
    else if (screen == PHONE) phoneScreen();
    else if (screen == DETAILS) details();
    else if (screen == BROWSE) browse();
    else home();
    View back = keep == null ? null : page.findViewWithTag(keep);
    if (back != null) {
      if (scroll != null) { ScrollView s = scroll; s.post(() -> s.scrollTo(0, scrolled)); }
      back.requestFocus();
    } else if (firstFocus != null) firstFocus.requestFocus();
  }

  private View line(int width, int height) {
    View v = new View(this);
    v.setBackgroundColor(Ui.LINE);
    v.setLayoutParams(new LinearLayout.LayoutParams(width, height));
    return v;
  }

  private int dp(float v) { return Ui.dp(this, v); }

  private ImageView icon(LinearLayout bar, int res, String name, View.OnClickListener click) {
    ImageView i = new ImageView(this);
    i.setImageResource(res);
    i.setScaleType(ImageView.ScaleType.CENTER);
    i.setBackground(Ui.focusable(this, 0, 0));
    i.setContentDescription(name);
    i.setTag(name);
    i.setFocusable(true);
    i.setOnClickListener(click);
    bar.addView(i, new LinearLayout.LayoutParams(dp(54), -1));
    return i;
  }

  private TextClock clock(String format, float size, int color) {
    TextClock t = new TextClock(this);
    t.setFormat12Hour(format);
    t.setFormat24Hour(format);
    t.setTextSize(size);
    t.setTextColor(color);
    t.setGravity(Gravity.CENTER);
    t.setIncludeFontPadding(false);
    return t;
  }

  /** The launcher's top bar. On other screens a back button and name replace Add. */
  private void topBar(String name) {
    LinearLayout bar = new LinearLayout(this);
    bar.setBackground(new android.graphics.drawable.GradientDrawable(
        android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM, new int[] {0xff524474, 0xff453862}));
    bar.setGravity(Gravity.CENTER_VERTICAL);
    LinearLayout date = new LinearLayout(this);
    date.setOrientation(LinearLayout.VERTICAL);
    date.setGravity(Gravity.CENTER);
    android.graphics.drawable.GradientDrawable frame = Ui.box(this, 0, 5);
    frame.setStroke(dp(1), 0x40ffffff);
    date.setBackground(frame);
    date.addView(clock("EEE", 10, Ui.ACCENT));
    date.addView(clock("d", 17, Ui.INK));
    LinearLayout.LayoutParams d = new LinearLayout.LayoutParams(dp(38), dp(38));
    d.setMargins(dp(14), 0, dp(11), 0);
    bar.addView(date, d);
    TextClock time = clock("h:mm", 30, Ui.INK);
    time.setTypeface(android.graphics.Typeface.create("sans-serif-condensed", android.graphics.Typeface.BOLD));
    bar.addView(time);
    TextClock half = clock("a", 13, Ui.DIM);
    half.setPadding(dp(4), dp(8), dp(14), 0);
    bar.addView(half);
    bar.addView(line(dp(1), -1));
    if (name == null) {
      LinearLayout add = new LinearLayout(this);
      add.setGravity(Gravity.CENTER);
      add.setBackground(Ui.focusable(this, 0, 0));
      add.setFocusable(true);
      add.setTag("add");
      ImageView plus = new ImageView(this);
      plus.setImageResource(R.drawable.ic_plus);
      add.addView(plus);
      TextView word = Ui.text(this, "Add", 14, Ui.INK, true);
      word.setPadding(dp(6), 0, 0, 0);
      add.addView(word);
      add.setOnClickListener(v -> addMenu());
      bar.addView(add, new LinearLayout.LayoutParams(dp(96), -1));
      bar.addView(line(dp(1), -1));
      firstFocus = add;
    } else {
      firstFocus = icon(bar, R.drawable.ic_back, "Back", v -> onBackPressed());
      bar.addView(line(dp(1), -1));
      TextView t = Ui.text(this, name, 17, Ui.INK, true);
      t.setPadding(dp(16), 0, 0, 0);
      t.setSingleLine(true);
      t.setEllipsize(TextUtils.TruncateAt.END);
      bar.addView(t);
    }
    bar.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
    bar.addView(line(dp(1), -1));
    FrameLayout badge = new FrameLayout(this);
    badge.setBackground(Ui.focusable(this, 0, 0));
    badge.setFocusable(true);
    badge.setTag("vpn");
    badge.setContentDescription("VPN");
    badge.setOnClickListener(v -> Ui.openVpn(this));
    vpn = Ui.text(this, "VPN", 11, Ui.DARK, true);
    vpn.setPadding(dp(7), dp(3), dp(7), dp(3));
    badge.addView(vpn, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
    bar.addView(badge, new LinearLayout.LayoutParams(dp(54), -1));
    showVpn();
    bar.addView(line(dp(1), -1));
    icon(bar, R.drawable.ic_wifi, "Wi-Fi", v -> {
      try { startActivity(new Intent(android.provider.Settings.ACTION_WIFI_SETTINGS)); } catch (ActivityNotFoundException ignored) { }
    });
    bar.addView(line(dp(1), -1));
    icon(bar, R.drawable.ic_settings, "Settings", v -> { if (screen != SETTINGS) go(SETTINGS); });
    page.addView(bar, new LinearLayout.LayoutParams(-1, dp(54)));
    page.addView(line(-1, dp(1)));
  }

  private void showVpn() {
    if (vpn == null) return;
    boolean on = Ui.vpnOn(this);
    android.graphics.drawable.GradientDrawable b = Ui.box(this, on ? Ui.ACCENT : 0, 5);
    if (!on) b.setStroke(dp(1), Ui.DIM);
    vpn.setBackground(b);
    vpn.setTextColor(on ? Ui.DARK : Ui.DIM);
    vpn.setText(on ? "VPN" : "VPN off");
  }

  // ---- Home

  private void home() {
    topBar(null);
    scroll = new ScrollView(this);
    scroll.setVerticalScrollBarEnabled(false);
    LinearLayout rows = new LinearLayout(this);
    rows.setOrientation(LinearLayout.VERTICAL);
    scroll.addView(rows);
    page.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));

    List<Library.Title> titles = Library.group(History.all(this));
    List<Library.Title> going = new ArrayList<>(), shows = new ArrayList<>(), movies = new ArrayList<>();
    for (Library.Title t : titles) {
      if (t.tv) shows.add(t); else if (!t.onlyFree()) movies.add(t);
      if (Library.next(t) != null) going.add(t);
    }
    going.sort((a, b) -> Long.compare(Library.lastPlayed(b), Library.lastPlayed(a)));
    addRow(rows, "Continue watching", going, true);
    addRow(rows, "TV shows", shows, false);
    addRow(rows, "Movies", movies, false);
    classicsRow(rows);
    if (shows.isEmpty() && movies.isEmpty()) {
      TextView none = Ui.text(this, "Your own movies and shows appear here. Choose Add to send a link or a .torrent file.", 16, Ui.DIM, false);
      none.setPadding(dp(14), dp(28), 0, 0);
      rows.addView(none);
    }
    lookUp();
  }

  private void addRow(LinearLayout rows, String label, List<Library.Title> titles, boolean wide) {
    if (titles.isEmpty()) return;
    TextView head = Ui.text(this, label, 12, Ui.ACCENT, true);
    head.setPadding(dp(12), dp(6), 0, 0);
    rows.addView(head);
    HorizontalScrollView across = new HorizontalScrollView(this);
    across.setHorizontalScrollBarEnabled(false);
    LinearLayout row = new LinearLayout(this);
    row.setPadding(dp(9), dp(3), dp(9), dp(6));
    across.addView(row);
    rows.addView(across);
    rows.addView(line(-1, dp(1)));
    for (Library.Title t : titles) {
      View card = wide ? wideCard(t) : poster(t);
      card.setTag((wide ? "w:" : "p:") + t.key);
      card.setOnLongClickListener(v -> { titleMenu(t); return true; });
      LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(wide ? 196 : 92), dp(wide ? 128 : 128));
      lp.setMargins(dp(3), 0, dp(8), 0);
      row.addView(card, lp);
    }
  }

  private FrameLayout picture(String name, String art, boolean wide, int percent) {
    FrameLayout f = new FrameLayout(this);
    f.setBackground(Ui.box(this, 0xff4a3b6b, 6));
    f.setClipToOutline(true);
    TextView words = Ui.text(this, name, 13, Ui.INK, true);
    words.setGravity(Gravity.CENTER);
    words.setPadding(dp(6), dp(6), dp(6), dp(6));
    words.setMaxLines(4);
    words.setEllipsize(TextUtils.TruncateAt.END);
    f.addView(words, new FrameLayout.LayoutParams(-1, -1));
    ImageView image = new ImageView(this);
    image.setScaleType(ImageView.ScaleType.CENTER_CROP);
    f.addView(image, new FrameLayout.LayoutParams(-1, -1));
    Tmdb.show(image, art, wide ? "w780" : "w342");
    if (percent > 0) f.addView(bar(percent), at(-1, 3, Gravity.BOTTOM, 7));
    return f;
  }

  private FrameLayout.LayoutParams at(int width, int height, int gravity, int margin) {
    FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(width < 0 ? width : dp(width), dp(height), gravity);
    lp.setMargins(dp(margin), dp(margin), dp(margin), dp(margin));
    return lp;
  }

  private View bar(int percent) {
    LinearLayout track = new LinearLayout(this);
    track.setBackgroundColor(0x99000000);
    View done = new View(this);
    done.setBackgroundColor(Ui.ACCENT);
    track.addView(done, new LinearLayout.LayoutParams(0, -1, percent));
    track.addView(new View(this), new LinearLayout.LayoutParams(0, -1, 100 - percent));
    return track;
  }

  private View wideCard(Library.Title t) {
    Library.Episode e = Library.next(t);
    LinearLayout card = new LinearLayout(this);
    card.setOrientation(LinearLayout.VERTICAL);
    card.setBackground(Ui.box(this, 0x38000000, 7));
    card.setForeground(Ui.ring(this));
    card.setFocusable(true);
    String art = t.art(true);
    card.addView(picture(art.isEmpty() ? t.name() : "", art, true, e.percent()), new LinearLayout.LayoutParams(-1, dp(100)));
    String caption = t.name();
    if (t.tv && !e.code().isEmpty()) {
      String episode = episodeName(t, e);
      caption = e.code() + " · " + (episode.isEmpty() ? t.name() : episode);
    }
    TextView c = Ui.text(this, caption, 12, Ui.INK, true);
    c.setSingleLine(true);
    c.setEllipsize(TextUtils.TruncateAt.END);
    c.setPadding(dp(9), dp(5), dp(9), 0);
    card.addView(c);
    card.setContentDescription(t.name() + " " + caption);
    card.setOnClickListener(v -> play(t, e));
    return card;
  }

  private View poster(Library.Title t) {
    Library.Episode next = t.tv ? null : Library.next(t);
    FrameLayout card = picture(t.name(), t.art(false), false, next == null ? 0 : next.percent());
    card.setForeground(Ui.ring(this));
    card.setFocusable(true);
    card.setContentDescription(t.name());
    if (t.tv) {
      int n = Library.episodes(t).size();
      TextView badge = Ui.text(this, n + (n == 1 ? " ep" : " eps"), 10, Ui.DARK, true);
      badge.setBackground(Ui.box(this, Ui.ACCENT, 4));
      badge.setPadding(dp(5), dp(1), dp(5), dp(1));
      FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.END);
      lp.setMargins(0, dp(5), dp(5), 0);
      card.addView(badge, lp);
    }
    card.setOnClickListener(v -> {
      if (t.tv) { showKey = t.key; season = -2; go(SHOW); return; }
      showKey = t.key;
      film = null;
      detailsFrom = HOME;
      go(DETAILS);
    });
    return card;
  }

  private void classicsRow(LinearLayout rows) {
    TextView head = Ui.text(this, "Classics  ·  today's picks", 12, Ui.ACCENT, true);
    head.setPadding(dp(12), dp(6), 0, 0);
    rows.addView(head);
    HorizontalScrollView across = new HorizontalScrollView(this);
    across.setHorizontalScrollBarEnabled(false);
    LinearLayout row = new LinearLayout(this);
    row.setPadding(dp(9), dp(3), dp(9), dp(6));
    across.addView(row);
    rows.addView(across);
    rows.addView(line(-1, dp(1)));

    TextView all = Ui.text(this, "Browse\nall", 15, Ui.INK, true);
    all.setGravity(Gravity.CENTER);
    all.setBackground(Ui.box(this, 0x1affffff, 6));
    all.setForeground(Ui.ring(this));
    all.setFocusable(true);
    all.setTag("browse");
    all.setOnClickListener(v -> openBrowse());
    LinearLayout.LayoutParams first = new LinearLayout.LayoutParams(dp(92), dp(128));
    first.setMargins(dp(3), 0, dp(8), 0);
    row.addView(all, first);

    List<Free.Film> picks = Free.today(this);
    for (Free.Film f : picks) {
      FrameLayout card = picture(f.title, freeArt(f, false), false, 0);
      card.setForeground(Ui.ring(this));
      card.setFocusable(true);
      card.setContentDescription(f.title);
      card.setTag("f:" + f.id);
      card.setOnClickListener(v -> openFilm(f, HOME));
      LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(92), dp(128));
      lp.setMargins(dp(3), 0, dp(8), 0);
      row.addView(card, lp);
    }
    if (picks.isEmpty()) {
      TextView wait = Ui.text(this, "Fetching today's films…", 13, Ui.DIM, false);
      wait.setGravity(Gravity.CENTER_VERTICAL);
      wait.setPadding(dp(10), 0, 0, 0);
      row.addView(wait, new LinearLayout.LayoutParams(-2, dp(128)));
    }
  }

  private String freeArt(Free.Film f, boolean wide) {
    JSONObject m = Free.meta(this, f);
    String a = m == null ? "" : m.optString(wide ? "backdrop" : "poster");
    return a.isEmpty() ? Free.thumbnail(f.id) : a;
  }

  private void openFilm(Free.Film f, int from) {
    if (from == BROWSE) browseFocus = "b:" + f.id;
    film = f;
    detailsFrom = from;
    go(DETAILS);
  }

  // ---- Every classic, searchable

  private static final int ACROSS = 9, PER_PAGE = 45;
  private final List<Free.Film> results = new ArrayList<>();
  private final Set<String> seen = new HashSet<>();
  private String genre = "All", words = "", browseError = "", browseFocus;
  private int nextPage = 1, search;
  private boolean fetching, more;
  private LinearLayout grid;
  private TextView note;

  private void openBrowse() {
    browseFocus = null;
    go(BROWSE);
    if (results.isEmpty()) newSearch();
  }

  private void newSearch() {
    search++;
    results.clear();
    seen.clear();
    nextPage = 1;
    more = true;
    fetching = false;
    browseError = "";
    browseFocus = null;
    render();
    nextResults();
  }

  private void nextResults() {
    if (fetching || !more) return;
    fetching = true;
    showNote();
    int mine = search, page = nextPage;
    String g = genre, w = words;
    Engine.IO.execute(() -> {
      try {
        List<Free.Film> found = Free.search(g, w, page, PER_PAGE);
        Engine.UI.post(() -> {
          if (mine != search) return;
          fetching = false;
          nextPage++;
          int before = results.size();
          Free.addNew(results, found, seen);
          more = !found.isEmpty();
          if (screen == BROWSE) {
            addCards(before);
            showNote();
            // A page can be nothing but copies of films already listed.
            if (results.size() == before) nextResults();
          }
        });
      } catch (Exception e) {
        Engine.UI.post(() -> {
          if (mine != search) return;
          fetching = false;
          more = false;
          browseError = "Could not reach the Internet Archive. Choose a genre or Search to try again.";
          if (screen == BROWSE) showNote();
        });
      }
    });
  }

  private void showNote() {
    if (note == null) return;
    note.setText(!browseError.isEmpty() ? browseError : fetching ? "Loading…" : results.isEmpty() ? "Nothing found" : "");
    note.setVisibility(note.getText().length() == 0 ? View.GONE : View.VISIBLE);
  }

  private TextView chip(LinearLayout strip, String label, boolean selected, View.OnClickListener click) {
    TextView c = Ui.text(this, label, 14, selected ? Ui.ACCENT : Ui.DIM, true);
    c.setPadding(dp(12), dp(6), dp(12), dp(6));
    c.setBackground(Ui.focusable(this, 0, 6));
    c.setFocusable(true);
    c.setOnClickListener(click);
    strip.addView(c);
    return c;
  }

  private void browse() {
    topBar("Classics up to " + Free.cutoff());
    HorizontalScrollView across = new HorizontalScrollView(this);
    LinearLayout strip = new LinearLayout(this);
    strip.setPadding(dp(10), dp(6), dp(10), dp(6));
    across.addView(strip);
    page.addView(across);
    TextView find = chip(strip, words.isEmpty() ? "Search" : "Search: " + words, !words.isEmpty(), v -> askSearch());
    find.setTag("search");
    firstFocus = find;
    for (String g : Free.GENRES)
      chip(strip, g, g.equals(genre), v -> { genre = g; newSearch(); }).setTag("g:" + g);
    page.addView(line(-1, dp(1)));
    scroll = new ScrollView(this);
    LinearLayout body = new LinearLayout(this);
    body.setOrientation(LinearLayout.VERTICAL);
    body.setPadding(dp(9), dp(6), dp(9), dp(12));
    scroll.addView(body);
    page.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
    grid = new LinearLayout(this);
    grid.setOrientation(LinearLayout.VERTICAL);
    body.addView(grid);
    note = Ui.text(this, "", 14, Ui.DIM, false);
    note.setPadding(dp(6), dp(14), 0, 0);
    body.addView(note);
    addCards(0);
    showNote();
  }

  private void addCards(int from) {
    for (int i = from; i < results.size(); i++) {
      Free.Film f = results.get(i);
      if (i % ACROSS == 0) grid.addView(new LinearLayout(this));
      LinearLayout card = new LinearLayout(this);
      card.setOrientation(LinearLayout.VERTICAL);
      card.setForeground(Ui.ring(this));
      card.setFocusable(true);
      card.setTag("b:" + f.id);
      card.setContentDescription(f.title + " " + f.year);
      card.addView(picture(f.title, freeArt(f, false), false, 0), new LinearLayout.LayoutParams(-1, dp(120)));
      TextView name = Ui.text(this, f.title, 11, Ui.INK, false);
      name.setSingleLine(true);
      name.setEllipsize(TextUtils.TruncateAt.END);
      card.addView(name);
      card.addView(Ui.text(this, String.valueOf(f.year), 10, Ui.DIM, false));
      int index = i;
      card.setOnClickListener(v -> openFilm(f, BROWSE));
      card.setOnFocusChangeListener((v, has) -> { if (has && index >= results.size() - ACROSS * 2) nextResults(); });
      LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(92), -2);
      lp.setMargins(dp(3), 0, dp(8), dp(10));
      ((LinearLayout) grid.getChildAt(i / ACROSS)).addView(card, lp);
    }
  }

  private void askSearch() {
    EditText e = new EditText(this);
    e.setHint("Title");
    e.setText(words);
    e.setSingleLine(true);
    e.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
    AlertDialog d = new AlertDialog.Builder(this).setTitle("Search classics").setView(e)
        .setPositiveButton("Search", (x, w) -> { words = e.getText().toString().trim(); genre = "All"; newSearch(); })
        .setNeutralButton("Clear", (x, w) -> { words = ""; newSearch(); })
        .setNegativeButton("Cancel", null).create();
    e.setOnEditorActionListener((v, a, ev) -> {
      if (a != EditorInfo.IME_ACTION_SEARCH) return false;
      d.dismiss();
      words = e.getText().toString().trim();
      genre = "All";
      newSearch();
      return true;
    });
    d.show();
  }

  // ---- A movie's page

  private void details() {
    Free.Film f = film;
    Library.Title t = f == null ? current() : null;
    if (f == null && t == null) { screen = HOME; home(); return; }
    JSONObject item = f != null ? History.get(this, f.key()) : t.items.get(0);
    JSONObject meta = f != null ? Free.meta(this, f) : t.meta;
    JSONObject more = f != null || meta == null ? null : Tmdb.cached(this, "movie/" + meta.optInt("id"));
    String name = f != null ? f.title : t.name();
    topBar(name);

    LinearLayout body = new LinearLayout(this);
    body.setPadding(dp(44), dp(30), dp(44), dp(16));
    page.addView(body, new LinearLayout.LayoutParams(-1, 0, 1));
    body.addView(picture(name, f != null ? freeArt(f, false) : t.art(false), false, 0),
        new LinearLayout.LayoutParams(dp(200), dp(300)));
    scroll = new ScrollView(this);
    LinearLayout words = new LinearLayout(this);
    words.setOrientation(LinearLayout.VERTICAL);
    words.setPadding(dp(32), 0, 0, 0);
    scroll.addView(words);
    body.addView(scroll, new LinearLayout.LayoutParams(0, -1, 1));

    words.addView(Ui.text(this, name, 26, Ui.INK, true));
    String facts = f != null ? String.valueOf(f.year) : meta == null ? "" : meta.optString("year");
    double rating = more != null ? more.optDouble("vote_average", 0) : meta == null ? 0 : meta.optDouble("rating", 0);
    if (more != null && more.optInt("runtime") > 0) facts += "  ·  " + more.optInt("runtime") + " min";
    if (rating > 0) facts += "  ·  ★ " + String.format(java.util.Locale.US, "%.1f", rating);
    words.addView(spaced(Ui.text(this, facts, 13, Ui.DIM, false), 4));
    String about = more != null ? more.optString("overview") : meta == null ? "" : meta.optString("overview");
    TextView a = spaced(Ui.text(this, about, 14, Ui.INK, false), 10);
    a.setMaxLines(5);
    a.setEllipsize(TextUtils.TruncateAt.END);
    words.addView(a);
    if (f != null) words.addView(spaced(Ui.text(this, "Released " + f.year + ", public domain in the US  ·  from the Internet Archive", 12, Ui.ACCENT, false), 10));

    LinearLayout buttons = new LinearLayout(this);
    buttons.setOrientation(LinearLayout.VERTICAL);
    words.addView(buttons, new LinearLayout.LayoutParams(dp(280), -2));
    int file = item.optInt("file", -1);
    long[] left = Library.progress(item, file);
    boolean resumable = left[0] > 30000 && (left[1] == 0 || left[0] < left[1] * 0.93);
    Runnable playIt = () -> {
      clearPending();
      if (f != null) { Free.remember(this, f); resume(f.key(), 0); }
      else resume(item.optString("hash"), file);
    };
    firstFocus = button(buttons, resumable ? "▶  Resume" : "▶  Play", true, v -> playIt.run());
    if (resumable) button(buttons, "Start over", false, v -> {
      String hash = item.optString("hash");
      JSONObject saved = History.get(this, hash);
      try {
        JSONObject all = saved.optJSONObject("progress");
        if (all == null) all = new JSONObject();
        all.put(String.valueOf(file), new JSONArray().put(0).put(left[1]));
        saved.put("progress", all).put("position", 0).remove("positions");
        History.put(this, hash, saved);
      } catch (Exception ignored) { }
      playIt.run();
    });
    if (t != null) {
      if (t.meta != null) button(buttons, "Add link", false, v -> addToShow(t, null));
      button(buttons, "Remove", false, v -> confirmRemove(t));
    }

    if (meta != null && f == null && more == null) fetch("movie/" + meta.optInt("id"));
    if (f != null) lookUpFilm(f);
  }

  /** Downloads TMDB details once, then redraws. */
  private void fetch(String path) {
    if (Tmdb.key(this).isEmpty() || Tmdb.cached(this, path) != null || !looking.add(path)) return;
    Engine.IO.execute(() -> {
      try {
        Tmdb.fetch(getApplicationContext(), path);
        Engine.UI.post(() -> { looking.remove(path); if (!isDestroyed()) render(); });
      } catch (Exception e) {
        // Left in "looking" so a failure isn't retried over and over.
      }
    });
  }

  private void play(Library.Title t, Library.Episode e) {
    clearPending();
    resume(e.hash, e.file);
  }

  private void clearPending() { pendingMeta = null; pendingEpisode = null; returnTo = HOME; }

  private String episodeName(Library.Title t, Library.Episode e) {
    if (t.meta == null || e.season < 0) return "";
    JSONObject s = Tmdb.cached(this, "tv/" + t.meta.optInt("id") + "/season/" + e.season);
    JSONArray all = s == null ? null : s.optJSONArray("episodes");
    for (int i = 0; all != null && i < all.length(); i++)
      if (all.optJSONObject(i).optInt("episode_number") == e.number) return all.optJSONObject(i).optString("name");
    return "";
  }

  // ---- A show's page

  private Library.Title current() {
    for (Library.Title t : Library.group(History.all(this))) if (t.key.equals(showKey)) return t;
    return null;
  }

  private void show() {
    Library.Title t = current();
    if (t == null) { screen = HOME; home(); return; }
    topBar(t.name());
    List<Library.Episode> mine = Library.episodes(t);
    Library.Episode next = Library.next(t);
    JSONObject details = t.meta == null ? null : Tmdb.cached(this, "tv/" + t.meta.optInt("id"));

    List<Integer> seasons = new ArrayList<>();
    int count = details == null ? 0 : details.optInt("number_of_seasons");
    for (int i = 1; i <= count; i++) seasons.add(i);
    for (Library.Episode e : mine) if (!seasons.contains(e.season)) seasons.add(e.season);
    seasons.sort(Integer::compare);
    if (!seasons.contains(season)) season = next != null ? next.season : mine.get(0).season;

    LinearLayout split = new LinearLayout(this);
    page.addView(split, new LinearLayout.LayoutParams(-1, 0, 1));

    ScrollView leftScroll = new ScrollView(this);
    LinearLayout left = new LinearLayout(this);
    left.setOrientation(LinearLayout.VERTICAL);
    left.setPadding(dp(16), dp(14), dp(16), dp(14));
    leftScroll.addView(left);
    split.addView(leftScroll, new LinearLayout.LayoutParams(dp(340), -1));
    View divider = new View(this);
    divider.setBackgroundColor(Ui.ACCENT);
    split.addView(divider, new LinearLayout.LayoutParams(dp(3), -1));
    left.addView(picture(t.name(), t.art(true), true, 0), new LinearLayout.LayoutParams(-1, dp(150)));
    if (t.meta != null) {
      String facts = t.meta.optString("year");
      if (count > 0) facts += "  ·  " + count + (count == 1 ? " season" : " seasons");
      if (t.meta.optDouble("rating", 0) > 0) facts += "  ·  ★ " + String.format(java.util.Locale.US, "%.1f", t.meta.optDouble("rating"));
      left.addView(spaced(Ui.text(this, facts, 12, Ui.DIM, false), 8));
      String about = details != null ? details.optString("overview") : t.meta.optString("overview");
      TextView a = spaced(Ui.text(this, about, 13, Ui.INK, false), 6);
      a.setMaxLines(4);
      a.setEllipsize(TextUtils.TruncateAt.END);
      left.addView(a);
    }
    Library.Episode start = next != null ? next : mine.get(0);
    View play = button(left, "▶  " + (start.pos > 0 && !start.watched() ? "Resume " : "Play ") + start.code(), true, v -> play(t, start));
    firstFocus = play;
    button(left, "Add episode", false, v -> addToShow(t, null));
    button(left, "Remove show", false, v -> confirmRemove(t));

    LinearLayout right = new LinearLayout(this);
    right.setOrientation(LinearLayout.VERTICAL);
    split.addView(right, new LinearLayout.LayoutParams(0, -1, 1));
    HorizontalScrollView tabs = new HorizontalScrollView(this);
    LinearLayout strip = new LinearLayout(this);
    strip.setPadding(dp(10), dp(6), dp(10), dp(6));
    tabs.addView(strip);
    right.addView(tabs);
    for (int s : seasons) {
      TextView tab = Ui.text(this, s < 0 ? "Other" : s == 0 ? "Specials" : "Season " + s, 14, s == season ? Ui.ACCENT : Ui.DIM, true);
      tab.setPadding(dp(10), dp(6), dp(10), dp(6));
      tab.setBackground(Ui.focusable(this, 0, 6));
      tab.setFocusable(true);
      tab.setTag("season" + s);
      tab.setOnClickListener(v -> { season = s; render(); });
      strip.addView(tab);
    }
    right.addView(line(-1, dp(1)));
    scroll = new ScrollView(this);
    LinearLayout list = new LinearLayout(this);
    list.setOrientation(LinearLayout.VERTICAL);
    scroll.addView(list);
    right.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));

    // Every episode TMDB knows about, plus any of ours it doesn't.
    JSONObject info = t.meta == null || season < 0 ? null : Tmdb.cached(this, "tv/" + t.meta.optInt("id") + "/season/" + season);
    JSONArray known = info == null ? new JSONArray() : info.optJSONArray("episodes");
    java.util.TreeMap<Integer, String> names = new java.util.TreeMap<>();
    for (int i = 0; known != null && i < known.length(); i++)
      names.put(known.optJSONObject(i).optInt("episode_number"), known.optJSONObject(i).optString("name"));
    List<Library.Episode> here = new ArrayList<>();
    for (Library.Episode e : mine) if (e.season == season) here.add(e);
    if (season >= 0) for (Library.Episode e : here) if (!names.containsKey(e.number)) names.put(e.number, "");
    if (season < 0) {
      for (Library.Episode e : here) episodeLine(list, t, e, "", e.path.substring(e.path.lastIndexOf('/') + 1), e.file + e.hash);
    } else {
      for (java.util.Map.Entry<Integer, String> n : names.entrySet()) {
        Library.Episode have = null;
        for (Library.Episode e : here) if (e.number == n.getKey()) have = e;
        String name = !n.getValue().isEmpty() ? n.getValue() : "Episode " + n.getKey();
        episodeLine(list, t, have, String.valueOf(n.getKey()), name, season + ":" + n.getKey());
      }
    }
    fetchShow(t);
  }

  private void episodeLine(LinearLayout list, Library.Title t, Library.Episode e, String number, String name, String tag) {
    LinearLayout row = new LinearLayout(this);
    row.setGravity(Gravity.CENTER_VERTICAL);
    row.setPadding(dp(18), 0, dp(18), 0);
    row.setBackground(Ui.focusable(this, 0, 0));
    row.setFocusable(true);
    row.setTag("ep" + tag);
    TextView n = Ui.text(this, number, 18, e == null ? Ui.DIM : Ui.INK, true);
    row.addView(n, new LinearLayout.LayoutParams(dp(36), -2));
    LinearLayout middle = new LinearLayout(this);
    middle.setOrientation(LinearLayout.VERTICAL);
    TextView title = Ui.text(this, name, 15, e == null ? Ui.DIM : Ui.INK, true);
    title.setSingleLine(true);
    title.setEllipsize(TextUtils.TruncateAt.END);
    middle.addView(title);
    if (e != null && e.percent() > 0 && !e.watched())
      middle.addView(bar(e.percent()), new LinearLayout.LayoutParams(-1, dp(3)));
    row.addView(middle, new LinearLayout.LayoutParams(0, -2, 1));
    String state = e == null ? "Needs a link" : e.watched() ? "Watched"
        : e.pos > 0 && e.dur > 0 ? Math.max(1, (e.dur - e.pos) / 60000) + " min left" : "Ready";
    TextView s = Ui.text(this, state, 12, Ui.DIM, false);
    s.setPadding(dp(12), 0, 0, 0);
    row.addView(s);
    int se = season;
    row.setOnClickListener(v -> {
      if (e != null) play(t, e); else addToShow(t, new int[] {se, Integer.parseInt(number)});
    });
    list.addView(row, new LinearLayout.LayoutParams(-1, dp(52)));
    list.addView(line(-1, dp(1)));
  }

  /** Downloads the show's details and the open season's episode names, once. */
  private void fetchShow(Library.Title t) {
    if (t.meta == null || Tmdb.key(this).isEmpty()) return;
    String base = "tv/" + t.meta.optInt("id");
    for (String path : new String[] {base, season > 0 || season == 0 ? base + "/season/" + season : base}) {
      if (Tmdb.cached(this, path) != null || !looking.add(path)) continue;
      Engine.IO.execute(() -> {
        try {
          Tmdb.fetch(getApplicationContext(), path);
          Engine.UI.post(() -> { looking.remove(path); if (!isDestroyed()) render(); });
        } catch (Exception e) {
          // Left in "looking" so a failure isn't retried over and over; reopening the app tries again.
        }
      });
    }
  }

  private void addToShow(Library.Title t, int[] episode) {
    pendingMeta = t.meta;
    pendingEpisode = episode;
    returnTo = screen;
    addMenu();
  }

  // ---- Buttons, rows and the Add menu

  private <T extends View> T spaced(T v, int top) { v.setPadding(0, dp(top), 0, 0); return v; }

  private View button(LinearLayout parent, String label, boolean primary, View.OnClickListener click) {
    TextView b = Ui.text(this, label, 14, primary ? Ui.DARK : Ui.INK, true);
    b.setGravity(Gravity.CENTER);
    b.setBackground(Ui.box(this, primary ? Ui.ACCENT : 0x1affffff, 7));
    android.graphics.drawable.StateListDrawable ring = new android.graphics.drawable.StateListDrawable();
    android.graphics.drawable.GradientDrawable on = Ui.box(this, 0, 7);
    on.setStroke(dp(3), primary ? Ui.INK : Ui.ACCENT);
    ring.addState(new int[] {android.R.attr.state_focused}, on);
    b.setForeground(ring);
    b.setFocusable(true);
    b.setTag(primary ? "primary" : label);
    b.setOnClickListener(click);
    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, dp(40));
    lp.setMargins(0, dp(8), 0, 0);
    parent.addView(b, lp);
    return b;
  }

  private void addMenu() {
    if (screen == HOME) clearPending();
    Dialog d = new Dialog(this);
    d.requestWindowFeature(Window.FEATURE_NO_TITLE);
    LinearLayout box = new LinearLayout(this);
    box.setOrientation(LinearLayout.VERTICAL);
    box.setBackground(Ui.box(this, 0xff3d3056, 9));
    box.setPadding(dp(10), dp(10), dp(10), dp(10));
    menuItem(box, d, "From your phone", "Scan a code, paste a link or send a file", () -> go(PHONE));
    menuItem(box, d, "Enter a link", "Type or paste on the TV", this::askLink);
    menuItem(box, d, "Open a file", "A .torrent file stored on the box", this::pickFile);
    d.setContentView(box);
    Window w = d.getWindow();
    w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
    w.setGravity(Gravity.TOP | Gravity.START);
    WindowManager.LayoutParams p = w.getAttributes();
    p.x = dp(152);
    p.y = dp(58);
    w.setAttributes(p);
    w.setDimAmount(0.6f);
    d.show();
    w.setLayout(dp(360), -2);
    box.getChildAt(0).requestFocus();
  }

  private void menuItem(LinearLayout box, Dialog d, String name, String about, Runnable then) {
    LinearLayout item = new LinearLayout(this);
    item.setOrientation(LinearLayout.VERTICAL);
    item.setBackground(Ui.focusable(this, 0x12ffffff, 7));
    item.setPadding(dp(16), dp(11), dp(16), dp(11));
    item.setFocusable(true);
    item.addView(Ui.text(this, name, 16, Ui.INK, true));
    item.addView(Ui.text(this, about, 13, Ui.DIM, false));
    item.setOnClickListener(v -> { d.dismiss(); then.run(); });
    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
    lp.setMargins(0, dp(3), 0, dp(3));
    box.addView(item, lp);
  }

  // ---- Settings

  private void settings() {
    topBar("Settings");
    scroll = new ScrollView(this);
    LinearLayout list = new LinearLayout(this);
    list.setOrientation(LinearLayout.VERTICAL);
    scroll.addView(list);
    page.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
    boolean key = !Tmdb.key(this).isEmpty(), warn = Ui.warnWithoutVpn(this);
    firstFocus = setting(list, "TMDB key", "Posters and show details", key ? "Saved" : "Not set", this::keyMenu);
    setting(list, "Refresh artwork", "Look up every title again", "", this::refreshArtwork);
    setting(list, "Warn when VPN is off", "Ask before connecting without it", warn ? "On" : "Off", () -> {
      getSharedPreferences("settings", 0).edit().putBoolean("vpnWarn", !warn).apply();
      render();
    });
    setting(list, "Clear watch history", "Removes everything you added", "", this::confirmClear);
    String version = "";
    try { version = "Version " + getPackageManager().getPackageInfo(getPackageName(), 0).versionName; } catch (Exception ignored) { }
    setting(list, "About", "This product uses the TMDB API but is not endorsed or certified by TMDB.", version, () -> { });
  }

  private View setting(LinearLayout list, String name, String about, String value, Runnable then) {
    LinearLayout row = new LinearLayout(this);
    row.setGravity(Gravity.CENTER_VERTICAL);
    row.setPadding(dp(20), 0, dp(20), 0);
    row.setBackground(Ui.focusable(this, 0, 0));
    row.setFocusable(true);
    row.setTag("set" + name);
    LinearLayout words = new LinearLayout(this);
    words.setOrientation(LinearLayout.VERTICAL);
    words.addView(Ui.text(this, name, 16, Ui.INK, true));
    words.addView(Ui.text(this, about, 12, Ui.DIM, false));
    row.addView(words, new LinearLayout.LayoutParams(0, -2, 1));
    row.addView(Ui.text(this, value, 13, Ui.DIM, false));
    row.setOnClickListener(v -> then.run());
    list.addView(row, new LinearLayout.LayoutParams(-1, dp(58)));
    list.addView(line(-1, dp(1)));
    return row;
  }

  // ---- Artwork from TMDB

  private void lookUp() {
    if (Free.stale(this) && looking.add("classics")) {
      Engine.IO.execute(() -> {
        boolean ok = true;
        try { Free.choose(getApplicationContext()); } catch (Exception e) { ok = false; }
        boolean got = ok;
        // After a failure it is tried again the next time the home screen is drawn.
        Engine.UI.post(() -> { looking.remove("classics"); if (got && !isDestroyed() && screen == HOME) render(); });
      });
    }
    String key = Tmdb.key(this);
    if (key.isEmpty()) return;
    for (Free.Film f : Free.today(this)) lookUpFilm(f);
    for (JSONObject o : History.all(this)) {
      String hash = o.optString("hash");
      if (o.has("meta") || o.has("free") || o.optBoolean("noMatch") || !looking.add(hash)) continue;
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
    // Episode names for "Continue watching".
    for (Library.Title t : Library.group(History.all(this))) {
      Library.Episode e = t.tv && t.meta != null ? Library.next(t) : null;
      if (e == null || e.season < 0) continue;
      String path = "tv/" + t.meta.optInt("id") + "/season/" + e.season;
      if (Tmdb.cached(this, path) != null || !looking.add(path)) continue;
      Engine.IO.execute(() -> {
        try {
          Tmdb.fetch(getApplicationContext(), path);
          Engine.UI.post(() -> { if (!isDestroyed()) render(); });
        } catch (Exception ignored) { }
      });
    }
  }

  private void lookUpFilm(Free.Film f) {
    String key = Tmdb.key(this), path = "free/" + f.id;
    if (key.isEmpty() || Tmdb.cached(this, path) != null || !looking.add(path)) return;
    Engine.IO.execute(() -> {
      try {
        Free.lookUp(getApplicationContext(), key, f);
        Engine.UI.post(() -> {
          looking.remove(path);
          if (!isDestroyed() && (screen == HOME || (screen == DETAILS && film == f))) render();
        });
      } catch (Exception ignored) { }
    });
  }

  private void setMatch(String hash, JSONObject meta) {
    JSONObject item = History.get(this, hash);
    if (!item.has("hash") || isDestroyed()) return;
    try {
      if (meta == null) item.put("noMatch", true); else { item.put("meta", meta); item.remove("noMatch"); }
    } catch (Exception e) { return; }
    History.put(this, hash, item);
    if (screen == HOME) render();
  }

  private void refreshArtwork() {
    if (Tmdb.key(this).isEmpty()) { toast("Add your TMDB key first"); return; }
    for (JSONObject o : History.all(this)) {
      JSONObject meta = o.optJSONObject("meta");
      if (o.has("free") || (meta != null && meta.optBoolean("fixed"))) continue; // Chosen by hand: leave it.
      o.remove("meta");
      o.remove("noMatch");
      History.put(this, o.optString("hash"), o);
    }
    Tmdb.forget(this);
    looking.clear();
    results.clear();
    badKeyShown = false;
    toast("Refreshing artwork…");
    go(HOME);
  }

  private void titleMenu(Library.Title t) {
    new AlertDialog.Builder(this).setTitle(t.name())
        .setItems(new String[] {"Fix match", "Remove from history"}, (d, i) -> {
          if (i == 0) fixMatch(t); else confirmRemove(t);
        }).show();
  }

  private void fixMatch(Library.Title t) {
    if (Tmdb.key(this).isEmpty()) { toast("Add your TMDB key in Settings first"); return; }
    EditText e = new EditText(this);
    e.setSingleLine(true);
    JSONObject o = t.items.get(0);
    e.setText(Names.parse(o.optString("release", o.optString("title"))).title);
    new AlertDialog.Builder(this).setTitle("Search TMDB for").setView(e)
        .setPositiveButton("Movies", (d, w) -> searchFor(t, "movie", e.getText().toString()))
        .setNeutralButton("TV shows", (d, w) -> searchFor(t, "tv", e.getText().toString()))
        .setNegativeButton("Cancel", null).show();
  }

  private void searchFor(Library.Title t, String kind, String words) {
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
          new AlertDialog.Builder(this).setTitle("Which one?").setItems(names, (d, i) -> {
            JSONObject meta = found.optJSONObject(i);
            try { meta.put("fixed", true); } catch (Exception ignored) { }
            for (JSONObject o : t.items) setMatch(o.optString("hash"), meta);
          }).show();
        });
      } catch (Exception ex) {
        Engine.UI.post(() -> toast(String.valueOf(ex.getMessage())));
      }
    });
  }

  private void keyMenu() {
    new AlertDialog.Builder(this).setTitle("TMDB key")
        .setItems(new String[] {"Send from phone", "Type it here", "Remove key"}, (d, i) -> {
          if (i == 0) { keyFromPhone = true; returnTo = SETTINGS; go(PHONE); }
          else if (i == 1) {
            EditText e = new EditText(this);
            e.setSingleLine(true);
            e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
            new AlertDialog.Builder(this).setTitle("TMDB API key").setView(e)
                .setPositiveButton("Save", (x, w) -> useKey(e.getText().toString()))
                .setNegativeButton("Cancel", null).show();
          } else { Tmdb.saveKey(this, ""); render(); }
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
          go(HOME);
        });
      } catch (Exception e) {
        Engine.UI.post(() -> toast(String.valueOf(e.getMessage())));
      }
    });
  }

  // ---- Adding

  private boolean keyFromPhone;

  private void phoneScreen() {
    boolean forKey = keyFromPhone;
    keyFromPhone = false;
    topBar(forKey ? "Send your TMDB key" : "Add from your phone");
    try {
      phone = new PhoneServer((link, bytes) -> Engine.UI.post(() -> {
        if (screen != PHONE) return;
        go(returnTo);
        if (forKey) useKey(link); else if (bytes != null) open(null, bytes); else submit(link);
      }), forKey);
    } catch (IOException e) { toast("Could not start: " + e.getMessage()); return; }
    String url = phone.url();
    if (url == null) { toast("Connect the box to your home network first"); return; }
    LinearLayout body = new LinearLayout(this);
    body.setPadding(dp(60), dp(54), dp(60), 0);
    ImageView qr = new ImageView(this);
    qr.setImageBitmap(Qr.bitmap(url, dp(236)));
    body.addView(qr, new LinearLayout.LayoutParams(dp(236), dp(236)));
    LinearLayout steps = new LinearLayout(this);
    steps.setOrientation(LinearLayout.VERTICAL);
    steps.setPadding(dp(44), dp(8), 0, 0);
    String[] lines = {"1. Scan with your phone on the same Wi-Fi.",
        forKey ? "2. Paste your TMDB API key and send it." : "2. Paste a magnet or .torrent link, or upload a file.",
        forKey ? "3. Posters fill in on the TV." : "3. It appears in your library with its artwork."};
    for (String s : lines) {
      TextView t = Ui.text(this, s, 17, Ui.INK, false);
      t.setPadding(0, 0, 0, dp(18));
      steps.addView(t);
    }
    steps.addView(Ui.text(this, "Or visit " + url, 14, Ui.DIM, false));
    body.addView(steps);
    page.addView(body);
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
          .setMessage("Open the .torrent from a file manager and choose Movies & TV, or add it from your phone.")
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

  // ---- Loading a torrent

  private void resume(String hash, int file) {
    if (Free.is(hash)) launch(hash, 0, false); // The player does its own loading; no torrent, so no VPN question.
    else start(hash, null, null, file);
  }

  private void open(String link, byte[] torrent) { start(null, link, torrent, -1); }

  private void start(String saved, String link, byte[] torrent, int file) {
    if (!Ui.warnWithoutVpn(this) || Ui.vpnOn(this)) { load(saved, link, torrent, file, false); return; }
    new AlertDialog.Builder(this).setTitle("Your VPN is off")
        .setMessage("Other people sharing this torrent will be able to see your address.")
        .setPositiveButton("Open VPN", (d, w) -> Ui.openVpn(this))
        .setNeutralButton("Continue anyway", (d, w) -> load(saved, link, torrent, file, true))
        .setNegativeButton("Cancel", null).show();
  }

  private void cancelLoading() {
    job++;
    loading.setVisibility(View.GONE);
    page.setVisibility(View.VISIBLE);
    render();
    View back = beforeLoading == null ? null : page.findViewWithTag(beforeLoading);
    if (back != null) back.requestFocus();
  }

  /** Loads a torrent (saved, link or file), waits for its file list, then plays or asks which video. */
  private void load(String saved, String link, byte[] torrent, int wanted, boolean withoutVpn) {
    int mine = ++job;
    JSONObject known = saved == null ? new JSONObject() : History.get(this, saved);
    JSONObject meta = known.has("meta") ? known.optJSONObject("meta") : pendingMeta;
    JSONObject join = saved == null ? pendingMeta : null;
    int[] episode = saved == null ? pendingEpisode : null;
    clearPending();
    loading.show(meta != null ? meta.optString("title") : known.optString("title", "Loading"),
        meta == null ? "" : meta.optString("backdrop"));
    View focused = page.findFocus();
    if (focused != null) beforeLoading = focused.getTag();
    page.setVisibility(View.INVISIBLE);
    loading.requestFocus();
    Engine.IO.execute(() -> {
      try {
        Engine.ensure(getApplicationContext());
        JSONObject s = saved != null ? History.load(this, saved) : torrent != null ? Engine.upload(torrent) : Engine.add(link);
        String hash = s.getString("hash");
        for (int i = 0; i < 90 && Engine.files(s).length() == 0; i++) {
          if (mine != job) { Engine.drop(hash); return; }
          Thread.sleep(1000);
          s = Engine.get(hash);
          String line = "Finding peers…  " + Loading.peers(s);
          Engine.UI.post(() -> { if (mine == job) loading.status(line); });
        }
        if (Engine.files(s).length() == 0) throw new IOException("No peers answered with the file list");
        JSONObject item = History.get(this, hash);
        item.put("hash", hash).put("updated", System.currentTimeMillis()).put("files", Engine.files(s));
        String title = s.optString("title");
        if (title.isEmpty()) title = s.optString("name", hash);
        item.put("title", title);
        JSONObject biggest = null;
        for (int i = 0; i < Engine.files(s).length(); i++) {
          JSONObject f = Engine.files(s).getJSONObject(i);
          if (biggest == null || f.optLong("length") > biggest.optLong("length")) biggest = f;
        }
        String largest = biggest.optString("path");
        largest = largest.substring(largest.lastIndexOf('/') + 1);
        // A season pack's title names the show better than one of its episodes.
        item.put("release", Names.parse(title).tv || Names.parse(title).year > 0 ? title : largest);
        if (join != null) { item.put("meta", join); item.remove("noMatch"); }
        if (episode != null) item.put("episode", new JSONArray().put(episode[0]).put(episode[1]));
        if (torrent != null) {
          try (OutputStream o = new FileOutputStream(History.torrentFile(this, hash))) { o.write(torrent); }
        } else if (link != null) item.put("link", link);
        History.put(this, hash, item);
        JSONArray files = Engine.files(s);
        Engine.UI.post(() -> {
          if (mine != job || isFinishing()) return;
          choose(hash, files, wanted, episode, withoutVpn);
        });
      } catch (Exception e) {
        Engine.UI.post(() -> {
          if (mine != job || isFinishing()) return;
          cancelLoading();
          new AlertDialog.Builder(this).setTitle("Could not load torrent").setMessage(String.valueOf(e.getMessage()))
              .setPositiveButton("OK", null).show();
        });
      }
    });
  }

  private void choose(String hash, JSONArray files, int wanted, int[] episode, boolean withoutVpn) {
    List<JSONObject> videos = new ArrayList<>();
    for (int i = 0; i < files.length(); i++)
      if (Library.isVideo(files.optJSONObject(i).optString("path"))) videos.add(files.optJSONObject(i));
    if (videos.isEmpty()) { Engine.drop(hash); cancelLoading(); toast("No playable video in this torrent"); return; }
    videos.sort((a, b) -> a.optString("path").compareToIgnoreCase(b.optString("path")));
    for (JSONObject f : videos) {
      int[] se = Names.episode(f.optString("path"));
      if (f.optInt("id") == wanted || (episode != null && se != null && se[0] == episode[0] && se[1] == episode[1])) {
        launch(hash, f.optInt("id"), withoutVpn);
        return;
      }
    }
    if (videos.size() == 1) { launch(hash, videos.get(0).optInt("id"), withoutVpn); return; }
    cancelLoading();
    int last = History.get(this, hash).optInt("file", -1);
    String[] names = new String[videos.size()];
    int checked = 0;
    for (int i = 0; i < names.length; i++) {
      JSONObject f = videos.get(i);
      String p = f.optString("path");
      names[i] = p.substring(p.lastIndexOf('/') + 1) + "   (" + f.optLong("length") / (1 << 20) + " MB)";
      if (f.optInt("id") == last) { checked = i; names[i] = "▶ " + names[i]; }
    }
    AlertDialog d = new AlertDialog.Builder(this).setTitle("Choose a video")
        .setItems(names, (x, i) -> launch(hash, videos.get(i).optInt("id"), withoutVpn)).create();
    d.show();
    d.getListView().setSelection(checked);
  }

  private void launch(String hash, int id, boolean withoutVpn) {
    // The loading screen stays up until the player covers it.
    startActivity(new Intent(this, PlayerActivity.class).putExtra("hash", hash).putExtra("file", id)
        .putExtra("withoutVpn", withoutVpn));
    overridePendingTransition(0, 0);
    Engine.UI.postDelayed(() -> { if (loading.getVisibility() == View.VISIBLE) cancelLoading(); }, 800);
  }

  private void confirmRemove(Library.Title t) {
    new AlertDialog.Builder(this).setTitle("Remove from history?").setMessage(t.name())
        .setPositiveButton("Remove", (d, w) -> {
          for (JSONObject o : t.items) History.remove(this, o.optString("hash"));
          go(HOME);
        })
        .setNegativeButton("Cancel", null).show();
  }

  private void confirmClear() {
    new AlertDialog.Builder(this).setTitle("Clear all history?")
        .setPositiveButton("Clear", (d, w) -> {
          for (JSONObject o : History.all(this)) History.remove(this, o.optString("hash"));
          go(HOME);
        }).setNegativeButton("Cancel", null).show();
  }

  private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }
}
