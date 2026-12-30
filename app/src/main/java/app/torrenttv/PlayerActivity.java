package app.torrenttv;

import android.app.Activity;
import android.app.PendingIntent;
import android.app.PictureInPictureParams;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.app.AlertDialog;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.media.MediaMetadata;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.util.Rational;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.widget.Toast;
import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
import androidx.media3.common.VideoSize;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.Tracks;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.ui.PlayerView;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.json.JSONArray;
import org.json.JSONObject;

public class PlayerActivity extends Activity {
  private String hash;
  private int file;
  private ExoPlayer player;
  private PlayerView view;
  private TextView stats;
  private boolean active;
  private int generation;
  private MediaSession session;
  private Loading loading;
  private View spinner;
  private AlertDialog warning;
  private boolean started, withoutVpn, asking;
  private final ConnectivityManager.NetworkCallback network = new ConnectivityManager.NetworkCallback() {
    @Override public void onCapabilitiesChanged(Network n, NetworkCapabilities c) { Engine.UI.post(PlayerActivity.this::checkVpn); }
    @Override public void onLost(Network n) { Engine.UI.postDelayed(PlayerActivity.this::checkVpn, 500); }
  };

  private final Runnable tick = new Runnable() {
    int count;
    @Override public void run() {
      if (player == null) return;
      boolean show = !isInPictureInPictureMode()
          && (player.getPlaybackState() != Player.STATE_READY || view.isControllerFullyVisible());
      stats.setVisibility(show && started ? View.VISIBLE : View.GONE);
      if (++count % 5 == 0) save();
      if (!Free.is(hash)) Engine.IO.execute(() -> {
        try {
          JSONObject s = Engine.get(hash);
          String line = Loading.peers(s);
          Engine.UI.post(() -> { stats.setText(line); if (!started) loading.status("Buffering…  " + line); });
        } catch (Exception ignored) { }
      });
      Engine.UI.postDelayed(this, 1000);
    }
  };

  @Override public void onCreate(Bundle state) {
    super.onCreate(state);
    hash = getIntent().getStringExtra("hash");
    file = getIntent().getIntExtra("file", 1);
    getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    FrameLayout root = new FrameLayout(this);
    root.setBackgroundColor(Color.BLACK);
    view = new PlayerView(this);
    view.setShowSubtitleButton(true);
    view.setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER);
    // The controls only come up when a button is pressed, and go at once.
    view.setControllerAutoShow(false);
    view.setControllerAnimationEnabled(false);
    view.setShowNextButton(false);
    view.setShowPreviousButton(false);
    root.addView(view);
    stats = new TextView(this);
    stats.setTextColor(Color.WHITE);
    stats.setTextSize(14);
    stats.setBackgroundColor(0x99000000);
    stats.setPadding(20, 10, 20, 10);
    stats.setText("Connecting…");
    FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.END);
    lp.setMargins(40, 40, 40, 40);
    root.addView(stats, lp);
    spinner = new Ui.Spinner(this);
    spinner.setVisibility(View.GONE);
    root.addView(spinner, new FrameLayout.LayoutParams(Ui.dp(this, 92), Ui.dp(this, 92), Gravity.CENTER));
    loading = new Loading(this);
    loading.setBackgroundColor(Color.BLACK);
    root.addView(loading);
    setContentView(root);
    withoutVpn = getIntent().getBooleanExtra("withoutVpn", false);
  }

  @Override protected void onStart() {
    super.onStart();
    Engine.shown();
    active = true;
    getSystemService(ConnectivityManager.class).registerDefaultNetworkCallback(network);
    load();
  }

  /** Another video was picked while this one was still open, full screen or in the corner. */
  @Override protected void onNewIntent(Intent i) {
    super.onNewIntent(i);
    String nextHash = i.getStringExtra("hash");
    int nextFile = i.getIntExtra("file", 1);
    setIntent(i);
    if (hash.equals(nextHash) && file == nextFile) return;
    close();
    if (!hash.equals(nextHash) && !Free.is(hash)) Engine.drop(hash);
    hash = nextHash;
    file = nextFile;
    withoutVpn = i.getBooleanExtra("withoutVpn", withoutVpn);
    if (active) load();
  }

  /** Stops and asks if the VPN is off and the person hasn't already said to carry on. */
  private boolean checkVpn() {
    if (!active || withoutVpn || Free.is(hash) || !Ui.warnWithoutVpn(this) || Ui.vpnOn(this)) return true;
    if (asking) return false;
    asking = true;
    if (player != null) player.pause();
    if (isInPictureInPictureMode()) { finish(); return false; }
    warning = new AlertDialog.Builder(this).setTitle("Your VPN is off")
        .setMessage("Other people sharing this torrent will be able to see your address.")
        .setCancelable(false)
        .setPositiveButton("Stop playing", (d, w) -> finish())
        .setNeutralButton("Continue anyway", (d, w) -> {
          withoutVpn = true;
          asking = false;
          if (player != null) player.play(); else load();
        }).show();
    return false;
  }

  private void load() {
    started = false;
    JSONObject item = History.get(this, hash);
    JSONObject meta = item.optJSONObject("meta");
    loading.show(meta == null ? item.optString("title") : meta.optString("title"),
        meta == null ? "" : meta.optString("backdrop"));
    loading.status("Connecting…");
    if (!checkVpn()) return;
    String wanted = hash;
    int mine = ++generation;
    if (Free.is(wanted)) {
      // A plain download from the Internet Archive: no engine or torrent involved.
      Engine.IO.execute(() -> {
        try {
          String url = Free.url(wanted.substring(3));
          Engine.UI.post(() -> {
            if (!active || mine != generation) return;
            loading.status("Buffering…");
            start(url, item.optString("title"), new ArrayList<>());
          });
        } catch (Exception e) {
          Engine.UI.post(() -> { if (active && mine == generation) fail("Could not reach the Internet Archive. " + e.getMessage()); });
        }
      });
      return;
    }
    Engine.IO.execute(() -> {
      try {
        Engine.ensure(getApplicationContext());
        JSONObject s = History.load(this, wanted);
        for (int i = 0; i < 60 && Engine.files(s).length() == 0 && mine == generation; i++) {
          Thread.sleep(1000);
          s = Engine.get(wanted);
        }
        JSONArray files = Engine.files(s);
        Engine.UI.post(() -> { if (active && mine == generation) begin(files); });
      } catch (Exception e) {
        Engine.UI.post(() -> { if (active && mine == generation) fail(e.getMessage()); });
      }
    });
  }

  private void begin(JSONArray files) {
    String path = null;
    for (int i = 0; i < files.length(); i++)
      if (files.optJSONObject(i).optInt("id") == file) path = files.optJSONObject(i).optString("path");
    if (path == null) { fail("The file list did not load"); return; }

    // Subtitle files in the torrent whose names match the video (or any, if it is the only video).
    List<MediaItem.SubtitleConfiguration> subs = new ArrayList<>();
    String stem = stem(path);
    int videos = 0;
    for (int i = 0; i < files.length(); i++)
      if (files.optJSONObject(i).optString("path").matches("(?i).*\\.(mp4|mkv|avi|m4v|mov|webm|ts)$")) videos++;
    for (int i = 0; i < files.length(); i++) {
      JSONObject f = files.optJSONObject(i);
      String p = f.optString("path"), low = p.toLowerCase(Locale.US);
      String mime = low.endsWith(".srt") ? MimeTypes.APPLICATION_SUBRIP : low.endsWith(".vtt") ? MimeTypes.TEXT_VTT : null;
      if (mime == null || (videos > 1 && !p.contains(stem))) continue;
      subs.add(new MediaItem.SubtitleConfiguration.Builder(Uri.parse(Engine.streamUrl(hash, f.optInt("id"), p)))
          .setMimeType(mime).setLabel(p.substring(p.lastIndexOf('/') + 1)).build());
    }

    start(Engine.streamUrl(hash, file, path), path, subs);
  }

  private void start(String url, String path, List<MediaItem.SubtitleConfiguration> subs) {
    player = new ExoPlayer.Builder(this).setSeekBackIncrementMs(10000).setSeekForwardIncrementMs(30000).build();
    // Asking for audio focus is what makes whatever else is playing stop.
    player.setAudioAttributes(new AudioAttributes.Builder().setUsage(C.USAGE_MEDIA)
        .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true);
    startSession(path);
    player.addListener(new Player.Listener() {
      @Override public void onEvents(Player p, Player.Events events) {
        tellSession();
        spinner.setVisibility(started && p.getPlaybackState() == Player.STATE_BUFFERING ? View.VISIBLE : View.GONE);
      }
      @Override public void onRenderedFirstFrame() {
        if (started) return;
        started = true;
        loading.setVisibility(View.GONE);
        stats.setVisibility(View.GONE);
        view.hideController();
      }
      @Override public void onPlayWhenReadyChanged(boolean play, int why) {
        if (play) view.hideController();
        // Another app took over the sound while we were in the corner: get out of its way.
        if (!play && why == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS && isInPictureInPictureMode()) finish();
      }
      @Override public void onVideoSizeChanged(VideoSize size) {
        if (canPip()) setPictureInPictureParams(pipParams());
      }
      @Override public void onPlayerError(PlaybackException e) { fail("Playback failed: " + e.getErrorCodeName()); }
      @Override public void onTracksChanged(Tracks t) {
        if (t.containsType(C.TRACK_TYPE_AUDIO) && !t.isTypeSupported(C.TRACK_TYPE_AUDIO))
          Toast.makeText(PlayerActivity.this, "This audio format isn't supported on this box", Toast.LENGTH_LONG).show();
      }
      @Override public void onPlaybackStateChanged(int s) { if (s == Player.STATE_ENDED) finish(); }
    });
    view.setPlayer(player);
    player.setMediaItem(new MediaItem.Builder().setUri(url).setSubtitleConfigurations(subs).build());
    JSONObject item = History.get(this, hash);
    long[] left = Library.progress(item, file);
    JSONObject old = item.optJSONObject("positions");
    if (left[0] == 0 && old != null) left[0] = old.optLong(String.valueOf(file));
    if (left[0] > 30000 && (left[1] == 0 || left[0] < left[1] * 0.93)) player.seekTo(left[0]);
    player.prepare();
    player.play();
    view.requestFocus();
    Engine.UI.removeCallbacks(tick);
    Engine.UI.post(tick);
  }

  // ---- What the box is told, so media buttons and launchers can see what is playing

  private void startSession(String path) {
    session = new MediaSession(this, "Torrent TV");
    Intent back = new Intent(this, PlayerActivity.class).putExtra("hash", hash).putExtra("file", file);
    session.setSessionActivity(PendingIntent.getActivity(this, 0, back,
        PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
    session.setCallback(new MediaSession.Callback() {
      @Override public void onPlay() { if (player != null) player.play(); }
      @Override public void onPause() { if (player != null) player.pause(); }
      @Override public void onStop() { finish(); }
      @Override public void onFastForward() { if (player != null) player.seekForward(); }
      @Override public void onRewind() { if (player != null) player.seekBack(); }
      @Override public void onSeekTo(long ms) { if (player != null) player.seekTo(ms); }
    });
    session.setMetadata(new MediaMetadata.Builder()
        .putString(MediaMetadata.METADATA_KEY_TITLE, stem(path)).build());
    session.setActive(true);
  }

  private void tellSession() {
    if (session == null || player == null) return;
    boolean playing = player.getPlayWhenReady();
    session.setPlaybackState(new PlaybackState.Builder()
        .setActions(PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE | PlaybackState.ACTION_PLAY_PAUSE
            | PlaybackState.ACTION_STOP | PlaybackState.ACTION_FAST_FORWARD | PlaybackState.ACTION_REWIND
            | PlaybackState.ACTION_SEEK_TO)
        .setState(playing ? PlaybackState.STATE_PLAYING : PlaybackState.STATE_PAUSED,
            player.getCurrentPosition(), playing ? 1 : 0)
        .build());
  }

  // ---- Corner window

  private boolean canPip() {
    return getPackageManager().hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE);
  }

  private PictureInPictureParams pipParams() {
    VideoSize v = player == null ? VideoSize.UNKNOWN : player.getVideoSize();
    Rational shape = v.width > 0 && v.height > 0 ? new Rational(v.width, v.height) : new Rational(16, 9);
    // Android refuses windows wider than 2.39:1 or taller than 1:2.39.
    if (shape.floatValue() > 2.38f) shape = new Rational(238, 100);
    if (shape.floatValue() < 0.42f) shape = new Rational(42, 100);
    return new PictureInPictureParams.Builder().setAspectRatio(shape).build();
  }

  /** Home was pressed: keep the video going in a corner. */
  @Override protected void onUserLeaveHint() {
    super.onUserLeaveHint();
    if (player == null || !player.getPlayWhenReady() || !canPip()) return;
    try { enterPictureInPictureMode(pipParams()); }
    catch (RuntimeException e) { /* turned off in the box's settings: it just stops */ }
  }

  @Override public void onPictureInPictureModeChanged(boolean in, Configuration c) {
    super.onPictureInPictureModeChanged(in, c);
    view.setUseController(!in);
    if (in) stats.setVisibility(View.GONE);
  }

  private void close() {
    asking = false;
    if (warning != null) warning.dismiss();
    warning = null;
    spinner.setVisibility(View.GONE);
    generation++;
    save();
    Engine.UI.removeCallbacks(tick);
    if (session != null) session.release();
    session = null;
    if (player != null) player.release();
    player = null;
    view.setPlayer(null);
  }

  private static String stem(String path) {
    String n = path.substring(path.lastIndexOf('/') + 1);
    int dot = n.lastIndexOf('.');
    return dot > 0 ? n.substring(0, dot) : n;
  }

  private void save() {
    if (player == null || !started) return;
    long pos = player.getCurrentPosition(), dur = player.getDuration();
    if (dur == C.TIME_UNSET || dur <= 0) return;
    try {
      JSONObject item = History.get(this, hash);
      if (!item.has("hash")) return;
      JSONObject all = item.optJSONObject("progress");
      if (all == null) all = new JSONObject();
      all.put(String.valueOf(file), new JSONArray().put(pos).put(dur));
      long now = System.currentTimeMillis();
      item.put("progress", all).put("file", file).put("position", pos).put("duration", dur)
          .put("updated", now).put("played", now);
      History.put(this, hash, item);
    } catch (Exception ignored) { }
  }

  private void fail(String why) {
    Toast.makeText(this, String.valueOf(why), Toast.LENGTH_LONG).show();
    finish();
  }

  @Override public boolean dispatchKeyEvent(KeyEvent e) {
    if (player != null && e.getKeyCode() != KeyEvent.KEYCODE_BACK) return view.dispatchKeyEvent(e) || super.dispatchKeyEvent(e);
    return super.dispatchKeyEvent(e);
  }

  @Override public void onBackPressed() {
    if (view.isControllerFullyVisible()) view.hideController(); else super.onBackPressed();
  }

  @Override protected void onStop() {
    super.onStop();
    active = false;
    getSystemService(ConnectivityManager.class).unregisterNetworkCallback(network);
    close();
    if (!Free.is(hash)) Engine.drop(hash);
    Engine.hidden();
    // Stopped while in the corner means the window was closed.
    if (isInPictureInPictureMode()) finish();
  }
}
