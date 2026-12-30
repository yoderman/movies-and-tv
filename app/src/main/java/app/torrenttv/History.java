package app.torrenttv;

import android.content.Context;
import android.content.SharedPreferences;
import java.io.*;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONException;
import org.json.JSONObject;

/** One JSON object per torrent, keyed by info hash. Uploaded .torrent files are kept alongside. */
final class History {
  private static SharedPreferences prefs(Context c) { return c.getSharedPreferences("history", Context.MODE_PRIVATE); }

  static JSONObject get(Context c, String hash) {
    try { return new JSONObject(prefs(c).getString(hash, "{}")); } catch (JSONException e) { return new JSONObject(); }
  }

  static void put(Context c, String hash, JSONObject item) {
    prefs(c).edit().putString(hash, item.toString()).apply();
  }

  static List<JSONObject> all(Context c) {
    List<JSONObject> list = new ArrayList<>();
    for (String hash : prefs(c).getAll().keySet()) list.add(get(c, hash));
    list.sort((a, b) -> Long.compare(b.optLong("updated"), a.optLong("updated")));
    return list;
  }

  static File torrentFile(Context c, String hash) { return new File(c.getFilesDir(), hash + ".torrent"); }

  static void remove(Context c, String hash) {
    torrentFile(c, hash).delete();
    prefs(c).edit().remove(hash).apply();
  }

  /** Adds the saved torrent back into the engine. */
  static JSONObject load(Context c, String hash) throws Exception {
    File f = torrentFile(c, hash);
    if (f.exists()) return Engine.upload(Engine.readAll(new FileInputStream(f), 8 << 20));
    return Engine.add(get(c, hash).getString("link"));
  }
}
