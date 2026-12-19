package com.mnm.app;
import android.content.Context;
import android.graphics.*;
import android.os.Build;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.View;
import java.util.ArrayList;
import java.util.List;

/**
 * Pro Photo Studio Canvas for Nortix Talk+:
 * - Crop (free / 6 aspect ratios), Rotate -90/+90, Straighten -45..+45, Flip H/V
 * - 7 Live Adjustments (Brightness, Contrast, Saturation, Warmth, Tint, Vignette, Fade)
 * - 16 Studio Filters
 * - 6 Brushes (Pen, Marker, Neon, Dashed, Pixelate Censor, Eraser) + 2-color Gradient
 * - 5 Shapes (Arrow, Rect, Filled Rect, Circle, Line)
 * - Rich Text (4 background styles + 4 typefaces) + 36 Stickers + Photo Overlay + 6 Frames
 * - Undo + Redo + 2-finger pinch zoom/pan/rotate
 */
public class EditorView extends View {
  static final int T_CROP=0, T_ADJUST=1, T_FILTER=2, T_DRAW=3, T_SHAPE=4, T_TEXT=5, T_STICKER=6, T_PHOTO=7, T_SIZE=8, T_GRAD=9;
  static final int B_PEN=0, B_MARKER=1, B_NEON=2, B_DASH=3, B_PIXEL=4, B_ERASER=5;
  static final int S_ARROW=0, S_RECT=1, S_FILLRECT=2, S_CIRCLE=3, S_LINE=4;
  static final int F_NONE=0, F_WHITE=1, F_POLAROID=2, F_CINEMA=3, F_NEON=4, F_CIRCLE=5;

  interface TextListener { void onLong(TextItem t); }
  interface StickerListener { void onLong(Sticker s); }
  static class TextItem { String s; float x,y,size,rot; int color, bgStyle=1, fontIdx=0; }
  static class Stroke { final Path path=new Path(); int brush, color, color2; float width; boolean grad; final RectF b=new RectF(); }
  static class ShapeItem { int kind, color; float x1,y1,x2,y2,width; }
  static class Sticker { Bitmap bmp; float x,y,scale=1,rot; }

  Bitmap bmp, pixelBmp; final RectF crop=new RectF(); float aspect=0;
  final List<TextItem> texts=new ArrayList<>();
  final List<Stroke> strokes=new ArrayList<>();
  final List<ShapeItem> shapes=new ArrayList<>();
  final List<Sticker> stickers=new ArrayList<>();
  final List<Object> history=new ArrayList<>(), redoList=new ArrayList<>();
  TextListener tl; StickerListener sl; Runnable onChange;

  int tool=T_CROP, brush=B_PEN, shapeKind=S_ARROW, frameKind=F_NONE, color=0xFFFF5C5C, color2=0xFF3BBDFA;
  float brushW=12; boolean grad;
  float rotFine=0f; boolean flipH=false, flipV=false;
  int adjBright=0, adjContrast=0, adjSat=0, adjWarm=0, adjTint=0, adjVignette=0, adjFade=0;
  ColorMatrix presetFilter=null;
  int ovAlpha=0, ovC1=0xFFFF9F43, ovC2=0xFFB388FF, ovDir=0;      // gradient colour overlay: opacity 0..100, two colours, direction 0=diagonal 1=down 2=right 3=up-right

  float scale=1, ox, oy;
  float vScale=1f, vTx=0f, vTy=0f, vRot=0f;
  final Matrix dispMat=new Matrix(), invMat=new Matrix();
  final float[] tmpPt=new float[2];

  final Paint bp=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG), ov=new Paint(), ln=new Paint(Paint.ANTI_ALIAS_FLAG), sp=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
  int mode, handle; float ax, ay, dx, dy, lastX, lastY, panSx, panSy, panTx0, panTy0;
  TextItem dragT; Sticker dragS; Stroke cur; ShapeItem curShape;
  float p0d, p0a, p0scale, p0rot, p0size, p0mx, p0my, p0x, p0y;
  float p0sx, p0sy, p0vScale, p0vRot, p0vTx, p0vTy;
  final GestureDetector gd;
  final float dp;

  public EditorView(Context c){
    super(c); dp=c.getResources().getDisplayMetrics().density;
    if(Build.VERSION.SDK_INT<28) setLayerType(LAYER_TYPE_SOFTWARE,null);
    gd=new GestureDetector(c,new GestureDetector.SimpleOnGestureListener(){
      @Override public void onLongPress(MotionEvent e){
        if(tool==T_DRAW||tool==T_SHAPE||mode==5||mode==7) return;
        float[] ip=toImg(e.getX(),e.getY());
        TextItem t=hitText(ip[0],ip[1]); if(t!=null&&tl!=null){ mode=0; dragT=null; tl.onLong(t); return; }
        Sticker s=hitSticker(ip[0],ip[1]); if(s!=null&&sl!=null){ mode=0; dragS=null; sl.onLong(s); } } }); }

  void setBitmap(Bitmap b){
    bmp=b; crop.set(0,0,b.getWidth(),b.getHeight());
    buildPixelBitmap(); resetView(); invalidate(); }

  void buildPixelBitmap(){
    if(bmp==null) return;
    int pw=Math.max(12,bmp.getWidth()/28), ph=Math.max(12,bmp.getHeight()/28);
    Bitmap tiny=Bitmap.createScaledBitmap(bmp,pw,ph,true);
    pixelBmp=Bitmap.createScaledBitmap(tiny,bmp.getWidth(),bmp.getHeight(),false); }

  void setTool(int t){ tool=t; if(t==T_CROP) resetView(); invalidate(); }
  boolean isTransformed(){ return Math.abs(vScale-1f)>0.02f||Math.abs(vRot)>0.5f||Math.abs(vTx)>2f||Math.abs(vTy)>2f; }
  void resetView(){ vScale=1f; vTx=0f; vTy=0f; vRot=0f; changed(); }
  void resetAdjustments(){
    adjBright=0; adjContrast=0; adjSat=0; adjWarm=0; adjTint=0; adjVignette=0; adjFade=0; ovAlpha=0;
    rotFine=0f; flipH=false; flipV=false; changed(); }

  void fit(){
    if(bmp==null||getWidth()<=0||getHeight()<=0) return;
    float pad=16*dp; float sx=(getWidth()-2*pad)/bmp.getWidth(), sy=(getHeight()-2*pad)/bmp.getHeight();
    scale=Math.max(0.01f,Math.min(sx,sy)); ox=(getWidth()-bmp.getWidth()*scale)/2f; oy=(getHeight()-bmp.getHeight()*scale)/2f;
    dispMat.reset();
    dispMat.postScale(scale,scale);
    dispMat.postTranslate(ox,oy);
    float cx=getWidth()/2f, cy=getHeight()/2f;
    if(vRot!=0f) dispMat.postRotate(vRot,cx,cy);
    if(vScale!=1f) dispMat.postScale(vScale,vScale,cx,cy);
    if(vTx!=0f||vTy!=0f) dispMat.postTranslate(vTx,vTy);
    dispMat.invert(invMat); }
  float[] toImg(float sx,float sy){ fit(); tmpPt[0]=sx; tmpPt[1]=sy; invMat.mapPoints(tmpPt); return new float[]{tmpPt[0],tmpPt[1]}; }
  RectF viewRect(RectF r){ return new RectF(ox+r.left*scale,oy+r.top*scale,ox+r.right*scale,oy+r.bottom*scale); }
  void changed(){ invalidate(); if(onChange!=null) onChange.run(); }

  static Typeface fontOf(int idx){
    switch(idx){
      case 1: return Typeface.create(Typeface.SERIF,Typeface.BOLD);
      case 2: return Typeface.create(Typeface.MONOSPACE,Typeface.BOLD);
      case 3: return Typeface.create("cursive",Typeface.BOLD);
      default: return Typeface.DEFAULT_BOLD; } }

  // ---------- text ----------
  static float lineH(TextItem t){ return t.size*1.18f; }
  static void drawText(Canvas cv,TextItem t){
    cv.save(); cv.rotate(t.rot,t.x,t.y);
    Paint p=new Paint(Paint.ANTI_ALIAS_FLAG); p.setTextAlign(Paint.Align.CENTER); p.setTextSize(t.size); p.setTypeface(fontOf(t.fontIdx));
    String[] ls=t.s.split("\n"); float lh=lineH(t); float y0=t.y-(ls.length-1)*lh/2f-(p.ascent()+p.descent())/2f;
    float maxW=0; for(String l:ls) maxW=Math.max(maxW,p.measureText(l));
    float totH=ls.length*lh;
    if(t.bgStyle==1||t.bgStyle==2){
      Paint bg=new Paint(Paint.ANTI_ALIAS_FLAG);
      bg.setColor(t.bgStyle==1?0xB8000000:t.color);
      RectF br=new RectF(t.x-maxW/2f-t.size*0.42f,t.y-totH/2f-t.size*0.18f,t.x+maxW/2f+t.size*0.42f,t.y+totH/2f+t.size*0.18f);
      cv.drawRoundRect(br,t.size*0.32f,t.size*0.32f,bg);
    }
    for(int i=0;i<ls.length;i++){
      float y=y0+i*lh;
      if(t.bgStyle==3){
        Paint glow=new Paint(p); glow.setColor(t.color); glow.setMaskFilter(new BlurMaskFilter(Math.max(2f,t.size*0.45f),BlurMaskFilter.Blur.NORMAL));
        cv.drawText(ls[i],t.x,y,glow);
        p.setStyle(Paint.Style.FILL); p.setColor(0xFFFFFFFF); cv.drawText(ls[i],t.x,y,p);
      } else if(t.bgStyle==2){
        p.setStyle(Paint.Style.FILL);
        p.setColor(UI.lum(t.color)>0.55?0xFF111111:0xFFFFFFFF);
        cv.drawText(ls[i],t.x,y,p);
      } else {
        if(t.bgStyle==0){
          p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(t.size*0.14f); p.setStrokeJoin(Paint.Join.ROUND); p.setColor(0xFF000000); cv.drawText(ls[i],t.x,y,p);
        }
        p.setStyle(Paint.Style.FILL); p.setColor(t.color); cv.drawText(ls[i],t.x,y,p);
      }
    }
    cv.restore(); }
  static RectF bounds(TextItem t){
    Paint p=new Paint(Paint.ANTI_ALIAS_FLAG); p.setTextSize(t.size); p.setTypeface(fontOf(t.fontIdx));
    String[] ls=t.s.split("\n"); float w=0; for(String l:ls) w=Math.max(w,p.measureText(l));
    float h=Math.max(1,ls.length)*lineH(t); return new RectF(t.x-w/2f,t.y-h/2f,t.x+w/2f,t.y+h/2f); }
  TextItem hitText(float ix,float iy){
    float effScale=Math.max(0.01f,scale*vScale);
    for(int i=texts.size()-1;i>=0;i--){
      TextItem t=texts.get(i);
      float[] pt={ix,iy};
      if(t.rot!=0f){ Matrix inv=new Matrix(); inv.setRotate(-t.rot,t.x,t.y); inv.mapPoints(pt); }
      RectF r=bounds(t); r.inset(-16/effScale,-16/effScale);
      if(r.contains(pt[0],pt[1])) return t; }
    return null; }

  // ---------- stickers & pasted photos ----------
  static Matrix stickerMatrix(Sticker s){
    Matrix m=new Matrix(); m.postTranslate(-s.bmp.getWidth()/2f,-s.bmp.getHeight()/2f); m.postScale(s.scale,s.scale); m.postRotate(s.rot); m.postTranslate(s.x,s.y); return m; }
  Sticker hitSticker(float ix,float iy){
    float effScale=Math.max(0.01f,scale*vScale);
    for(int i=stickers.size()-1;i>=0;i--){
      Sticker s=stickers.get(i); Matrix inv=new Matrix(); if(!stickerMatrix(s).invert(inv)) continue;
      float[] pt={ix,iy}; inv.mapPoints(pt); float pad=12/effScale/Math.max(0.01f,s.scale);
      if(pt[0]>=-pad&&pt[1]>=-pad&&pt[0]<=s.bmp.getWidth()+pad&&pt[1]<=s.bmp.getHeight()+pad) return s; }
    return null; }
  Sticker addSticker(Bitmap b){
    Sticker s=new Sticker(); s.bmp=b; s.scale=crop.width()*0.38f/Math.max(1,b.getWidth()); s.x=crop.centerX(); s.y=crop.centerY();
    stickers.add(s); pushHistory(s); return s; }
  Sticker addEmojiSticker(String emoji){
    int sz=192;
    Bitmap b=Bitmap.createBitmap(sz,sz,Bitmap.Config.ARGB_8888);
    Canvas c=new Canvas(b);
    Paint p=new Paint(Paint.ANTI_ALIAS_FLAG); p.setTextSize(sz*0.74f); p.setTextAlign(Paint.Align.CENTER); p.setColor(0xFFFFFFFF);
    c.drawText(emoji,sz/2f,sz/2f-(p.ascent()+p.descent())/2f,p);
    Sticker s=new Sticker(); s.bmp=b; s.scale=crop.width()*0.20f/sz; s.x=crop.centerX(); s.y=crop.centerY();
    stickers.add(s); pushHistory(s); return s; }
  void toFront(Sticker s){ if(stickers.remove(s)) stickers.add(s); invalidate(); }
  void remove(Sticker s){ stickers.remove(s); history.remove(s); changed(); }

  // ---------- drawing & shapes ----------
  Paint strokePaint(Stroke s){
    Paint p=new Paint(Paint.ANTI_ALIAS_FLAG); p.setStyle(Paint.Style.STROKE); p.setStrokeJoin(Paint.Join.ROUND); p.setStrokeCap(Paint.Cap.ROUND);
    p.setStrokeWidth(s.width); p.setColor(s.color);
    if(s.grad&&s.brush!=B_ERASER&&s.brush!=B_PIXEL){ s.path.computeBounds(s.b,true); float x1=s.b.left, y1=s.b.top, x2=Math.max(s.b.right,x1+1), y2=Math.max(s.b.bottom,y1+1);
      p.setShader(new LinearGradient(x1,y1,x2,y2,s.color,s.color2,Shader.TileMode.CLAMP)); }
    switch(s.brush){
      case B_MARKER: p.setAlpha(110); p.setStrokeCap(Paint.Cap.SQUARE); break;
      case B_NEON: p.setMaskFilter(new BlurMaskFilter(Math.max(1f,s.width*0.9f),BlurMaskFilter.Blur.NORMAL)); break;
      case B_DASH: p.setPathEffect(new DashPathEffect(new float[]{s.width*2.2f,s.width*1.6f},0)); break;
      case B_PIXEL:
        if(pixelBmp!=null) p.setShader(new BitmapShader(pixelBmp,Shader.TileMode.CLAMP,Shader.TileMode.CLAMP));
        break;
      case B_ERASER: p.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.CLEAR)); p.setShader(null); p.setColor(0xFF000000); break; }
    return p; }

  static void drawShape(Canvas c,ShapeItem s){
    Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
    p.setColor(s.color); p.setStrokeWidth(s.width); p.setStrokeCap(Paint.Cap.ROUND); p.setStrokeJoin(Paint.Join.ROUND);
    float l=Math.min(s.x1,s.x2), t=Math.min(s.y1,s.y2), r=Math.max(s.x1,s.x2), b=Math.max(s.y1,s.y2);
    switch(s.kind){
      case S_LINE: p.setStyle(Paint.Style.STROKE); c.drawLine(s.x1,s.y1,s.x2,s.y2,p); break;
      case S_ARROW: {
        p.setStyle(Paint.Style.STROKE); c.drawLine(s.x1,s.y1,s.x2,s.y2,p);
        double ang=Math.atan2(s.y2-s.y1,s.x2-s.x1); float hl=Math.max(18f,s.width*3.4f);
        c.drawLine(s.x2,s.y2,s.x2-(float)(hl*Math.cos(ang-Math.PI/6)),s.y2-(float)(hl*Math.sin(ang-Math.PI/6)),p);
        c.drawLine(s.x2,s.y2,s.x2-(float)(hl*Math.cos(ang+Math.PI/6)),s.y2-(float)(hl*Math.sin(ang+Math.PI/6)),p);
        break; }
      case S_RECT: p.setStyle(Paint.Style.STROKE); c.drawRect(l,t,r,b,p); break;
      case S_FILLRECT: p.setStyle(Paint.Style.FILL); c.drawRect(l,t,r,b,p); break;
      case S_CIRCLE: p.setStyle(Paint.Style.STROKE); c.drawOval(new RectF(l,t,r,b),p); break;
    }
  }

  void drawStrokesAndShapes(Canvas c,float w,float h){
    if(strokes.isEmpty()&&shapes.isEmpty()) return;
    int sc=c.saveLayer(0,0,w,h,null);
    for(Object item:history){
      if(item instanceof Stroke){
        Stroke s=(Stroke)item;
        c.drawPath(s.path,strokePaint(s));
        if(s.brush==B_NEON){ Paint core=new Paint(Paint.ANTI_ALIAS_FLAG); core.setStyle(Paint.Style.STROKE); core.setStrokeCap(Paint.Cap.ROUND); core.setStrokeJoin(Paint.Join.ROUND);
          core.setStrokeWidth(s.width*0.35f); core.setColor(0xFFFFFFFF); c.drawPath(s.path,core); }
      } else if(item instanceof ShapeItem){
        drawShape(c,(ShapeItem)item);
      }
    }
    if(cur!=null&&!history.contains(cur)){
      c.drawPath(cur.path,strokePaint(cur));
    }
    if(curShape!=null&&!history.contains(curShape)){
      drawShape(c,curShape);
    }
    c.restoreToCount(sc); }

  void pushHistory(Object o){ history.add(o); redoList.clear(); changed(); }
  void undo(){
    if(history.isEmpty()) return;
    Object o=history.remove(history.size()-1); redoList.add(o);
    strokes.remove(o); shapes.remove(o); stickers.remove(o); texts.remove(o); changed(); }
  void redo(){
    if(redoList.isEmpty()) return;
    Object o=redoList.remove(redoList.size()-1); history.add(o);
    if(o instanceof Stroke) strokes.add((Stroke)o);
    else if(o instanceof ShapeItem) shapes.add((ShapeItem)o);
    else if(o instanceof Sticker) stickers.add((Sticker)o);
    else if(o instanceof TextItem) texts.add((TextItem)o);
    changed(); }
  boolean canUndo(){ return !history.isEmpty(); }
  boolean canRedo(){ return !redoList.isEmpty(); }

  // ---------- filters & color matrix ----------
  void setFilter(ColorMatrix m){ presetFilter=m; invalidate(); }
  Paint basePaint(){
    Paint p=new Paint(bp);
    ColorMatrix all=new ColorMatrix();
    if(presetFilter!=null) all.postConcat(presetFilter);
    if(adjSat!=0){
      ColorMatrix sm=new ColorMatrix(); sm.setSaturation(Math.max(0f,1f+adjSat/100f)); all.postConcat(sm);
    }
    if(adjContrast!=0||adjBright!=0||adjWarm!=0||adjTint!=0){
      float c=1f+adjContrast/100f;
      float b=adjBright*1.8f + (1f-c)*128f;
      float rw=adjWarm*0.6f, bw=-adjWarm*0.6f, gw=adjTint*0.45f;
      all.postConcat(new ColorMatrix(new float[]{
        c,0,0,0,b+rw,
        0,c,0,0,b+gw,
        0,0,c,0,b+bw,
        0,0,0,1,0
      }));
    }
    p.setColorFilter(new ColorMatrixColorFilter(all));
    return p; }

  void drawScene(Canvas c){
    float w=bmp.getWidth(), h=bmp.getHeight();
    c.save();
    if(rotFine!=0f||flipH||flipV){
      c.translate(w/2f,h/2f);
      if(rotFine!=0f){
        float z=1f+(float)Math.abs(Math.sin(Math.toRadians(rotFine)))*0.32f;
        c.rotate(rotFine); c.scale(z,z);
      }
      c.scale(flipH?-1f:1f,flipV?-1f:1f);
      c.translate(-w/2f,-h/2f);
    }
    c.drawBitmap(bmp,0,0,basePaint());
    c.restore();

    if(adjFade>0){
      Paint fp=new Paint(); fp.setColor((Math.min(180,adjFade)*0x01000000)|0x00FFF8EE);
      c.drawRect(0,0,w,h,fp);
    }
    if(adjVignette>0){
      Paint vp=new Paint(Paint.ANTI_ALIAS_FLAG);
      int alpha=Math.min(235,Math.round(adjVignette*2.25f));
      vp.setShader(new RadialGradient(w/2f,h/2f,Math.max(w,h)*0.68f,new int[]{0x00000000,(alpha<<24)},new float[]{0.32f,1f},Shader.TileMode.CLAMP));
      c.drawRect(0,0,w,h,vp);
    }
    if(ovAlpha>0){
      Paint gp=new Paint(Paint.ANTI_ALIAS_FLAG);
      float x1=0,y1=0,x2=w,y2=h;
      if(ovDir==1){ x1=w/2f; x2=w/2f; } else if(ovDir==2){ y1=h/2f; y2=h/2f; } else if(ovDir==3){ y1=h; y2=0; }
      gp.setShader(new LinearGradient(x1,y1,x2,y2,ovC1,ovC2,Shader.TileMode.CLAMP)); gp.setAlpha(Math.min(255,Math.round(ovAlpha*2.55f)));
      c.drawRect(0,0,w,h,gp);
    }
    for(Sticker s:stickers) c.drawBitmap(s.bmp,stickerMatrix(s),sp);
    drawStrokesAndShapes(c,w,h);
    for(TextItem t:texts) drawText(c,t);

    // Decorative frame around crop box
    drawFrame(c,crop);
  }

  void drawFrame(Canvas c,RectF r){
    if(frameKind==F_NONE) return;
    float minS=Math.min(r.width(),r.height());
    Paint fp=new Paint(Paint.ANTI_ALIAS_FLAG);
    if(frameKind==F_WHITE){
      float b=minS*0.035f; fp.setStyle(Paint.Style.STROKE); fp.setColor(0xFFFFFFFF); fp.setStrokeWidth(b*2f);
      c.drawRect(r,fp);
    } else if(frameKind==F_POLAROID){
      float b=minS*0.045f, bot=minS*0.14f; fp.setStyle(Paint.Style.FILL); fp.setColor(0xFFFAFAFA);
      c.drawRect(r.left,r.top,r.right,r.top+b,fp);
      c.drawRect(r.left,r.top,r.left+b,r.bottom,fp);
      c.drawRect(r.right-b,r.top,r.right,r.bottom,fp);
      c.drawRect(r.left,r.bottom-bot,r.right,r.bottom,fp);
    } else if(frameKind==F_CINEMA){
      float bar=r.height()*0.105f; fp.setStyle(Paint.Style.FILL); fp.setColor(0xFF000000);
      c.drawRect(r.left,r.top,r.right,r.top+bar,fp);
      c.drawRect(r.left,r.bottom-bar,r.right,r.bottom,fp);
    } else if(frameKind==F_NEON){
      float b=minS*0.022f; fp.setStyle(Paint.Style.STROKE); fp.setColor(color); fp.setStrokeWidth(b);
      fp.setMaskFilter(new BlurMaskFilter(Math.max(2f,b*1.6f),BlurMaskFilter.Blur.NORMAL));
      RectF in=new RectF(r); in.inset(b*1.5f,b*1.5f); c.drawRect(in,fp);
      fp.setMaskFilter(null); fp.setColor(0xFFFFFFFF); fp.setStrokeWidth(b*0.35f); c.drawRect(in,fp);
    } else if(frameKind==F_CIRCLE){
      Path outside=new Path(); outside.addRect(r,Path.Direction.CW);
      Path cir=new Path(); cir.addCircle(r.centerX(),r.centerY(),minS*0.48f,Path.Direction.CCW);
      outside.op(cir,Path.Op.DIFFERENCE);
      fp.setStyle(Paint.Style.FILL); fp.setColor(0xFF000000);
      c.drawPath(outside,fp);
    }
  }

  @Override protected void onDraw(Canvas canvas){
    if(bmp==null) return; fit(); canvas.drawColor(0xFF000000);
    float effScale=Math.max(0.01f,scale*vScale);
    canvas.save(); canvas.concat(dispMat); canvas.clipRect(0,0,bmp.getWidth(),bmp.getHeight());
    drawScene(canvas);
    if(dragS!=null){
      Matrix m=stickerMatrix(dragS); RectF r=new RectF(0,0,dragS.bmp.getWidth(),dragS.bmp.getHeight()); Path pa=new Path(); pa.addRect(r,Path.Direction.CW); pa.transform(m);
      Paint dp2=new Paint(Paint.ANTI_ALIAS_FLAG); dp2.setStyle(Paint.Style.STROKE); dp2.setColor(0xFFFFFFFF); dp2.setStrokeWidth(2*dp/effScale);
      dp2.setPathEffect(new DashPathEffect(new float[]{8*dp/effScale,6*dp/effScale},0)); canvas.drawPath(pa,dp2); }
    if(dragT!=null){
      canvas.save(); canvas.rotate(dragT.rot,dragT.x,dragT.y);
      RectF r=bounds(dragT); r.inset(-8/effScale,-6/effScale);
      Paint dp2=new Paint(Paint.ANTI_ALIAS_FLAG); dp2.setStyle(Paint.Style.STROKE); dp2.setColor(0xAAFFFFFF); dp2.setStrokeWidth(1.5f*dp/effScale);
      dp2.setPathEffect(new DashPathEffect(new float[]{6*dp/effScale,5*dp/effScale},0)); canvas.drawRect(r,dp2);
      canvas.restore(); }
    if(tool!=T_CROP){
      ov.setColor(0xCC000000);
      canvas.drawRect(0,0,bmp.getWidth(),crop.top,ov); canvas.drawRect(0,crop.bottom,bmp.getWidth(),bmp.getHeight(),ov);
      canvas.drawRect(0,crop.top,crop.left,crop.bottom,ov); canvas.drawRect(crop.right,crop.top,bmp.getWidth(),crop.bottom,ov); }
    canvas.restore();
    if(tool!=T_CROP) return;
    RectF c=viewRect(crop); RectF img=new RectF(ox,oy,ox+bmp.getWidth()*scale,oy+bmp.getHeight()*scale);
    ov.setColor(0xAA000000);
    canvas.drawRect(img.left,img.top,img.right,c.top,ov); canvas.drawRect(img.left,c.bottom,img.right,img.bottom,ov);
    canvas.drawRect(img.left,c.top,c.left,c.bottom,ov); canvas.drawRect(c.right,c.top,img.right,c.bottom,ov);
    ln.setStyle(Paint.Style.STROKE); ln.setColor(0xFFFFFFFF); ln.setStrokeWidth(2*dp); canvas.drawRect(c,ln);
    ln.setStrokeWidth(dp*0.7f); ln.setColor(0x88FFFFFF);
    for(int i=1;i<3;i++){ canvas.drawLine(c.left+c.width()*i/3f,c.top,c.left+c.width()*i/3f,c.bottom,ln); canvas.drawLine(c.left,c.top+c.height()*i/3f,c.right,c.top+c.height()*i/3f,ln); }
    ln.setStyle(Paint.Style.FILL); ln.setColor(0xFFFFFFFF);
    float[] cx={c.left,c.right,c.right,c.left}, cy={c.top,c.top,c.bottom,c.bottom};
    for(int i=0;i<4;i++) canvas.drawCircle(cx[i],cy[i],7*dp,ln); }

  int hitHandle(float x,float y){
    RectF c=viewRect(crop); float[] cx={c.left,c.right,c.right,c.left}, cy={c.top,c.top,c.bottom,c.bottom}; float r=30*dp;
    for(int i=0;i<4;i++) if(Math.hypot(x-cx[i],y-cy[i])<=r) return i;
    return -1; }
  static float clamp(float v,float a,float b){ return Math.max(a,Math.min(b,v)); }
  static float snapAngle(float deg){
    float n=((deg%360f)+540f)%360f-180f;
    for(float t:new float[]{-180f,-90f,0f,90f,180f}) if(Math.abs(n-t)<4.5f) return t;
    return deg; }

  void startPinch(MotionEvent e){
    float x0=e.getX(0), y0=e.getY(0), x1=e.getX(1), y1=e.getY(1);
    p0d=(float)Math.hypot(x1-x0,y1-y0); p0a=(float)Math.toDegrees(Math.atan2(y1-y0,x1-x0));
    p0sx=(x0+x1)/2f; p0sy=(y0+y1)/2f;
    float[] ip=toImg(p0sx,p0sy); p0mx=ip[0]; p0my=ip[1];
    if(tool!=T_DRAW&&tool!=T_SHAPE){
      if(dragS==null&&dragT==null){ dragT=hitText(p0mx,p0my); if(dragT==null) dragS=hitSticker(p0mx,p0my); }
      if(dragS!=null){ p0scale=dragS.scale; p0rot=dragS.rot; p0x=dragS.x; p0y=dragS.y; mode=5; return; }
      if(dragT!=null){ p0size=dragT.size; p0rot=dragT.rot; p0x=dragT.x; p0y=dragT.y; mode=5; return; }
    }
    if(tool!=T_CROP){
      dragT=null; dragS=null;
      p0vScale=vScale; p0vRot=vRot; p0vTx=vTx; p0vTy=vTy;
      mode=7; } }

  @Override public boolean onTouchEvent(MotionEvent e){
    if(bmp==null) return false;
    gd.onTouchEvent(e); float x=e.getX(), y=e.getY();
    switch(e.getActionMasked()){
      case MotionEvent.ACTION_DOWN: {
        float[] ip=toImg(x,y); float ix=ip[0], iy=ip[1];
        float wFactor=Math.max(0.6f,bmp.getWidth()/900f);
        if(tool==T_DRAW){
          cur=new Stroke(); cur.brush=brush; cur.color=color; cur.color2=color2; cur.grad=grad;
          cur.width=brushW*wFactor*(brush==B_MARKER?2.2f:brush==B_PIXEL?2.6f:brush==B_ERASER?1.8f:1f);
          cur.path.moveTo(ix,iy); cur.path.lineTo(ix+0.01f,iy+0.01f);
          strokes.add(cur); lastX=ix; lastY=iy; mode=4; invalidate(); return true; }
        if(tool==T_SHAPE){
          curShape=new ShapeItem(); curShape.kind=shapeKind; curShape.color=color; curShape.width=brushW*wFactor;
          curShape.x1=ix; curShape.y1=iy; curShape.x2=ix; curShape.y2=iy;
          shapes.add(curShape); mode=9; invalidate(); return true; }
        dragS=null; dragT=hitText(ix,iy);
        if(dragT!=null){ mode=3; dx=dragT.x-ix; dy=dragT.y-iy; invalidate(); return true; }
        dragS=hitSticker(ix,iy);
        if(dragS!=null){ mode=6; dx=dragS.x-ix; dy=dragS.y-iy; invalidate(); return true; }
        if(tool!=T_CROP){
          if(isTransformed()){ mode=8; panSx=x; panSy=y; panTx0=vTx; panTy0=vTy; return true; }
          mode=0; return true; }
        handle=hitHandle(x,y);
        if(handle>=0){
          float[] cx={crop.left,crop.right,crop.right,crop.left}, cy={crop.top,crop.top,crop.bottom,crop.bottom};
          int o=(handle+2)%4; ax=cx[o]; ay=cy[o]; mode=2; return true; }
        if(viewRect(crop).contains(x,y)){ mode=1; lastX=ix; lastY=iy; return true; }
        mode=0; return true; }
      case MotionEvent.ACTION_POINTER_DOWN:
        if(e.getPointerCount()==2){
          if(mode==4&&cur!=null){ strokes.remove(cur); cur=null; }
          if(mode==9&&curShape!=null){ shapes.remove(curShape); curShape=null; }
          startPinch(e); }
        return true;
      case MotionEvent.ACTION_MOVE:
        if(mode==4&&cur!=null){
          float[] ip=toImg(x,y); float ix=ip[0], iy=ip[1];
          cur.path.quadTo(lastX,lastY,(ix+lastX)/2f,(iy+lastY)/2f); lastX=ix; lastY=iy; invalidate(); }
        else if(mode==9&&curShape!=null){
          float[] ip=toImg(x,y); curShape.x2=ip[0]; curShape.y2=ip[1]; invalidate(); }
        else if(mode==5&&e.getPointerCount()>=2){
          float x0=e.getX(0), y0=e.getY(0), x1=e.getX(1), y1=e.getY(1);
          float d=(float)Math.hypot(x1-x0,y1-y0), a=(float)Math.toDegrees(Math.atan2(y1-y0,x1-x0)); float k=d/Math.max(1,p0d);
          float[] ip=toImg((x0+x1)/2f,(y0+y1)/2f); float mx=ip[0], my=ip[1];
          if(dragS!=null){ dragS.scale=clamp(p0scale*k,0.02f,40f); dragS.rot=snapAngle(p0rot+(a-p0a)); dragS.x=p0x+mx-p0mx; dragS.y=p0y+my-p0my; }
          else if(dragT!=null){ dragT.size=clamp(p0size*k,bmp.getWidth()*0.015f,bmp.getWidth()*0.6f); dragT.rot=snapAngle(p0rot+(a-p0a)); dragT.x=p0x+mx-p0mx; dragT.y=p0y+my-p0my; }
          invalidate(); }
        else if(mode==7&&e.getPointerCount()>=2){
          float x0=e.getX(0), y0=e.getY(0), x1=e.getX(1), y1=e.getY(1);
          float d=(float)Math.hypot(x1-x0,y1-y0), a=(float)Math.toDegrees(Math.atan2(y1-y0,x1-x0));
          float msx=(x0+x1)/2f, msy=(y0+y1)/2f;
          float ns=clamp(p0vScale*(d/Math.max(1f,p0d)),0.75f,6f);
          float nr=snapAngle(p0vRot+(a-p0a));
          float cx=getWidth()/2f, cy=getHeight()/2f;
          float vx=p0sx-cx-p0vTx, vy=p0sy-cy-p0vTy;
          float sr=ns/Math.max(0.01f,p0vScale);
          double rad=Math.toRadians(nr-p0vRot); float cs=(float)Math.cos(rad), sn=(float)Math.sin(rad);
          float rvx=(vx*cs-vy*sn)*sr, rvy=(vx*sn+vy*cs)*sr;
          vScale=ns; vRot=nr; vTx=msx-cx-rvx; vTy=msy-cy-rvy;
          changed(); }
        else if(mode==8){ vTx=panTx0+(x-panSx); vTy=panTy0+(y-panSy); changed(); }
        else if(mode==3&&dragT!=null){ float[] ip=toImg(x,y); dragT.x=ip[0]+dx; dragT.y=ip[1]+dy; invalidate(); }
        else if(mode==6&&dragS!=null){ float[] ip=toImg(x,y); dragS.x=ip[0]+dx; dragS.y=ip[1]+dy; invalidate(); }
        else if(mode==1){ float[] ip=toImg(x,y); moveCrop(ip[0]-lastX,ip[1]-lastY); lastX=ip[0]; lastY=ip[1]; invalidate(); }
        else if(mode==2){ float[] ip=toImg(x,y); dragCorner(ip[0],ip[1]); invalidate(); }
        return true;
      case MotionEvent.ACTION_POINTER_UP:
        if(mode==5||mode==7) mode=0;
        return true;
      case MotionEvent.ACTION_UP: case MotionEvent.ACTION_CANCEL:
        if(mode==4&&cur!=null){ pushHistory(cur); cur=null; }
        if(mode==9&&curShape!=null){ pushHistory(curShape); curShape=null; }
        mode=0; dragT=null; dragS=null; invalidate(); return true;
    }
    return true; }

  void moveCrop(float ddx,float ddy){
    float w=crop.width(), h=crop.height(); float l=clamp(crop.left+ddx,0,bmp.getWidth()-w), t=clamp(crop.top+ddy,0,bmp.getHeight()-h);
    crop.set(l,t,l+w,t+h); }
  void dragCorner(float px,float py){
    float bw=bmp.getWidth(), bh=bmp.getHeight(); px=clamp(px,0,bw); py=clamp(py,0,bh);
    float sx=px>=ax?1:-1, sy=py>=ay?1:-1; float w=Math.abs(px-ax), h=Math.abs(py-ay);
    if(aspect>0) h=w/aspect;
    float maxW=sx>0?bw-ax:ax, maxH=sy>0?bh-ay:ay;
    if(w>maxW){ w=maxW; if(aspect>0) h=w/aspect; }
    if(h>maxH){ h=maxH; if(aspect>0) w=h*aspect; }
    float min=40; if(w<min||h<min) return;
    float x2=ax+sx*w, y2=ay+sy*h; crop.set(Math.min(ax,x2),Math.min(ay,y2),Math.max(ax,x2),Math.max(ay,y2)); }

  void setAspect(float a){
    aspect=a; if(a<=0||bmp==null){ invalidate(); return; }
    float bw=bmp.getWidth(), bh=bmp.getHeight(); float w=bw, h=w/a; if(h>bh){ h=bh; w=h*a; }
    crop.set((bw-w)/2f,(bh-h)/2f,(bw+w)/2f,(bh+h)/2f); invalidate(); }

  TextItem addText(String s,int color,float size,int bgStyle,int fontIdx){
    TextItem t=new TextItem(); t.s=s; t.color=color; t.size=size; t.bgStyle=bgStyle; t.fontIdx=fontIdx;
    t.x=crop.centerX(); t.y=crop.centerY(); texts.add(t); pushHistory(t); return t; }
  void remove(TextItem t){ texts.remove(t); history.remove(t); changed(); }

  Bitmap flatten(){
    Bitmap out=Bitmap.createBitmap(bmp.getWidth(),bmp.getHeight(),Bitmap.Config.ARGB_8888); drawScene(new Canvas(out)); return out; }
  void rotate90(){ rotateBy(90); }
  void rotateBy(int deg){
    Bitmap f=flatten(); Matrix m=new Matrix(); m.postRotate(deg);
    Bitmap r=Bitmap.createBitmap(f,0,0,f.getWidth(),f.getHeight(),m,true);
    strokes.clear(); shapes.clear(); stickers.clear(); texts.clear(); history.clear(); redoList.clear();
    presetFilter=null; frameKind=F_NONE; aspect=0; resetAdjustments();
    setBitmap(r); changed(); }

  Bitmap render(){
    int l=Math.round(clamp(crop.left,0,bmp.getWidth()-1)), t=Math.round(clamp(crop.top,0,bmp.getHeight()-1));
    int w=Math.max(1,Math.min(Math.round(crop.width()),bmp.getWidth()-l)), h=Math.max(1,Math.min(Math.round(crop.height()),bmp.getHeight()-t));
    Bitmap out=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888); Canvas c=new Canvas(out);
    c.drawColor(0xFFFFFFFF); c.translate(-l,-t); drawScene(c); return out; }
}
