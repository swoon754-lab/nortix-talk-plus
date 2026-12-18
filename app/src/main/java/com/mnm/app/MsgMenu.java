package com.mnm.app;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.util.TypedValue;
import android.view.*;
import android.view.animation.*;
import android.widget.*;
import java.util.ArrayList;
import java.util.List;

/** Message long-press menu in Telegram style: a pill of quick reactions (emoji jump under the finger) with a chevron that
 *  unfolds a full emoji panel (tabs + grid) in place, and a card with the message actions. */
class MsgMenu {
  interface Cb { void react(String emoji); void act(int key); }

  // ---------- emoji panel content: full Google Noto catalogue from assets/emojis.txt ----------
  static final String[] TABS=Emoji.TAB_ICONS;
  static List<String> recent(){
    List<String> l=new ArrayList<>(); String s=Store.s("rx_recent","");
    for(String x:s.split("\\|")) if(!x.isEmpty()&&l.size()<35) l.add(x);
    for(String x:ChatActivity.EMO) if(l.size()<35&&!l.contains(x)) l.add(x);
    return l; }
  static void remember(String e){
    List<String> l=new ArrayList<>(); l.add(e); String s=Store.s("rx_recent","");
    for(String x:s.split("\\|")) if(!x.isEmpty()&&!x.equals(e)&&l.size()<24) l.add(x);
    Store.ps("rx_recent",android.text.TextUtils.join("|",l)); }

  /** Small chevron drawn by hand (no font dependency); rotates when the panel is open. */
  static class Chevron extends View {
    final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
    Chevron(Context c){ super(c); p.setStyle(Paint.Style.STROKE); p.setStrokeCap(Paint.Cap.ROUND); p.setStrokeJoin(Paint.Join.ROUND); p.setColor(0xFFD0D0D0); p.setStrokeWidth(UI.dp(c,2.5f)); }
    @Override protected void onDraw(Canvas c){
      float w=getWidth(), h=getHeight(), s=w*0.16f; Path q=new Path();
      q.moveTo(w/2-s*1.6f,h/2-s*0.8f); q.lineTo(w/2,h/2+s*0.8f); q.lineTo(w/2+s*1.6f,h/2-s*0.8f); c.drawPath(q,p); } }

  static void show(final Activity a, boolean mine, boolean canReact, final String[] emo,
                   List<String> labels, final List<Integer> keys, final Cb cb){
    final Dialog d=new Dialog(a,android.R.style.Theme_Translucent_NoTitleBar);
    final FrameLayout root=new FrameLayout(a); root.setBackgroundColor(0xB3000000); root.setClipChildren(false);
    root.setOnClickListener(v->d.dismiss());
    final LinearLayout col=new LinearLayout(a); col.setOrientation(LinearLayout.VERTICAL); col.setClipChildren(false); col.setClipToPadding(false);
    col.setGravity(mine?Gravity.END:Gravity.START);
    int m=UI.dp(a,16);
    FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,ViewGroup.LayoutParams.WRAP_CONTENT,
      Gravity.CENTER_VERTICAL|(mine?Gravity.END:Gravity.START));
    lp.setMargins(m,m,m,m); root.addView(col,lp);
    final LinearLayout card=new LinearLayout(a);

    if(canReact){
      final int n=emo.length;
      int screenW=a.getResources().getDisplayMetrics().widthPixels;
      final int chevW=UI.dp(a,40), padH=UI.dp(a,8);
      final int sz=Math.min(UI.dp(a,46),(screenW-2*m-2*padH-chevW-UI.dp(a,4))/n);
      final int barW=2*padH+n*sz+UI.dp(a,4)+chevW;

      final LinearLayout bar=new LinearLayout(a); bar.setOrientation(LinearLayout.VERTICAL);                 // pill: quick row + (hidden) panel
      bar.setBackground(UI.rr(a,UI.CARD,30)); bar.setClipChildren(false); bar.setClipToPadding(false); bar.setClickable(true); bar.setElevation(UI.dp(a,6));
      final LinearLayout row=new LinearLayout(a); row.setOrientation(LinearLayout.HORIZONTAL); row.setGravity(Gravity.CENTER_VERTICAL);
      row.setPadding(padH,UI.dp(a,6),padH,UI.dp(a,6)); row.setClipChildren(false); row.setClipToPadding(false); row.setClickable(true);
      bar.addView(row,new LinearLayout.LayoutParams(barW,ViewGroup.LayoutParams.WRAP_CONTENT));
      final View[] it=new View[n+1];
      for(int i=0;i<n;i++){
        TextView t=Emoji.view(a,emo[i],26,UI.WHITE);
        row.addView(t,new LinearLayout.LayoutParams(sz,sz)); it[i]=t; }
      final FrameLayout chevBox=new FrameLayout(a); chevBox.setBackground(UI.rr(a,0xFF2C2C2C,20));
      final Chevron chev=new Chevron(a); chevBox.addView(chev,new FrameLayout.LayoutParams(-1,-1));
      LinearLayout.LayoutParams pl=new LinearLayout.LayoutParams(chevW,chevW); pl.leftMargin=UI.dp(a,4);
      row.addView(chevBox,pl); it[n]=chevBox;

      // ----- full emoji panel (hidden until the chevron is pressed) -----
      final int panelH=Math.min(UI.dp(a,340),a.getResources().getDisplayMetrics().heightPixels/2);
      final LinearLayout panel=new LinearLayout(a); panel.setOrientation(LinearLayout.VERTICAL); panel.setVisibility(View.GONE);
      final LinearLayout tabs=new LinearLayout(a); tabs.setOrientation(LinearLayout.HORIZONTAL); tabs.setGravity(Gravity.CENTER); tabs.setPadding(padH,0,padH,UI.dp(a,4));
      final GridView gv=new GridView(a); final int cols=7; final int cell=(barW-2*padH)/cols;
      gv.setNumColumns(cols); gv.setColumnWidth(cell); gv.setStretchMode(GridView.NO_STRETCH); gv.setVerticalScrollBarEnabled(false); gv.setSelector(android.R.color.transparent);
      gv.setPadding(padH,0,padH,UI.dp(a,8)); gv.setClipToPadding(false);
      panel.addView(tabs,new LinearLayout.LayoutParams(barW,UI.dp(a,40)));
      panel.addView(gv,new LinearLayout.LayoutParams(barW,0,1f));
      bar.addView(panel,new LinearLayout.LayoutParams(barW,0));
      final List<String> shown=new ArrayList<>();
      final BaseAdapter ad=new BaseAdapter(){
        public int getCount(){ return shown.size(); } public Object getItem(int i){ return shown.get(i); } public long getItemId(int i){ return i; }
        public View getView(int i,View v,ViewGroup g){
          TextView t=(TextView)v; if(t==null){ t=Emoji.view(a,"",24,UI.WHITE); t.setLayoutParams(new AbsListView.LayoutParams(cell,cell)); }
          t.setText(shown.get(i)); return t; } };
      gv.setAdapter(ad);
      final TextView[] tb=new TextView[TABS.length];
      final Runnable[] sel=new Runnable[1]; final int[] curTab={0};
      final String[][] cats=Emoji.groups(a);
      sel[0]=()->{ shown.clear(); if(curTab[0]==0) shown.addAll(recent()); else if(curTab[0]-1<cats.length) for(String x:cats[curTab[0]-1]) shown.add(x);
        ad.notifyDataSetChanged(); gv.setSelection(0);
        for(int i=0;i<tb.length;i++) tb[i].setBackground(i==curTab[0]?UI.rr(a,0xFF343434,14):null); };
      for(int i=0;i<TABS.length;i++){
        final int ti=i; TextView t=Emoji.view(a,TABS[i],17,UI.WHITE);
        t.setOnClickListener(v->{ curTab[0]=ti; sel[0].run(); }); tb[i]=t;
        tabs.addView(t,new LinearLayout.LayoutParams(0,UI.dp(a,36),1f)); }
      gv.setOnItemClickListener((ap,v,i,id)->{
        final String e=shown.get(i); remember(e);
        v.animate().scaleX(1.7f).scaleY(1.7f).setDuration(110).setInterpolator(new DecelerateInterpolator()).withEndAction(()->{ d.dismiss(); cb.react(e); }).start(); });

      final boolean[] open={false};
      final Runnable toggle=()->{
        open[0]=!open[0]; final boolean o=open[0];
        if(o){ curTab[0]=0; sel[0].run(); panel.setVisibility(View.VISIBLE); }
        chev.animate().rotation(o?180f:0f).setDuration(220).start();
        card.animate().alpha(o?0f:1f).setDuration(160).withEndAction(()->card.setVisibility(o?View.GONE:View.VISIBLE)).start();
        if(!o) card.setVisibility(View.VISIBLE);
        ValueAnimator va=ValueAnimator.ofInt(o?0:panelH,o?panelH:0); va.setDuration(260); va.setInterpolator(new DecelerateInterpolator());
        va.addUpdateListener(x->{ ViewGroup.LayoutParams l=panel.getLayoutParams(); l.height=(int)x.getAnimatedValue(); panel.setLayoutParams(l); panel.setAlpha(((int)x.getAnimatedValue())/(float)panelH); });
        va.addListener(new android.animation.AnimatorListenerAdapter(){ @Override public void onAnimationEnd(android.animation.Animator an){ if(!o) panel.setVisibility(View.GONE); } });
        va.start(); };

      // ----- quick row touch: emoji under the finger jumps up and grows; release picks it -----
      final int[] cur={-1};
      row.setOnTouchListener((v,e)->{
        int act=e.getActionMasked();
        if(act==MotionEvent.ACTION_DOWN||act==MotionEvent.ACTION_MOVE){
          int i=hit(row,it,e.getX(),e.getY());
          if(i!=cur[0]){ if(cur[0]>=0) lower(it[cur[0]]); if(i>=0) lift(a,it[i]); cur[0]=i; }
          return true; }
        if(act==MotionEvent.ACTION_UP){
          final int i=cur[0]; cur[0]=-1;
          if(i<0) return true;
          final View x=it[i]; x.animate().cancel();
          if(i==n){ lower(x); toggle.run(); return true; }                                         // chevron: unfold / fold the panel
          x.animate().scaleX(1.9f).scaleY(1.9f).translationY(-UI.dp(a,34)).setDuration(110).setInterpolator(new DecelerateInterpolator()).withEndAction(()->{
            d.dismiss(); remember(emo[i]); cb.react(emo[i]); }).start();
          return true; }
        if(act==MotionEvent.ACTION_CANCEL){ if(cur[0]>=0) lower(it[cur[0]]); cur[0]=-1; return true; }
        return true; });

      // pop-in: pill appears, emoji bounce up one after another
      bar.setAlpha(0f); bar.setScaleX(0.7f); bar.setScaleY(0.7f); bar.setPivotY(sz*1.2f); bar.setPivotX(mine?barW:0);
      bar.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(180).start();
      for(int i=0;i<it.length;i++){
        View v=it[i]; v.setScaleX(0f); v.setScaleY(0f); v.setTranslationY(UI.dp(a,18));
        v.animate().scaleX(1f).scaleY(1f).translationY(0).setStartDelay(60+i*45L).setDuration(320).setInterpolator(new OvershootInterpolator(3f)).start(); }
      col.addView(bar,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,ViewGroup.LayoutParams.WRAP_CONTENT));

      // speech-bubble tail under the pill (two small circles, like Telegram)
      LinearLayout tail=new LinearLayout(a); tail.setOrientation(LinearLayout.VERTICAL); tail.setGravity(mine?Gravity.END:Gravity.START);
      View c1=new View(a); c1.setBackground(UI.rr(a,UI.CARD,10)); LinearLayout.LayoutParams l1=new LinearLayout.LayoutParams(UI.dp(a,12),UI.dp(a,12)); l1.setMargins(UI.dp(a,28),UI.dp(a,2),UI.dp(a,28),0); tail.addView(c1,l1);
      View c2=new View(a); c2.setBackground(UI.rr(a,UI.CARD,10)); LinearLayout.LayoutParams l2=new LinearLayout.LayoutParams(UI.dp(a,7),UI.dp(a,7)); l2.setMargins(UI.dp(a,33),UI.dp(a,2),UI.dp(a,33),UI.dp(a,6)); tail.addView(c2,l2);
      col.addView(tail,new LinearLayout.LayoutParams(-2,-2));
    }

    // ---------- actions card ----------
    card.setOrientation(LinearLayout.VERTICAL); card.setBackground(UI.rr(a,UI.CARD,24));
    card.setPadding(0,UI.dp(a,6),0,UI.dp(a,6)); card.setElevation(UI.dp(a,6)); card.setClickable(true);
    TypedValue tvv=new TypedValue(); a.getTheme().resolveAttribute(android.R.attr.selectableItemBackground,tvv,true);
    for(int i=0;i<labels.size();i++){
      final int key=keys.get(i);
      TextView r=new TextView(a); r.setTextColor(key==5?0xFFFF4D4D:UI.TXT()); r.setText(Icons.rich(a,labels.get(i))); r.setTextSize(TypedValue.COMPLEX_UNIT_SP,17);
      r.setGravity(Gravity.CENTER_VERTICAL);
      r.setPadding(UI.dp(a,20),UI.dp(a,14),UI.dp(a,28),UI.dp(a,14)); r.setMinWidth(UI.dp(a,230));
      r.setBackgroundResource(tvv.resourceId);
      r.setOnClickListener(v->{ d.dismiss(); cb.act(key); });
      card.addView(r); }
    col.addView(card,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,ViewGroup.LayoutParams.WRAP_CONTENT));
    card.setAlpha(0f); card.setTranslationY(UI.dp(a,24));
    card.animate().alpha(1f).translationY(0).setStartDelay(120).setDuration(220).setInterpolator(new DecelerateInterpolator()).start();

    d.setContentView(root,new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.MATCH_PARENT));
    d.setCanceledOnTouchOutside(true);
    d.show();
    Window w=d.getWindow(); if(w!=null) w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.MATCH_PARENT);
  }

  static int hit(View bar,View[] it,float x,float y){
    if(y<-bar.getHeight()*1.5f||y>bar.getHeight()*2f) return -1;
    for(int i=0;i<it.length;i++){ View v=it[i]; if(x>=v.getLeft()-2&&x<=v.getRight()+2) return i; }
    return -1; }
  static void lift(Activity a,View v){
    v.animate().cancel(); v.setTranslationZ(UI.dp(a,10));
    v.animate().scaleX(1.6f).scaleY(1.6f).translationY(-UI.dp(a,26)).setStartDelay(0).setDuration(220).setInterpolator(new OvershootInterpolator(2.5f)).start(); }
  static void lower(View v){
    v.animate().cancel(); v.setTranslationZ(0);
    v.animate().scaleX(1f).scaleY(1f).translationY(0).setStartDelay(0).setDuration(140).setInterpolator(new DecelerateInterpolator()).start(); }
}
