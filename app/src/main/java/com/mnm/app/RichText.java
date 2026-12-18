package com.mnm.app;
import android.graphics.*;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.*;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Rich text parser & renderer for Nortix Talk+ messages:
 * - ||spoiler|| (interactive tap-to-reveal mask)
 * - __underline__
 * - ~~strikethrough~~
 * - **bold**
 * - *italic*
 * - `monospace`
 * - [label](https://...) named links + bare URLs
 */
final class RichText {
  static final Set<String> REVEALED = Collections.synchronizedSet(new HashSet<>());

  static final Pattern TOKEN_RE = Pattern.compile(
    "(\\|\\|[\\s\\S]+?\\|\\||__[\\s\\S]+?__|~~[\\s\\S]+?~~|\\*\\*[\\s\\S]+?\\*\\*|`[^`\\n]+`|\\[[^\\]]+\\]\\(https?://[^\\s)]+\\)|\\*[^*\\n]+\\*)"
  );

  static final class SpoilerSpan extends ReplacementSpan {
    final String key;
    final Runnable onReveal;
    SpoilerSpan(String key, Runnable onReveal) {
      this.key = key;
      this.onReveal = onReveal;
    }
    boolean isRevealed() { return REVEALED.contains(key); }
    void reveal() { REVEALED.add(key); if (onReveal != null) onReveal.run(); }

    @Override public int getSize(Paint paint, CharSequence text, int start, int end, Paint.FontMetricsInt fm) {
      if (fm != null) {
        Paint.FontMetricsInt p = paint.getFontMetricsInt();
        fm.ascent = p.ascent; fm.descent = p.descent; fm.top = p.top; fm.bottom = p.bottom;
      }
      return Math.round(paint.measureText(text, start, end) + paint.getTextSize() * 0.35f);
    }

    @Override public void draw(Canvas cv, CharSequence text, int start, int end, float x, int top, int y, int bottom, Paint paint) {
      float w = paint.measureText(text, start, end) + paint.getTextSize() * 0.35f;
      Paint.FontMetrics fm = paint.getFontMetrics();
      RectF r = new RectF(x, y + fm.ascent - 2f, x + w, y + fm.descent + 2f);
      float rad = paint.getTextSize() * 0.28f;
      if (isRevealed()) {
        int old = paint.getColor();
        paint.setColor(0x24FFFFFF);
        cv.drawRoundRect(r, rad, rad, paint);
        paint.setColor(old);
        cv.drawText(text, start, end, x + paint.getTextSize() * 0.175f, y, paint);
      } else {
        int old = paint.getColor();
        paint.setColor(0xFF5E636B);
        cv.drawRoundRect(r, rad, rad, paint);
        // Draw subtle particle dots inside spoiler pill
        paint.setColor(0x88CFD4DC);
        float step = Math.max(8f, paint.getTextSize() * 0.42f);
        for (float dx = r.left + step * 0.6f; dx < r.right - 4f; dx += step) {
          float dy = r.centerY() + ((((int) dx) % 3) - 1) * (r.height() * 0.18f);
          cv.drawCircle(dx, dy, Math.max(1.5f, paint.getTextSize() * 0.065f), paint);
        }
        paint.setColor(old);
      }
    }
  }

  static final class SpoilerClickSpan extends ClickableSpan {
    final SpoilerSpan target;
    SpoilerClickSpan(SpoilerSpan t) { target = t; }
    @Override public void onClick(android.view.View widget) { target.reveal(); widget.invalidate(); }
    @Override public void updateDrawState(android.text.TextPaint ds) { ds.setUnderlineText(false); }
  }

  static SpannableStringBuilder parse(String raw, String msgKey, Runnable onUpdate) {
    SpannableStringBuilder out = new SpannableStringBuilder();
    int[] counter = {0};
    String src = raw == null ? "" : raw.replace("\r\n", "\n");
    String key = msgKey == null ? "p" : msgKey;
    String[] lines = src.split("\n", -1);
    int i = 0;
    while (i < lines.length) {
      String line = lines[i];
      if (line.trim().startsWith("```")) {
        int end = i + 1;
        while (end < lines.length && !lines[end].trim().startsWith("```")) end++;
        if (end < lines.length) {
          int st = out.length();
          for (int k = i + 1; k < end; k++) {
            if (k > i + 1) out.append('\n');
            out.append(lines[k]);
          }
          if (out.length() > st) {
            out.setSpan(new TypefaceSpan("monospace"), st, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            out.setSpan(new BackgroundColorSpan(0x33000000), st, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
          }
          i = end + 1;
          if (i < lines.length) out.append('\n');
          continue;
        }
      }
      int st = out.length();
      if (line.matches("^#{1,3}\\s+.*")) {
        int lvl = 0;
        while (lvl < line.length() && line.charAt(lvl) == '#') lvl++;
        String body = line.substring(lvl).trim();
        appendParsed(out, body, key, counter, onUpdate);
        if (out.length() > st) {
          out.setSpan(new StyleSpan(Typeface.BOLD), st, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
          float scale = lvl == 1 ? 1.28f : (lvl == 2 ? 1.16f : 1.08f);
          out.setSpan(new RelativeSizeSpan(scale), st, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
      } else if (line.matches("^\\s*>\\s?.*")) {
        String body = line.replaceFirst("^\\s*>\\s?", "");
        appendParsed(out, body, key, counter, onUpdate);
        if (out.length() > st) {
          out.setSpan(new QuoteSpan(0xFF3FF0A8), st, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
          out.setSpan(new LeadingMarginSpan.Standard(20), st, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
      } else if (line.matches("^\\s*[-*+]\\s+.*")) {
        String body = line.replaceFirst("^\\s*[-*+]\\s+", "");
        out.append("• ");
        appendParsed(out, body, key, counter, onUpdate);
      } else if (line.matches("^\\s*\\d+[.)]\\s+.*")) {
        String num = line.replaceFirst("^\\s*(\\d+[.)])\\s+.*", "$1");
        String body = line.replaceFirst("^\\s*\\d+[.)]\\s+", "");
        out.append(num).append(' ');
        appendParsed(out, body, key, counter, onUpdate);
      } else {
        appendParsed(out, line, key, counter, onUpdate);
      }
      i++;
      if (i < lines.length) out.append('\n');
    }
    applyBareLinks(out);
    return out;
  }

  private static void appendParsed(SpannableStringBuilder out, String s, String msgKey, int[] counter, Runnable onUpdate) {
    Matcher m = TOKEN_RE.matcher(s);
    int last = 0;
    while (m.find()) {
      if (m.start() > last) out.append(s.substring(last, m.start()));
      String tok = m.group();
      int st = out.length();
      if (tok.startsWith("||") && tok.endsWith("||") && tok.length() > 4) {
        String key = msgKey + "#" + (counter[0]++);
        String inner = tok.substring(2, tok.length() - 2);
        if (REVEALED.contains(key)) {
          appendParsed(out, inner, msgKey, counter, onUpdate);
          if (out.length() > st) {
            out.setSpan(new BackgroundColorSpan(0x22FFFFFF), st, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
          }
        } else {
          out.append(stripMarkers(inner));
          if (out.length() > st) {
            SpoilerSpan sp = new SpoilerSpan(key, onUpdate);
            out.setSpan(sp, st, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            out.setSpan(new SpoilerClickSpan(sp), st, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
          }
        }
      } else if (tok.startsWith("__") && tok.endsWith("__") && tok.length() > 4) {
        appendParsed(out, tok.substring(2, tok.length() - 2), msgKey, counter, onUpdate);
        if (out.length() > st) out.setSpan(new UnderlineSpan(), st, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
      } else if (tok.startsWith("~~") && tok.endsWith("~~") && tok.length() > 4) {
        appendParsed(out, tok.substring(2, tok.length() - 2), msgKey, counter, onUpdate);
        if (out.length() > st) out.setSpan(new StrikethroughSpan(), st, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
      } else if (tok.startsWith("**") && tok.endsWith("**") && tok.length() > 4) {
        appendParsed(out, tok.substring(2, tok.length() - 2), msgKey, counter, onUpdate);
        if (out.length() > st) out.setSpan(new StyleSpan(Typeface.BOLD), st, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
      } else if (tok.startsWith("`") && tok.endsWith("`") && tok.length() > 2) {
        out.append(tok.substring(1, tok.length() - 1));
        if (out.length() > st) {
          out.setSpan(new TypefaceSpan("monospace"), st, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
          out.setSpan(new BackgroundColorSpan(0x33000000), st, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
      } else if (tok.startsWith("[")) {
        int sep = tok.indexOf("](");
        if (sep > 1 && tok.endsWith(")")) {
          String lbl = tok.substring(1, sep);
          String url = tok.substring(sep + 2, tok.length() - 1);
          out.append(lbl);
          if (out.length() > st) {
            out.setSpan(new ChatActivity.LinkSpan(url), st, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            out.setSpan(new StyleSpan(Typeface.BOLD), st, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
          }
        } else {
          out.append(tok);
        }
      } else if (tok.startsWith("*") && tok.endsWith("*") && tok.length() > 2) {
        appendParsed(out, tok.substring(1, tok.length() - 1), msgKey, counter, onUpdate);
        if (out.length() > st) out.setSpan(new StyleSpan(Typeface.ITALIC), st, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
      } else {
        out.append(tok);
      }
      last = m.end();
    }
    if (last < s.length()) out.append(s.substring(last));
  }

  static String stripMarkers(String s) {
    if (s == null) return "";
    return s.replace("||", "").replace("__", "").replace("~~", "").replace("**", "").replace("`", "");
  }

  private static void applyBareLinks(SpannableStringBuilder sb) {
    String text = sb.toString();
    Matcher mt = ChatActivity.URL_RE.matcher(text);
    while (mt.find()) {
      int st = mt.start(), en = mt.end();
      while (en > st && ".,;:!?)]}\u00bb\"'".indexOf(text.charAt(en - 1)) >= 0) en--;
      if (en <= st) continue;
      if (sb.getSpans(st, en, ChatActivity.LinkSpan.class).length > 0) continue;
      if (sb.getSpans(st, en, SpoilerSpan.class).length > 0) continue;
      sb.setSpan(new ChatActivity.LinkSpan(text.substring(st, en)), st, en, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    }
  }
}
