package app.torrenttv;

import android.graphics.Bitmap;
import android.graphics.Color;
import java.nio.charset.StandardCharsets;

final class Qr {
  static Bitmap bitmap(String text, int px) {
    boolean[][] m = QrCode.encode(text.getBytes(StandardCharsets.UTF_8));
    int n = m.length + 8;
    Bitmap b = Bitmap.createBitmap(n, n, Bitmap.Config.RGB_565);
    for (int y = 0; y < n; y++)
      for (int x = 0; x < n; x++) {
        boolean in = x >= 4 && y >= 4 && x < n - 4 && y < n - 4;
        b.setPixel(x, y, in && m[y - 4][x - 4] ? Color.BLACK : Color.WHITE);
      }
    return Bitmap.createScaledBitmap(b, px, px, false);
  }
}
