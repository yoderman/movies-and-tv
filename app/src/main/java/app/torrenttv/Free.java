package app.torrenttv;

import android.content.Context;
import android.net.Uri;
import java.net.HttpURLConnection;
import java.net.URL;
import org.json.JSONArray;
import org.json.JSONObject;

/** A short, hand-picked list of public-domain and openly licensed films on the Internet Archive. */
final class Free {
  static final class Film {
    final String id, title, license, about;
    final int year;
    Film(String id, String title, int year, String license, String about) {
      this.id = id; this.title = title; this.year = year; this.license = license; this.about = about;
    }
    String key() { return "ia:" + id; }
  }

  private static final String PD = "Public domain in the US";

  static final Film[] ALL = {
    new Film("night_of_the_living_dead", "Night of the Living Dead", 1968, PD,
        "Strangers barricade themselves in a farmhouse as the dead return to life."),
    new Film("his_girl_friday", "His Girl Friday", 1940, PD,
        "A newspaper editor schemes to keep his star reporter, and ex-wife, from leaving."),
    new Film("The_General_Buster_Keaton", "The General", 1926, PD,
        "Buster Keaton chases his stolen locomotive. Silent."),
    new Film("The_House_On_Haunted_Hill", "House on Haunted Hill", 1959, PD,
        "Vincent Price offers his guests money to survive a night in the house."),
    new Film("CarnivalofSouls", "Carnival of Souls", 1962, PD,
        "After a car wreck, a church organist is followed by a ghostly man."),
    new Film("TheLittleShopOfHorrors1960_765", "The Little Shop of Horrors", 1960, PD,
        "A florist's assistant raises a plant with a taste for blood."),
    new Film("Nosferatu_most_complete_version_93_mins.", "Nosferatu", 1922, PD,
        "The first screen vampire. Silent."),
    new Film("Sintel", "Sintel", 2010, "© Blender Foundation, CC BY 3.0",
        "A young woman searches for the dragon she raised."),
    new Film("BigBuckBunny_328", "Big Buck Bunny", 2008, "© Blender Foundation, CC BY 3.0",
        "A large rabbit takes on three bullying rodents."),
  };

  static Film find(String idOrKey) {
    for (Film f : ALL) if (f.id.equals(idOrKey) || f.key().equals(idOrKey)) return f;
    return null;
  }

  static boolean is(String hash) { return hash.startsWith("ia:"); }

  static String thumbnail(String id) { return "https://archive.org/services/img/" + id; }

  /** TMDB's artwork and details for a film, or null if not fetched. */
  static JSONObject meta(Context c, Film f) {
    JSONObject m = Tmdb.cached(c, "free/" + f.id);
    return m == null || !m.has("id") ? null : m;
  }

  /** The history entry for a film, created when it is first played. */
  static void remember(Context c, Film f) {
    JSONObject item = History.get(c, f.key());
    try {
      item.put("hash", f.key()).put("free", f.id).put("title", f.title).put("release", f.title + " " + f.year)
          .put("updated", System.currentTimeMillis());
      JSONObject m = meta(c, f);
      if (m != null && !item.has("meta")) item.put("meta", m);
    } catch (Exception ignored) { }
    History.put(c, f.key(), item);
  }

  /** Asks the Archive which video files the item has and picks one. */
  static String url(String id) throws Exception {
    HttpURLConnection c = (HttpURLConnection) new URL("https://archive.org/metadata/" + id).openConnection();
    c.setConnectTimeout(15000);
    c.setReadTimeout(20000);
    JSONObject all = new JSONObject(new String(Engine.readAll(c.getInputStream(), 8 << 20), "UTF-8"));
    JSONArray files = all.optJSONArray("files");
    String name = pick(files, ".*\\.(mp4|m4v)");
    if (name == null) name = pick(files, ".*\\.(mkv|webm|avi)");
    if (name == null) throw new Exception("The Archive has no playable file for this film right now");
    return "https://archive.org/download/" + id + "/" + Uri.encode(name, "/");
  }

  /** The largest matching file up to 2.5 GB, or the smallest if all are bigger. */
  private static String pick(JSONArray files, String pattern) {
    String best = null, smallest = null;
    long bestSize = -1, smallestSize = Long.MAX_VALUE;
    for (int i = 0; files != null && i < files.length(); i++) {
      JSONObject f = files.optJSONObject(i);
      String n = f.optString("name"), low = n.toLowerCase(java.util.Locale.US);
      if (!low.matches(pattern) || low.contains("trailer") || low.contains("sample") || f.optString("private").equals("true"))
        continue;
      long size = f.optLong("size");
      if (size <= 2500L << 20 && size > bestSize) { best = n; bestSize = size; }
      if (size < smallestSize) { smallest = n; smallestSize = size; }
    }
    return best != null ? best : smallest;
  }
}
