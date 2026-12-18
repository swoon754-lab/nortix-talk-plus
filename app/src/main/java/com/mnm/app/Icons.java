package com.mnm.app;
import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ReplacementSpan;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import androidx.appcompat.content.res.AppCompatResources;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** StrelaTech Vector Icons (https://github.com/StrelaTech/icons, MIT License) + inline text glyph renderer. */
public class Icons extends View {
  static final int PLUS=0, SEND=1, FIRE=2, IMAGE=3, VIDEO=4, CLIP=5, MIC=6, SMILE=7, BACK=8, PHONE=9,
    MORE=10, CLOSE=11, MICOFF=12, SPEAKER=13, SPKOFF=14, HANGUP=15, FLIP=16, REPLY=17, CAMOFF=18, GEAR=19,
    CHECK=20, PLAY=21, PAUSE=22, NEXT=23, PREV=24, HEART=25, HEARTF=26, CAMERA=27, BRUSH=28, UNDO=29, ROTATE=30,
    BLUETOOTH=31, WIFI=32, USER=33, USERS=34, SEARCH=35, LOCK=36, KEY=37, SHIELD=38, BELL=39, BELL_OFF=40,
    BOOKMARK=41, FOLDER=42, TRASH=43, SHARE=44, LINK=45, SERVER=46, SMARTPHONE=47, MONITOR=48, GLOBE=49,
    INFO=50, ALERT=51, TIMER=52, CLOCK=53, POWER=54, DOWNLOAD=55, UPLOAD=56, SUN=57, MOON=58, CHAT=59,
    GIFT=60, STAR=61, EYE=62, TAG=63, QR=64, COPY=65, ACTIVITY=66, CLOUD=67, ARROW_RIGHT=68;

  int kind; int color;
  Icons(Context c,int kind,int color){ super(c); this.kind=kind; this.color=color; }
  void setColor(int c){ color=c; invalidate(); }
  void setKind(int k){ kind=k; invalidate(); }

  static int resOf(int k){
    switch(k){
      case PLUS: return R.drawable.ic_st_plus;
      case SEND: return R.drawable.ic_st_send;
      case FIRE: return R.drawable.ic_st_zap_f;
      case IMAGE: return R.drawable.ic_st_image;
      case VIDEO: return R.drawable.ic_st_video;
      case CLIP: return R.drawable.ic_st_file;
      case MIC: return R.drawable.ic_st_mic;
      case SMILE: return R.drawable.ic_st_smile;
      case BACK: return R.drawable.ic_st_arrow_left;
      case PHONE: case HANGUP: return R.drawable.ic_st_phone;
      case MORE: return R.drawable.ic_st_more;
      case CLOSE: return R.drawable.ic_st_close;
      case MICOFF: return R.drawable.ic_st_mic_off;
      case SPEAKER: return R.drawable.ic_st_volume;
      case SPKOFF: return R.drawable.ic_st_volume_off;
      case FLIP: case ROTATE: return R.drawable.ic_st_refresh;
      case REPLY: return R.drawable.ic_st_reply;
      case CAMOFF: return R.drawable.ic_st_video_off;
      case GEAR: return R.drawable.ic_st_settings;
      case CHECK: return R.drawable.ic_st_check;
      case PLAY: return R.drawable.ic_st_play;
      case PAUSE: return R.drawable.ic_st_pause;
      case NEXT: return R.drawable.ic_st_next;
      case PREV: return R.drawable.ic_st_prev;
      case HEART: return R.drawable.ic_st_heart;
      case HEARTF: return R.drawable.ic_st_heart_f;
      case CAMERA: return R.drawable.ic_st_camera;
      case BRUSH: return R.drawable.ic_st_edit;
      case UNDO: return R.drawable.ic_st_undo;
      case BLUETOOTH: return R.drawable.ic_st_bluetooth;
      case WIFI: return R.drawable.ic_st_wifi;
      case USER: return R.drawable.ic_st_user;
      case USERS: return R.drawable.ic_st_users;
      case SEARCH: return R.drawable.ic_st_search;
      case LOCK: return R.drawable.ic_st_lock;
      case KEY: return R.drawable.ic_st_key;
      case SHIELD: return R.drawable.ic_st_shield;
      case BELL: return R.drawable.ic_st_bell;
      case BELL_OFF: return R.drawable.ic_st_bell_off;
      case BOOKMARK: return R.drawable.ic_st_bookmark;
      case FOLDER: return R.drawable.ic_st_folder;
      case TRASH: return R.drawable.ic_st_trash;
      case SHARE: return R.drawable.ic_st_share;
      case LINK: return R.drawable.ic_st_link;
      case SERVER: return R.drawable.ic_st_server;
      case SMARTPHONE: return R.drawable.ic_st_smartphone;
      case MONITOR: return R.drawable.ic_st_monitor;
      case GLOBE: return R.drawable.ic_st_globe;
      case INFO: return R.drawable.ic_st_info;
      case ALERT: return R.drawable.ic_st_alert;
      case TIMER: return R.drawable.ic_st_timer;
      case CLOCK: return R.drawable.ic_st_clock;
      case POWER: return R.drawable.ic_st_power;
      case DOWNLOAD: return R.drawable.ic_st_download;
      case UPLOAD: return R.drawable.ic_st_upload;
      case SUN: return R.drawable.ic_st_sun;
      case MOON: return R.drawable.ic_st_moon;
      case CHAT: return R.drawable.ic_st_chat;
      case GIFT: return R.drawable.ic_st_gift;
      case STAR: return R.drawable.ic_st_star_f;
      case EYE: return R.drawable.ic_st_eye;
      case TAG: return R.drawable.ic_st_tag;
      case QR: return R.drawable.ic_st_qr;
      case COPY: return R.drawable.ic_st_copy;
      case ACTIVITY: return R.drawable.ic_st_activity;
      case CLOUD: return R.drawable.ic_st_cloud;
      case ARROW_RIGHT: return R.drawable.ic_st_arrow_right;
      default: return R.drawable.ic_st_info;
    }
  }

  @Override protected void onDraw(Canvas cv){
    int w=getWidth()-getPaddingLeft()-getPaddingRight();
    int h=getHeight()-getPaddingTop()-getPaddingBottom();
    int s=Math.min(w,h); if(s<=0) return;
    Drawable d=AppCompatResources.getDrawable(getContext(),resOf(kind));
    if(d==null) return;
    d=d.mutate(); d.setTint(color);
    int l=getPaddingLeft()+(w-s)/2, t=getPaddingTop()+(h-s)/2;
    cv.save();
    if(kind==HANGUP) cv.rotate(135f,l+s/2f,t+s/2f);
    d.setBounds(l,t,l+s,t+s);
    d.draw(cv);
    cv.restore();
  }

  /** Round button with a centred icon. filled: accent background, otherwise a ring / grey disc. */
  static View button(Context c,int kind,int sizeDp,boolean filled,int fill,int iconColor){
    FrameLayout f=new FrameLayout(c); GradientDrawable g=new GradientDrawable(); g.setShape(GradientDrawable.OVAL);
    if(filled) g.setColor(fill); else { g.setColor(Color.TRANSPARENT); g.setStroke(UI.dp(c,1.5f),iconColor); }
    f.setBackground(g); int pad=Math.round(UI.dp(c,sizeDp)*0.24f);
    Icons ic=new Icons(c,kind,iconColor); f.addView(ic,new FrameLayout.LayoutParams(-1,-1,Gravity.CENTER)); f.setPadding(pad,pad,pad,pad);
    f.setLayoutParams(new android.widget.LinearLayout.LayoutParams(UI.dp(c,sizeDp),UI.dp(c,sizeDp))); UI.press(f); return f; }

  /** Bare icon (no background) for the header. */
  static View bare(Context c,int kind,int sizeDp,int color,int padDp){
    Icons ic=new Icons(c,kind,color); ic.setPadding(UI.dp(c,padDp),UI.dp(c,padDp),UI.dp(c,padDp),UI.dp(c,padDp));
    ic.setLayoutParams(new android.widget.LinearLayout.LayoutParams(UI.dp(c,sizeDp),UI.dp(c,sizeDp))); UI.press(ic); return ic; }

  // ---------- Inline StrelaTech ReplacementSpan for UI strings, menus & reactions ----------
  static final class Spec { final int res, col; Spec(int r,int c){ res=r; col=c; } }
  static final Map<String,Spec> MAP=new HashMap<>();
  static final Pattern TOKEN_RE;
  static {
    put(R.drawable.ic_st_lock,0,"🔒");
    put(R.drawable.ic_st_key,0,"🔓","🔑");
    put(R.drawable.ic_st_shield,0,"🛡","🛡️");
    put(R.drawable.ic_st_bookmark,0,"📌","🔖");
    put(R.drawable.ic_st_bell_off,0,"🔕");
    put(R.drawable.ic_st_bell,0,"🔔");
    put(R.drawable.ic_st_folder,0,"🗄","🗄️");
    put(R.drawable.ic_st_upload,0,"📤");
    put(R.drawable.ic_st_download,0,"📥","⬇","⬇️");
    put(R.drawable.ic_st_settings,0,"⚙","⚙️");
    put(R.drawable.ic_st_edit,0,"✎","✏️","✍","✍️");
    put(R.drawable.ic_st_alert,0,"🚫","⛔","⚠","⚠️");
    put(R.drawable.ic_st_trash,0,"🗑","🗑️");
    put(R.drawable.ic_st_timer,0,"⏱","⏱️");
    put(R.drawable.ic_st_clock,0,"⏳","🕒");
    put(R.drawable.ic_st_video,0,"📹","🎬");
    put(R.drawable.ic_st_phone,0,"📞","📵");
    put(R.drawable.ic_st_camera,0,"📷","📸");
    put(R.drawable.ic_st_image,0,"🖼","🖼️");
    put(R.drawable.ic_st_file,0,"📎");
    put(R.drawable.ic_st_copy,0,"⧉");
    put(R.drawable.ic_st_mic,0,"🎤");
    put(R.drawable.ic_st_eye,0,"👁","👁️");
    put(R.drawable.ic_st_monitor,0,"🖥","🖥️","💻","📺");
    put(R.drawable.ic_st_smartphone,0,"📱");
    put(R.drawable.ic_st_globe,0,"🌐","🌍");
    put(R.drawable.ic_st_volume,0,"📢");
    put(R.drawable.ic_st_users,0,"👥");
    put(R.drawable.ic_st_user,0,"👤");
    put(R.drawable.ic_st_search,0,"🔎");
    put(R.drawable.ic_st_tag,0,"🆔");
    put(R.drawable.ic_st_chat,0,"💬");
    put(R.drawable.ic_st_share,0,"↪");
    put(R.drawable.ic_st_reply,0,"↩","⤷");
    put(R.drawable.ic_st_check,0xFF3DF0A6,"✅","✔");
    put(R.drawable.ic_st_close,0,"✕");
    put(R.drawable.ic_st_wifi,0,"📡");
    put(R.drawable.ic_st_play,0,"▶");
    put(R.drawable.ic_st_pause,0,"⏸","⏹");
    put(R.drawable.ic_st_undo,0,"↶");
    put(R.drawable.ic_st_refresh,0,"↷");
    put(R.drawable.ic_st_heart_f,0xFFFF5C77,"❤️","❤");
    put(R.drawable.ic_st_star_f,0xFFFFD93D,"⭐");
    put(R.drawable.ic_st_gift,0,"🎁");
    put(R.drawable.ic_st_music,0,"🎵");
    put(R.drawable.ic_st_headphones,0,"🎧");
    put(R.drawable.ic_st_sun,0,"☀️","☀");
    put(R.drawable.ic_st_moon,0,"🌙");
    java.util.List<String> ks=new java.util.ArrayList<>(MAP.keySet());
    java.util.Collections.sort(ks,(a,b)->Integer.compare(b.length(),a.length()));
    StringBuilder sb=new StringBuilder("(");
    for(int i=0;i<ks.size();i++){ if(i>0) sb.append('|'); sb.append(Pattern.quote(ks.get(i))); }
    sb.append(')');
    TOKEN_RE=Pattern.compile(sb.toString());
  }
  static void put(int res,int col,String... keys){ for(String k:keys) MAP.put(k,new Spec(res,col)); }

  static final class StSpan extends ReplacementSpan {
    final Context ctx; final int res, fixedCol;
    StSpan(Context c,int r,int col){ ctx=c.getApplicationContext(); res=r; fixedCol=col; }
    @Override public int getSize(Paint paint,CharSequence text,int start,int end,Paint.FontMetricsInt fm){
      if(fm!=null){ Paint.FontMetricsInt p=paint.getFontMetricsInt(); fm.ascent=p.ascent; fm.descent=p.descent; fm.top=p.top; fm.bottom=p.bottom; }
      return Math.round(paint.getTextSize()*1.18f); }
    @Override public void draw(Canvas cv,CharSequence text,int start,int end,float x,int top,int y,int bottom,Paint paint){
      Drawable d=AppCompatResources.getDrawable(ctx,res); if(d==null) return;
      d=d.mutate();
      int sz=Math.round(paint.getTextSize()*1.10f);
      d.setTint(fixedCol!=0?fixedCol:paint.getColor());
      Paint.FontMetrics fm=paint.getFontMetrics();
      int cy=Math.round(y+(fm.ascent+fm.descent)/2f);
      int lx=Math.round(x+(paint.getTextSize()*1.18f-sz)/2f);
      d.setBounds(lx,cy-sz/2,lx+sz,cy-sz/2+sz);
      d.draw(cv); }
  }

  static CharSequence rich(Context c,CharSequence raw){
    if(raw==null||raw.length()==0) return raw;
    if(raw instanceof Spanned) return raw;
    String s=raw.toString();
    Matcher m=TOKEN_RE.matcher(s);
    if(!m.find()) return raw;
    SpannableStringBuilder b=new SpannableStringBuilder(s);
    m.reset();
    while(m.find()){
      Spec sp=MAP.get(m.group());
      if(sp!=null) b.setSpan(new StSpan(c,sp.res,sp.col),m.start(),m.end(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    }
    return b;
  }

  static CharSequence[] items(Context c,String[] arr){
    if(arr==null) return new CharSequence[0];
    CharSequence[] out=new CharSequence[arr.length];
    for(int i=0;i<arr.length;i++) out[i]=rich(c,arr[i]);
    return out;
  }
  static CharSequence[] items(Context c,List<String> list){
    return items(c,list.toArray(new String[0]));
  }
}
