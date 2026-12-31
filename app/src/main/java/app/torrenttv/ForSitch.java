package app.torrenttv;

import android.content.Context;
import android.util.Base64;
import android.widget.Toast;
import java.io.*;
import java.util.Map;
import org.json.JSONObject;

/**
 * Writes the watch history and TMDB key to "export.json" in this app's external files folder, where only adb and this
 * app can reach it, so that they can be copied into Sitch.
 */
final class ForSitch {
  private ForSitch() {}

  static void save(Context c) {
    File dir = c.getExternalFilesDir(null);
    if (dir == null) return;
    try {
      JSONObject history = new JSONObject(), torrents = new JSONObject();
      for (Map.Entry<String, ?> e : c.getSharedPreferences("history", 0).getAll().entrySet()) {
        history.put(e.getKey(), String.valueOf(e.getValue()));
        File f = History.torrentFile(c, e.getKey());
        if (f.exists()) torrents.put(e.getKey(),
            Base64.encodeToString(Engine.readAll(new FileInputStream(f), 8 << 20), Base64.NO_WRAP));
      }
      JSONObject all = new JSONObject().put("history", history).put("torrents", torrents).put("tmdb", Tmdb.key(c))
          .put("vpnWarn", c.getSharedPreferences("settings", 0).getBoolean("vpnWarn", true));
      try (OutputStream o = new FileOutputStream(new File(dir, "export.json"))) { o.write(all.toString().getBytes("UTF-8")); }
      Toast.makeText(c, "Saved for Sitch: " + history.length() + " history items"
          + (Tmdb.key(c).isEmpty() ? "" : " and the TMDB key"), Toast.LENGTH_LONG).show();
    } catch (Exception x) {
      Toast.makeText(c, "Couldn’t save the copy for Sitch", Toast.LENGTH_LONG).show();
    }
  }
}
