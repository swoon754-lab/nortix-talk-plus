package com.mnm.app;
import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.InputFilter;
import android.text.InputType;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.*;
import androidx.appcompat.app.AlertDialog;
import org.json.JSONObject;
import java.io.File;
import java.text.SimpleDateFormat;
import java.util.*;

/** Stories: photo / text posts on my own account, sent end-to-end encrypted to my contacts, visible for 24 hours. */
public class Stories {
  static final int[] BG={0xFF1B6B47,0xFF1E5AA8,0xFF6A3FB5,0xFFB0336E,0xFFB54A2A,0xFF2A2A2A};
  static final long SHOW=6000;     // how long one story stays on screen (ms)

  // ---------- the row on top of the chat list ----------
  static View strip(final MainActivity a){
    HorizontalScrollView hs=new HorizontalScrollView(a); hs.setHorizontalScrollBarEnabled(false);
    LinearLayout row=new LinearLayout(a); row.setPadding(0,UI.dp(a,8),0,UI.dp(a,2)); hs.addView(row);
    final List<JSONObject> mine=Store.storiesOf(Store.id());
    row.addView(item(a,Store.id(),Store.name(),true,false,!mine.isEmpty(),v->{
      if(mine.isEmpty()) addMenu(a);
      else new AlertDialog.Builder(a).setItems(Icons.items(a,new String[]{"👁  "+a.getString(R.string.story_view),"📷  "+a.getString(R.string.story_photo),"✍  "+a.getString(R.string.story_text)}),(d,i)->{
        if(i==0) open(a,Store.id()); else if(i==1) a.pickStory.launch("image/*"); else textStory(a); }).show(); }));
    for(final String au:Store.storyAuthors())
      row.addView(item(a,au,Store.display(a,au),false,Store.hasUnseen(au),true,v->open(a,au)));
    return hs; }

  static View item(Activity a,String id,String title,boolean self,boolean unseen,boolean any,View.OnClickListener click){
    LinearLayout c=new LinearLayout(a); c.setOrientation(LinearLayout.VERTICAL); c.setGravity(Gravity.CENTER_HORIZONTAL);
    c.setPadding(UI.dp(a,4),0,UI.dp(a,4),0); c.setOnClickListener(click);
    FrameLayout ring=new FrameLayout(a);
    GradientDrawable g=new GradientDrawable(); g.setShape(GradientDrawable.OVAL); g.setColor(0);
    if(any) g.setStroke(UI.dp(a,3),unseen||self?UI.ACC:0xFF555555); else g.setStroke(UI.dp(a,2),0xFF333333);
    ring.setBackground(g);
    if(self){
      FrameLayout plusCircle=new FrameLayout(a); plusCircle.setBackground(UI.rr(a,UI.ACCD,28));
      Icons plus=new Icons(a,Icons.PLUS,UI.ACC); int pp=UI.dp(a,15); plusCircle.setPadding(pp,pp,pp,pp);
      plusCircle.addView(plus,new FrameLayout.LayoutParams(-1,-1,Gravity.CENTER));
      ring.addView(plusCircle,new FrameLayout.LayoutParams(UI.dp(a,56),UI.dp(a,56),Gravity.CENTER));
    } else {
      View av=UI.chatAvatar(a,id,title,56);
      FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(UI.dp(a,56),UI.dp(a,56)); lp.setMargins(UI.dp(a,5),UI.dp(a,5),UI.dp(a,5),UI.dp(a,5)); ring.addView(av,lp);
    }
    c.addView(ring,new LinearLayout.LayoutParams(UI.dp(a,66),UI.dp(a,66)));
    TextView nm=UI.tv(a,self?a.getString(R.string.my_story):title,12,UI.GRAY,false); nm.setSingleLine(true); nm.setEllipsize(android.text.TextUtils.TruncateAt.END); nm.setGravity(Gravity.CENTER);
    c.addView(nm,new LinearLayout.LayoutParams(UI.dp(a,70),-2));
    return c; }

  // ---------- creating ----------
  static void addMenu(final MainActivity a){
    new AlertDialog.Builder(a).setItems(Icons.items(a,new String[]{"📷  "+a.getString(R.string.story_photo),"✍  "+a.getString(R.string.story_text)}),(d,i)->{
      if(i==0) a.pickStory.launch("image/*"); else textStory(a); }).show(); }

  /** The minimal time strip with its label (e.g. "⏱ 6 h"). life[0] holds the chosen seconds. */
  static View lifeView(final Activity a,final int[] life){
    LinearLayout col=new LinearLayout(a); col.setOrientation(LinearLayout.VERTICAL); col.setPadding(0,UI.dp(a,14),0,0);
    final TextView lbl=UI.tv(a,"",14,UI.WHITE,true); lbl.setGravity(Gravity.CENTER);
    int cur=Store.storyStep(); life[0]=Store.STORY_STEPS[cur]; lbl.setText("⏱  "+Store.ttlLabel(a,life[0]));
    LifeBar bar=new LifeBar(a,Store.STORY_STEPS,cur);
    bar.listener=i->{ life[0]=Store.STORY_STEPS[i]; lbl.setText("⏱  "+Store.ttlLabel(a,life[0])); };
    col.addView(lbl); col.addView(bar,new LinearLayout.LayoutParams(-1,-2));
    TextView hint=UI.tv(a,Tx.s(a,"Скільки часу історія буде видима","How long the story stays visible"),12,UI.GRAY,false); hint.setGravity(Gravity.CENTER); col.addView(hint);
    return col; }
  /** After the photo editor: choose the time, then post. */
  static void photoPost(final Activity a,final byte[] img){
    final int[] life={86400};
    LinearLayout box=new LinearLayout(a); box.setOrientation(LinearLayout.VERTICAL); int pd=UI.dp(a,20); box.setPadding(pd,UI.dp(a,6),pd,UI.dp(a,6)); box.addView(lifeView(a,life));
    new AlertDialog.Builder(a).setTitle(R.string.story_photo).setView(box)
      .setPositiveButton(R.string.story_post,(d,w)->{ Store.p.edit().putInt("story_life",life[0]).apply(); Net.postStory("",0,img,life[0]); })
      .setNegativeButton(R.string.cancel,null).show(); }

  static void textStory(final Activity a){
    LinearLayout box=new LinearLayout(a); box.setOrientation(LinearLayout.VERTICAL); int pd=UI.dp(a,20); box.setPadding(pd,pd,pd,pd);
    final EditText e=new IncogEdit(a); e.setHint(R.string.story_hint); e.setTextSize(22); e.setTextColor(UI.WHITE); e.setHintTextColor(0xAAFFFFFF); e.setGravity(Gravity.CENTER);
    e.setMinLines(5); e.setMaxLines(8); e.setFilters(new InputFilter[]{new InputFilter.LengthFilter(300)});
    e.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_MULTI_LINE|InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
    e.setPadding(UI.dp(a,16),UI.dp(a,16),UI.dp(a,16),UI.dp(a,16));
    final int[] bg={BG[0]}; e.setBackground(UI.rr(a,bg[0],20)); box.addView(e);
    LinearLayout sw=new LinearLayout(a); sw.setPadding(0,UI.dp(a,12),0,0);
    for(final int col:BG){ View d=new View(a); d.setBackground(UI.rr(a,col,16)); d.setOnClickListener(v->{ bg[0]=col; e.setBackground(UI.rr(a,col,20)); });
      LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(UI.dp(a,36),UI.dp(a,36)); lp.rightMargin=UI.dp(a,8); sw.addView(d,lp); }
    box.addView(sw);
    final int[] life={86400}; box.addView(lifeView(a,life));
    new AlertDialog.Builder(a).setTitle(R.string.story_text).setView(box)
      .setPositiveButton(R.string.story_post,(d,w)->{ String t=e.getText().toString().trim(); if(!t.isEmpty()){ Store.p.edit().putInt("story_life",life[0]).apply(); Net.postStory(t,bg[0],null,life[0]); } })
      .setNegativeButton(R.string.cancel,null).show(); }

  // ---------- viewing ----------
  /** Opens the viewer at the first story of `author`; afterwards it continues with the next authors in the row. */
  static void open(final Activity a,String author){
    List<String> order=new ArrayList<>(); order.add(Store.id()); order.addAll(Store.storyAuthors());
    List<JSONObject> seq=new ArrayList<>(); boolean on=false;
    for(String au:order){ if(au.equals(author)) on=true; if(on) seq.addAll(Store.storiesOf(au)); }
    if(seq.isEmpty()) return;
    new Viewer(a,seq).start(); }

  /** Progress segment of one story. */
  static class Seg extends View {
    float frac; final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
    Seg(Context c){ super(c); }
    @Override protected void onDraw(Canvas cv){
      float r=getHeight()/2f; p.setColor(0x55FFFFFF); cv.drawRoundRect(new RectF(0,0,getWidth(),getHeight()),r,r,p);
      p.setColor(0xFFFFFFFF); cv.drawRoundRect(new RectF(0,0,getWidth()*Math.max(0f,Math.min(1f,frac)),getHeight()),r,r,p); }
  }

  static class Viewer {
    final Activity a; final List<JSONObject> seq; int idx=-1;
    final Handler h=new Handler(Looper.getMainLooper());
    Dialog dlg; FrameLayout stage; LinearLayout bars; TextView who, views; View delete;
    long start, pausedAt; boolean paused;
    final List<Seg> segs=new ArrayList<>();
    final SimpleDateFormat tf=new SimpleDateFormat("HH:mm",Locale.getDefault());
    final Runnable tick=new Runnable(){ public void run(){
      if(!paused){
        float f=(SystemClock.elapsedRealtime()-start)/(float)SHOW;
        if(f>=1f){ next(); return; }
        if(idx>=0&&idx<segs.size()&&segs.get(idx)!=null){ segs.get(idx).frac=f; segs.get(idx).invalidate(); } }
      h.postDelayed(this,40); } };
    Viewer(Activity a,List<JSONObject> seq){ this.a=a; this.seq=seq; }

    void start(){
      dlg=new Dialog(a,android.R.style.Theme_Black_NoTitleBar_Fullscreen);
      FrameLayout root=new FrameLayout(a); root.setBackgroundColor(0xFF000000);
      stage=new FrameLayout(a); root.addView(stage,new FrameLayout.LayoutParams(-1,-1));
      // tap left = previous, tap right = next, hold = pause
      final float[] down=new float[2]; final long[] dt=new long[1];
      stage.setOnTouchListener((v,e)->{
        switch(e.getActionMasked()){
          case MotionEvent.ACTION_DOWN: down[0]=e.getX(); dt[0]=SystemClock.elapsedRealtime(); pause(); return true;
          case MotionEvent.ACTION_UP:
            resume();
            if(SystemClock.elapsedRealtime()-dt[0]<300&&Math.abs(e.getX()-down[0])<UI.dp(a,20)){ if(e.getX()<v.getWidth()*0.3f) prev(); else next(); }
            return true;
          case MotionEvent.ACTION_CANCEL: resume(); return true; }
        return true; });
      LinearLayout top=new LinearLayout(a); top.setOrientation(LinearLayout.VERTICAL); top.setPadding(UI.dp(a,10),UI.dp(a,28),UI.dp(a,10),UI.dp(a,10));
      top.setBackgroundColor(0x66000000);
      bars=new LinearLayout(a); top.addView(bars,new LinearLayout.LayoutParams(-1,UI.dp(a,3)));
      LinearLayout line=new LinearLayout(a); line.setGravity(Gravity.CENTER_VERTICAL); line.setPadding(0,UI.dp(a,10),0,0);
      who=UI.tv(a,"",16,UI.WHITE,true); line.addView(who,new LinearLayout.LayoutParams(0,-2,1));
      TextView x=UI.tv(a,"✕",24,UI.WHITE,true); x.setPadding(UI.dp(a,14),UI.dp(a,2),UI.dp(a,4),UI.dp(a,2)); x.setOnClickListener(v->close()); line.addView(x);
      top.addView(line); root.addView(top,new FrameLayout.LayoutParams(-1,-2,Gravity.TOP));
      LinearLayout bot=new LinearLayout(a); bot.setGravity(Gravity.CENTER_VERTICAL); bot.setPadding(UI.dp(a,16),UI.dp(a,10),UI.dp(a,16),UI.dp(a,18)); bot.setBackgroundColor(0x66000000);
      views=UI.tv(a,"",16,UI.WHITE,false); bot.addView(views,new LinearLayout.LayoutParams(0,-2,1));
      delete=UI.tv(a,"🗑",24,UI.WHITE,false); delete.setPadding(UI.dp(a,14),UI.dp(a,4),UI.dp(a,4),UI.dp(a,4)); delete.setOnClickListener(v->askDelete()); bot.addView(delete);
      root.addView(bot,new FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM));
      dlg.setContentView(root); dlg.setOnDismissListener(d->{ h.removeCallbacksAndMessages(null); if(a instanceof MainActivity) ((MainActivity)a).refresh(); else if(a instanceof StoriesActivity) ((StoriesActivity)a).refreshStories(); });
      dlg.show(); next(); h.post(tick); }

    void pause(){ if(!paused){ paused=true; pausedAt=SystemClock.elapsedRealtime(); } }
    void resume(){ if(paused){ paused=false; start+=SystemClock.elapsedRealtime()-pausedAt; } }
    void close(){ if(dlg!=null&&dlg.isShowing()) dlg.dismiss(); }
    void prev(){ show(Math.max(0,idx-1)); }
    void next(){ if(idx+1>=seq.size()){ close(); return; } show(idx+1); }

    void show(int i){
      idx=i; JSONObject s=seq.get(i); start=SystemClock.elapsedRealtime(); if(paused) pausedAt=start;
      boolean own=s.optString("au").equals(Store.id()); final String au=s.optString("au"), id=s.optString("id");
      // progress bars = stories of the same author
      bars.removeAllViews(); segs.clear();
      for(int j=0;j<seq.size();j++){ segs.add(null); }
      int from=i, to=i; while(from>0&&seq.get(from-1).optString("au").equals(au)) from--; while(to<seq.size()-1&&seq.get(to+1).optString("au").equals(au)) to++;
      for(int j=from;j<=to;j++){ Seg sg=new Seg(a); sg.frac=j<i?1f:0f; segs.set(j,sg);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-1,1); lp.rightMargin=UI.dp(a,3); bars.addView(sg,lp); }
      who.setText((own?a.getString(R.string.my_story):Store.display(a,au))+"  ·  "+tf.format(new Date(s.optLong("ts"))));
      // content
      stage.removeAllViews();
      if(s.has("k")){
        File f=Store.mediaFile(id); Bitmap bm=f.exists()?BitmapFactory.decodeFile(f.getPath()):null;
        ImageView iv=new ImageView(a); iv.setScaleType(ImageView.ScaleType.FIT_CENTER); if(bm!=null) iv.setImageBitmap(bm); stage.addView(iv,new FrameLayout.LayoutParams(-1,-1));
      } else {
        stage.setBackgroundColor(s.optInt("bg",BG[0]));
        TextView t=UI.tv(a,s.optString("text"),28,UI.WHITE,true); t.setGravity(Gravity.CENTER); t.setPadding(UI.dp(a,28),UI.dp(a,110),UI.dp(a,28),UI.dp(a,110));
        stage.addView(t,new FrameLayout.LayoutParams(-1,-1)); }
      if(s.has("k")){ stage.setBackgroundColor(0xFF000000);
        if(!s.optString("text").isEmpty()){ TextView c=UI.tv(a,s.optString("text"),20,UI.WHITE,false); c.setGravity(Gravity.CENTER); c.setBackgroundColor(0x88000000); c.setPadding(UI.dp(a,20),UI.dp(a,12),UI.dp(a,20),UI.dp(a,90));
          stage.addView(c,new FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM)); } }
      // bottom bar: only on my own stories
      ((View)views.getParent()).setVisibility(own?View.VISIBLE:View.GONE);
      if(own){ JSONObject vw=s.optJSONObject("vw"); views.setText("👁 "+(vw==null?0:vw.length())); }
      else if(s.optInt("seen")!=1){ Store.storySeen(id); Net.storySeen(au,id); }
    }

    void askDelete(){
      if(idx<0||idx>=seq.size()) return; final JSONObject s=seq.get(idx); if(!s.optString("au").equals(Store.id())) return;
      pause();
      new AlertDialog.Builder(a).setMessage(R.string.story_delete)
        .setPositiveButton(R.string.delete,(d,w)->{
          Net.deleteStory(s.optString("id")); seq.remove(idx); resume();
          if(seq.isEmpty()) close(); else if(idx>=seq.size()) close(); else show(idx); })
        .setNegativeButton(R.string.cancel,null).setOnDismissListener(d->resume()).show(); }
  }
}
