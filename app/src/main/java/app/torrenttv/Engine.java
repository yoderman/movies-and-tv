package app.torrenttv;

import android.content.Context;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import java.io.*;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONArray;
import org.json.JSONObject;

/** Runs the bundled TorrServer on localhost and talks to its HTTP API. Blocking calls: use IO. */
final class Engine {
  static final int PORT = 8097;
  static final String BASE = "http://127.0.0.1:" + PORT;
  static final ExecutorService IO = Executors.newCachedThreadPool();
  static final Handler UI = new Handler(Looper.getMainLooper());
  private static Process process;
  private static int visible;
  private static final Runnable STOP = Engine::stop;

  static synchronized void ensure(Context c) throws IOException {
    if (process != null && process.isAlive() && ping()) return;
    stop();
    File bin = new File(c.getApplicationInfo().nativeLibraryDir, "libtorrserver.so");
    File dir = new File(c.getFilesDir(), "engine");
    dir.mkdirs();
    ProcessBuilder b = new ProcessBuilder(bin.getPath(), "-p", String.valueOf(PORT), "-i", "127.0.0.1", "-d", dir.getPath());
    b.directory(dir);
    b.environment().put("HOME", dir.getPath());
    b.environment().put("TMPDIR", c.getCacheDir().getPath());
    b.redirectErrorStream(true);
    b.redirectOutput(new File(c.getCacheDir(), "engine.log"));
    process = b.start();
    for (int i = 0; i < 100; i++) {
      if (ping()) { quiet(); return; }
      if (!process.isAlive()) break;
      try { Thread.sleep(200); } catch (InterruptedException e) { throw new InterruptedIOException(); }
    }
    stop();
    throw new IOException("The torrent engine did not start");
  }

  /** The engine is private to this app, so it should not announce itself on the network. */
  private static void quiet() {
    try {
      JSONObject sets = new JSONObject(post("/settings", "application/json", "{\"action\":\"get\"}".getBytes("UTF-8")));
      if (!sets.optBoolean("EnableBonjour")) return;
      sets.put("EnableBonjour", false);
      post("/settings", "application/json",
          new JSONObject().put("action", "set").put("sets", sets).toString().getBytes("UTF-8"));
    } catch (Exception ignored) { }
  }

  static synchronized void stop() {
    if (process != null) process.destroy();
    process = null;
  }

  /** The engine is stopped a little after the app leaves the screen, so nothing keeps seeding. */
  static void shown() { visible++; UI.removeCallbacks(STOP); }
  static void hidden() { if (--visible <= 0) UI.postDelayed(STOP, 60000); }

  private static boolean ping() {
    try {
      HttpURLConnection c = (HttpURLConnection) new URL(BASE + "/echo").openConnection();
      c.setConnectTimeout(500);
      c.setReadTimeout(1000);
      int code = c.getResponseCode();
      c.disconnect();
      return code == 200;
    } catch (IOException e) { return false; }
  }

  private static String post(String path, String type, byte[] body) throws IOException {
    HttpURLConnection c = (HttpURLConnection) new URL(BASE + path).openConnection();
    c.setConnectTimeout(5000);
    c.setReadTimeout(40000);
    c.setDoOutput(true);
    c.setRequestProperty("Content-Type", type);
    try (OutputStream o = c.getOutputStream()) { o.write(body); }
    int code = c.getResponseCode();
    InputStream in = code < 400 ? c.getInputStream() : c.getErrorStream();
    String s = in == null ? "" : new String(readAll(in, 8 << 20), "UTF-8");
    if (code >= 400) throw new IOException("Engine error " + code + " " + s);
    return s;
  }

  static byte[] readAll(InputStream in, int max) throws IOException {
    try (InputStream i = in; ByteArrayOutputStream o = new ByteArrayOutputStream()) {
      byte[] buf = new byte[16384];
      for (int n; (n = i.read(buf)) > 0; ) {
        o.write(buf, 0, n);
        if (o.size() > max) throw new IOException("File is too large");
      }
      return o.toByteArray();
    }
  }

  private static JSONObject call(JSONObject req) throws Exception {
    String s = post("/torrents", "application/json", req.toString().getBytes("UTF-8"));
    return s.trim().startsWith("{") ? new JSONObject(s) : new JSONObject();
  }

  static JSONObject add(String link) throws Exception {
    return call(new JSONObject().put("action", "add").put("link", link));
  }

  static JSONObject upload(byte[] torrent) throws Exception {
    String edge = "----torrenttv" + System.nanoTime();
    ByteArrayOutputStream o = new ByteArrayOutputStream();
    o.write(("--" + edge + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"a.torrent\"\r\n"
        + "Content-Type: application/x-bittorrent\r\n\r\n").getBytes("UTF-8"));
    o.write(torrent);
    o.write(("\r\n--" + edge + "--\r\n").getBytes("UTF-8"));
    String s = post("/torrent/upload", "multipart/form-data; boundary=" + edge, o.toByteArray()).trim();
    if (!s.startsWith("{")) throw new IOException("That is not a valid .torrent file");
    return new JSONObject(s);
  }

  static JSONObject get(String hash) throws Exception {
    return call(new JSONObject().put("action", "get").put("hash", hash));
  }

  static void drop(String hash) {
    IO.execute(() -> {
      try { call(new JSONObject().put("action", "drop").put("hash", hash)); } catch (Exception ignored) { }
    });
  }

  static String streamUrl(String hash, int id, String path) {
    String name = path.substring(path.lastIndexOf('/') + 1);
    return BASE + "/stream/" + Uri.encode(name) + "?link=" + hash + "&index=" + id + "&play";
  }

  static JSONArray files(JSONObject status) {
    JSONArray a = status.optJSONArray("file_stats");
    return a == null ? new JSONArray() : a;
  }
}
