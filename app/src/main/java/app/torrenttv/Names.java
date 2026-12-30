package app.torrenttv;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Turns a release name such as "Some.Show.S02E03.1080p.WEB.mkv" into something to search for. */
final class Names {
  final String title;
  final int year;       // 0 if none
  final boolean tv;

  private Names(String title, int year, boolean tv) { this.title = title; this.year = year; this.tv = tv; }

  private static final Pattern EPISODE = Pattern.compile("(?i)\\b(s\\d{1,2}( ?e\\d{1,3})?|\\d{1,2}x\\d{2}|season ?\\d{1,2}|complete series)\\b");
  private static final Pattern YEAR = Pattern.compile("\\b(19\\d\\d|20\\d\\d)\\b");
  private static final Pattern JUNK = Pattern.compile("(?i)\\b(480p|576p|720p|1080p|2160p|4k|uhd|hdr|bluray|blu ray|brrip|bdrip|webrip|web dl|webdl|web|hdtv|dvdrip|remux|x264|x265|h ?264|h ?265|hevc|av1|xvid|aac|ac3|ddp?5? ?1|remastered|extended|proper|repack|multi)\\b");

  private static final Pattern SE = Pattern.compile("(?i)\\bs(\\d{1,2})[ ._-]?e(\\d{1,3})(?!\\d)");
  private static final Pattern CROSS = Pattern.compile("(?i)\\b(\\d{1,2})x(\\d{2})\\b");
  private static final Pattern SEASON = Pattern.compile("(?i)(?:\\bseason[ ._-]?|\\bs)(\\d{1,2})(?!\\d)");
  private static final Pattern NUMBER = Pattern.compile("(?i)(?:^|[ ._-])(?:e|ep|episode)[ ._-]?(\\d{1,3})(?!\\d)|^(\\d{1,3})(?=[ ._-])");

  /** {season, episode} read from a file path, or null. */
  static int[] episode(String path) {
    if (path == null) return null;
    String file = path.substring(path.lastIndexOf('/') + 1);
    for (Pattern p : new Pattern[] {SE, CROSS}) {
      Matcher m = p.matcher(file);
      if (m.find()) return new int[] {Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2))};
    }
    Matcher s = SEASON.matcher(path), n = NUMBER.matcher(file);
    if (s.find() && n.find())
      return new int[] {Integer.parseInt(s.group(1)), Integer.parseInt(n.group(1) != null ? n.group(1) : n.group(2))};
    return null;
  }

  static Names parse(String raw) {
    String s = raw == null ? "" : raw;
    s = s.substring(s.lastIndexOf('/') + 1);
    s = s.replaceAll("(?i)\\.(mp4|m4v|mkv|webm|avi|mov|ts|m2ts|mpg|mpeg|torrent)$", "");
    s = s.replaceFirst("^\\s*\\[[^\\]]*\\]", "").replaceFirst("(?i)^\\s*www\\.\\S+\\s*-\\s*", "");
    s = s.replaceAll("[._\\[\\](){}]+", " ").replaceAll("\\s+", " ").trim();
    int end = s.length();
    boolean tv = false;
    Matcher m = EPISODE.matcher(s);
    if (m.find()) { tv = true; end = m.start(); }
    int year = 0;
    // The last year that isn't the whole start of the name, so "1917 2019" and "2001 A Space Odyssey 1968" work.
    Matcher y = YEAR.matcher(s);
    while (y.find())
      if (y.start() > 0 && y.start() <= end) { year = Integer.parseInt(y.group()); }
    if (year != 0) end = Math.min(end, s.lastIndexOf(String.valueOf(year), end));
    Matcher j = JUNK.matcher(s);
    if (j.find() && j.start() > 0) end = Math.min(end, j.start());
    String title = s.substring(0, end).replaceAll("[\\s\\-:]+$", "").trim();
    return new Names(title.isEmpty() ? s : title, year, tv);
  }
}
