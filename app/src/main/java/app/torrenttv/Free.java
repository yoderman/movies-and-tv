package app.torrenttv;

import android.content.Context;
import android.net.Uri;
import java.net.HttpURLConnection;
import java.net.URL;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Old films on the Internet Archive. Only years old enough to be public domain in the US by age (95 years
 * after release) are asked for; the Archive's own "public domain" labels are not relied on.
 */
final class Free {
  static final class Film {
    final String id, title;
    final int year;
    Film(String id, String title, int year) { this.id = id; this.title = title; this.year = year; }
    String key() { return "ia:" + id; }
  }

  static final String[] GENRES = {"All", "Comedy", "Drama", "Horror", "Adventure", "Western", "Animation"};
  private static final int PICKS = 20;

  static boolean is(String hash) { return hash.startsWith("ia:"); }

  static String thumbnail(String id) { return "https://archive.org/services/img/" + id; }

  /** The newest year that is public domain today: it moves forward every January. */
  static int cutoff() { return LocalDate.now().getYear() - 96; }

  /** TMDB's artwork and details for a film, or null if not fetched or not found. */
  static JSONObject meta(Context c, Film f) {
    JSONObject m = Tmdb.cached(c, "free/" + f.id);
    return m == null || !m.has("id") ? null : m;
  }

  /** Looks the film up on TMDB. Only a film from about the same year counts, to avoid remakes' posters. */
  static void lookUp(Context c, String key, Film f) throws Exception {
    JSONArray found = Tmdb.search(key, "movie", f.title, f.year);
    JSONObject match = new JSONObject(); // Empty records that there was nothing.
    for (int i = 0; i < found.length(); i++) {
      int year = found.getJSONObject(i).optInt("year");
      if (Math.abs(year - f.year) <= 1) { match = found.getJSONObject(i); break; }
    }
    Tmdb.keep(c, "free/" + f.id, match);
  }

  /** The history entry for a film, created when it is first played. */
  static void remember(Context c, Film f) {
    JSONObject item = History.get(c, f.key());
    try {
      item.put("hash", f.key()).put("free", f.id).put("title", f.title).put("release", f.title + " " + f.year)
          .put("year", f.year).put("updated", System.currentTimeMillis());
      JSONObject m = meta(c, f);
      if (m != null && !item.has("meta")) item.put("meta", m);
    } catch (Exception ignored) { }
    History.put(c, f.key(), item);
  }

  // ---- The catalogue

  /** One page of films, most downloaded first. */
  static List<Film> search(String genre, String words, int page, int rows) throws Exception {
    StringBuilder q = new StringBuilder("collection:(feature_films OR silent_films) AND mediatype:movies AND year:[1888 TO ")
        .append(cutoff()).append(']');
    if (!genre.equals("All")) q.append(" AND subject:(").append(genre.toLowerCase(Locale.US)).append(')');
    // Only letters and digits reach the query, so typed punctuation can't change what it means.
    for (String word : words.toLowerCase(Locale.US).split("[^\\p{L}\\p{N}]+"))
      if (!word.isEmpty()) q.append(" AND title:(").append(word).append("*)");
    Uri u = Uri.parse("https://archive.org/advancedsearch.php").buildUpon()
        .appendQueryParameter("q", q.toString())
        .appendQueryParameter("fl[]", "identifier,title,year")
        .appendQueryParameter("sort[]", "downloads desc")
        .appendQueryParameter("rows", String.valueOf(rows))
        .appendQueryParameter("page", String.valueOf(page))
        .appendQueryParameter("output", "json").build();
    JSONArray docs = json(u.toString()).getJSONObject("response").getJSONArray("docs");
    List<Film> list = new ArrayList<>();
    for (int i = 0; i < docs.length(); i++) {
      JSONObject d = docs.getJSONObject(i);
      int year = d.optInt("year");
      String id = d.optString("identifier"), title = clean(d.optString("title"));
      if (!id.matches("[A-Za-z0-9._-]+") || title.isEmpty() || year < 1888 || year > cutoff()) continue;
      list.add(new Film(id, title, year));
    }
    return list;
  }

  /** "The General (1926) HD" style titles, without the brackets. */
  private static String clean(String title) {
    String t = title.replaceAll("\\([^)]*\\)|\\[[^\\]]*\\]", " ").replaceAll("\\s+", " ").trim();
    return t.isEmpty() ? title.trim() : t;
  }

  /** Adds films not already listed: the Archive often holds several copies of one film. */
  static void addNew(List<Film> to, List<Film> more, Set<String> seen) {
    for (Film f : more)
      if (seen.add(f.title.toLowerCase(Locale.US).replaceAll("^the |[^\\p{L}\\p{N}]", "") + f.year)) to.add(f);
  }

  // ---- Today's row

  static List<Film> today(Context c) {
    List<Film> list = new ArrayList<>();
    try {
      JSONObject saved = new JSONObject(c.getSharedPreferences("classics", 0).getString("picks", ""));
      JSONArray a = saved.getJSONArray("films");
      for (int i = 0; i < a.length(); i++) {
        JSONObject f = a.getJSONObject(i);
        list.add(new Film(f.getString("id"), f.getString("title"), f.getInt("year")));
      }
    } catch (Exception ignored) { }
    return list;
  }

  static boolean stale(Context c) {
    return c.getSharedPreferences("classics", 0).getLong("day", -1) != LocalDate.now().toEpochDay();
  }

  /** Picks today's films at random from the most popular few hundred, which skips most of the poor uploads. */
  static void choose(Context c) throws Exception {
    long day = LocalDate.now().toEpochDay();
    List<Film> pool = new ArrayList<>();
    addNew(pool, search("All", "", 1, 500), new LinkedHashSet<>());
    Collections.shuffle(pool, new Random(day));
    JSONArray a = new JSONArray();
    for (Film f : pool.subList(0, Math.min(PICKS, pool.size())))
      a.put(new JSONObject().put("id", f.id).put("title", f.title).put("year", f.year));
    if (a.length() == 0) throw new Exception("No films came back");
    c.getSharedPreferences("classics", 0).edit().putString("picks", new JSONObject().put("films", a).toString())
        .putLong("day", day).apply();
  }

  // ---- Playing

  private static JSONObject json(String address) throws Exception {
    HttpURLConnection c = (HttpURLConnection) new URL(address).openConnection();
    c.setConnectTimeout(15000);
    c.setReadTimeout(30000);
    return new JSONObject(new String(Engine.readAll(c.getInputStream(), 8 << 20), "UTF-8"));
  }

  /** Asks the Archive which video files the item has and picks one. */
  static String url(String id) throws Exception {
    JSONArray files = json("https://archive.org/metadata/" + id).optJSONArray("files");
    String name = pick(files, ".*\\.(mp4|m4v)");
    if (name == null) name = pick(files, ".*\\.(mkv|webm|avi)");
    if (name == null) throw new Exception("The Archive has no playable file for this film");
    return "https://archive.org/download/" + id + "/" + Uri.encode(name, "/");
  }

  /** The largest matching file up to 2.5 GB, or the smallest if all are bigger. */
  private static String pick(JSONArray files, String pattern) {
    String best = null, smallest = null;
    long bestSize = -1, smallestSize = Long.MAX_VALUE;
    for (int i = 0; files != null && i < files.length(); i++) {
      JSONObject f = files.optJSONObject(i);
      String n = f.optString("name"), low = n.toLowerCase(Locale.US);
      if (!low.matches(pattern) || low.contains("trailer") || low.contains("sample") || f.optString("private").equals("true"))
        continue;
      long size = f.optLong("size");
      if (size <= 2500L << 20 && size > bestSize) { best = n; bestSize = size; }
      if (size < smallestSize) { smallest = n; smallestSize = size; }
    }
    return best != null ? best : smallest;
  }
}
