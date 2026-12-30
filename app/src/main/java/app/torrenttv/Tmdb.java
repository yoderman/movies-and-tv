package app.torrenttv;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.util.LruCache;
import android.widget.ImageView;
import java.io.*;
import java.net.HttpURLConnection;
import java.net.URL;
import org.json.JSONArray;
import org.json.JSONObject;

/** Posters and details from themoviedb.org, with the person's own key. Blocking calls: use Engine.IO. */
final class Tmdb {
  static final class BadKey extends IOException { BadKey() { super("TMDB did not accept that key"); } }

  static String key(Context c) { return c.getSharedPreferences("settings", 0).getString("tmdb", ""); }

  static void saveKey(Context c, String key) { c.getSharedPreferences("settings", 0).edit().putString("tmdb", key).apply(); }

  private static JSONObject get(String key, Uri.Builder u) throws Exception {
    boolean token = key.startsWith("eyJ");
    if (!token) u.appendQueryParameter("api_key", key);
    HttpURLConnection c = (HttpURLConnection) new URL(u.build().toString()).openConnection();
    c.setConnectTimeout(10000);
    c.setReadTimeout(15000);
    if (token) c.setRequestProperty("Authorization", "Bearer " + key);
    int code = c.getResponseCode();
    if (code == 401) throw new BadKey();
    if (code != 200) throw new IOException("TMDB error " + code);
    return new JSONObject(new String(Engine.readAll(c.getInputStream(), 4 << 20), "UTF-8"));
  }

  private static Uri.Builder api(String path) { return Uri.parse("https://api.themoviedb.org/3/" + path).buildUpon(); }

  static void check(String key) throws Exception { get(key, api("configuration")); }

  /** Up to eight matches of the given kind, "movie" or "tv", each ready to store. */
  static JSONArray search(String key, String kind, String title, int year) throws Exception {
    Uri.Builder u = api("search/" + kind).appendQueryParameter("query", title);
    if (year > 0) u.appendQueryParameter(kind.equals("movie") ? "year" : "first_air_date_year", String.valueOf(year));
    JSONArray found = get(key, u).optJSONArray("results"), out = new JSONArray();
    for (int i = 0; found != null && i < found.length() && i < 8; i++) {
      JSONObject r = found.getJSONObject(i);
      String date = r.optString(kind.equals("movie") ? "release_date" : "first_air_date");
      out.put(new JSONObject()
          .put("type", kind)
          .put("id", r.getInt("id"))
          .put("title", r.optString(kind.equals("movie") ? "title" : "name"))
          .put("year", date.length() >= 4 ? date.substring(0, 4) : "")
          .put("overview", r.optString("overview"))
          .put("rating", r.optDouble("vote_average", 0))
          .put("poster", r.isNull("poster_path") ? "" : r.optString("poster_path"))
          .put("backdrop", r.isNull("backdrop_path") ? "" : r.optString("backdrop_path")));
    }
    return out;
  }

  /** The best match for a release name, or null. */
  static JSONObject match(String key, String release) throws Exception {
    Names n = Names.parse(release);
    String first = n.tv ? "tv" : "movie", second = n.tv ? "movie" : "tv";
    JSONArray a = search(key, first, n.title, n.year);
    if (a.length() == 0 && n.year > 0) a = search(key, first, n.title, 0);
    if (a.length() == 0) a = search(key, second, n.title, 0);
    return a.length() == 0 ? null : a.getJSONObject(0);
  }

  // ---- Show and season details, kept on the box

  static JSONObject cached(Context c, String path) {
    try { return new JSONObject(c.getSharedPreferences("tmdbcache", 0).getString(path, "")); } catch (Exception e) { return null; }
  }

  /** "tv/123" or "tv/123/season/1". */
  static void fetch(Context c, String path) throws Exception {
    c.getSharedPreferences("tmdbcache", 0).edit().putString(path, get(key(c), api(path)).toString()).apply();
  }

  static void keep(Context c, String path, JSONObject value) {
    c.getSharedPreferences("tmdbcache", 0).edit().putString(path, value.toString()).apply();
  }

  static void forget(Context c) { c.getSharedPreferences("tmdbcache", 0).edit().clear().apply(); }

  // ---- Pictures: saved on the box, so each is downloaded once

  private static final LruCache<String, Bitmap> memory = new LruCache<String, Bitmap>(24 << 20) {
    @Override protected int sizeOf(String k, Bitmap b) { return b.getByteCount(); }
  };

  static void show(ImageView into, String path, String size) {
    if (path == null || path.isEmpty()) return;
    String name = size + path.replaceAll("[/:]", "_");
    into.setTag(name);
    Bitmap have = memory.get(name);
    if (have != null) { into.setImageBitmap(have); return; }
    File dir = new File(into.getContext().getFilesDir(), "art");
    Engine.IO.execute(() -> {
      try {
        File f = new File(dir, name);
        if (!f.exists()) {
          HttpURLConnection c = (HttpURLConnection) new URL(path.startsWith("http") ? path : "https://image.tmdb.org/t/p/" + size + path).openConnection();
          c.setConnectTimeout(10000);
          c.setReadTimeout(15000);
          byte[] bytes = Engine.readAll(c.getInputStream(), 4 << 20);
          dir.mkdirs();
          File part = File.createTempFile("art", null, dir);
          try (OutputStream o = new FileOutputStream(part)) { o.write(bytes); }
          part.renameTo(f);
        }
        BitmapFactory.Options small = new BitmapFactory.Options();
        small.inPreferredConfig = Bitmap.Config.RGB_565;
        Bitmap b = BitmapFactory.decodeFile(f.getPath(), small);
        if (b == null) { f.delete(); return; }
        memory.put(name, b);
        Engine.UI.post(() -> { if (name.equals(into.getTag())) into.setImageBitmap(b); });
      } catch (Exception ignored) { }
    });
  }
}
