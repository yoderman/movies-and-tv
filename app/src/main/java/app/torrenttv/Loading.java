package app.torrenttv;

import android.content.Context;
import android.view.Gravity;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Spinner, title and progress line over the title's backdrop. */
final class Loading extends FrameLayout {
  private final ImageView art;
  private final TextView title, status;

  Loading(Context c) {
    super(c);
    art = new ImageView(c);
    art.setScaleType(ImageView.ScaleType.CENTER_CROP);
    art.setAlpha(0.3f);
    addView(art, new LayoutParams(-1, -1));
    LinearLayout middle = new LinearLayout(c);
    middle.setOrientation(LinearLayout.VERTICAL);
    middle.setGravity(Gravity.CENTER);
    middle.addView(new Ui.Spinner(c), new LinearLayout.LayoutParams(Ui.dp(c, 92), Ui.dp(c, 92)));
    title = Ui.text(c, "", 22, Ui.INK, true);
    title.setGravity(Gravity.CENTER);
    title.setPadding(Ui.dp(c, 40), Ui.dp(c, 18), Ui.dp(c, 40), Ui.dp(c, 6));
    middle.addView(title);
    status = Ui.text(c, "", 14, Ui.DIM, false);
    status.setGravity(Gravity.CENTER);
    middle.addView(status);
    addView(middle, new LayoutParams(-1, -1));
  }

  void show(String name, String backdrop) {
    title.setText(name);
    status.setText("Finding peers…");
    art.setImageDrawable(null);
    art.setTag(null);
    Tmdb.show(art, backdrop, "w780");
    setVisibility(VISIBLE);
  }

  void status(String s) { status.setText(s); }

  static String peers(org.json.JSONObject s) {
    return String.format(java.util.Locale.US, "%.1f MB/s  •  %d of %d peers",
        s.optDouble("download_speed", 0) / 1048576, s.optInt("active_peers"), s.optInt("total_peers"));
  }
}
