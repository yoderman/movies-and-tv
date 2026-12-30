package app.torrenttv;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONObject;

/** Groups the saved torrents into titles (one per movie or show) and lists a show's episodes. */
final class Library {
  static final class Title {
    String key;
    boolean tv;
    JSONObject meta;                             // May be null when TMDB has nothing.
    final List<JSONObject> items = new ArrayList<>(); // Newest first.

    String name() {
      if (meta != null) return meta.optString("title");
      JSONObject o = items.get(0);
      return tv ? Names.parse(o.optString("release", o.optString("title"))).title : o.optString("title", "Untitled");
    }

    String art(boolean wide) {
      String a = meta == null ? "" : meta.optString(wide ? "backdrop" : "poster");
      return a.isEmpty() && items.get(0).has("free") ? Free.thumbnail(items.get(0).optString("free")) : a;
    }

    /** True if it is only here because a free film was played. */
    boolean onlyFree() {
      for (JSONObject o : items) if (!o.has("free")) return false;
      return true;
    }
  }

  static final class Episode {
    int season = -1, number;                     // season -1: the number couldn't be read
    String hash, path;
    int file = -1;                               // -1: not known until the torrent is opened
    long pos, dur;

    boolean watched() { return dur > 0 && pos >= dur * 0.93; }
    int percent() { return dur > 0 ? (int) Math.min(100, pos * 100 / dur) : 0; }
    String code() { return season < 0 ? "" : "S" + season + " E" + number; }
  }

  static boolean isVideo(String path) {
    return path.matches("(?i).*\\.(mp4|m4v|mkv|webm|avi|mov|ts|m2ts|mpg|mpeg|flv|3gp)$");
  }

  static List<Title> group(List<JSONObject> items) {
    Map<String, Title> map = new LinkedHashMap<>();
    for (JSONObject o : items) {
      JSONObject meta = o.optJSONObject("meta");
      Names n = Names.parse(o.optString("release", o.optString("title")));
      boolean tv = meta != null ? "tv".equals(meta.optString("type")) : n.tv;
      String key = meta != null ? meta.optString("type") + meta.optInt("id")
          : tv ? "name:" + n.title.toLowerCase(Locale.US) : "one:" + o.optString("hash");
      Title t = map.get(key);
      if (t == null) {
        t = new Title();
        t.key = key;
        t.tv = tv;
        t.meta = meta;
        map.put(key, t);
      }
      t.items.add(o);
    }
    return new ArrayList<>(map.values());
  }

  /** Where one file of a saved torrent was left: {position, duration}. */
  static long[] progress(JSONObject item, int file) {
    JSONObject all = item.optJSONObject("progress");
    JSONArray a = all == null ? null : all.optJSONArray(String.valueOf(file));
    if (a != null) return new long[] {a.optLong(0), a.optLong(1)};
    if (item.optInt("file", -1) == file) return new long[] {item.optLong("position"), item.optLong("duration")};
    return new long[] {0, 0};
  }

  static List<Episode> episodes(Title t) {
    Map<String, Episode> map = new LinkedHashMap<>();
    for (JSONObject o : t.items) {
      List<JSONObject> videos = new ArrayList<>();
      JSONArray files = o.optJSONArray("files");
      for (int i = 0; files != null && i < files.length(); i++)
        if (isVideo(files.optJSONObject(i).optString("path"))) videos.add(files.optJSONObject(i));
      String release = o.optString("release", o.optString("title"));
      int count = Math.max(1, videos.size());
      for (int i = 0; i < count; i++) {
        Episode e = new Episode();
        e.hash = o.optString("hash");
        e.path = videos.isEmpty() ? release : videos.get(i).optString("path");
        e.file = videos.isEmpty() ? o.optInt("file", -1) : videos.get(i).optInt("id");
        int[] se = Names.episode(e.path);
        if (count == 1) {
          JSONArray chosen = o.optJSONArray("episode"); // Set when added from a particular episode.
          if (se == null) se = Names.episode(release);
          if (se == null && chosen != null) se = new int[] {chosen.optInt(0), chosen.optInt(1)};
        }
        if (se != null) { e.season = se[0]; e.number = se[1]; }
        long[] p = progress(o, e.file);
        e.pos = p[0];
        e.dur = p[1];
        String id = se == null ? e.hash + ":" + e.file : se[0] + ":" + se[1];
        if (!map.containsKey(id)) map.put(id, e);
      }
    }
    List<Episode> list = new ArrayList<>(map.values());
    list.sort((a, b) -> a.season != b.season ? Integer.compare(a.season, b.season)
        : a.number != b.number ? Integer.compare(a.number, b.number) : a.path.compareToIgnoreCase(b.path));
    return list;
  }

  private static long played(JSONObject o) {
    return o.optLong("played", o.optLong("position") > 0 ? o.optLong("updated") : 0);
  }

  /** What "Continue watching" should play for a title: where it was left, or the next episode. Null if nothing. */
  static Episode next(Title t) {
    JSONObject last = null;
    for (JSONObject o : t.items) if (played(o) > 0 && (last == null || played(o) > played(last))) last = o;
    if (last == null) return null;
    int file = last.optInt("file", -1);
    List<Episode> all = episodes(t);
    for (int i = 0; i < all.size(); i++) {
      Episode e = all.get(i);
      if (!e.hash.equals(last.optString("hash")) || (t.tv && e.file != file)) continue;
      if (!t.tv) { long[] p = progress(last, file); e.file = file; e.pos = p[0]; e.dur = p[1]; }
      if (!e.watched()) return e.pos > 0 ? e : null;
      return t.tv && i + 1 < all.size() && !all.get(i + 1).watched() ? all.get(i + 1) : null;
    }
    return null;
  }

  static long lastPlayed(Title t) {
    long last = 0;
    for (JSONObject o : t.items) last = Math.max(last, played(o));
    return last;
  }
}
