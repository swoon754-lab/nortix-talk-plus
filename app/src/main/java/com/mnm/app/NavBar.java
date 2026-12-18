package com.mnm.app;
import android.app.Activity;
import android.content.Intent;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Persistent bottom navigation: Chats / Contacts / Stories. */
public class NavBar {
  static int height(android.content.Context c){ return UI.dp(c,59); }

  static View build(final Activity a,final int selected){
    LinearLayout wrap=new LinearLayout(a); wrap.setOrientation(LinearLayout.VERTICAL);
    View line=new View(a); line.setBackgroundColor(0x22FFFFFF); wrap.addView(line,new LinearLayout.LayoutParams(-1,Math.max(1,UI.dp(a,0.5f))));
    LinearLayout bar=new LinearLayout(a); bar.setOrientation(LinearLayout.HORIZONTAL); bar.setGravity(Gravity.CENTER_VERTICAL); bar.setBackgroundColor(Look.bar());
    wrap.addView(bar,new LinearLayout.LayoutParams(-1,0,1));
    add(a,bar,0,selected,Icons.CHAT,a.getString(R.string.chats));
    add(a,bar,1,selected,Icons.USER,a.getString(R.string.contacts));
    add(a,bar,2,selected,Icons.CAMERA,a.getString(R.string.stories));
    add(a,bar,3,selected,Icons.GEAR,a.getString(R.string.settings));
    return wrap; }

  static void add(final Activity a,LinearLayout bar,final int idx,int selected,int icon,String label){
    boolean on=idx==selected; int col=on?UI.ACC:UI.GRAY;
    LinearLayout it=new LinearLayout(a); it.setOrientation(LinearLayout.VERTICAL); it.setGravity(Gravity.CENTER_HORIZONTAL); it.setPadding(0,UI.dp(a,5),0,UI.dp(a,2));
    it.setBackground(UI.ripple(a,null,14));
    FrameLayout ib=new FrameLayout(a); Icons ic=new Icons(a,icon,col); ib.addView(ic,new FrameLayout.LayoutParams(-1,-1,Gravity.CENTER));
    it.addView(ib,new LinearLayout.LayoutParams(UI.dp(a,23),UI.dp(a,23)));
    TextView tv=UI.tvPlain(a,label,10.5f,col,on); tv.setGravity(Gravity.CENTER); tv.setSingleLine(true); tv.setPadding(UI.dp(a,2),UI.dp(a,2),UI.dp(a,2),0);
    it.addView(tv,new LinearLayout.LayoutParams(-2,-2));
    it.setOnClickListener(v->go(a,idx));
    bar.addView(it,new LinearLayout.LayoutParams(0,-1,1)); }

  static void go(Activity a,int idx){
    if(idx==0&&a instanceof MainActivity) return;
    if(idx==1&&a instanceof ContactsActivity) return;
    if(idx==2&&a instanceof StoriesActivity) return;
    if(idx==3&&a instanceof SettingsActivity) return;
    Class<?> c=idx==0?MainActivity.class:idx==1?ContactsActivity.class:idx==2?StoriesActivity.class:SettingsActivity.class;
    a.startActivity(new Intent(a,c).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP)); }
}
