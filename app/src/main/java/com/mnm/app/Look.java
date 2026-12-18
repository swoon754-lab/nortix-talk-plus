package com.mnm.app;
import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import java.io.File;

/** Everything the user can change in Settings → Appearance: text size, bubble size, all colours, wallpaper. Stored in the encrypted prefs. */
public class Look {
  static final int FS_MIN=5, FS_MAX=35, FS_DEF=10;                    // message text size in sp
  static final int PAD_MIN=40, PAD_MAX=220, PAD_DEF=100;              // bubble padding, % of normal
  static final int RAD_MIN=0, RAD_MAX=30, RAD_DEF=14;                 // bubble corner radius, dp
  static final int BTN_MIN=60, BTN_MAX=140, BTN_DEF=100;            // call buttons, % of normal
  static final int BUB_MIN=60, BUB_MAX=180, BUB_DEF=100;              // call island, % of normal
  static final int ONLINE_DEF=0xFF2ED573;                             // Telegram-style green online dot
  static final String[] KEYS={"fs2","b_pad","b_rad","c_out","c_in","c_tout","c_tin","c_bg","c_bar","c_card","wm","wc1","wc2","wd","tc","fs","btn_sz","c_btn","bub_sz","c_bub","c_online"};
  /** Wallpaper presets: {top-left colour, bottom-right colour} (same colour twice = plain). */
  static final int[][] WALLS={{0xFF000000,0xFF000000},{0xFF0F1A2B,0xFF1B3A57},{0xFF1B1B2F,0xFF44318D},{0xFF0B2B26,0xFF1F6F54},{0xFF2B1B1B,0xFF7A2E3A},{0xFF2B2415,0xFF7A5A1E},{0xFFEFEAE2,0xFFEFEAE2},{0xFFDDE8F2,0xFFB8CCE0}};

  static int col(String k,int def){ if(Store.p==null) return def; int c=Store.i(k,0); return c!=0?c:def; }
  static boolean set(String k){ return Store.p!=null&&Store.i(k,0)!=0; }
  static int clamp(int v,int a,int b){ return Math.max(a,Math.min(b,v)); }
  static int fs(){ return Store.p==null?FS_DEF:clamp(Store.i("fs2",FS_DEF),FS_MIN,FS_MAX); }
  static int padPct(){ return Store.p==null?PAD_DEF:clamp(Store.i("b_pad",PAD_DEF),PAD_MIN,PAD_MAX); }
  static int radius(){ return Store.p==null?RAD_DEF:clamp(Store.i("b_rad",RAD_DEF),RAD_MIN,RAD_MAX); }
  static int btnPct(){ return Store.p==null?BTN_DEF:clamp(Store.i("btn_sz",BTN_DEF),BTN_MIN,BTN_MAX); }
  static int bubPct(){ return Store.p==null?BUB_DEF:clamp(Store.i("bub_sz",BUB_DEF),BUB_MIN,BUB_MAX); }
  static int bubColor(){ int c=col("c_bub",0); return c!=0?c:0xFF1E1E1E; }
  static int btnColor(){ int c=col("c_btn",0); return c!=0?c:0xFF333333; }
  static int onlineColor(){ return col("c_online",ONLINE_DEF); }
  static int out(){ return col("c_out",UI.ACC); }
  static int in(){ return UI.IN; }
  static boolean light(int c){ return UI.lum(c)>0.55; }
  static int tOut(){ int c=col("c_tout",col("tc",0)); return c!=0?c:(light(out())?0xFF0A0F0C:UI.WHITE); }
  static int tIn(){ int c=col("c_tin",col("tc",0)); return c!=0?c:(light(in())?0xFF0A0F0C:UI.WHITE); }
  static int bar(){ return col("c_bar",0xE6000000); }
  static int barText(){ return light(bar())&&(bar()>>>24)>0x80?0xFF0A0F0C:UI.WHITE; }
  /** Meta / secondary text colour that stays readable on the given background. */
  static int grayOn(int bg){ return light(bg)?0xFF55595E:UI.GRAY; }
  static int dp(Context c,float v){ return UI.dp(c,v); }
  static int padH(Context c){ return Math.round(dp(c,12)*padPct()/100f); }
  static int padV(Context c){ return Math.round(dp(c,6)*padPct()/100f); }
  static int wallMode(){ int m=Store.p==null?-1:Store.i("wm",-1); if(m==-1) m=new File(Store.ctx.getFilesDir(),"wall.jpg").exists()?1:0; return m; }

  /** Wallpaper layer for chats: picture (+dimming) or a colour/gradient. Never null: falls back to the plain background colour. */
  static View wall(Context c){
    int m=wallMode();
    if(m==1){ File wf=new File(c.getFilesDir(),"wall.jpg");
      if(wf.exists()){ FrameLayout f=new FrameLayout(c); ImageView w=new ImageView(c); w.setScaleType(ImageView.ScaleType.CENTER_CROP); w.setImageBitmap(BitmapFactory.decodeFile(wf.getPath())); f.addView(w,new FrameLayout.LayoutParams(-1,-1));
        int dim=clamp(Store.i("wd",0),0,85); if(dim>0){ View d=new View(c); d.setBackgroundColor(((dim*255/100)<<24)); f.addView(d,new FrameLayout.LayoutParams(-1,-1)); } return f; } }
    View v=new View(c); v.setBackground(wallDrawable(m==2)); return v; }
  static GradientDrawable wallDrawable(boolean gradient){
    int a=gradient?col("wc1",UI.BG):UI.BG, b=gradient?col("wc2",a):UI.BG;
    GradientDrawable g=new GradientDrawable(GradientDrawable.Orientation.TL_BR,new int[]{a,b}); return g; }
  static void setWallPreset(int i){ int[] w=WALLS[i]; Store.pi("wm",2); Store.pi("wc1",w[0]); Store.pi("wc2",w[1]); }
  static void resetAll(Context c){
    for(String k:KEYS) Store.pi(k,0);
    Store.pi("fs2",FS_DEF); Store.pi("b_pad",PAD_DEF); Store.pi("b_rad",RAD_DEF); Store.pi("btn_sz",BTN_DEF); Store.pi("bub_sz",BUB_DEF); Store.pi("wm",0); new File(c.getFilesDir(),"wall.jpg").delete(); UI.applyTheme(); }
}
