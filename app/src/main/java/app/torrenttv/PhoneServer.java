package app.torrenttv;

import java.io.*;
import java.net.*;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Collections;

/** A one-page web form for sending a link or .torrent file from a phone. Open only while the QR is shown. */
final class PhoneServer {
  interface Receiver { void got(String link, byte[] torrent); }

  private final ServerSocket socket;
  private final Receiver receiver;
  private final String pin = String.format("%06d", new SecureRandom().nextInt(1000000));
  private int wrong;
  private final String page;

  PhoneServer(Receiver r, boolean forKey) throws IOException {
    receiver = r;
    page = forKey ? KEY_PAGE : PAGE;
    socket = new ServerSocket();
    socket.setReuseAddress(true);
    socket.bind(new InetSocketAddress(8098));
    new Thread(this::serve).start();
  }

  String url() {
    try {
      String fallback = null;
      for (NetworkInterface n : Collections.list(NetworkInterface.getNetworkInterfaces())) {
        if (!n.isUp() || n.isLoopback()) continue;
        for (InetAddress a : Collections.list(n.getInetAddresses())) {
          if (!(a instanceof Inet4Address) || !a.isSiteLocalAddress()) continue;
          String u = "http://" + a.getHostAddress() + ":8098/" + pin;
          // Prefer the real network over a VPN tunnel.
          if (n.getName().startsWith("wlan") || n.getName().startsWith("eth")) return u;
          fallback = u;
        }
      }
      return fallback;
    } catch (SocketException e) { return null; }
  }

  void close() { try { socket.close(); } catch (IOException ignored) { } }

  private void serve() {
    while (!socket.isClosed()) {
      try (Socket s = socket.accept()) {
        s.setSoTimeout(10000);
        handle(new BufferedInputStream(s.getInputStream()), s.getOutputStream());
      } catch (Exception ignored) { }
    }
  }

  private static String line(InputStream in) throws IOException {
    StringBuilder b = new StringBuilder();
    for (int c; (c = in.read()) >= 0 && c != '\n'; ) {
      if (c != '\r') b.append((char) c);
      if (b.length() > 8192) throw new IOException("long header");
    }
    return b.toString();
  }

  private void handle(InputStream in, OutputStream out) throws Exception {
    String[] request = line(in).split(" ");
    int length = 0;
    for (String h = line(in); !h.isEmpty(); h = line(in))
      if (h.toLowerCase().startsWith("content-length:")) length = Integer.parseInt(h.substring(15).trim());
    if (request.length < 2) return;
    if (!request[1].equals("/" + pin)) {
      reply(out, "404 Not Found", "Not found");
      if (++wrong >= 20) close();
      return;
    }
    if (!request[0].equals("POST")) { reply(out, "200 OK", page); return; }
    if (length <= 0 || length > 12 << 20) { reply(out, "413 Too Large", "Too large"); return; }
    byte[] body = new byte[length];
    new DataInputStream(in).readFully(body);
    String link = "";
    byte[] torrent = null;
    for (String part : new String(body, "UTF-8").split("&")) {
      int eq = part.indexOf('=');
      if (eq < 0) continue;
      String key = part.substring(0, eq), value = URLDecoder.decode(part.substring(eq + 1), "UTF-8");
      if (key.equals("link")) link = value.trim();
      if (key.equals("file") && !value.isEmpty()) torrent = Base64.getDecoder().decode(value);
    }
    if (link.isEmpty() && torrent == null) { reply(out, "200 OK", page); return; }
    reply(out, "200 OK", "<meta name=viewport content='width=device-width'><h2>Sent. Look at your TV.</h2>");
    receiver.got(link, torrent);
  }

  private static void reply(OutputStream out, String status, String html) throws IOException {
    byte[] b = html.getBytes("UTF-8");
    out.write(("HTTP/1.1 " + status + "\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: " + b.length
        + "\r\nConnection: close\r\n\r\n").getBytes("UTF-8"));
    out.write(b);
    out.flush();
  }

  private static final String KEY_PAGE = "<!doctype html><meta name=viewport content='width=device-width,initial-scale=1'>"
      + "<title>Movies & TV</title><style>body{font:18px sans-serif;margin:24px;max-width:520px}"
      + "input,button{font:inherit;width:100%;box-sizing:border-box;margin:8px 0;padding:12px}</style>"
      + "<h2>TMDB API key</h2><form method=post><input type=password name=link autocomplete=off placeholder='Paste your API key'>"
      + "<button>Send to TV</button></form>";

  private static final String PAGE = "<!doctype html><meta name=viewport content='width=device-width,initial-scale=1'>"
      + "<title>Movies & TV</title><style>body{font:18px sans-serif;margin:24px;max-width:520px}"
      + "textarea,input,button{font:inherit;width:100%;box-sizing:border-box;margin:8px 0}button{padding:14px}</style>"
      + "<h2>Send to Movies & TV</h2><form method=post id=f><textarea name=link rows=5 placeholder='magnet: or .torrent link'></textarea>"
      + "<p>or choose a .torrent file<input type=file id=p accept='.torrent,application/x-bittorrent'></p>"
      + "<input type=hidden name=file id=d><button>Send to TV</button></form><script>"
      + "p.onchange=function(){var r=new FileReader();r.onload=function(){d.value=r.result.split(',')[1]};"
      + "if(p.files[0])r.readAsDataURL(p.files[0])}</script>";
}
