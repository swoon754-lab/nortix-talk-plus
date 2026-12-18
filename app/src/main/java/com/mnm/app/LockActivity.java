package com.mnm.app;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.appcompat.app.AlertDialog;

/** Full-screen PIN pad shown over the app while it is locked. Back = leave the app. */
public class LockActivity extends BaseAct {
  final StringBuilder in=new StringBuilder(); TextView dots, msg;
  final Handler h=new Handler(Looper.getMainLooper());
  final Runnable tick=new Runnable(){ public void run(){ updMsg(); } };

  @Override protected boolean needsLock(){ return false; }
  @Override protected boolean canRecreate(){ return false; }

  @Override protected void onCreate(Bundle b){
    super.onCreate(b);
    // Removed FLAG_SECURE - now disabled by default
    // getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
    Lock.showing=true;
    LinearLayout root=new LinearLayout(this); root.setOrientation(LinearLayout.VERTICAL); root.setBackgroundColor(UI.BG); root.setGravity(Gravity.CENTER_HORIZONTAL);
    int p=UI.dp(this,24); root.setPadding(p,UI.dp(this,36),p,p);
    Icons lock=new Icons(this,Icons.LOCK,UI.ACC);
    root.addView(lock,new LinearLayout.LayoutParams(UI.dp(this,48),UI.dp(this,48)));
    TextView t=UI.tv(this,getString(R.string.lock_enter),22,UI.WHITE,true); t.setGravity(Gravity.CENTER); t.setPadding(0,UI.dp(this,10),0,UI.dp(this,10)); root.addView(t);
    dots=UI.tv(this,"",34,UI.ACC,true); dots.setGravity(Gravity.CENTER); dots.setLetterSpacing(0.3f); root.addView(dots);
    msg=UI.tv(this,"",15,0xFFFF6B6B,false); msg.setGravity(Gravity.CENTER); msg.setMinHeight(UI.dp(this,40)); msg.setPadding(0,UI.dp(this,8),0,UI.dp(this,8)); root.addView(msg);
    String[][] rows={{"1","2","3"},{"4","5","6"},{"7","8","9"},{"","0","⌫"}};
    for(String[] r:rows){
      LinearLayout row=new LinearLayout(this); row.setOrientation(LinearLayout.HORIZONTAL);
      for(String k:r){
        TextView v=UI.tv(this,k,28,UI.WHITE,true); v.setGravity(Gravity.CENTER);
        if(!k.isEmpty()){ v.setBackground(UI.rr(this,UI.CARD,40)); final String kk=k; v.setOnClickListener(x->press(kk)); }
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,UI.dp(this,68),1f); int m=UI.dp(this,6); lp.setMargins(m,m,m,m); row.addView(v,lp); }
      root.addView(row,new LinearLayout.LayoutParams(-1,-2)); }
    TextView fg=UI.tv(this,getString(R.string.lock_forgot),16,UI.GRAY,false); fg.setGravity(Gravity.CENTER); fg.setPadding(0,UI.dp(this,18),0,UI.dp(this,10));
    fg.setOnClickListener(x->forgot()); root.addView(fg);
    setContentView(root); draw(); updMsg(); }

  void press(String k){
    if(Lock.waitMs()>0){ updMsg(); return; }
    if(k.equals("⌫")){ if(in.length()>0) in.deleteCharAt(in.length()-1); draw(); return; }
    if(in.length()>=Lock.MAX) return;
    in.append(k); draw();
    if(in.length()==Lock.length()){
      if(Lock.check(in.toString())){ Lock.locked=false; finish(); overridePendingTransition(0,0); }
      else { in.setLength(0); draw(); msg.setText(R.string.lock_wrong); updMsg(); } } }

  void draw(){
    int n=Lock.length(); StringBuilder s=new StringBuilder();
    for(int i=0;i<Math.max(n,in.length());i++) s.append(i<in.length()?"●":"○");
    dots.setText(s.toString()); }

  boolean waiting;
  void updMsg(){
    h.removeCallbacks(tick); long w=Lock.waitMs();
    if(w>0){ waiting=true; msg.setText(getString(R.string.lock_wait,(int)((w+999)/1000))); h.postDelayed(tick,1000); }
    else if(waiting){ waiting=false; msg.setText(""); } }

  void forgot(){
    new AlertDialog.Builder(this).setTitle(R.string.lock_forgot).setMessage(R.string.lock_forgot_warn)
      .setPositiveButton(R.string.lock_erase,(d,w)->{
        Store.reset(); Net.kick();
        Lock.showing=false; startActivity(new Intent(this,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TASK)); finish(); })
      .setNegativeButton(R.string.cancel,null).show(); }

  @Override public void onBackPressed(){ moveTaskToBack(true); }
  @Override protected void onDestroy(){ super.onDestroy(); h.removeCallbacks(tick); Lock.showing=false; }
}
