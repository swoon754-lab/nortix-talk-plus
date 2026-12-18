package com.mnm.app;
import android.content.Context;
import android.content.Intent;
import android.graphics.PixelFormat;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.Locale;

/** The call as a small draggable "island" above ALL apps (needs "Display over other apps"). Size and colour: Settings -> Appearance -> Call island. */
final class CallBubble {
  private CallBubble(){}
  private static View view; private static TextView time; private static WindowManager wm; private static WindowManager.LayoutParams lp;
  private static final Handler h=new Handler(Looper.getMainLooper());
  private static final Runnable tick=new Runnable(){ public void run(){ update(); if(view!=null) h.postDelayed(this,1000); } };

  static boolean canShow(Context c){ return Build.VERSION.SDK_INT<23||Settings.canDrawOverlays(c); }
  static void askPermission(Context c){
    try{ c.startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,Uri.parse("package:"+c.getPackageName())).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); }catch(Exception e){} }

  static void show(Context ctx){
    final Context c=ctx.getApplicationContext();
    if(view!=null||!canShow(c)||CallManager.cur==null) return;
    try{
      wm=(WindowManager)c.getSystemService(Context.WINDOW_SERVICE);
      final float k=Look.bubPct()/100f; final int bg=Look.bubColor(); final int fg=Look.light(bg)?0xFF0A0F0C:0xFFFFFFFF;
      final int hgt=UI.dp(c,Math.round(48*k)), pad=UI.dp(c,Math.round(5*k));
      LinearLayout box=new LinearLayout(c); box.setOrientation(LinearLayout.HORIZONTAL); box.setGravity(Gravity.CENTER_VERTICAL);
      box.setPadding(pad,pad,pad,pad); box.setBackground(UI.rr(c,bg,Math.round(30*k)+10)); box.setElevation(UI.dp(c,6));
      CallActivity a=CallManager.cur; String name=a==null?"":Store.display(c,a.peer); String ini=name.isEmpty()?"?":name.substring(0,name.offsetByCodePoints(0,1)).toUpperCase(Locale.ROOT);
      TextView av=UI.tv(c,ini,16*k,UI.DARKTXT,true); av.setGravity(Gravity.CENTER); av.setBackground(UI.rr(c,UI.ACC,40));
      box.addView(av,new LinearLayout.LayoutParams(hgt-2*pad,hgt-2*pad));
      time=UI.tv(c,"…",16*k,fg,true); time.setGravity(Gravity.CENTER); time.setPadding(UI.dp(c,10),0,UI.dp(c,10),0); box.addView(time);
      View hang=Icons.button(c,Icons.HANGUP,Math.round(40*k),true,0xFFE53935,0xFFFFFFFF);
      hang.setOnClickListener(v->{ CallActivity x=CallManager.cur; hide(); if(x!=null) x.end(true); });
      box.addView(hang);
      int type=Build.VERSION.SDK_INT>=26?WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY:WindowManager.LayoutParams.TYPE_PHONE;
      lp=new WindowManager.LayoutParams(-2,-2,type,WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE|WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,PixelFormat.TRANSLUCENT);
      lp.gravity=Gravity.TOP|Gravity.START;
      lp.x=Store.i("bub_x",UI.dp(c,12)); lp.y=Store.i("bub_y",UI.dp(c,90));
      final int slop=UI.dp(c,6); final float[] d=new float[4]; final boolean[] moved=new boolean[1];
      box.setOnTouchListener((v,e)->{
        switch(e.getActionMasked()){
          case MotionEvent.ACTION_DOWN: d[0]=e.getRawX(); d[1]=e.getRawY(); d[2]=lp.x; d[3]=lp.y; moved[0]=false; return true;
          case MotionEvent.ACTION_MOVE: {
            float dx=e.getRawX()-d[0], dy=e.getRawY()-d[1];
            if(!moved[0]&&Math.abs(dx)<slop&&Math.abs(dy)<slop) return true;
            moved[0]=true; android.util.DisplayMetrics m=c.getResources().getDisplayMetrics();
            lp.x=Math.max(0,Math.min(m.widthPixels-v.getWidth(),Math.round(d[2]+dx))); lp.y=Math.max(0,Math.min(m.heightPixels-v.getHeight(),Math.round(d[3]+dy)));
            try{ wm.updateViewLayout(view,lp); }catch(Exception x){} return true; }
          case MotionEvent.ACTION_UP:
            if(moved[0]){ Store.pi("bub_x",lp.x); Store.pi("bub_y",lp.y); } else openCall(c);
            return true; }
        return false; });
      view=box; wm.addView(view,lp); update(); h.postDelayed(tick,1000);
    }catch(Exception e){ view=null; } }

  static void openCall(Context c){
    CallActivity a=CallManager.cur; if(a==null){ hide(); return; }
    try{ c.startActivity(new Intent(c,CallActivity.class).putExtra("peer",a.peer).putExtra("in",false).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)); }catch(Exception e){} }

  static void update(){
    CallActivity a=CallManager.cur; if(view==null) return;
    if(a==null||a.ended){ hide(); return; }
    if(time!=null){ if(a.connectedOnce){ long s=(SystemClock.elapsedRealtime()-a.connT)/1000; time.setText(String.format(Locale.US,"%d:%02d",s/60,s%60)); } else time.setText("…"); } }

  static void hide(){
    h.removeCallbacks(tick);
    if(view!=null){ try{ wm.removeView(view); }catch(Exception e){} view=null; time=null; } }
}
