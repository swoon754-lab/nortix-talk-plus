package com.mnm.app;
import android.content.Context;
import android.graphics.*;
import android.view.MotionEvent;
import android.view.View;

/** Video timeline: a strip of frames with two draggable handles (start / end). Everything outside the handles is dimmed. */
public class TrimBar extends View {
  interface Listener { void onRange(int fromMs,int toMs,boolean fromChanged,boolean done); }
  Listener listener;
  int dur=1000, from=0, to=1000, minLen=400, playMs=-1;
  Bitmap[] frames=new Bitmap[0];
  final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
  final float dp, hw;          // dp, handle width
  int drag=0;                  // 1 = start handle, 2 = end handle

  public TrimBar(Context c){ super(c); dp=c.getResources().getDisplayMetrics().density; hw=16*dp; setMinimumHeight((int)(64*dp)); }

  void setDuration(int d){ dur=Math.max(1000,d); from=0; to=dur; invalidate(); }
  void setFrames(Bitmap[] f){ frames=f==null?new Bitmap[0]:f; postInvalidate(); }
  void setPlayhead(int ms){ playMs=ms; postInvalidate(); }
  void set(int a,int z){ from=a; to=z; invalidate(); }

  float x(int ms){ float l=hw, r=getWidth()-hw; return l+(r-l)*ms/(float)dur; }
  int ms(float px){ float l=hw, r=getWidth()-hw; return Math.round(Math.max(0f,Math.min(1f,(px-l)/(r-l)))*dur); }

  @Override protected void onMeasure(int w,int h){
    int hh=MeasureSpec.getMode(h)==MeasureSpec.EXACTLY?MeasureSpec.getSize(h):(int)(64*dp);
    setMeasuredDimension(MeasureSpec.getSize(w),hh); }

  @Override protected void onDraw(Canvas c){
    float w=getWidth(), h=getHeight(), top=4*dp, bot=h-4*dp, l=hw, r=w-hw;
    p.setStyle(Paint.Style.FILL); p.setColor(0xFF1E1E1E); c.drawRoundRect(new RectF(l,top,r,bot),6*dp,6*dp,p);
    int n=frames.length;
    if(n>0){
      float cw=(r-l)/n;
      c.save(); c.clipRect(l,top,r,bot);
      for(int i=0;i<n;i++){ Bitmap b=frames[i]; if(b==null) continue;
        float s=Math.max(cw/b.getWidth(),(bot-top)/b.getHeight());
        float bw=b.getWidth()*s, bh=b.getHeight()*s, cx=l+cw*i+cw/2f, cy=(top+bot)/2f;
        c.drawBitmap(b,null,new RectF(cx-bw/2f,cy-bh/2f,cx+bw/2f,cy+bh/2f),p); }
      c.restore(); }
    float xa=x(from), xz=x(to);
    p.setColor(0xB0000000); c.drawRect(l,top,xa,bot,p); c.drawRect(xz,top,r,bot,p);        // dim the removed parts
    p.setColor(UI.ACC); c.drawRect(xa,top-3*dp,xz,top,p); c.drawRect(xa,bot,xz,bot+3*dp,p);
    c.drawRoundRect(new RectF(xa-hw,top-3*dp,xa,bot+3*dp),6*dp,6*dp,p);
    c.drawRoundRect(new RectF(xz,top-3*dp,xz+hw,bot+3*dp),6*dp,6*dp,p);
    p.setColor(UI.DARKTXT); float cy=h/2f, g=5*dp;                                           // grips
    c.drawRoundRect(new RectF(xa-hw/2f-1.5f*dp,cy-g*1.6f,xa-hw/2f+1.5f*dp,cy+g*1.6f),2*dp,2*dp,p);
    c.drawRoundRect(new RectF(xz+hw/2f-1.5f*dp,cy-g*1.6f,xz+hw/2f+1.5f*dp,cy+g*1.6f),2*dp,2*dp,p);
    if(playMs>=from&&playMs<=to){ p.setColor(0xFFFFFFFF); float px=x(playMs); c.drawRect(px-1*dp,top-2*dp,px+1*dp,bot+2*dp,p); } }

  @Override public boolean onTouchEvent(MotionEvent e){
    float tx=e.getX(); int a=e.getActionMasked();
    if(a==MotionEvent.ACTION_DOWN){
      float da=Math.abs(tx-(x(from)-hw/2f)), dz=Math.abs(tx-(x(to)+hw/2f));
      if(Math.min(da,dz)>34*dp) return false;
      drag=da<=dz?1:2; getParent().requestDisallowInterceptTouchEvent(true); return true; }
    if(drag==0) return false;
    if(a==MotionEvent.ACTION_MOVE||a==MotionEvent.ACTION_UP||a==MotionEvent.ACTION_CANCEL){
      int m=ms(drag==1?tx+hw/2f:tx-hw/2f);
      if(drag==1) from=Math.max(0,Math.min(m,to-minLen)); else to=Math.min(dur,Math.max(m,from+minLen));
      boolean f=drag==1; boolean done=a!=MotionEvent.ACTION_MOVE;
      invalidate(); if(listener!=null) listener.onRange(from,to,f,done);
      if(done) drag=0;
      return true; }
    return true; }
}
