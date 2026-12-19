package com.mnm.app;
import android.content.Context;
import android.graphics.*;
import android.view.MotionEvent;
import android.view.View;

/** Minimal time strip: a thin line, small ticks and one dot. Drag (or tap) to choose how long a story stays visible; it snaps to the steps. */
public class LifeBar extends View {
  interface Listener { void onStep(int index); }
  final int[] steps; int idx; Listener listener;
  final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG); final float dp; float tx=-1;   // tx: finger position while dragging

  public LifeBar(Context c,int[] steps,int index){ super(c); this.steps=steps; idx=Math.max(0,Math.min(steps.length-1,index)); dp=c.getResources().getDisplayMetrics().density; }

  float pad(){ return 14*dp; }
  float xAt(int i){ float l=pad(), r=getWidth()-pad(); return l+(r-l)*i/(float)(steps.length-1); }
  int nearest(float x){ int b=0; float bd=1e9f; for(int i=0;i<steps.length;i++){ float d=Math.abs(xAt(i)-x); if(d<bd){ bd=d; b=i; } } return b; }

  @Override protected void onMeasure(int w,int h){ setMeasuredDimension(MeasureSpec.getSize(w),(int)(44*dp)); }

  @Override protected void onDraw(Canvas c){
    float cy=getHeight()/2f, l=pad(), r=getWidth()-pad(); float cx=tx>=0?Math.max(l,Math.min(r,tx)):xAt(idx);
    p.setStrokeCap(Paint.Cap.ROUND); p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(3*dp);
    p.setColor(0x33FFFFFF); c.drawLine(l,cy,r,cy,p);                       // the strip
    p.setColor(UI.ACC); c.drawLine(l,cy,cx,cy,p);                           // chosen part
    p.setStyle(Paint.Style.FILL);
    for(int i=0;i<steps.length;i++){ p.setColor(xAt(i)<=cx+1?UI.ACC:0x55FFFFFF); c.drawCircle(xAt(i),cy,i==idx?0:2*dp,p); }   // ticks
    p.setColor((UI.ACC&0x00FFFFFF)|0x33000000); c.drawCircle(cx,cy,(tx>=0?15:12)*dp,p);                                    // soft halo
    p.setColor(UI.ACC); c.drawCircle(cx,cy,7*dp,p); }

  @Override public boolean onTouchEvent(MotionEvent e){
    int a=e.getActionMasked();
    if(a==MotionEvent.ACTION_DOWN){ getParent().requestDisallowInterceptTouchEvent(true); }
    if(a==MotionEvent.ACTION_DOWN||a==MotionEvent.ACTION_MOVE){
      tx=e.getX(); int n=nearest(tx); if(n!=idx){ idx=n; if(listener!=null) listener.onStep(idx); } invalidate(); return true; }
    if(a==MotionEvent.ACTION_UP||a==MotionEvent.ACTION_CANCEL){ tx=-1; invalidate(); return true; }
    return super.onTouchEvent(e); }
}
