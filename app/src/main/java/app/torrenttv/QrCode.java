package app.torrenttv;

/** Small QR encoder: byte mode, error level L, versions 1 to 4 (up to 78 bytes). */
final class QrCode {
  static boolean[][] encode(byte[] data) {
    int[] dataWords = {19, 34, 55, 80}, eccWords = {7, 10, 15, 20};
    int v = 0;
    while (v < 4 && data.length > dataWords[v] - 2) v++;
    if (v == 4) throw new IllegalArgumentException("too long");
    int n = dataWords[v], e = eccWords[v], size = 21 + 4 * v;

    StringBuilder bits = new StringBuilder("0100");
    append(bits, data.length, 8);
    for (byte b : data) append(bits, b & 255, 8);
    for (int i = 0; i < 4 && bits.length() < n * 8; i++) bits.append('0');
    while (bits.length() % 8 != 0) bits.append('0');
    for (int pad = 0; bits.length() < n * 8; pad++) append(bits, pad % 2 == 0 ? 0xEC : 0x11, 8);
    int[] words = new int[n + e];
    for (int i = 0; i < n; i++) words[i] = Integer.parseInt(bits.substring(i * 8, i * 8 + 8), 2);

    // Reed-Solomon over GF(256)
    int[] gen = new int[e];
    gen[e - 1] = 1;
    for (int i = 0, root = 1; i < e; i++, root = mul(root, 2))
      for (int j = 0; j < e; j++) gen[j] = mul(gen[j], root) ^ (j + 1 < e ? gen[j + 1] : 0);
    int[] rem = new int[e];
    for (int i = 0; i < n; i++) {
      int f = words[i] ^ rem[0];
      System.arraycopy(rem, 1, rem, 0, e - 1);
      rem[e - 1] = 0;
      for (int j = 0; j < e; j++) rem[j] ^= mul(gen[j], f);
    }
    System.arraycopy(rem, 0, words, n, e);

    boolean[][] m = new boolean[size][size], used = new boolean[size][size];
    for (int i = 0; i < size; i++) { set(m, used, 6, i, i % 2 == 0); set(m, used, i, 6, i % 2 == 0); }
    int[][] finders = {{3, 3}, {size - 4, 3}, {3, size - 4}};
    for (int[] c : finders)
      for (int y = -4; y <= 4; y++)
        for (int x = -4; x <= 4; x++) {
          int d = Math.max(Math.abs(x), Math.abs(y)), px = c[0] + x, py = c[1] + y;
          if (px >= 0 && px < size && py >= 0 && py < size) set(m, used, px, py, d != 2 && d != 4);
        }
    if (v > 0)
      for (int y = -2; y <= 2; y++)
        for (int x = -2; x <= 2; x++)
          set(m, used, size - 7 + x, size - 7 + y, Math.max(Math.abs(x), Math.abs(y)) != 1);
    format(m, used, size);

    int bit = 0;
    for (int right = size - 1; right >= 1; right -= 2) {
      if (right == 6) right = 5;
      for (int i = 0; i < size; i++) {
        for (int j = 0; j < 2; j++) {
          int x = right - j, y = ((right + 1) & 2) == 0 ? size - 1 - i : i;
          if (used[y][x]) continue;
          boolean dark = bit < words.length * 8 && ((words[bit / 8] >>> (7 - bit % 8)) & 1) != 0;
          bit++;
          m[y][x] = dark ^ ((x + y) % 2 == 0); // mask 0
        }
      }
    }
    return m;
  }

  private static void format(boolean[][] m, boolean[][] used, int size) {
    int data = 1 << 3, rem = data; // level L, mask 0
    for (int i = 0; i < 10; i++) rem = (rem << 1) ^ ((rem >>> 9) * 0x537);
    int f = (data << 10 | rem) ^ 0x5412;
    for (int i = 0; i <= 5; i++) set(m, used, 8, i, (f >>> i & 1) != 0);
    set(m, used, 8, 7, (f >>> 6 & 1) != 0);
    set(m, used, 8, 8, (f >>> 7 & 1) != 0);
    set(m, used, 7, 8, (f >>> 8 & 1) != 0);
    for (int i = 9; i < 15; i++) set(m, used, 14 - i, 8, (f >>> i & 1) != 0);
    for (int i = 0; i < 8; i++) set(m, used, size - 1 - i, 8, (f >>> i & 1) != 0);
    for (int i = 8; i < 15; i++) set(m, used, 8, size - 15 + i, (f >>> i & 1) != 0);
    set(m, used, 8, size - 8, true);
  }

  private static void set(boolean[][] m, boolean[][] used, int x, int y, boolean dark) { m[y][x] = dark; used[y][x] = true; }

  private static void append(StringBuilder b, int value, int count) {
    for (int i = count - 1; i >= 0; i--) b.append((value >>> i) & 1);
  }

  private static int mul(int a, int b) {
    int r = 0;
    for (int i = 7; i >= 0; i--) {
      r = (r << 1) ^ ((r >>> 7) * 0x11D);
      r ^= ((b >>> i) & 1) * a;
    }
    return r;
  }
}
