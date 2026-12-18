package com.mnm.app;
import android.app.Activity;
import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;
import java.io.File;
public class UI {
  static final int DBG=0xFF000000, DCARD=0xFF1C1C1C, DIN=0xFF1E1E1E, GRAY=0xFF9A9A9A, WHITE=0xFFFFFFFF;
  /** App background, cards and incoming bubbles: changeable in Settings → Appearance (see Look). */
  static int BG=DBG, CARD=DCARD, IN=DIN;
  /** Accent colour: user-selectable (Settings → Appearance). ACCD = darker tint, DARKTXT = readable text colour on top of ACC. */
  static int ACC=0xFF3DF0A6, ACCD=0xFF1B6B47, DARKTXT=0xFF0A0F0C, rev;
  static final int[] PRESETS={0xFF3DF0A6,0xFF3BBDFA,0xFFB388FF,0xFFFF6FA5,0xFFFF5C5C,0xFFFF9F43,0xFFFFD93D,0xFF2DD4BF};
  static final int[] STYLES={R.style.Acc0,R.style.Acc1,R.style.Acc2,R.style.Acc3,R.style.Acc4,R.style.Acc5,R.style.Acc6,R.style.Acc7};
  static int mix(int a,int b,float t){ return 0xFF000000|((int)(Color.red(a)*(1-t)+Color.red(b)*t)<<16)|((int)(Color.green(a)*(1-t)+Color.green(b)*t)<<8)|(int)(Color.blue(a)*(1-t)+Color.blue(b)*t); }
  static double lum(int c){ return (0.299*Color.red(c)+0.587*Color.green(c)+0.114*Color.blue(c))/255.0; }
  /** Primary text colour that stays readable on the current background (dark on light themes, white on dark). */
  static int TXT(){ return lum(BG)>0.55?0xFF0A0F0C:WHITE; }
  static void applyTheme(){
    int old=ACC; int c=Store.p==null?PRESETS[0]:Store.i("acc",PRESETS[0]);
    if(lum(c)<0.3) c=mix(c,WHITE,0.45f);                 // never let the accent disappear on the black background
    ACC=0xFF000000|c; ACCD=mix(ACC,BG,0.55f); DARKTXT=lum(ACC)>0.5?0xFF0A0F0C:WHITE;
    int ob=BG, oc=CARD, oi=IN; BG=Look.col("c_bg",DBG); CARD=Look.col("c_card",DCARD); IN=Look.col("c_in",DIN);
    if(old!=ACC||ob!=BG||oc!=CARD||oi!=IN) rev++; }
  static int styleRes(){
    int best=0; long bd=Long.MAX_VALUE;
    for(int i=0;i<PRESETS.length;i++){ int p=PRESETS[i];
      long d=(long)Math.pow(Color.red(p)-Color.red(ACC),2)+(long)Math.pow(Color.green(p)-Color.green(ACC),2)+(long)Math.pow(Color.blue(p)-Color.blue(ACC),2);
      if(d<bd){ bd=d; best=i; } }
    return STYLES[best]; }
  /** Soft press feedback. */
  static void press(final View v){
    v.setOnTouchListener((x,e)->{
      int a=e.getActionMasked();
      if(a==MotionEvent.ACTION_DOWN) x.animate().scaleX(0.9f).scaleY(0.9f).setDuration(90).setInterpolator(new android.view.animation.DecelerateInterpolator()).start();
      else if(a==MotionEvent.ACTION_UP||a==MotionEvent.ACTION_CANCEL) x.animate().scaleX(1f).scaleY(1f).setDuration(260).setInterpolator(new android.view.animation.OvershootInterpolator(3f)).start();
      return false; }); }
  /** Fade + slide in (list rows, new bubbles). */
  static void enter(View v,int idx){
    v.setAlpha(0f); v.setTranslationY(dp(v.getContext(),14));
    v.animate().alpha(1f).translationY(0f).setStartDelay(Math.min(idx*28L,260L)).setDuration(260).setInterpolator(new android.view.animation.DecelerateInterpolator()).start(); }
  static android.graphics.drawable.Drawable ripple(Context c,android.graphics.drawable.Drawable content,int r){
    return new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(0x30FFFFFF),content,rr(c,0xFFFFFFFF,r)); }
  /** Message bubble: all corners round, the one next to the sender is tight on the last bubble of a group (like Telegram / Signal). */
  static GradientDrawable bubble(Context c,int color,int r,boolean out,boolean tail){
    GradientDrawable g=new GradientDrawable(); g.setColor(color); float R=dp(c,r), s=tail?Math.min(R,dp(c,4)):R;
    g.setCornerRadii(out?new float[]{R,R,R,R,s,s,R,R}:new float[]{R,R,R,R,R,R,s,s}); return g; }
  static final int[][] AVG={{0xFFFF885E,0xFFFF516A},{0xFFFFCD6A,0xFFFFA85C},{0xFF82B1FF,0xFF665FFF},{0xFFA0DE7E,0xFF54CB68},{0xFF53EDD6,0xFF28C9B7},{0xFF72D5FD,0xFF2A9EF1},{0xFFE0A2F3,0xFFD669ED}};
  static int dp(Context c,float v){ return Math.round(v*c.getResources().getDisplayMetrics().density); }
  static GradientDrawable rr(Context c,int color,int r){ GradientDrawable g=new GradientDrawable(); g.setColor(color); g.setCornerRadius(dp(c,r)); return g; }
  static GradientDrawable ring(Context c,int color,int r,int w){ GradientDrawable g=new GradientDrawable(); g.setColor(Color.TRANSPARENT); g.setStroke(dp(c,w),color); g.setCornerRadius(dp(c,r)); return g; }
  static TextView tv(Context c,String t,float sp,int color,boolean bold){
    TextView v=new TextView(c); v.setText(Icons.rich(c,t)); v.setTextSize(sp); v.setTextColor(color); if(bold) v.setTypeface(Typeface.DEFAULT_BOLD); return v; }
  static TextView tvPlain(Context c,String t,float sp,int color,boolean bold){
    TextView v=new TextView(c); v.setText(t); v.setTextSize(sp); v.setTextColor(color); if(bold) v.setTypeface(Typeface.DEFAULT_BOLD); return v; }
  static Button btn(Context c,String t,boolean filled){
    Button b=new Button(c); b.setText(Icons.rich(c,t)); b.setAllCaps(false); b.setTextSize(17); b.setTypeface(Typeface.DEFAULT_BOLD);
    b.setTextColor(filled?DARKTXT:ACC);
    GradientDrawable fill=new GradientDrawable(GradientDrawable.Orientation.TL_BR,new int[]{mix(ACC,WHITE,0.18f),ACC}); fill.setCornerRadius(dp(c,30));
    b.setBackground(ripple(c,filled?fill:ring(c,ACC,30,2),30)); b.setStateListAnimator(null); press(b);
    LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,dp(c,56)); lp.topMargin=dp(c,10); b.setLayoutParams(lp); return b; }
  static LinearLayout card(Context c){
    LinearLayout l=new LinearLayout(c); l.setOrientation(LinearLayout.VERTICAL); GradientDrawable cg=rr(c,CARD,28); cg.setStroke(dp(c,1),0x14FFFFFF); l.setBackground(cg);
    l.setPadding(dp(c,18),dp(c,8),dp(c,18),dp(c,14));
    LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2); lp.topMargin=dp(c,14); l.setLayoutParams(lp); return l; }
  static LinearLayout header(final Activity a,String title){
    LinearLayout h=new LinearLayout(a); h.setGravity(Gravity.CENTER_VERTICAL); h.setPadding(0,dp(a,8),0,dp(a,8));
    View back=Icons.bare(a,Icons.BACK,44,WHITE,10);
    back.setOnClickListener(v->a.finish());
    h.addView(back); h.addView(tv(a,title,26,UI.TXT(),true)); return h; }
  /** App-name styles for the main-screen title (Settings → Appearance → App title style). */
  static final int TITLE_STYLES=8;
  static void titleStyle(TextView v,int st){
    v.setAllCaps(false); v.setLetterSpacing(0f);
    switch(st){
      case 1: v.setTypeface(Typeface.DEFAULT_BOLD); v.setAllCaps(true); v.setLetterSpacing(0.08f); break;
      case 2: v.setTypeface(Typeface.create("sans-serif-light",Typeface.NORMAL)); break;
      case 3: v.setTypeface(Typeface.create("sans-serif",Typeface.BOLD_ITALIC)); break;
      case 4: v.setTypeface(Typeface.create("serif",Typeface.BOLD)); break;
      case 5: v.setTypeface(Typeface.create("monospace",Typeface.BOLD)); break;
      case 6: v.setTypeface(Typeface.create("cursive",Typeface.BOLD)); break;
      case 7: v.setTypeface(Typeface.create("sans-serif-black",Typeface.NORMAL)); v.setAllCaps(true); v.setLetterSpacing(0.04f); break;
      default: v.setTypeface(Typeface.DEFAULT_BOLD); } }
  static void titleStyle(TextView v){ titleStyle(v,Store.p==null?0:Store.i("tstyle",0)); }
  static LinearLayout titleRow(Context c,String t,float sp,boolean badge){
    LinearLayout r=new LinearLayout(c); r.setGravity(Gravity.CENTER_VERTICAL);
    TextView v=tv(c,t,sp,Look.barText(),true); v.setSingleLine(true); v.setEllipsize(TextUtils.TruncateAt.END); r.addView(v);
    if(badge){ LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-2,-2); lp.leftMargin=dp(c,6); r.addView(new Badge(c),lp); }
    return r; }
  static TextView circle(Context c,String t,boolean filled,int sizeDp){
    TextView v=tv(c,t,24,filled?DARKTXT:ACC,true); v.setGravity(Gravity.CENTER);
    GradientDrawable g=new GradientDrawable(); g.setShape(GradientDrawable.OVAL);
    if(filled) g.setColor(ACC); else { g.setColor(Color.TRANSPARENT); g.setStroke(dp(c,2),ACC); }
    v.setBackground(g); v.setLayoutParams(new LinearLayout.LayoutParams(dp(c,sizeDp),dp(c,sizeDp))); return v; }
  static View avatar(Context c,String name,int sizeDp,boolean self,boolean saved){
    File f=new File(c.getFilesDir(),"avatar.png");
    if(self&&f.exists()){
      ImageView iv=new ImageView(c); iv.setImageBitmap(BitmapFactory.decodeFile(f.getPath())); iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
      iv.setOutlineProvider(new ViewOutlineProvider(){ @Override public void getOutline(View x,Outline o){ o.setOval(0,0,x.getWidth(),x.getHeight()); } });
      iv.setClipToOutline(true); return iv; }
    if(self&&!saved){
      ImageView lg=new ImageView(c); lg.setImageResource(R.drawable.logo); lg.setScaleType(ImageView.ScaleType.CENTER_CROP);
      lg.setOutlineProvider(new ViewOutlineProvider(){ @Override public void getOutline(View x,Outline o){ o.setOval(0,0,x.getWidth(),x.getHeight()); } });
      lg.setClipToOutline(true); return lg; }
    if(saved){
      FrameLayout f2=new FrameLayout(c); GradientDrawable g=new GradientDrawable(); g.setShape(GradientDrawable.OVAL); g.setColor(0xFF2AABEE); f2.setBackground(g);
      int pd=Math.round(dp(c,sizeDp)*0.24f); Icons ic=new Icons(c,Icons.BOOKMARK,WHITE);
      f2.addView(ic,new FrameLayout.LayoutParams(-1,-1,Gravity.CENTER)); f2.setPadding(pd,pd,pd,pd); return f2; }
    TextView t=new TextView(c); t.setGravity(Gravity.CENTER); t.setTextColor(WHITE); t.setTextSize(sizeDp/2.4f); t.setTypeface(Typeface.DEFAULT_BOLD);
    String ch=(name==null||name.isEmpty()?"?":name.substring(0,name.offsetByCodePoints(0,1)).toUpperCase());
    t.setText(ch);
    int[] gc=AVG[Math.abs(name==null?0:name.hashCode())%AVG.length]; GradientDrawable g=new GradientDrawable(GradientDrawable.Orientation.TL_BR,new int[]{gc[0],gc[1]}); g.setShape(GradientDrawable.OVAL); t.setBackground(g);
    return t; }
  static final android.util.LruCache<String,Bitmap> AVC=new android.util.LruCache<>(30);
  static View logoView(Context c){
    ImageView lg=new ImageView(c); lg.setImageResource(R.drawable.logo); lg.setScaleType(ImageView.ScaleType.CENTER_CROP);
    lg.setOutlineProvider(new ViewOutlineProvider(){ @Override public void getOutline(View x,Outline o){ o.setOval(0,0,x.getWidth(),x.getHeight()); } });
    lg.setClipToOutline(true); return lg; }
  static Bitmap squareFrom(Context c,android.net.Uri u,int size) throws Exception {
    BitmapFactory.Options o=new BitmapFactory.Options(); o.inSampleSize=2;
    Bitmap b=BitmapFactory.decodeStream(c.getContentResolver().openInputStream(u),null,o);
    int m=Math.min(b.getWidth(),b.getHeight());
    return Bitmap.createScaledBitmap(Bitmap.createBitmap(b,(b.getWidth()-m)/2,(b.getHeight()-m)/2,m,m),size,size,true); }
  /** Decodes a picked photo (EXIF rotation applied), scales it down to `max` px and writes a JPEG into the cache. Returns the file path, or null. */
  static String prepPhoto(Context c,android.net.Uri u,String name,int max){
    try{
      BitmapFactory.Options o=new BitmapFactory.Options(); o.inJustDecodeBounds=true;
      BitmapFactory.decodeStream(c.getContentResolver().openInputStream(u),null,o);
      int ss=1; while(Math.max(o.outWidth,o.outHeight)/ss>max) ss*=2;
      BitmapFactory.Options o2=new BitmapFactory.Options(); o2.inSampleSize=ss;
      Bitmap b=BitmapFactory.decodeStream(c.getContentResolver().openInputStream(u),null,o2); if(b==null) return null;
      int ori=android.media.ExifInterface.ORIENTATION_NORMAL;
      try{ ori=new android.media.ExifInterface(c.getContentResolver().openInputStream(u)).getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION,android.media.ExifInterface.ORIENTATION_NORMAL); }catch(Exception e){}
      Matrix mx=new Matrix();
      if(ori==android.media.ExifInterface.ORIENTATION_ROTATE_90) mx.postRotate(90); else if(ori==android.media.ExifInterface.ORIENTATION_ROTATE_180) mx.postRotate(180); else if(ori==android.media.ExifInterface.ORIENTATION_ROTATE_270) mx.postRotate(270);
      if(!mx.isIdentity()) b=Bitmap.createBitmap(b,0,0,b.getWidth(),b.getHeight(),mx,true);
      File f=new File(c.getCacheDir(),name); java.io.FileOutputStream fo=new java.io.FileOutputStream(f); b.compress(Bitmap.CompressFormat.JPEG,88,fo); fo.close();
      return f.getPath();
    }catch(Exception e){ return null; } }
  /** Full-screen avatar with pinch-to-zoom, drag and double-tap (Telegram/Viber style). */
  static void openAvatar(final Activity a,final String id0,final String title){
    if(a==null||id0==null) return;
    String id=Store.isSecret(id0)?Store.secretPeer(id0):id0;
    if(id.isEmpty()||id.equals(Store.SAVED)||id.equals(Official.ID)){ Toast.makeText(a,R.string.no_photo,Toast.LENGTH_SHORT).show(); return; }
    File f=id.equals(Store.id())?new File(a.getFilesDir(),"avatar.png"):Store.avatarFile(id);
    final Bitmap bm=f.exists()?BitmapFactory.decodeFile(f.getPath()):null;
    if(bm==null){ Toast.makeText(a,R.string.no_photo,Toast.LENGTH_SHORT).show(); return; }
    final android.app.Dialog d=new android.app.Dialog(a,android.R.style.Theme_Black_NoTitleBar_Fullscreen);
    FrameLayout root=new FrameLayout(a); root.setBackgroundColor(0xFF000000);
    final ImageView iv=new ImageView(a); iv.setScaleType(ImageView.ScaleType.MATRIX); iv.setImageBitmap(bm);
    root.addView(iv,new FrameLayout.LayoutParams(-1,-1));
    final Matrix m=new Matrix(); final float[] base={1f};
    final String nm=(title==null||title.isEmpty())?(id.equals(Store.id())?Store.name():Store.display(a,id)):title;
    TextView cap=tv(a,nm,16,WHITE,true); cap.setGravity(Gravity.CENTER); cap.setBackgroundColor(0x66000000); cap.setPadding(dp(a,18),dp(a,12),dp(a,18),dp(a,12));
    FrameLayout.LayoutParams cl=new FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM); root.addView(cap,cl);
    TextView x=tv(a,"✕",24,WHITE,true); x.setPadding(dp(a,16),dp(a,8),dp(a,16),dp(a,8)); x.setOnClickListener(v->d.dismiss());
    FrameLayout.LayoutParams xl=new FrameLayout.LayoutParams(-2,-2,Gravity.TOP|Gravity.END); xl.topMargin=dp(a,22); xl.rightMargin=dp(a,10); root.addView(x,xl);
    final Runnable fix=()->{
      float[] v=new float[9]; m.getValues(v); float cur=v[0]; float min=base[0], max=base[0]*5f; float want=Math.max(min,Math.min(max,cur));
      if(Math.abs(want-cur)>0.0001f){ float k=want/cur; m.postScale(k,k,iv.getWidth()/2f,iv.getHeight()/2f); }
      RectF r=new RectF(0,0,bm.getWidth(),bm.getHeight()); m.mapRect(r);
      float vw=iv.getWidth(), vh=iv.getHeight(), dx=0, dy=0;
      if(r.width()<=vw) dx=(vw-r.width())/2f-r.left; else if(r.left>0) dx=-r.left; else if(r.right<vw) dx=vw-r.right;
      if(r.height()<=vh) dy=(vh-r.height())/2f-r.top; else if(r.top>0) dy=-r.top; else if(r.bottom<vh) dy=vh-r.bottom;
      m.postTranslate(dx,dy); iv.setImageMatrix(m); };
    final android.view.ScaleGestureDetector sgd=new android.view.ScaleGestureDetector(a,new android.view.ScaleGestureDetector.SimpleOnScaleGestureListener(){
      @Override public boolean onScale(android.view.ScaleGestureDetector g){ m.postScale(g.getScaleFactor(),g.getScaleFactor(),g.getFocusX(),g.getFocusY()); fix.run(); return true; } });
    final android.view.GestureDetector gd=new android.view.GestureDetector(a,new android.view.GestureDetector.SimpleOnGestureListener(){
      @Override public boolean onDown(MotionEvent e){ return true; }
      @Override public boolean onScroll(MotionEvent e1,MotionEvent e2,float dx,float dy){ m.postTranslate(-dx,-dy); fix.run(); return true; }
      @Override public boolean onDoubleTap(MotionEvent e){ float[] v=new float[9]; m.getValues(v); float k=(v[0]<=base[0]*1.2f?2.5f:1f); m.postScale(k,k,e.getX(),e.getY()); fix.run(); return true; }
      @Override public boolean onSingleTapConfirmed(MotionEvent e){ d.dismiss(); return true; } });
    iv.setOnTouchListener((v,e)->{ sgd.onTouchEvent(e); gd.onTouchEvent(e); return true; });
    d.setContentView(root); d.show();
    iv.post(()->{ float vw=iv.getWidth(), vh=iv.getHeight(); if(vw<=0||vh<=0) return; float sc=Math.min(vw/(float)bm.getWidth(),vh/(float)bm.getHeight()); base[0]=sc;
      m.setScale(sc,sc); m.postTranslate((vw-bm.getWidth()*sc)/2f,(vh-bm.getHeight()*sc)/2f); iv.setImageMatrix(m); }); }

  static View chatAvatar(Context c,String id,String title,int sizeDp){
    if(Store.isSecret(id)){ String p=Store.secretPeer(id); if(!p.isEmpty()){ id=p; title=Store.display(c,p); } }
    if(id.equals(Official.ID)) return logoView(c);
    if(id.equals(Store.SAVED)) return avatar(c,"",sizeDp,false,true);
    File f=Store.avatarFile(id);
    if(f.exists()){
      String key=f.getPath()+f.lastModified(); Bitmap b=AVC.get(key);
      if(b==null){ b=BitmapFactory.decodeFile(f.getPath()); if(b!=null) AVC.put(key,b); }
      if(b!=null){
        ImageView iv=new ImageView(c); iv.setImageBitmap(b); iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        iv.setOutlineProvider(new ViewOutlineProvider(){ @Override public void getOutline(View x,Outline o){ o.setOval(0,0,x.getWidth(),x.getHeight()); } });
        iv.setClipToOutline(true); return iv; } }
    if(Store.group(id)!=null) return defaultChatView(c);       // group / channel without its own photo
    return avatar(c,title,sizeDp,false,false); }
  /** Avatar with a Telegram-style bottom-right online dot that carves a crisp notch into the avatar edge. */
  static View chatAvatarOnline(Context c,String id,String title,int sizeDp,boolean online){
    View inner=chatAvatar(c,id,title,sizeDp);
    if(!online) return inner;
    OnlineAvatarWrap w=new OnlineAvatarWrap(c,sizeDp);
    w.addView(inner,new FrameLayout.LayoutParams(-1,-1));
    return w; }
  static class OnlineAvatarWrap extends FrameLayout {
    final float rPx, cutPx;
    final Paint cutP=new Paint(Paint.ANTI_ALIAS_FLAG), dotP=new Paint(Paint.ANTI_ALIAS_FLAG);
    OnlineAvatarWrap(Context c,int sizeDp){
      super(c); setWillNotDraw(false);
      float d=c.getResources().getDisplayMetrics().density;
      rPx=Math.max(4.5f*d,Math.min(7.5f*d,sizeDp*d*0.135f));
      cutPx=rPx+2.2f*d;
      cutP.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.CLEAR));
      dotP.setStyle(Paint.Style.FILL); dotP.setColor(Look.onlineColor()|0xFF000000); }
    @Override protected void dispatchDraw(Canvas cv){
      int w=getWidth(), h=getHeight(); if(w<=0||h<=0){ super.dispatchDraw(cv); return; }
      int sc=cv.saveLayer(0,0,w,h,null);
      super.dispatchDraw(cv);
      float cx=w-rPx-1.2f*getResources().getDisplayMetrics().density;
      float cy=h-rPx-1.2f*getResources().getDisplayMetrics().density;
      cv.drawCircle(cx,cy,cutPx,cutP);
      dotP.setColor(Look.onlineColor()|0xFF000000);
      cv.drawCircle(cx,cy,rPx,dotP);
      cv.restoreToCount(sc); } }
  /** Default picture (blue chat bubble) for groups, channels and Saved messages that have no photo of their own. */
  static View defaultChatView(Context c){
    ImageView iv=new ImageView(c); iv.setImageResource(R.drawable.chat_default); iv.setScaleType(ImageView.ScaleType.FIT_CENTER); return iv; }
  /** Verified badge: a blue seal with many rounded teeth and a white check mark. */
  static class Badge extends View {
    Paint p=new Paint(Paint.ANTI_ALIAS_FLAG); int s;
    Badge(Context c){ super(c); s=dp(c,20); }
    @Override protected void onMeasure(int w,int h){ setMeasuredDimension(s,s); }
    @Override protected void onDraw(Canvas cv){
      final int n=12; float c=s/2f, ro=s*0.5f, ri=s*0.40f; Path g=new Path();
      for(int i=0;i<n*2;i++){ double a=Math.PI*i/n-Math.PI/2; float r=(i%2==0)?ro:ri;
        float x=c+(float)(Math.cos(a)*r), y=c+(float)(Math.sin(a)*r); if(i==0) g.moveTo(x,y); else g.lineTo(x,y); }
      g.close();
      p.setStyle(Paint.Style.FILL); p.setColor(0xFF2AABEE); p.setPathEffect(new CornerPathEffect(s*0.06f)); cv.drawPath(g,p); p.setPathEffect(null);
      p.setStyle(Paint.Style.STROKE); p.setColor(WHITE); p.setStrokeWidth(s/9f); p.setStrokeCap(Paint.Cap.ROUND); p.setStrokeJoin(Paint.Join.ROUND);
      Path pa=new Path(); pa.moveTo(s*0.28f,s*0.52f); pa.lineTo(s*0.44f,s*0.67f); pa.lineTo(s*0.73f,s*0.35f); cv.drawPath(pa,p); }
  }
}
