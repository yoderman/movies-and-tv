package app.torrenttv;

import android.content.Context;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.view.View;
import android.widget.TextView;

/** The launcher's colors and shapes. */
final class Ui {
  static final int INK = 0xfff6f3ee, DIM = 0xffc3b8d6, ACCENT = 0xffb9a4f5, DARK = 0xff241a3a, LINE = 0x1fffffff;

  static int dp(Context c, float v) { return Math.round(v * c.getResources().getDisplayMetrics().density); }

  static TextView text(Context c, String s, float size, int color, boolean bold) {
    TextView t = new TextView(c);
    t.setText(s);
    t.setTextSize(size);
    t.setTextColor(color);
    t.setTypeface(android.graphics.Typeface.create("sans-serif" + (bold ? "-medium" : ""), android.graphics.Typeface.NORMAL));
    return t;
  }

  static GradientDrawable box(Context c, int color, float radius) {
    GradientDrawable d = new GradientDrawable();
    d.setColor(color);
    d.setCornerRadius(dp(c, radius));
    return d;
  }

  static Drawable page() {
    return new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[] {0xff3b2d52, 0xff1c1522});
  }

  /** A background that gets the launcher's lavender highlight when focused. */
  static Drawable focusable(Context c, int normal, float radius) {
    GradientDrawable on = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[] {0x30b9a4f5, 0x8cb9a4f5});
    on.setCornerRadius(dp(c, radius));
    on.setStroke(dp(c, 2), ACCENT);
    StateListDrawable s = new StateListDrawable();
    s.addState(new int[] {android.R.attr.state_focused}, on);
    s.addState(new int[0], box(c, normal, radius));
    return s;
  }

  static Drawable ring(Context c) {
    GradientDrawable on = new GradientDrawable();
    on.setStroke(dp(c, 3), ACCENT);
    on.setCornerRadius(dp(c, 7));
    StateListDrawable s = new StateListDrawable();
    s.addState(new int[] {android.R.attr.state_focused}, on);
    return s;
  }

  static boolean vpnOn(Context c) {
    ConnectivityManager m = c.getSystemService(ConnectivityManager.class);
    Network n = m.getActiveNetwork();
    NetworkCapabilities caps = n == null ? null : m.getNetworkCapabilities(n);
    return caps != null && caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN);
  }

  static boolean warnWithoutVpn(Context c) { return c.getSharedPreferences("settings", 0).getBoolean("vpnWarn", true); }

  static void openVpn(Context c) {
    Intent i = c.getPackageManager().getLeanbackLaunchIntentForPackage("ch.protonvpn.android");
    if (i == null) i = c.getPackageManager().getLaunchIntentForPackage("ch.protonvpn.android");
    if (i == null) i = new Intent(android.provider.Settings.ACTION_VPN_SETTINGS);
    try { c.startActivity(i); } catch (RuntimeException ignored) { }
  }

  /** The loading ring: a comet of light going round. */
  static final class Spinner extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF box = new RectF();

    Spinner(Context c) { super(c); }

    @Override protected void onDraw(Canvas canvas) {
      float w = dp(getContext(), 5), r = Math.min(getWidth(), getHeight()) / 2f - w;
      float x = getWidth() / 2f, y = getHeight() / 2f;
      long now = android.os.SystemClock.uptimeMillis();
      box.set(x - r, y - r, x + r, y + r);
      paint.setStyle(Paint.Style.STROKE);
      paint.setStrokeWidth(w);
      paint.setStrokeCap(Paint.Cap.ROUND);
      paint.setColor(0x26ffffff);
      canvas.drawCircle(x, y, r, paint);
      float head = (now % 1100) * 360f / 1100;
      for (int i = 0; i < 24; i++) {
        paint.setColor(Color.argb(255 * (i + 1) / 24, 0xb9, 0xa4, 0xf5));
        canvas.drawArc(box, head - (24 - i) * 9, 9.5f, false, paint);
      }
      postInvalidateOnAnimation();
    }
  }
}
