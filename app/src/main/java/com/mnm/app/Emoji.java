package com.mnm.app;
import android.content.Context;
import android.graphics.Typeface;
import android.util.TypedValue;
import android.view.Gravity;
import android.widget.TextView;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;

/** Full Google Noto Color Emoji catalogue (Unicode 16, 3781 emoji) bundled with the app. */
final class Emoji {
  static final int GROUPS=9;
  static final String[] GROUP_NAMES={
    "Smileys & Emotion","People & Body","Animals & Nature","Food & Drink","Travel & Places",
    "Activities","Objects","Symbols","Flags"};
  /** Tab 0 is recent; tabs 1..9 match GROUP_NAMES. */
  static final String[] TAB_ICONS={"🕒","😀","👍","🐶","🍕","⚽","💡","✈️","❤️","🏁"};
  private static Typeface tf;
  private static String[][] groups;

  static synchronized Typeface typeface(Context c){
    if(tf==null){ try{ tf=Typeface.createFromAsset(c.getApplicationContext().getAssets(),"fonts/NotoColorEmoji.ttf"); }catch(Throwable e){ tf=Typeface.DEFAULT; } }
    return tf;
  }

  static void style(TextView t){ t.setTypeface(typeface(t.getContext())); }

  static TextView view(Context c,String text,float sp,int color){
    TextView t=new TextView(c); t.setText(text); t.setTextColor(color); t.setTextSize(TypedValue.COMPLEX_UNIT_SP,sp);
    t.setGravity(Gravity.CENTER); t.setIncludeFontPadding(false); style(t); return t;
  }

  static synchronized String[][] groups(Context c){
    if(groups!=null) return groups;
    ArrayList<String>[] lists=new ArrayList[GROUPS];
    for(int i=0;i<GROUPS;i++) lists[i]=new ArrayList<>();
    try(BufferedReader r=new BufferedReader(new InputStreamReader(c.getApplicationContext().getAssets().open("emojis.txt"),StandardCharsets.UTF_8))){
      String line;
      while((line=r.readLine())!=null){
        int tab=line.indexOf('\t'); if(tab<=0||tab+1>=line.length()) continue;
        int g;
        try{ g=Integer.parseInt(line.substring(0,tab)); }catch(Exception e){ continue; }
        if(g>=0&&g<GROUPS) lists[g].add(line.substring(tab+1));
      }
    }catch(Throwable e){}
    String[][] out=new String[GROUPS][];
    for(int i=0;i<GROUPS;i++) out[i]=lists[i].toArray(new String[0]);
    groups=out; return out;
  }
}
