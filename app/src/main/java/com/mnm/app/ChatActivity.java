package com.mnm.app;
import android.Manifest;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.media.ExifInterface;
import android.media.MediaPlayer;
import android.media.MediaRecorder;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.OpenableColumns;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.LruCache;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.*;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import org.json.*;
import java.io.*;
import java.text.DateFormat;
import java.text.SimpleDateFormat;
import java.util.*;

public class ChatActivity extends BaseAct {
  final ChatActivity me=this;
  static final long MAX=Net.MAXF;
  static final int MAX_SEND=3; static final long MAX_MB=25L*1024*1024, APK_MAX=120L*1024*1024;
  static final String POLL_MARK="\u0001POLL", VOTE_MARK="\u0001VOTE", POLLEND_MARK="\u0001POLLEND";
  static final String[] QUICK={"❤️","⭐","👍","😂","🔥"};          // quick reactions in the long-press menu (chevron opens the full list)
  static final String[] EMO={"❤️","⭐","🔥","🎁","✅","🛡","🔔","🎵","🎧","☀️","🌙","👍","👎","😂","😍","🎉","😎","🙏","😮","😢","😡","🤝","🥳","😴","🤔","😱","👏","💪","🌍"};
  String chat, secPeer, replyTo, replyId, playing, saveId, savePassword, editingId, flashId; boolean saved,isG,isCh,isSec,off, onceArmed, hasTimers, forceBottom; AlertDialog onceDlg; Object capCb;
  @Override protected boolean isSecure(){ return isSec; }
  byte[] draftMedia; String draftMediaName;  // temporary media being composed for official channel posts
  ListView lv; EditText et; TextView bar, sub, pinTitle, pinPrev; LinearLayout titleBox, pinBar, blockedBar; FrameLayout avHolder; ImageView pinThumb; View pinX; int pinIdx; boolean lastHeadOnline;
  MediaPlayer mp; MediaRecorder rec; File recFile; long recStart;
  final List<JSONObject> list=new ArrayList<>();
  final List<List<JSONObject>> rows=new ArrayList<>();
  final LruCache<String,Bitmap> cache=new LruCache<>(12);
  final Handler h=new Handler(Looper.getMainLooper());
  final Runnable tick=new Runnable(){ public void run(){ refreshSub(); if(++tk%14==0) pres(); h.postDelayed(this,3000); } };
  final Runnable exTick=new Runnable(){ public void run(){
    if(hasTimers){ if(Store.purgeChat(chat)) load(); else tickViews(lv); }
    h.postDelayed(this,1000); } };
  void tickViews(View v){
    if(v instanceof ViewGroup){ ViewGroup g=(ViewGroup)v; for(int i=0;i<g.getChildCount();i++) tickViews(g.getChildAt(i)); }
    else if(v instanceof TextView&&v.getTag() instanceof JSONObject){ String t=meta((JSONObject)v.getTag()); if(!t.contentEquals(((TextView)v).getText())) ((TextView)v).setText(t); } }
  final SimpleDateFormat tf=new SimpleDateFormat("HH:mm",Locale.getDefault());
  final DateFormat df=DateFormat.getDateInstance(DateFormat.MEDIUM);

  ActivityResultLauncher<String> pickPhotos=registerForActivityResult(new ActivityResultContracts.GetMultipleContents(),this::onPhotos);
  ActivityResultLauncher<String> pickVideo=registerForActivityResult(new ActivityResultContracts.GetContent(),this::onVideoPicked);
  ActivityResultLauncher<Intent> sentLauncher=registerForActivityResult(new ActivityResultContracts.StartActivityForResult(),r->{ if(r.getResultCode()==RESULT_OK){ clearReply(); load(); } });
  ActivityResultLauncher<String> pickFile=registerForActivityResult(new ActivityResultContracts.GetContent(),u->sendUri(u,"file"));
  ActivityResultLauncher<String> pickGif=registerForActivityResult(new ActivityResultContracts.GetContent(),this::onGifPicked);
  ActivityResultLauncher<androidx.activity.result.PickVisualMediaRequest> pickMedia=registerForActivityResult(
    new ActivityResultContracts.PickMultipleVisualMedia(MAX_SEND),this::onMediaPicked);
  ActivityResultLauncher<Intent> pickDocs=registerForActivityResult(new ActivityResultContracts.StartActivityForResult(),r->{
    if(r.getResultCode()!=RESULT_OK||r.getData()==null) return;
    Intent d=r.getData(); ClipData c=d.getClipData();
    if(c!=null){ for(int i=0;i<c.getItemCount();i++) sendFileChecked(c.getItemAt(i).getUri()); }
    else if(d.getData()!=null) sendFileChecked(d.getData()); });
  ActivityResultLauncher<Intent> takeVideo=registerForActivityResult(new ActivityResultContracts.StartActivityForResult(),r->{
    Uri u=camUri; if(r.getResultCode()==RESULT_OK&&u!=null) onVideoPicked(u); });
  ActivityResultLauncher<String[]> mediaPerms=registerForActivityResult(new ActivityResultContracts.RequestMultiplePermissions(),r->{
    if(me.attachOv!=null){ closeAttach(); showAttachSheet(); } });
  ActivityResultLauncher<String> saveDoc=registerForActivityResult(new ActivityResultContracts.CreateDocument(),this::saveTo);
  ActivityResultLauncher<android.content.Intent> editLauncher=registerForActivityResult(new ActivityResultContracts.StartActivityForResult(),r->{
    final String id=editingId; editingId=null;
    if(r.getResultCode()!=RESULT_OK||r.getData()==null) return;
    final String out=r.getData().getStringExtra("out"); if(out==null) return;
    new Thread(() -> { try{
      byte[] b=Net.readAll(new File(out));
      if(id==null) Net.sendMedia(chat,"img",b,"photo.jpg",0);
      else { Store.writeMedia(id,b); cache.remove(id); runOnUiThread(this::load); }
    }catch(Exception e){} }).start(); });
  static Uri camUri;                                       // static: survives the activity being recreated while the camera app is open
  ActivityResultLauncher<Uri> takePhoto=registerForActivityResult(new ActivityResultContracts.TakePicture(),ok->{
    final Uri u=camUri; if(!Boolean.TRUE.equals(ok)||u==null) return;
    onPhotos(new ArrayList<>(Collections.singletonList(u))); });
  /** Opens the system camera directly; the shot goes to the same composer/editor as a gallery photo. */
  void openCamera(){
    if(checkSelfPermission(Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED){ requestPermissions(new String[]{Manifest.permission.CAMERA},7); return; }
    try{
      File d=new File(getCacheDir(),"cam"); d.mkdirs();
      File f=new File(d,"shot_"+System.currentTimeMillis()+".jpg");
      camUri=androidx.core.content.FileProvider.getUriForFile(this,getPackageName()+".files",f);
      takePhoto.launch(camUri);
    }catch(Exception e){ Toast.makeText(this,R.string.camera,Toast.LENGTH_SHORT).show(); } }
  ActivityResultLauncher<String> pickAv=registerForActivityResult(new ActivityResultContracts.GetContent(),this::saveAvatar);

  void openMediaPicker(){
    pickMedia.launch(new androidx.activity.result.PickVisualMediaRequest.Builder()
      .setMediaType(ActivityResultContracts.PickVisualMedia.ImageAndVideo.INSTANCE).build()); }

  /** One combined photo+video selection, sent as a single album via the existing shared "alb" id. GIFs keep their animation. */
  void onMediaPicked(java.util.List<Uri> uris){
    if(uris==null||uris.isEmpty()) return;
    final java.util.List<Uri> src=uris.size()>MAX_SEND?uris.subList(0,MAX_SEND):uris;
    if(uris.size()>MAX_SEND) Toast.makeText(this,R.string.attach_max_3,Toast.LENGTH_SHORT).show();
    new Thread(() -> {
      ArrayList<String> paths=new ArrayList<>(), kinds=new ArrayList<>();
      final ArrayList<Uri> gifs=new ArrayList<>();
      for(Uri u:src){
        String type=null; try{ type=getContentResolver().getType(u); }catch(Exception e){}
        long sz=sizeOf(u);
        if(sz>MAX_MB){ runOnUiThread(()->Toast.makeText(me,getString(R.string.attach_too_big,25),Toast.LENGTH_LONG).show()); continue; }
        boolean gif=(type!=null&&type.equals("image/gif"))||Gif.isGif(nameOf(u));
        if(gif){ gifs.add(u); continue; }
        boolean vid=type!=null&&type.startsWith("video/");
        String p=vid?saveVideo(u):savePhoto(u);
        if(p!=null){ paths.add(p); kinds.add(vid?"vid":"img"); }
      }
      final ArrayList<String> ps=paths, ks=kinds;
      runOnUiThread(()->{
        for(Uri u:gifs){
          String nm=nameOf(u); if(!Gif.isGif(nm)) nm="gif_"+System.currentTimeMillis()+".gif";
          final String rp=replyTo, rd=replyId; clearReply();
          Net.sendMediaUri(chat,"img",u,nm,0,"",-1,false,rp,rd);
        }
        sendAlbum(ps,ks);
      });
    }).start(); }

  void sendAlbum(final ArrayList<String> paths,final ArrayList<String> kinds){
    if(paths.isEmpty()) return;
    final String alb=java.util.UUID.randomUUID().toString(), rp=replyTo, rd=replyId; clearReply();
    new Thread(() -> {
      for(int i=0;i<paths.size();i++){
        try{
          File f=new File(paths.get(i)); if(!f.exists()||f.length()>Net.MAXF) continue;
          String k=kinds.get(i); int dur=k.equals("vid")?VideoEditActivity.durationMs(paths.get(i))/1000:0;
          String name=k.equals("vid")?"video.mp4":"photo.jpg";
          Net.sendMediaFile(chat,k,f,name,dur,i==0?"":"",-1,false,i==0?rp:null,i==0?rd:null,true,alb);
        }catch(Exception e){}
      }
      runOnUiThread(this::load);
    }).start(); }

  /** Camera entry: photo uses the existing TakePicture contract, video uses ACTION_VIDEO_CAPTURE. */
  void showCameraChooser(){
    new AlertDialog.Builder(this).setTitle(R.string.attach_camera)
      .setItems(new String[]{getString(R.string.photo),getString(R.string.video)},(d,i)->{
        if(i==0){ openCamera(); return; }
        if(checkSelfPermission(Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED){ requestPermissions(new String[]{Manifest.permission.CAMERA},7); return; }
        try{
          File dir=new File(getCacheDir(),"cam"); dir.mkdirs();
          File f=new File(dir,"shot_"+System.currentTimeMillis()+".mp4");
          camUri=androidx.core.content.FileProvider.getUriForFile(this,getPackageName()+".files",f);
          Intent it=new Intent(android.provider.MediaStore.ACTION_VIDEO_CAPTURE).putExtra(android.provider.MediaStore.EXTRA_OUTPUT,camUri)
            .putExtra(android.provider.MediaStore.EXTRA_SIZE_LIMIT,MAX_MB);
          it.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
          takeVideo.launch(it);
        }catch(Exception e){ Toast.makeText(this,R.string.camera,Toast.LENGTH_SHORT).show(); }
      }).show(); }

  static boolean sameDay(long a,long b){ Calendar x=Calendar.getInstance(), y=Calendar.getInstance(); x.setTimeInMillis(a); y.setTimeInMillis(b);
    return x.get(Calendar.YEAR)==y.get(Calendar.YEAR)&&x.get(Calendar.DAY_OF_YEAR)==y.get(Calendar.DAY_OF_YEAR); }

  BaseAdapter ad=new BaseAdapter(){
    public int getCount(){ return rows.size(); }
    public Object getItem(int i){ return rows.get(i); }
    public long getItemId(int i){ return i; }
    public View getView(int i,View v,ViewGroup g){
      try{ return build(i); }catch(Exception e){ return new View(me); } }
  };

  void rebuildRows(){
    rows.clear();
    int n=list.size();
    for(int i=0;i<n;i++){
      JSONObject m=list.get(i);
      String alb=m.optString("alb","");
      boolean mIsStk = m.optString("fn","").startsWith("stk_");
      if("img".equals(m.optString("k"))&&!mIsStk&&m.optInt("once")!=1&&!m.optBoolean("sys")){
        List<JSONObject> grp=new ArrayList<>(); grp.add(m);
        boolean out=m.optBoolean("out"); String au=m.optString("au","");
        while(i+1<n&&grp.size()<10){
          JSONObject nx=list.get(i+1);
          if(!"img".equals(nx.optString("k"))||nx.optString("fn","").startsWith("stk_")||nx.optInt("once")==1||nx.optBoolean("sys")||nx.optBoolean("out")!=out||!au.equals(nx.optString("au",""))) break;
          String nxAlb=nx.optString("alb","");
          boolean sameAlb=!alb.isEmpty()&&alb.equals(nxAlb);
          long prevTs=grp.get(grp.size()-1).optLong("ts"), nxTs=nx.optLong("ts");
          boolean closeTime=alb.isEmpty()&&nxAlb.isEmpty()&&nx.optString("text","").isEmpty()&&Math.abs(nxTs-prevTs)<=60000L;
          if(sameAlb||closeTime){ grp.add(nx); i++; } else break;
        }
        rows.add(grp);
      } else {
        List<JSONObject> one=new ArrayList<>(1); one.add(m); rows.add(one);
      }
    }
  }

  View build(int i){
    final List<JSONObject> grp=rows.get(i);
    final JSONObject m=grp.get(0), mLast=grp.get(grp.size()-1);
    LinearLayout wrap=new LinearLayout(me); wrap.setOrientation(LinearLayout.VERTICAL);
    long ts=m.optLong("ts");
    if(i==0||!sameDay(ts,rows.get(i-1).get(0).optLong("ts"))){
      TextView d=UI.tv(me,df.format(new Date(ts)),Math.max(10,Math.min(13,Look.fs()-1)),UI.WHITE,false); d.setGravity(Gravity.CENTER); d.setBackground(UI.rr(me,0x66000000,12)); d.setPadding(UI.dp(me,12),UI.dp(me,3),UI.dp(me,12),UI.dp(me,3));
      LinearLayout.LayoutParams dl=new LinearLayout.LayoutParams(-2,-2); dl.gravity=Gravity.CENTER_HORIZONTAL; dl.topMargin=UI.dp(me,8); dl.bottomMargin=UI.dp(me,4); wrap.addView(d,dl); }
    if(m.optBoolean("sys")){
      TextView t=UI.tv(me,sysText(m.optString("text")),Math.max(9,Math.min(14,Look.fs())),Look.grayOn(UI.BG),false); t.setGravity(Gravity.CENTER); t.setPadding(0,UI.dp(me,4),0,UI.dp(me,4));
      wrap.addView(t,new LinearLayout.LayoutParams(-1,-2)); return wrap; }
    boolean out=m.optBoolean("out");
    final int fs=Look.fs(), sm=Math.max(8,Math.round(fs*0.8f)); int col=out?Look.tOut():Look.tIn();
    JSONObject prevM=i>0?rows.get(i-1).get(0):null, nextM=i<rows.size()-1?rows.get(i+1).get(0):null;
    boolean grpStart=prevM!=null&&(prevM.optBoolean("sys")||prevM.optBoolean("out")!=out);
    boolean tail=nextM==null||nextM.optBoolean("sys")||nextM.optBoolean("out")!=out;
    LinearLayout row=new LinearLayout(me); row.setPadding(UI.dp(me,8),UI.dp(me,grpStart?6:1),UI.dp(me,8),UI.dp(me,1)); row.setGravity(out?Gravity.END:Gravity.START);
    boolean isSticker = grp.size()==1 && "img".equals(m.optString("k","")) && m.optString("fn","").startsWith("stk_");
    LinearLayout b=new LinearLayout(me); b.setOrientation(LinearLayout.VERTICAL);
    if(isSticker){ b.setBackground(null); b.setElevation(0); b.setPadding(0,UI.dp(me,2),0,UI.dp(me,2)); }
    else { b.setBackground(UI.bubble(me,out?Look.out():Look.in(),Look.radius(),out,tail)); b.setElevation(UI.dp(me,1));
      b.setPadding(Look.padH(me),Look.padV(me),Look.padH(me),Math.max(2,Look.padV(me)-UI.dp(me,1))); }
    if(isG&&!isCh&&!out&&!m.optString("au").isEmpty()) b.addView(UI.tv(me,Store.display(me,m.optString("au")),sm,UI.ACC,true));
    if(!m.optString("reply").isEmpty()||!m.optString("rid").isEmpty()) b.addView(quote(m,sm,col,out));
    View bv=grp.size()>1?albumBody(grp,fs,col):body(m,fs,col);
    if(grp.size()==1 && bv instanceof TextView && m.optString("k","").isEmpty() && m.optInt("once")!=1){       // keep the bubble as wide as its text, so the reaction chip cannot squeeze it
      TextView tb=(TextView)bv;
      int avail=getResources().getDisplayMetrics().widthPixels-UI.dp(me,16)-2*Look.padH(me);
      int w=(int)Math.ceil(tb.getPaint().measureText(tb.getText().toString()));
      tb.setMinWidth(Math.min(w,avail)); }
    b.addView(bv);
    TextView reactChip=null; LinearLayout.LayoutParams reactLp=null;
    JSONObject rx=m.optJSONObject("rx");
    if(rx!=null&&rx.length()>0){
      Map<String,Integer> cnt=new LinkedHashMap<>(); Iterator<String> it=rx.keys();
      while(it.hasNext()){ String e=rx.optString(it.next()); Integer c=cnt.get(e); cnt.put(e,c==null?1:c+1); }
      StringBuilder sb=new StringBuilder(); for(Map.Entry<String,Integer> en:cnt.entrySet()){ if(sb.length()>0) sb.append("  "); sb.append(en.getKey()); if(en.getValue()>1) sb.append(" ").append(en.getValue()); }
      TextView rt=UI.tvPlain(me,sb.toString(),Math.max(11,fs),UI.WHITE,false); Emoji.style(rt); rt.setBackground(UI.rr(me,0xFF2E2E2E,14)); rt.setPadding(UI.dp(me,10),UI.dp(me,3),UI.dp(me,10),UI.dp(me,3));
      LinearLayout.LayoutParams rl=new LinearLayout.LayoutParams(-2,-2); rl.topMargin=UI.dp(me,4); reactChip=rt; reactLp=rl; }
    TextView mt=UI.tv(me,meta(mLast),Math.max(8,sm-1),col,false); mt.setAlpha(0.7f); mt.setGravity(Gravity.END); mt.setTag(mLast); b.addView(mt);
    LinearLayout colm=new LinearLayout(me); colm.setOrientation(LinearLayout.VERTICAL); colm.setGravity(out?Gravity.END:Gravity.START);
    colm.addView(b,new LinearLayout.LayoutParams(-2,-2));
    if(reactChip!=null) colm.addView(reactChip,reactLp);
    row.addView(colm,new LinearLayout.LayoutParams(-2,-2)); wrap.addView(row);
    String mid=m.optString("id");
    boolean hitFlash=false; for(JSONObject gm:grp) if(gm.optString("id").equals(flashId)) hitFlash=true;
    if(hitFlash){ row.setBackgroundColor(0x33FFFFFF); }
    if(i>=animFrom&&animated.add(mid)){ row.setAlpha(0f); row.setTranslationY(UI.dp(me,18)); row.setScaleX(0.96f); row.setScaleY(0.96f); row.setPivotX(out?UI.dp(me,300):0f);
      row.animate().alpha(1f).translationY(0f).scaleX(1f).scaleY(1f).setDuration(240).setInterpolator(new android.view.animation.DecelerateInterpolator()).start(); }
    return wrap; }

  int animFrom=Integer.MAX_VALUE; boolean loadedOnce; final Set<String> animated=new HashSet<>();
  JSONObject findMsg(String id){ if(id==null||id.isEmpty()) return null; for(JSONObject o:list) if(id.equals(o.optString("id"))) return o; return null; }
  Bitmap thumb(JSONObject o){
    if(o==null||!"img".equals(o.optString("k"))||o.optInt("once")==1) return null; File f=Store.mediaFile(o.optString("id")); if(!f.exists()) return null;
    String key="t_"+o.optString("id"); Bitmap b=cache.get(key);
    if(b==null){ BitmapFactory.Options op=new BitmapFactory.Options(); op.inSampleSize=8; b=BitmapFactory.decodeFile(f.getPath(),op); if(b!=null) cache.put(key,b); }
    return b; }
  String authorOf(JSONObject o){
    if(o.optBoolean("out")) return getString(R.string.you);
    String au=o.optString("au",""); return Store.display(me,au.isEmpty()?chat:au); }
  /** Quote block inside a bubble: accent bar, small photo (if the original is a photo), author and text. Tap = jump to the original. */
  View quote(final JSONObject m,int sm,int col,boolean out){
    final String rid=m.optString("rid"); JSONObject o=findMsg(rid);
    LinearLayout q=new LinearLayout(me); q.setGravity(Gravity.CENTER_VERTICAL);
    q.setBackground(UI.rr(me,Look.light(out?Look.out():Look.in())?0x14000000:0x22FFFFFF,8)); q.setPadding(0,0,UI.dp(me,8),0);
    View bar=new View(me); bar.setBackgroundColor(out?col:UI.ACC);
    q.addView(bar,new LinearLayout.LayoutParams(UI.dp(me,3),UI.dp(me,34)));
    Bitmap tb=thumb(o);
    if(tb!=null){ ImageView iv=new ImageView(me); iv.setScaleType(ImageView.ScaleType.CENTER_CROP); iv.setImageBitmap(tb);
      LinearLayout.LayoutParams il=new LinearLayout.LayoutParams(UI.dp(me,34),UI.dp(me,34)); il.leftMargin=UI.dp(me,6); q.addView(iv,il); }
    LinearLayout t=new LinearLayout(me); t.setOrientation(LinearLayout.VERTICAL); t.setPadding(UI.dp(me,8),UI.dp(me,3),0,UI.dp(me,3));
    if(o!=null){ TextView a=UI.tv(me,authorOf(o),sm,out?col:UI.ACC,true); a.setSingleLine(true); t.addView(a); }
    TextView x=UI.tvPlain(me,o!=null?Store.label(o):m.optString("reply"),sm,col,false); x.setAlpha(0.85f); x.setMaxLines(2); x.setEllipsize(android.text.TextUtils.TruncateAt.END); t.addView(x);
    q.addView(t,new LinearLayout.LayoutParams(-2,-2));
    LinearLayout.LayoutParams ql=new LinearLayout.LayoutParams(-1,-2); ql.bottomMargin=UI.dp(me,4); q.setLayoutParams(ql);
    if(o!=null) q.setOnClickListener(v->jumpTo(rid));
    return q; }
  void jumpTo(String id){
    for(int i=0;i<rows.size();i++) for(JSONObject o:rows.get(i)) if(id.equals(o.optString("id"))){
      flashId=id; ad.notifyDataSetChanged();
      final int pos=i; lv.post(()->lv.smoothScrollToPosition(pos));
      h.postDelayed(()->{ flashId=null; ad.notifyDataSetChanged(); },1400); return; } }

  String meta(JSONObject m){
    boolean out=m.optBoolean("out"); String meta=tf.format(new Date(m.optLong("ts")));
    if(m.optInt("ed")==1) meta=getString(R.string.edited)+"  "+meta;
    if(isG){ int vc=Store.viewCount(m); if(vc>0||isCh) meta="👁 "+vc+"  "+meta; }   // post views (groups and channels)
    long xa=m.optLong("xat",0);
    if(xa>0) meta="⏱ "+Store.remFmt(Math.max(0,xa-System.currentTimeMillis()))+"  "+meta;   // disappearing message: countdown
    else if(m.optInt("tl")>0) meta="⏱  "+meta;                                                // not read yet: the timer has not started
    if(out) meta+=(saved||isG||off)?"  ✓":(m.optInt("st")==1?"  ✓✓":"  ✓");
    if(Store.isMsgPinned(chat,m.optString("id"))) meta="📌  "+meta;
    return meta; }

  String sysText(String code){
    if(code.startsWith("pin:")){ String p=code.substring(4); return "📌 "+getString(R.string.msg_pinned)+(p.isEmpty()?"":": "+p); }
    if(code.startsWith("ttl:")){ try{ return "⏱ "+getString(R.string.t_title)+": "+Store.ttlLabel(me,Integer.parseInt(code.substring(4))); }catch(Exception e){} }
    if(code.equals("sec_wait")) return "🔒 "+getString(R.string.sec_wait);
    if(code.equals("sec_open")) return "🔒 "+getString(R.string.sec_started);
    if(code.equals("sec_end")) return "🔒 "+getString(R.string.sec_ended);
    if(code.equals("sec_shot")) return "📸 "+getString(R.string.sec_shot_peer);
    if(code.equals("sec_shot_me")) return "📸 "+getString(R.string.sec_shot_me);
    if(code.equals("missed")) return "📞 "+getString(R.string.missed);
    if(code.equals("noans")) return "📞 "+getString(R.string.no_answer);
    if(code.startsWith("call:")||code.startsWith("vcall:")){ try{ boolean vid=code.startsWith("vcall:"); return (vid?"📹 ":"📞 ")+getString(vid?R.string.video_call:R.string.call_log)+" · "+fmt((int)Long.parseLong(code.substring(vid?6:5))); }catch(Exception e){} }
    return "📞"; }

  // ---------- message body (text or media) ----------
  // ---- links in messages: tap opens the video/post in the app of that social network ----
  float tapX,tapY;
  static final java.util.regex.Pattern URL_RE=java.util.regex.Pattern.compile("(?i)(https?://[^\\s<>\"]+|www\\.[^\\s<>\"]+|\\b(?:[a-z0-9-]+\\.)*(?:facebook\\.com|fb\\.watch|fb\\.com|instagram\\.com|instagr\\.am|tiktok\\.com|youtu\\.be|youtube\\.com|x\\.com|twitter\\.com|t\\.me|vk\\.com|reddit\\.com|pinterest\\.com|snapchat\\.com)/[^\\s<>\"]*)");
  static class LinkSpan extends android.text.style.ClickableSpan{ final String url; LinkSpan(String u){ url=u; }
    public void onClick(View v){}                                    // taps are handled in tapLink() so that long press keeps working
    public void updateDrawState(android.text.TextPaint p){ p.setUnderlineText(true); } }
  void linkify(TextView t,String text){
    java.util.regex.Matcher mt=URL_RE.matcher(text); android.text.SpannableString ss=null;
    while(mt.find()){
      int st=mt.start(), en=mt.end();
      while(en>st&&".,;:!?)]}\u00bb\"'".indexOf(text.charAt(en-1))>=0) en--;
      if(en<=st) continue;
      if(ss==null) ss=new android.text.SpannableString(text);
      ss.setSpan(new LinkSpan(text.substring(st,en)),st,en,android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE); }
    if(ss!=null) t.setText(ss); }
  boolean tapLink(View v){
    if(v instanceof TextView){
      TextView t=(TextView)v; CharSequence cs=t.getText(); android.text.Layout lay=t.getLayout();
      if(!(cs instanceof android.text.Spanned)||lay==null) return false;
      int[] loc=new int[2]; t.getLocationOnScreen(loc);
      float x=tapX-loc[0]-t.getTotalPaddingLeft()+t.getScrollX(), y=tapY-loc[1]-t.getTotalPaddingTop()+t.getScrollY();
      if(x<0||y<0||y>lay.getHeight()) return false;
      int line=lay.getLineForVertical((int)y); if(x>lay.getLineRight(line)) return false;
      int off=lay.getOffsetForHorizontal(line,x);
      RichText.SpoilerClickSpan[] ssp=((android.text.Spanned)cs).getSpans(off,off,RichText.SpoilerClickSpan.class);
      if(ssp.length>0){ ssp[0].onClick(t); ad.notifyDataSetChanged(); return true; }
      LinkSpan[] sp=((android.text.Spanned)cs).getSpans(off,off,LinkSpan.class);
      if(sp.length>0){ openLink(sp[0].url); return true; } return false; }
    if(v instanceof ViewGroup){ ViewGroup g=(ViewGroup)v; for(int c=0;c<g.getChildCount();c++) if(tapLink(g.getChildAt(c))) return true; }
    return false; }
  static String[] appsFor(String h){
    if(h.endsWith("facebook.com")||h.endsWith("fb.watch")||h.endsWith("fb.com")) return new String[]{"com.facebook.katana","com.facebook.lite"};
    if(h.endsWith("instagram.com")||h.endsWith("instagr.am")) return new String[]{"com.instagram.android"};
    if(h.endsWith("tiktok.com")) return new String[]{"com.zhiliaoapp.musically","com.ss.android.ugc.trill","com.zhiliaoapp.musically.go"};
    if(h.endsWith("youtube.com")||h.equals("youtu.be")) return new String[]{"com.google.android.youtube"};
    if(h.equals("x.com")||h.endsWith("twitter.com")) return new String[]{"com.twitter.android"};
    if(h.equals("t.me")) return new String[]{"org.telegram.messenger"};
    if(h.endsWith("vk.com")) return new String[]{"com.vkontakte.android"};
    if(h.endsWith("reddit.com")) return new String[]{"com.reddit.frontpage"};
    if(h.endsWith("pinterest.com")) return new String[]{"com.pinterest"};
    if(h.endsWith("snapchat.com")) return new String[]{"com.snapchat.android"};
    return new String[0]; }
  void openLink(String u){
    if(!u.matches("(?i)^[a-z][a-z0-9+.-]*://.*")) u="https://"+u;
    if(!u.toLowerCase(Locale.ROOT).startsWith("http://")&&!u.toLowerCase(Locale.ROOT).startsWith("https://")) return;   // only http(s) links
    Uri uri=Uri.parse(u); String host=uri.getHost()==null?"":uri.getHost().toLowerCase();
    for(String p:appsFor(host)){                                     // the social network's own app first
      try{ startActivity(new Intent(Intent.ACTION_VIEW,uri).setPackage(p)); return; }catch(Exception e){} }
    try{ startActivity(new Intent(Intent.ACTION_VIEW,uri)); }catch(Exception e){ Toast.makeText(this,u,Toast.LENGTH_SHORT).show(); } }

  View body(final JSONObject m,int fs,int col){
    final String k=m.optString("k","");
    if(m.optInt("once")==1){
      boolean o=m.optBoolean("out"), burned=m.optInt("burned")==1, ready=!m.has("k")||Store.mediaFile(m.optString("id")).exists();
      String txt=burned?getString(R.string.once_opened):o?getString(R.string.once_sent):getString(R.string.once_tap);
      TextView t=UI.tv(me,(!burned&&!o&&!ready?"⬇ ":"")+"🔥 "+txt,Math.min(fs,22),col,false); t.setPadding(0,UI.dp(me,6),0,UI.dp(me,6));
      if(!o&&!burned&&ready) t.setOnClickListener(v->openOnce(m));
      return t; }
    if(k.isEmpty()){
      String tx=m.optString("text","");
      if(tx.startsWith(POLLEND_MARK)||tx.startsWith(VOTE_MARK)) return UI.tvPlain(me,"",fs,col,false);
      if(tx.startsWith(POLL_MARK)) return pollBubble(m,tx,fs,col);
      TextView tt=UI.tvPlain(me,"",fs,col,false);
      tt.setText(RichText.parse(tx,m.optString("id"),()->ad.notifyDataSetChanged()));
      return tt; }
    final String id=m.optString("id"); final File f=Store.mediaFile(id); final boolean ok=f.exists(); boolean out=m.optBoolean("out");
    int pct=Net.pct(id);
    String st="";
    if(out&&m.optInt("up")==1) st=pct>=0?("⏳ "+pct+"% "):"⏳ "; else if(out&&m.optInt("up")==2) st="✗ "; else if(!ok) st=m.optInt("dl")==2?"✗ ":(pct>=0?("⬇ "+pct+"% "):"⬇ ");
    if(k.equals("img")&&ok){
      if(Gif.isGif(m.optString("fn",""))){
        android.graphics.drawable.Drawable gd=Gif.animated(this,f);
        if(gd!=null){ ImageView iv=new ImageView(me); iv.setAdjustViewBounds(true); iv.setMaxWidth(UI.dp(me,240)); iv.setMaxHeight(UI.dp(me,320)); iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
          iv.setImageDrawable(gd); iv.setOnClickListener(v->openSinglePhotoGallery(id)); return withCap(iv,m,fs,col); } }
      boolean isStk = m.optString("fn","").startsWith("stk_");
      ImageView iv=new ImageView(me); iv.setAdjustViewBounds(true);
      iv.setMaxWidth(UI.dp(me, isStk ? 156 : 240)); iv.setMaxHeight(UI.dp(me, isStk ? 156 : 320));
      Bitmap bm=cache.get(id);
      if(bm==null){ bm=isStk ? android.graphics.BitmapFactory.decodeFile(f.getPath()) : decodeScaled(f.getPath(),720); if(bm!=null) cache.put(id,bm); }
      iv.setImageBitmap(bm);
      if(!isStk) iv.setOnClickListener(v->openSinglePhotoGallery(id));
      return withCap(iv,m,fs,col); }
    if(k.equals("vid")&&ok){                       // stable inline preview (thumbnail + play); no VideoView in the list -> composer never blocked
      FrameLayout vf=new FrameLayout(me);
      ImageView pre=new ImageView(me);
      pre.setScaleType(ImageView.ScaleType.CENTER_CROP);
      final String vidId=id; final String vidFn=m.optString("fn","video.mp4");
      Bitmap tb=null;
      try{ tb=android.media.ThumbnailUtils.createVideoThumbnail(f.getPath(), android.provider.MediaStore.Video.Thumbnails.MINI_KIND); }catch(Exception e){}
      if(tb!=null) pre.setImageBitmap(tb); else pre.setBackgroundColor(0xFF111111);
      vf.addView(pre,new FrameLayout.LayoutParams(UI.dp(me,240),UI.dp(me,320)));
      TextView pb=UI.tv(me,"▶",48,0xFFFFFFFF,true); pb.setGravity(Gravity.CENTER); pb.setShadowLayer(6f,0f,2f,0xB0000000);
      vf.addView(pb,new FrameLayout.LayoutParams(UI.dp(me,240),UI.dp(me,320)));
      View.OnClickListener play=v->showVideo(f,vidId,vidFn);
      pre.setOnClickListener(play); pb.setOnClickListener(play);
      return withCap(vf,m,fs,col); }
    String label;
    boolean pwLocked=m.optInt("pw")==1||(ok&&FileLock.isLocked(f));
    if(k.equals("aud")) label=(id.equals(playing)?"⏹":"▶")+"  🎤 "+fmt(m.optInt("d"));
    else if(k.equals("img")) label="🖼";
    else if(k.equals("vid")) label="🎬 "+m.optString("fn")+" · "+size(m.optLong("sz"));
    else if(pwLocked) label="🔒 "+m.optString("fn")+" · "+size(m.optLong("sz"))+" · "+getString(R.string.file_locked_badge);
    else label="📎 "+m.optString("fn")+" · "+size(m.optLong("sz"));
    TextView t=UI.tv(me,st+label,Math.min(fs,22),pwLocked&&!out?UI.ACC:col,pwLocked); t.setPadding(0,UI.dp(me,6),0,UI.dp(me,6));
    if(ok) t.setOnClickListener(v->{
      if(k.equals("aud")) play(id); else if(k.equals("vid")) showVideo(f,id,m.optString("fn","video.mp4"));
      else if(k.equals("file")) saveMedia(m); });
    return withCap(t,m,fs,col); }
  /** Caption under a photo, video or file, like Telegram. */
  View withCap(View media,JSONObject m,int fs,int col){
    String cap=m.optString("text",""); if(cap.isEmpty()) return media;
    LinearLayout box=new LinearLayout(me); box.setOrientation(LinearLayout.VERTICAL); box.addView(media);
    TextView ct=UI.tvPlain(me,"",Math.max(13,fs-1),col,false); ct.setPadding(0,UI.dp(me,4),0,0);
    ct.setText(RichText.parse(cap,m.optString("id")+"_cap",()->ad.notifyDataSetChanged()));
    box.addView(ct); return box; }
  static String fmt(int s){ return (s/60)+":"+String.format("%02d",s%60); }
  static String size(long b){
    if(b>=1024L*1024*1024) return String.format(Locale.US,"%.2f GB",b/1073741824.0);
    return b<1024*1024? (b/1024+1)+" KB" : String.format(Locale.US,"%.1f MB",b/1048576.0); }

  void showImage(File f,final String id,final String name){
    openSinglePhotoGallery(id); }

  /** Continuous Telegram-style photo album grid (2..10 photos in one bubble, tap any photo to swipe through them). */
  View albumBody(final List<JSONObject> grp,int fs,int col){
    int n=grp.size();
    int totalW=Math.min(UI.dp(me,268),(int)(getResources().getDisplayMetrics().widthPixels*0.72f));
    int gap=UI.dp(me,2);
    int[] pattern;
    switch(n){
      case 2: pattern=new int[]{2}; break;
      case 3: pattern=new int[]{1,2}; break;
      case 4: pattern=new int[]{2,2}; break;
      case 5: pattern=new int[]{2,3}; break;
      case 6: pattern=new int[]{3,3}; break;
      case 7: pattern=new int[]{2,2,3}; break;
      case 8: pattern=new int[]{2,3,3}; break;
      case 9: pattern=new int[]{3,3,3}; break;
      default: pattern=new int[]{2,2,3,3}; break;
    }
    LinearLayout grid=new LinearLayout(me); grid.setOrientation(LinearLayout.VERTICAL);
    grid.setLayoutParams(new LinearLayout.LayoutParams(totalW,-2));
    int idx=0; String cap="";
    for(JSONObject gm:grp){ String t=gm.optString("text",""); if(cap.isEmpty()&&!t.isEmpty()) cap=t; }
    for(int r=0;r<pattern.length&&idx<n;r++){
      int cols=Math.min(pattern[r],n-idx);
      LinearLayout row=new LinearLayout(me); row.setOrientation(LinearLayout.HORIZONTAL);
      int tileW=(totalW-gap*(cols-1))/cols;
      int tileH=(cols==1)?Math.round(totalW*0.62f):(cols==2?(n==2?Math.round(totalW*0.65f):tileW):tileW);
      for(int c=0;c<cols;c++){
        final int pos=idx++;
        final JSONObject gm=grp.get(pos); final String gid=gm.optString("id");
        final File gf=Store.mediaFile(gid); final boolean ok=gf.exists();
        FrameLayout cell=new FrameLayout(me); cell.setBackgroundColor(0xFF1A1A1A);
        if(ok){
          ImageView iv=new ImageView(me); iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
          Bitmap bm=cache.get(gid);
          if(bm==null){ bm=decodeScaled(gf.getPath(),640); if(bm!=null) cache.put(gid,bm); }
          if(bm!=null) iv.setImageBitmap(bm);
          cell.addView(iv,new FrameLayout.LayoutParams(-1,-1));
        } else {
          int pct=Net.pct(gid);
          TextView tv=UI.tv(me,pct>=0?("⬇ "+pct+"%"):"🖼",13,UI.WHITE,true); tv.setGravity(Gravity.CENTER);
          cell.addView(tv,new FrameLayout.LayoutParams(-1,-1));
        }
        int pct=Net.pct(gid);
        if(gm.optBoolean("out")&&gm.optInt("up")==1){
          TextView up=UI.tv(me,pct>=0?("⏳ "+pct+"%"):"⏳",11,UI.WHITE,true); up.setBackground(UI.rr(me,0x99000000,8));
          up.setPadding(UI.dp(me,5),UI.dp(me,2),UI.dp(me,5),UI.dp(me,2));
          FrameLayout.LayoutParams ulp=new FrameLayout.LayoutParams(-2,-2,Gravity.CENTER); cell.addView(up,ulp);
        }
        cell.setOutlineProvider(new android.view.ViewOutlineProvider(){ @Override public void getOutline(View v,android.graphics.Outline o){ o.setRoundRect(0,0,v.getWidth(),v.getHeight(),UI.dp(me,6)); } });
        cell.setClipToOutline(true);
        cell.setOnClickListener(v->showPhotoGallery(grp,pos));
        cell.setOnLongClickListener(v->{ actions(grp.get(0),grp); return true; });
        LinearLayout.LayoutParams clp=new LinearLayout.LayoutParams(tileW,tileH);
        if(c>0) clp.leftMargin=gap;
        row.addView(cell,clp);
      }
      LinearLayout.LayoutParams rlp=new LinearLayout.LayoutParams(totalW,-2);
      if(r>0) rlp.topMargin=gap;
      grid.addView(row,rlp);
    }
    if(cap.isEmpty()) return grid;
    LinearLayout box=new LinearLayout(me); box.setOrientation(LinearLayout.VERTICAL); box.addView(grid);
    TextView ct=UI.tv(me,cap,Math.max(13,fs-1),col,false); ct.setPadding(0,UI.dp(me,4),0,0); linkify(ct,cap); box.addView(ct);
    return box; }

  void openSinglePhotoGallery(String targetId){
    List<JSONObject> photos=new ArrayList<>(); int start=0;
    for(JSONObject m:list){
      if("img".equals(m.optString("k"))&&m.optInt("once")!=1&&Store.mediaFile(m.optString("id")).exists()){
        if(targetId.equals(m.optString("id"))) start=photos.size();
        photos.add(m);
      }
    }
    if(photos.isEmpty()) return;
    showPhotoGallery(photos,start); }

  /** Full-screen Telegram-style swipeable & pinch-zoomable photo gallery viewer. */
  void showPhotoGallery(final List<JSONObject> src,int startIdx){
    final List<JSONObject> photos=new ArrayList<>(); int idx0=0;
    for(int i=0;i<src.size();i++){
      JSONObject m=src.get(i);
      if(Store.mediaFile(m.optString("id")).exists()){
        if(i==startIdx) idx0=photos.size();
        photos.add(m);
      }
    }
    if(photos.isEmpty()) return;
    final int[] cur={idx0};
    final android.app.Dialog dlg=new android.app.Dialog(this,android.R.style.Theme_Black_NoTitleBar_Fullscreen);
    FrameLayout root=new FrameLayout(this); root.setBackgroundColor(0xFF000000);

    final TextView counter=UI.tv(this,"",16,UI.WHITE,true); counter.setGravity(Gravity.CENTER);
    final TextView capTv=UI.tv(this,"",14,0xFFDDDDDD,false); capTv.setGravity(Gravity.CENTER); capTv.setPadding(UI.dp(this,16),UI.dp(this,6),UI.dp(this,16),UI.dp(this,6));
    final LinearLayout strip=new LinearLayout(this); strip.setOrientation(LinearLayout.HORIZONTAL); strip.setGravity(Gravity.CENTER_VERTICAL);
    final HorizontalScrollView stripSc=new HorizontalScrollView(this); stripSc.setHorizontalScrollBarEnabled(false); stripSc.addView(strip);
    final List<View> thumbViews=new ArrayList<>();

    final Runnable[] refreshRef=new Runnable[1];
    final GalleryImageView giv=new GalleryImageView(this,dir->{
      int next=cur[0]+dir;
      if(next>=0&&next<photos.size()){ cur[0]=next; refreshRef[0].run(); return true; }
      return false;
    });
    root.addView(giv,new FrameLayout.LayoutParams(-1,-1));

    // Top bar: Close | Counter | Save
    LinearLayout top=new LinearLayout(this); top.setGravity(Gravity.CENTER_VERTICAL); top.setBackgroundColor(0x99000000);
    int sb=0; try{ int r=getResources().getIdentifier("status_bar_height","dimen","android"); if(r>0) sb=getResources().getDimensionPixelSize(r); }catch(Exception e){}
    top.setPadding(UI.dp(this,8),sb+UI.dp(this,8),UI.dp(this,8),UI.dp(this,8));
    TextView close=UI.tv(this,"✕",22,UI.WHITE,true); close.setPadding(UI.dp(this,12),UI.dp(this,6),UI.dp(this,12),UI.dp(this,6)); close.setOnClickListener(v->dlg.dismiss());
    top.addView(close);
    top.addView(counter,new LinearLayout.LayoutParams(0,-2,1));
    TextView save=UI.tv(this,"⬇ "+getString(R.string.save_media),14,UI.ACC,true); save.setPadding(UI.dp(this,12),UI.dp(this,6),UI.dp(this,12),UI.dp(this,6));
    save.setOnClickListener(v->{
      JSONObject m=photos.get(cur[0]); String fn=m.optString("fn","photo.jpg");
      saveMediaId(m.optString("id"),saveName("img",fn));
    });
    top.addView(save);
    root.addView(top,new FrameLayout.LayoutParams(-1,-2,Gravity.TOP));

    // Bottom caption + clickable thumbnail strip
    LinearLayout bot=new LinearLayout(this); bot.setOrientation(LinearLayout.VERTICAL); bot.setBackgroundColor(0x99000000);
    bot.setPadding(UI.dp(this,8),UI.dp(this,6),UI.dp(this,8),UI.dp(this,14));
    bot.addView(capTv);
    if(photos.size()>1){
      for(int i=0;i<photos.size();i++){
        final int k=i;
        FrameLayout tb=new FrameLayout(this);
        ImageView tiv=new ImageView(this); tiv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        File tf=Store.mediaFile(photos.get(i).optString("id"));
        Bitmap tbm=decodeScaled(tf.getPath(),200);
        if(tbm!=null) tiv.setImageBitmap(tbm);
        tb.addView(tiv,new FrameLayout.LayoutParams(-1,-1));
        tb.setPadding(UI.dp(this,2),UI.dp(this,2),UI.dp(this,2),UI.dp(this,2));
        tb.setOnClickListener(v->{ cur[0]=k; refreshRef[0].run(); });
        LinearLayout.LayoutParams tlp=new LinearLayout.LayoutParams(UI.dp(this,50),UI.dp(this,50)); tlp.rightMargin=UI.dp(this,6);
        strip.addView(tb,tlp); thumbViews.add(tb);
      }
      bot.addView(stripSc,new LinearLayout.LayoutParams(-1,-2));
    }
    root.addView(bot,new FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM));

    refreshRef[0]=()->{
      JSONObject m=photos.get(cur[0]);
      File f=Store.mediaFile(m.optString("id"));
      giv.setImage(decodeScaled(f.getPath(),2048));
      counter.setText(photos.size()>1?((cur[0]+1)+" / "+photos.size()):getString(R.string.photo));
      String cp=m.optString("text","");
      if(cp.isEmpty()&&photos.size()>1){ for(JSONObject x:photos){ String t=x.optString("text",""); if(!t.isEmpty()){ cp=t; break; } } }
      capTv.setText(cp); capTv.setVisibility(cp.isEmpty()?View.GONE:View.VISIBLE);
      for(int i=0;i<thumbViews.size();i++){
        thumbViews.get(i).setBackground(i==cur[0]?UI.ring(me,UI.ACC,8,2):UI.rr(me,0x00000000,8));
      }
      if(cur[0]<thumbViews.size()){
        final View tv=thumbViews.get(cur[0]);
        stripSc.post(()->stripSc.smoothScrollTo(Math.max(0,tv.getLeft()-stripSc.getWidth()/2+tv.getWidth()/2),0));
      }
    };
    refreshRef[0].run();
    dlg.setContentView(root); dlg.show(); }

  interface SwipeCb { boolean onSwipe(int dir); }
  /** Zoomable & horizontally swipeable image view for the full-screen photo gallery. */
  static class GalleryImageView extends View {
    final SwipeCb cb; Bitmap bmp;
    float zoom=1f, panX=0f, panY=0f, swipeX=0f;
    float x0, y0, panX0, panY0, p0d, p0z; int mode; long lastTap;
    final android.graphics.Paint bp=new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG|android.graphics.Paint.FILTER_BITMAP_FLAG);
    GalleryImageView(Context c,SwipeCb cb){ super(c); this.cb=cb; }
    void setImage(Bitmap b){ bmp=b; zoom=1f; panX=0f; panY=0f; swipeX=0f; invalidate(); }
    @Override protected void onDraw(android.graphics.Canvas cv){
      cv.drawColor(0xFF000000);
      if(bmp==null||getWidth()<=0||getHeight()<=0) return;
      float s=Math.min((float)getWidth()/bmp.getWidth(),(float)getHeight()/bmp.getHeight())*zoom;
      float dw=bmp.getWidth()*s, dh=bmp.getHeight()*s;
      float cx=(getWidth()-dw)/2f+panX+swipeX, cy=(getHeight()-dh)/2f+panY;
      cv.save(); cv.translate(cx,cy); cv.scale(s,s); cv.drawBitmap(bmp,0,0,bp); cv.restore(); }
    @Override public boolean onTouchEvent(android.view.MotionEvent e){
      switch(e.getActionMasked()){
        case android.view.MotionEvent.ACTION_DOWN:
          x0=e.getX(); y0=e.getY(); panX0=panX; panY0=panY; swipeX=0f;
          long now=SystemClock.uptimeMillis();
          if(now-lastTap<280){
            if(zoom>1.1f){ zoom=1f; panX=0f; panY=0f; } else { zoom=2.5f; panX=0f; panY=0f; }
            lastTap=0; mode=0; invalidate(); return true;
          }
          lastTap=now; mode=zoom>1.05f?2:1; return true;
        case android.view.MotionEvent.ACTION_POINTER_DOWN:
          if(e.getPointerCount()==2){
            p0d=(float)Math.hypot(e.getX(1)-e.getX(0),e.getY(1)-e.getY(0)); p0z=zoom; swipeX=0f; mode=3;
          }
          return true;
        case android.view.MotionEvent.ACTION_MOVE:
          if(mode==3&&e.getPointerCount()>=2){
            float d=(float)Math.hypot(e.getX(1)-e.getX(0),e.getY(1)-e.getY(0));
            zoom=Math.max(1f,Math.min(5f,p0z*(d/Math.max(1f,p0d))));
            if(zoom<=1.02f){ panX=0f; panY=0f; }
            invalidate();
          } else if(mode==2){
            panX=panX0+(e.getX()-x0); panY=panY0+(e.getY()-y0); invalidate();
          } else if(mode==1){
            swipeX=e.getX()-x0; invalidate();
          }
          return true;
        case android.view.MotionEvent.ACTION_POINTER_UP:
          mode=0; return true;
        case android.view.MotionEvent.ACTION_UP: case android.view.MotionEvent.ACTION_CANCEL:
          if(mode==1){
            float thresh=Math.max(getWidth()*0.16f,80f);
            if(swipeX<-thresh) cb.onSwipe(1);
            else if(swipeX>thresh) cb.onSwipe(-1);
            swipeX=0f; invalidate();
          }
          mode=0; return true;
      }
      return true; }
  }
  void showVideo(File f,final String id,final String name){
    final VideoView vv=new VideoView(this); vv.setVideoPath(f.getPath());
    MediaController mc=new MediaController(this); mc.setAnchorView(vv); vv.setMediaController(mc); vv.setOnPreparedListener(x->vv.start());
    FrameLayout box=new FrameLayout(this); box.addView(vv,new FrameLayout.LayoutParams(-1,UI.dp(this,320),Gravity.CENTER));
    new AlertDialog.Builder(this).setView(box).setPositiveButton(R.string.save_media,(d,w)->saveMediaId(id,name.contains(".")?name:"video.mp4")).setNegativeButton(R.string.cancel,null).setOnDismissListener(d->vv.stopPlayback()).show(); }
  void play(String id){
    try{
      if(mp!=null){ mp.release(); mp=null; boolean same=id.equals(playing); playing=null; ad.notifyDataSetChanged(); if(same) return; }
      mp=new MediaPlayer(); mp.setDataSource(Store.mediaFile(id).getPath()); mp.prepare();
      mp.setOnCompletionListener(x->{ x.release(); if(mp==x) mp=null; playing=null; ad.notifyDataSetChanged(); });
      mp.start(); playing=id; ad.notifyDataSetChanged();
    }catch(Exception e){ mp=null; playing=null; } }
  void saveTo(final Uri u){
    if(u==null||saveId==null) return;
    final String sid=saveId; final String spw=savePassword; savePassword=null;
    Toast.makeText(this,"⏳",Toast.LENGTH_SHORT).show();
    new Thread(() -> {
      try{
        File src=Store.mediaFile(sid);
        OutputStream o=getContentResolver().openOutputStream(u);
        if(o==null) throw new IOException("out");
        try{
          if(spw!=null&&!spw.isEmpty()&&FileLock.isLocked(src)){
            FileLock.decryptToStream(src,o,spw);
          } else {
            InputStream in=new FileInputStream(src);
            try{ byte[] b=new byte[65536]; int n; while((n=in.read(b))>0) o.write(b,0,n); }finally{ in.close(); }
          }
        }finally{ o.close(); }
        runOnUiThread(() -> Toast.makeText(this,"✓",Toast.LENGTH_SHORT).show());
      }catch(SecurityException se){
        runOnUiThread(() -> Toast.makeText(this,R.string.file_pw_wrong,Toast.LENGTH_LONG).show());
      }catch(Exception e){ runOnUiThread(() -> Toast.makeText(this,"✗",Toast.LENGTH_SHORT).show()); }
    }).start(); }
  String saveStamp(){ return new java.text.SimpleDateFormat("yyyy-MM-dd_HH.mm.ss", java.util.Locale.US).format(new java.util.Date()); }
  String saveName(String k,String orig){
    String ext="";
    if(orig!=null){ int dot=orig.lastIndexOf('.'); if(dot>=0&&dot<orig.length()-1) ext=orig.substring(dot+1).toLowerCase(); }
    if(ext.isEmpty()||ext.length()>6) ext = k.equals("img")?"jpg": k.equals("vid")?"mp4": k.equals("aud")?"m4a":"bin";
    String prefix = k.equals("img")?"photo": k.equals("vid")?"video": k.equals("aud")?"voice":"file";
    return prefix+"_"+saveStamp()+"."+ext;
  }
  void saveMedia(JSONObject m){
    String k=m.optString("k");
    String fn=saveName(k, m.optString("fn",""));
    String mid=m.optString("id");
    File mf=Store.mediaFile(mid);
    if(m.optInt("pw")==1||FileLock.isLocked(mf)){
      openUnlockFileDialog(mid,fn);
      return;
    }
    savePassword=null;
    saveMediaId(mid,fn); }
  void saveMediaId(String id,String name){ saveId=id; saveDoc.launch(name==null||name.isEmpty()?"file":name); }

  void openUnlockFileDialog(final String mid,final String fn){
    LinearLayout box=new LinearLayout(this); box.setOrientation(LinearLayout.VERTICAL); int p=UI.dp(this,20); box.setPadding(p,p,p,p);
    box.addView(UI.tv(this,fn+" — "+getString(R.string.file_pw_enter),14,UI.GRAY,false));
    final EditText pwIn=new IncogEdit(this); pwIn.setHint(R.string.file_pw_ph);
    pwIn.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
    box.addView(pwIn);
    final TextView errTv=UI.tv(this,"",13,0xFFFF6B6B,true); errTv.setVisibility(View.GONE); box.addView(errTv);
    final AlertDialog dlg=new AlertDialog.Builder(this)
      .setTitle(Icons.rich(this,"🔒  "+getString(R.string.file_locked_badge)))
      .setView(box)
      .setPositiveButton(R.string.save_media,null)
      .setNegativeButton(R.string.cancel,null)
      .create();
    dlg.setOnShowListener(di -> dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
      final String pw=pwIn.getText().toString();
      if(pw.isEmpty()) return;
      errTv.setVisibility(View.GONE);
      new Thread(() -> {
        try{
          // Verify password against actual encrypted file before launching system Save picker!
          OutputStream nullOut=new OutputStream(){ @Override public void write(int b){} @Override public void write(byte[] b,int o,int l){} };
          FileLock.decryptToStream(Store.mediaFile(mid),nullOut,pw);
          runOnUiThread(() -> {
            dlg.dismiss();
            savePassword=pw;
            saveMediaId(mid,fn);
          });
        }catch(Exception ex){
          runOnUiThread(() -> {
            errTv.setText(R.string.file_pw_wrong);
            errTv.setVisibility(View.VISIBLE);
          });
        }
      }).start();
    }));
    dlg.show();
  }

  // ---------- sending media ----------
  String nameOf(Uri u){
    try(Cursor c=getContentResolver().query(u,null,null,null,null)){
      if(c!=null&&c.moveToFirst()){ int i=c.getColumnIndex(OpenableColumns.DISPLAY_NAME); if(i>=0) return c.getString(i); }
    }catch(Exception e){}
    return "file"; }
  void sendUri(final Uri u,final String kind){
    if(u==null) return;
    if("file".equals(kind)){ openFileSendDialog(u); return; }
    final String rp=replyTo, rd=replyId; clearReply();
    Net.sendMediaUri(chat,kind,u,nameOf(u),0,"",-1,false,rp,rd); }

  long sizeOf(Uri u){
    try(Cursor c=getContentResolver().query(u,null,null,null,null)){
      if(c!=null&&c.moveToFirst()){ int i=c.getColumnIndex(OpenableColumns.SIZE); if(i>=0) return c.getLong(i); }
    }catch(Exception e){}
    return -1L; }

  int fileLimitMb(Uri u){ String n=nameOf(u); return (n!=null&&n.toLowerCase(java.util.Locale.ROOT).endsWith(".apk"))?120:25; }
  long fileLimit(Uri u){ return fileLimitMb(u)==120?APK_MAX:MAX_MB; }
  void sendFileChecked(final Uri u){
    if(u==null) return;
    long lim=fileLimit(u);
    if(sizeOf(u)>lim){ Toast.makeText(this,getString(R.string.attach_too_big,fileLimitMb(u)),Toast.LENGTH_LONG).show(); return; }
    sendUri(u,"file"); }
  void sendDroppedFile(final Uri u){
    if(u==null) return;
    long lim=fileLimit(u);
    if(sizeOf(u)>lim){ Toast.makeText(this,getString(R.string.attach_too_big,fileLimitMb(u)),Toast.LENGTH_LONG).show(); return; }
    sendUri(u,"file"); }

  /** GIF picker: sends the file as a normal image (animated on API 28+), with a hard 25 MB limit. */
  void onGifPicked(final Uri u){
    if(u==null) return;
    String nm=nameOf(u); String type=null; try{ type=getContentResolver().getType(u); }catch(Exception e){}
    if(!Gif.isGif(nm)&&(type==null||!type.equals("image/gif"))){ Toast.makeText(this,R.string.gif_only,Toast.LENGTH_SHORT).show(); return; }
    long sz=sizeOf(u);
    if(sz>25L*1024*1024){ Toast.makeText(this,R.string.gif_too_big,Toast.LENGTH_LONG).show(); return; }
    if(!Gif.isGif(nm)) nm="gif_"+System.currentTimeMillis()+".gif";
    final String rp=replyTo, rd=replyId; final String cap=et.getText().toString().trim();
    clearReply(); et.setText("");
    Net.sendMediaUri(chat,"img",u,nm,0,cap,-1,false,rp,rd); }

  /** Sends a bundled or custom GIF through the existing image pipeline; .gif in fn enables autoplay. */
  void sendGifFile(final java.io.File f){
    if(f==null||!f.exists()) return;
    String nm=f.getName(); if(!Gif.isGif(nm)) nm="gif_"+System.currentTimeMillis()+".gif";
    final String rp=replyTo, rd=replyId, cap=et.getText().toString().trim();
    clearReply(); et.setText("");
    Net.sendMediaUri(chat,"img",Uri.fromFile(f),nm,0,cap,-1,false,rp,rd);
    load(); }

  /** Built-in GIF panel (short clips in assets) with playback duration, like Telegram/Signal. */
  void openBuiltinGifs(){
    final String[] files={"gif01.gif","gif02.gif","gif03.gif","gif04.gif","gif05.gif","gif06.gif"};
    final float[] durs={3.4f,4.2f,4.2f,4.0f,4.4f,3.8f};
    LinearLayout col=new LinearLayout(this); col.setOrientation(LinearLayout.VERTICAL); int p=UI.dp(this,12); col.setPadding(p,p,p,p);
    final AlertDialog[] dlg=new AlertDialog[1];
    for(int i=0;i<files.length;i++){
      final String fn=files[i];
      LinearLayout row=new LinearLayout(this); row.setOrientation(LinearLayout.HORIZONTAL); row.setGravity(Gravity.CENTER_VERTICAL);
      row.setPadding(UI.dp(this,4),UI.dp(this,6),UI.dp(this,4),UI.dp(this,6));
      ImageView iv=new ImageView(this); iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
      try{ java.io.InputStream in=getAssets().open("gifs/"+fn); Bitmap bm=BitmapFactory.decodeStream(in); in.close(); if(bm!=null) iv.setImageBitmap(bm); }catch(Exception e){}
      LinearLayout.LayoutParams ilp=new LinearLayout.LayoutParams(UI.dp(this,120),UI.dp(this,84)); ilp.rightMargin=UI.dp(this,12); row.addView(iv,ilp);
      TextView tv=UI.tv(this,String.format(java.util.Locale.US,"%.1fs",durs[i]),15,UI.GRAY,true); row.addView(tv,new LinearLayout.LayoutParams(0,-2,1f));
      row.setOnClickListener(v->{ if(dlg[0]!=null) dlg[0].dismiss(); sendBuiltinGif(fn); });
      col.addView(row);
    }
    ScrollView sv=new ScrollView(this); sv.addView(col);
    dlg[0]=new AlertDialog.Builder(this).setTitle("GIF").setView(sv).show();
  }

  void sendBuiltinGif(final String assetName){
    try{
      java.io.InputStream in=getAssets().open("gifs/"+assetName);
      java.io.File tmp=new java.io.File(getCacheDir(),assetName);
      java.io.FileOutputStream fo=new java.io.FileOutputStream(tmp);
      byte[] b=new byte[16384]; int n; while((n=in.read(b))>0) fo.write(b,0,n);
      fo.close(); in.close();
      final Uri u=Uri.fromFile(tmp);
      final String rp=replyTo, rd=replyId; clearReply();
      Net.sendMediaUri(chat,"img",u,assetName,0,"",-1,false,rp,rd);
    }catch(Exception e){ Toast.makeText(this,R.string.nx_net,Toast.LENGTH_LONG).show(); }
  }

  void openFileSendDialog(final Uri u){
    final String fn=nameOf(u);
    LinearLayout box=new LinearLayout(this); box.setOrientation(LinearLayout.VERTICAL); int p=UI.dp(this,20); box.setPadding(p,p,p,p);
    box.addView(UI.tv(this,"📎  "+fn,15,UI.WHITE,true));
    final EditText capIn=new IncogEdit(this); capIn.setHint(R.string.media_caption); capIn.setSingleLine(false); capIn.setMaxLines(3);
    box.addView(capIn);
    final CheckBox pwChk=new CheckBox(this); pwChk.setText(Icons.rich(this,"🔒  "+getString(R.string.file_pw_lock))); pwChk.setTextColor(UI.WHITE); pwChk.setTextSize(15);
    LinearLayout.LayoutParams clp=new LinearLayout.LayoutParams(-1,-2); clp.topMargin=UI.dp(this,10);
    box.addView(pwChk,clp);
    final LinearLayout pwBox=new LinearLayout(this); pwBox.setOrientation(LinearLayout.VERTICAL); pwBox.setVisibility(View.GONE);
    pwBox.addView(UI.tv(this,getString(R.string.file_pw_desc),12.5f,UI.GRAY,false));
    final EditText pw1=new IncogEdit(this); pw1.setHint(R.string.file_pw_ph); pw1.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
    final EditText pw2=new IncogEdit(this); pw2.setHint(R.string.file_pw_ph2); pw2.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
    final TextView errTv=UI.tv(this,"",13,0xFFFF6B6B,true); errTv.setVisibility(View.GONE);
    pwBox.addView(pw1); pwBox.addView(pw2); pwBox.addView(errTv);
    box.addView(pwBox);
    pwChk.setOnCheckedChangeListener((b,on)->{ pwBox.setVisibility(on?View.VISIBLE:View.GONE); errTv.setVisibility(View.GONE); });

    final AlertDialog dlg=new AlertDialog.Builder(this)
      .setTitle(Icons.rich(this,"📎  "+getString(R.string.file_send_title)))
      .setView(box)
      .setPositiveButton(R.string.send,null)
      .setNegativeButton(R.string.cancel,null)
      .create();
    dlg.setOnShowListener(di -> dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
      String cap=capIn.getText().toString().trim();
      if(pwChk.isChecked()){
        String a=pw1.getText().toString(), b=pw2.getText().toString();
        if(a.isEmpty()||!a.equals(b)){
          errTv.setText(R.string.file_pw_mismatch); errTv.setVisibility(View.VISIBLE); return;
        }
        dlg.dismiss();
        final String rp=replyTo, rd=replyId; clearReply();
        Net.sendMediaUriLocked(chat,u,fn,cap,a,rp,rd);
      } else {
        dlg.dismiss();
        final String rp=replyTo, rd=replyId; clearReply();
        Net.sendMediaUri(chat,"file",u,fn,0,cap,-1,false,rp,rd);
      }
    }));
    dlg.show();
  }
  Bitmap square(Uri u,int size) throws Exception {
    BitmapFactory.Options o=new BitmapFactory.Options(); o.inSampleSize=2;
    Bitmap b=BitmapFactory.decodeStream(getContentResolver().openInputStream(u),null,o);
    int m=Math.min(b.getWidth(),b.getHeight());
    return Bitmap.createScaledBitmap(Bitmap.createBitmap(b,(b.getWidth()-m)/2,(b.getHeight()-m)/2,m,m),size,size,true); }
  void saveAvatar(Uri u){
    if(u==null) return;
    try{
      FileOutputStream f=new FileOutputStream(Store.avatarFile(chat)); square(u,256).compress(Bitmap.CompressFormat.PNG,100,f); f.close();
      setAvatar(); ad.notifyDataSetChanged();
    }catch(Exception e){} }
  void onPhotos(final java.util.List<Uri> uris){
    if(uris==null||uris.isEmpty()) return;
    final java.util.List<Uri> src=uris.size()>MAX_SEND?uris.subList(0,MAX_SEND):uris;
    if(uris.size()>MAX_SEND) Toast.makeText(this,R.string.attach_max_3,Toast.LENGTH_SHORT).show();
    new Thread(() -> {
      ArrayList<String> paths=new ArrayList<>();
      for(Uri u:src){ if(sizeOf(u)>MAX_MB){ runOnUiThread(()->Toast.makeText(me,getString(R.string.attach_too_big,25),Toast.LENGTH_LONG).show()); continue; } String p=savePhoto(u); if(p!=null) paths.add(p); }
      runOnUiThread(() -> openComposer("img",paths));
    }).start(); }
  void onVideoPicked(final Uri u){
    if(u==null) return;
    if(sizeOf(u)>MAX_MB){ Toast.makeText(this,getString(R.string.attach_too_big,25),Toast.LENGTH_LONG).show(); return; }
    new Thread(() -> {
      String p=saveVideo(u);
      runOnUiThread(() -> { if(p==null) Toast.makeText(me,R.string.too_big,Toast.LENGTH_LONG).show(); else openComposer("vid",new ArrayList<>(java.util.Collections.singletonList(p))); });
    }).start(); }
  void openComposer(String kind,ArrayList<String> paths){
    if(paths==null||paths.isEmpty()) return;
    sentLauncher.launch(new Intent(this,MediaSendActivity.class).putExtra("chat",chat).putExtra("kind",kind).putExtra("reply",replyTo).putExtra("rid",replyId).putStringArrayListExtra("paths",paths)); }
  String savePhoto(Uri u){
    try{
      BitmapFactory.Options o=new BitmapFactory.Options(); o.inJustDecodeBounds=true;
      BitmapFactory.decodeStream(getContentResolver().openInputStream(u),null,o);
      int ss=1; while(Math.max(o.outWidth,o.outHeight)/ss>1600) ss*=2;
      BitmapFactory.Options o2=new BitmapFactory.Options(); o2.inSampleSize=ss;
      Bitmap b=BitmapFactory.decodeStream(getContentResolver().openInputStream(u),null,o2); if(b==null) return null;
      int ori=ExifInterface.ORIENTATION_NORMAL;
      try{ ori=new ExifInterface(getContentResolver().openInputStream(u)).getAttributeInt(ExifInterface.TAG_ORIENTATION,ExifInterface.ORIENTATION_NORMAL); }catch(Exception e){}
      Matrix mx=new Matrix();
      if(ori==ExifInterface.ORIENTATION_ROTATE_90) mx.postRotate(90); else if(ori==ExifInterface.ORIENTATION_ROTATE_180) mx.postRotate(180); else if(ori==ExifInterface.ORIENTATION_ROTATE_270) mx.postRotate(270);
      if(!mx.isIdentity()) b=Bitmap.createBitmap(b,0,0,b.getWidth(),b.getHeight(),mx,true);
      File f=new File(getCacheDir(),"send_"+System.currentTimeMillis()+"_"+pathsSeq()+".jpg");
      FileOutputStream fo=new FileOutputStream(f); b.compress(Bitmap.CompressFormat.JPEG,85,fo); fo.close(); return f.getPath();
    }catch(Exception e){ return null; } }
  int seq; int pathsSeq(){ return seq++; }
  String saveVideo(Uri u){
    try{
      File f=new File(getCacheDir(),"send_"+System.currentTimeMillis()+".mp4");
      InputStream in=getContentResolver().openInputStream(u); FileOutputStream o=new FileOutputStream(f);
      byte[] b=new byte[65536]; int n; long tot=0; long cap=Net.MAXF;
      while((n=in.read(b))>0){ tot+=n; if(tot>cap){ in.close(); o.close(); f.delete(); return null; } o.write(b,0,n); }
      in.close(); o.close(); return f.getPath();
    }catch(Exception e){ return null; } }
  /** Video editor result: the edited (or untouched) file goes to the normal preview/send screen. */
  ActivityResultLauncher<Intent> videoEditLauncher=registerForActivityResult(new ActivityResultContracts.StartActivityForResult(),r->{
    if(r.getResultCode()!=RESULT_OK||r.getData()==null) return;
    String out=r.getData().getStringExtra("out"); if(out==null||!new File(out).exists()) return;
    openComposer("vid",new ArrayList<>(java.util.Collections.singletonList(out))); });
  void launchVideoEditor(String path){
    videoEditLauncher.launch(new Intent(this,VideoEditActivity.class).putExtra("in",path).putExtra("out",new File(getCacheDir(),"edit_vid_"+System.currentTimeMillis()+".mp4").getPath())); }
  /** Opens the photo editor (crop + text). editId != null = re-editing a photo that is already in this chat (Saved messages). */
  void launchEditor(String path,String editId){
    editingId=editId;
    editLauncher.launch(new Intent(this,PhotoEditActivity.class).putExtra("in",path).putExtra("out",new File(getCacheDir(),"edit_out.jpg").getPath())); }

  boolean recPaused; long recPauseAt, recPausedSum; AlertDialog recDlg;
  final Runnable recTick=new Runnable(){ public void run(){
    if(rec==null||recDlg==null) return;
    recDlg.setMessage(fmt((int)(recElapsed()/1000))); h.postDelayed(this,300); } };
  /** Recording time without the paused parts. */
  long recElapsed(){ long now=SystemClock.elapsedRealtime(); return now-recStart-recPausedSum-(recPaused?now-recPauseAt:0); }
  void recordDialog(){
    if(rec!=null) return;
    if(checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED){ requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO},3); return; }
    try{
      recFile=new File(getCacheDir(),"rec.m4a"); rec=new MediaRecorder();
      rec.setAudioSource(MediaRecorder.AudioSource.MIC); rec.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4); rec.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
      rec.setAudioEncodingBitRate(32000); rec.setAudioSamplingRate(16000); rec.setOutputFile(recFile.getPath()); rec.prepare(); rec.start(); recStart=SystemClock.elapsedRealtime();
      recPaused=false; recPausedSum=0;
    }catch(Exception e){ rec=null; return; }
    final AlertDialog dlg=new AlertDialog.Builder(this).setTitle("🎤 "+getString(R.string.recording)).setMessage("0:00").setCancelable(false)
      .setPositiveButton(R.string.send,(d,w)->stopRec(true)).setNegativeButton(R.string.cancel,(d,w)->stopRec(false))
      .setNeutralButton("⏸  "+getString(R.string.rec_pause),null).create();     // listener is set below, so the button does not close the dialog
    dlg.setOnDismissListener(d->{ h.removeCallbacks(recTick); recDlg=null; });
    dlg.show(); recDlg=dlg;
    final Button pb=dlg.getButton(AlertDialog.BUTTON_NEUTRAL);
    pb.setOnClickListener(v->{
      if(rec==null) return;
      try{
        if(!recPaused){ rec.pause(); recPaused=true; recPauseAt=SystemClock.elapsedRealtime();
          dlg.setTitle("⏸ "+getString(R.string.rec_pause)); pb.setText("▶  "+getString(R.string.rec_resume)); }
        else { rec.resume(); recPausedSum+=SystemClock.elapsedRealtime()-recPauseAt; recPaused=false;
          dlg.setTitle("🎤 "+getString(R.string.recording)); pb.setText("⏸  "+getString(R.string.rec_pause)); }
      }catch(Exception e){} });
    h.post(recTick); }
  void stopRec(boolean send){
    if(rec==null) return;
    int d=(int)(recElapsed()/1000);                         // paused parts are not counted
    try{ rec.stop(); }catch(Exception e){ send=false; }
    rec.release(); rec=null; recPaused=false;
    if(!send){ try{ recFile.delete(); }catch(Exception e){} return; }
    try{
      FileInputStream in=new FileInputStream(recFile); ByteArrayOutputStream o=new ByteArrayOutputStream(); byte[] b=new byte[8192]; int n; while((n=in.read(b))>0) o.write(b,0,n); in.close();
      Net.sendMedia(chat,"aud",o.toByteArray(),"voice.m4a",d,"",-1,false,replyTo,replyId); clearReply();
    }catch(Exception e){} finally{ try{ recFile.delete(); }catch(Exception e){} } }      // the plain recording must not stay in the cache
  @Override public void onRequestPermissionsResult(int rc,String[] p,int[] r){
    super.onRequestPermissionsResult(rc,p,r); if(rc==3&&r.length>0&&r[0]==PackageManager.PERMISSION_GRANTED) recordDialog();
    if(rc==7&&r.length>0&&r[0]==PackageManager.PERMISSION_GRANTED) openCamera(); }

  // ---------- UI ----------
  @Override protected void onCreate(Bundle bd){
    super.onCreate(bd); Store.init(this); chat=getIntent().getStringExtra("id");
    if(chat==null){ finish(); return; }
    saved=chat.equals(Store.SAVED); off=chat.equals(Official.ID); JSONObject g=Store.group(chat); isG=g!=null; isCh=isG&&g.optString("type").equals("c");
    isSec=Store.isSecret(chat); secPeer=isSec?Store.secretPeer(chat):chat;
    if(isSec){
      if(Store.secretChat(chat)==null){ finish(); return; }
      if(Store.blockShots()) getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE);
    }
    FrameLayout root=new FrameLayout(this); rootV=root; root.setBackgroundColor(UI.BG);
    root.addView(Look.wall(this),new FrameLayout.LayoutParams(-1,-1));
    LinearLayout col=new LinearLayout(this); col.setOrientation(LinearLayout.VERTICAL); root.addView(col,new FrameLayout.LayoutParams(-1,-1));

    LinearLayout head=new LinearLayout(this); head.setGravity(Gravity.CENTER_VERTICAL); head.setBackgroundColor(Look.bar()); final int hc=Look.barText();
    head.setPadding(UI.dp(this,4),UI.dp(this,6),UI.dp(this,4),UI.dp(this,6));
    View back=Icons.bare(this,Icons.BACK,40,hc,9); back.setOnClickListener(v->finish()); head.addView(back);
    avHolder=new FrameLayout(this); head.addView(avHolder,new LinearLayout.LayoutParams(UI.dp(this,38),UI.dp(this,38))); setAvatar();
    avHolder.setOnClickListener(v->UI.openAvatar(this,isSec?secPeer:chat,Store.display(this,isSec?secPeer:chat)));
    titleBox=new LinearLayout(this); titleBox.setOrientation(LinearLayout.VERTICAL);
    LinearLayout.LayoutParams tl=new LinearLayout.LayoutParams(0,-2,1); tl.leftMargin=UI.dp(this,10); head.addView(titleBox,tl);
    if(isG) titleBox.setOnClickListener(v->startActivity(new Intent(this,ManageActivity.class).putExtra("id",chat)));
    sub=UI.tv(this,getString(R.string.no_route),12,Look.grayOn(Look.bar()),false); setTitleRow();
    if(!saved&&!isG&&!off){
      final String callPeer=isSec?secPeer:chat;
      View vcall=Icons.bare(this,Icons.VIDEO,40,hc,6);
      vcall.setOnClickListener(v->{
        if(Store.isBlocked(callPeer)){ Toast.makeText(this,R.string.user_blocked_banner,Toast.LENGTH_SHORT).show(); return; }
        if(!Net.callsOk()){ Toast.makeText(this,R.string.calls_lan_only,Toast.LENGTH_LONG).show(); return; }
        CallManager.backChat=callPeer; startActivity(new Intent(this,CallActivity.class).putExtra("peer",callPeer).putExtra("in",false).putExtra("video",true)); });
      LinearLayout.LayoutParams vp=new LinearLayout.LayoutParams(UI.dp(this,44),UI.dp(this,40)); vp.rightMargin=UI.dp(this,14); head.addView(vcall,vp);
      View call=Icons.bare(this,Icons.PHONE,40,hc,6);
      call.setOnClickListener(v->{
        if(Store.isBlocked(callPeer)){ Toast.makeText(this,R.string.user_blocked_banner,Toast.LENGTH_SHORT).show(); return; }
        if(!Net.callsOk()){ Toast.makeText(this,R.string.calls_lan_only,Toast.LENGTH_LONG).show(); return; }
        CallManager.backChat=callPeer; startActivity(new Intent(this,CallActivity.class).putExtra("peer",callPeer).putExtra("in",false)); });
      LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(UI.dp(this,44),UI.dp(this,40)); cp.rightMargin=UI.dp(this,8); head.addView(call,cp); }
    View mn=Icons.bare(this,Icons.MORE,40,hc,10); mn.setOnClickListener(v->menu()); head.addView(mn);
    col.addView(head);

    pinBar=new LinearLayout(this); pinBar.setGravity(Gravity.CENTER_VERTICAL); pinBar.setBackgroundColor(Look.bar());
    pinBar.setPadding(UI.dp(this,12),UI.dp(this,6),UI.dp(this,4),UI.dp(this,6)); pinBar.setVisibility(View.GONE);
    View pst=new View(this); pst.setBackground(UI.rr(this,UI.ACC,2)); pinBar.addView(pst,new LinearLayout.LayoutParams(UI.dp(this,3),UI.dp(this,32)));
    pinThumb=new ImageView(this); pinThumb.setScaleType(ImageView.ScaleType.CENTER_CROP); pinThumb.setVisibility(View.GONE);
    LinearLayout.LayoutParams ptl=new LinearLayout.LayoutParams(UI.dp(this,32),UI.dp(this,32)); ptl.leftMargin=UI.dp(this,8); pinBar.addView(pinThumb,ptl);
    LinearLayout pcol=new LinearLayout(this); pcol.setOrientation(LinearLayout.VERTICAL); pcol.setPadding(UI.dp(this,8),0,UI.dp(this,8),0);
    pinTitle=UI.tv(this,"",12,Look.barText(),true); pinTitle.setSingleLine(true); pcol.addView(pinTitle);
    pinPrev=UI.tv(this,"",13,Look.barText(),false); pinPrev.setSingleLine(true); pinPrev.setEllipsize(android.text.TextUtils.TruncateAt.END); pcol.addView(pinPrev);
    pinBar.addView(pcol,new LinearLayout.LayoutParams(0,-2,1));
    pinX=Icons.bare(this,Icons.CLOSE,36,Look.barText(),10); pinBar.addView(pinX);
    col.addView(pinBar);

    lv=new ListView(this); lv.setDivider(null); lv.setDividerHeight(0); lv.setAdapter(ad); lv.setTranscriptMode(ListView.TRANSCRIPT_MODE_NORMAL);
    lv.setOnItemLongClickListener((a,v,i,l)->{ List<JSONObject> gr=rows.get(i); actions(gr.get(0),gr); return true; });
    lv.setOnTouchListener((v,e)->swipeReply(e));
    lv.setOnItemClickListener((a,v,i,l)->tapLink(v));      // tap on a link inside a message (long press still opens the reactions menu)
    col.addView(lv,new LinearLayout.LayoutParams(-1,0,1));

    replyBox=new LinearLayout(this); replyBox.setGravity(Gravity.CENTER_VERTICAL); replyBox.setBackgroundColor(Look.bar()); replyBox.setPadding(UI.dp(this,12),UI.dp(this,6),UI.dp(this,4),UI.dp(this,6)); replyBox.setVisibility(View.GONE);
    View rst=new View(this); rst.setBackground(UI.rr(this,UI.ACC,2)); replyBox.addView(rst,new LinearLayout.LayoutParams(UI.dp(this,3),UI.dp(this,38)));
    replyThumb=new ImageView(this); replyThumb.setScaleType(ImageView.ScaleType.CENTER_CROP); replyThumb.setVisibility(View.GONE);
    LinearLayout.LayoutParams rtl=new LinearLayout.LayoutParams(UI.dp(this,38),UI.dp(this,38)); rtl.leftMargin=UI.dp(this,8); replyBox.addView(replyThumb,rtl);
    LinearLayout rcol=new LinearLayout(this); rcol.setOrientation(LinearLayout.VERTICAL); rcol.setPadding(UI.dp(this,8),0,UI.dp(this,8),0);
    replyTitle=UI.tv(this,"",13,Look.barText(),true); replyTitle.setSingleLine(true); rcol.addView(replyTitle);
    bar=UI.tv(this,"",13,Look.barText(),false); bar.setSingleLine(true); bar.setEllipsize(android.text.TextUtils.TruncateAt.END); rcol.addView(bar);
    replyBox.addView(rcol,new LinearLayout.LayoutParams(0,-2,1));
    View rx=Icons.bare(this,Icons.CLOSE,40,Look.barText(),11); rx.setOnClickListener(v->clearReply()); replyBox.addView(rx);
    replyBox.setOnClickListener(v->{ if(replyId!=null&&!replyId.isEmpty()) jumpTo(replyId); });
    col.addView(replyBox);

    if(isSec||Store.canPost(chat)){
      LinearLayout in=new LinearLayout(this); in.setGravity(Gravity.CENTER_VERTICAL); in.setBackgroundColor(Look.bar()); in.setPadding(UI.dp(this,6),UI.dp(this,5),UI.dp(this,6),UI.dp(this,6));
       et=new IncogEdit(this); et.setHint(R.string.message); et.setTextSize(Math.max(13,Look.fs())); et.setTextColor(Look.barText()); et.setHintTextColor(Look.grayOn(Look.bar())); et.setMaxLines(5);
       et.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_MULTI_LINE|InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
       et.setBackground(UI.rr(this,UI.mix(Look.bar()|0xFF000000,Look.light(Look.bar())?0xFF000000:0xFFFFFFFF,0.08f),18)); et.setPadding(UI.dp(this,12),UI.dp(this,7),UI.dp(this,12),UI.dp(this,7));
       LinearLayout.LayoutParams el=new LinearLayout.LayoutParams(0,-2,1); el.leftMargin=UI.dp(this,8); el.rightMargin=UI.dp(this,4); in.addView(et,el);
       View mic=Icons.button(this,Icons.MIC,36,false,0,UI.ACC); mic.setContentDescription(getString(R.string.recording));      // voice message, left of "+"
       LinearLayout.LayoutParams mcp=new LinearLayout.LayoutParams(UI.dp(this,36),UI.dp(this,36)); mcp.leftMargin=UI.dp(this,2); in.addView(mic,mcp);
       mic.setOnClickListener(v->recordDialog());
       View plus=Icons.button(this,Icons.PLUS,36,false,0,UI.ACC); plus.setContentDescription(getString(R.string.attach_files));
       LinearLayout.LayoutParams plp=new LinearLayout.LayoutParams(UI.dp(this,36),UI.dp(this,36)); plp.leftMargin=UI.dp(this,4); in.addView(plus,plp);
       View sd=Icons.button(this,Icons.SEND,38,true,UI.ACC,UI.DARKTXT);
       LinearLayout.LayoutParams sdlp=new LinearLayout.LayoutParams(UI.dp(this,38),UI.dp(this,38)); sdlp.leftMargin=UI.dp(this,4); in.addView(sd,sdlp); col.addView(in); inBar=in;
       if(isSec&&!Store.canPost(chat)) inBar.setVisibility(View.GONE);
       sdIc=(Icons)((FrameLayout)sd).getChildAt(0); sdBtn=sd;
       plus.setOnClickListener(v->showAttachSheet());
       et.setOnClickListener(v->{});
       sd.setOnClickListener(v->{ String t=et.getText().toString().trim(); if(t.isEmpty()&&draftMedia==null) return;
         if(onceArmed&&!off&&!isCh&&!saved){ askOnce(t); return; }
         doSend(t,-1,false); });
       sd.setOnLongClickListener(v->{ openFormatSendDialog(); return true; });
     }
    if(!saved&&!isG&&!off){
      blockedBar=new LinearLayout(this); blockedBar.setGravity(Gravity.CENTER); blockedBar.setBackgroundColor(Look.bar());
      blockedBar.setPadding(UI.dp(this,12),UI.dp(this,10),UI.dp(this,12),UI.dp(this,10)); blockedBar.setVisibility(View.GONE);
      TextView ub=UI.tv(this,"🚫 "+getString(R.string.user_blocked_banner)+"  ·  "+getString(R.string.unblock_user),15,0xFFFF6B6B,true);
      ub.setGravity(Gravity.CENTER); ub.setPadding(UI.dp(this,16),UI.dp(this,8),UI.dp(this,16),UI.dp(this,8));
      ub.setBackground(UI.ring(this,0xFFFF6B6B,20,1));
      ub.setOnClickListener(v->{ Store.setBlocked(isSec?secPeer:chat,false); updateBlockedBar(); setAvatar(); refreshSub(); });
      blockedBar.addView(ub); col.addView(blockedBar);
      updateBlockedBar();
    }
    root.setOnDragListener((v,event)->{
      switch(event.getAction()){
        case android.view.DragEvent.ACTION_DRAG_STARTED: return event.getClipDescription()!=null;
        case android.view.DragEvent.ACTION_DRAG_ENTERED: root.setAlpha(0.85f); return true;
        case android.view.DragEvent.ACTION_DRAG_EXITED: root.setAlpha(1f); return true;
        case android.view.DragEvent.ACTION_DROP:
          root.setAlpha(1f);
          ClipData cd=event.getClipData();
          if(cd!=null) for(int i=0;i<cd.getItemCount();i++){ try{ sendDroppedFile(cd.getItemAt(i).getUri()); }catch(Throwable ignored){} }
          return true;
        case android.view.DragEvent.ACTION_DRAG_ENDED: root.setAlpha(1f); return true;
      }
      return true;
    });
    setContentView(root);
  }
  void updateBlockedBar(){
    if(saved||isG||off) return;
    boolean blk=Store.isBlocked(isSec?secPeer:chat);
    if(blockedBar!=null) blockedBar.setVisibility(blk?View.VISIBLE:View.GONE);
    if(inBar!=null) inBar.setVisibility(!blk&&Store.canPost(chat)?View.VISIBLE:View.GONE);
  }

  /** ttl<0: use the chat's timer. */
  void doSend(String t,int ttl,boolean once){
    if(t.isEmpty()&&draftMedia==null) return;
    if(draftMedia!=null){                                  // media with caption
      Net.sendMedia(chat,"img",draftMedia,draftMediaName,0,t,ttl,once,replyTo,replyId); draftMedia=null; draftMediaName=null; }
    else if(!t.isEmpty()){                                 // text only
      if(off) Net.sendOfficialText(t); else Net.sendChat(chat,t,replyTo,replyId,ttl,once); }
    onceArmed=false; et.setHint(R.string.message);
    et.setText(""); clearReply(); forceBottom=true; load(); }
  Icons sdIc; View sdBtn; LinearLayout replyBox; ImageView replyThumb; TextView replyTitle;
  /** The round button is a microphone while the field is empty and an arrow when there is text (animated swap). */
  void morphSend(boolean hasText){
    if(sdIc==null||sdBtn==null) return; final int want=hasText?Icons.SEND:Icons.MIC; if(sdIc.kind==want) return;
    sdBtn.animate().cancel();
    sdBtn.animate().scaleX(0.55f).scaleY(0.55f).setDuration(80).withEndAction(() -> { sdIc.setKind(want);
      sdBtn.animate().scaleX(1f).scaleY(1f).setDuration(220).setInterpolator(new android.view.animation.OvershootInterpolator(3f)).start(); }).start(); }

  // ---- swipe a message to the left = reply (like Telegram) ----
  float swX0,swY0; int swPos=-1; View swView; boolean swiping,swDone;
  View swipeTarget(View c,int pos){
    if(!(c instanceof ViewGroup)||pos<0||pos>=rows.size()||et==null) return null; JSONObject m=rows.get(pos).get(0);
    if(m.optBoolean("sys")||m.optInt("once")==1) return null; ViewGroup g=(ViewGroup)c; return g.getChildCount()==0?null:g.getChildAt(g.getChildCount()-1); }
  boolean swipeReply(android.view.MotionEvent e){
    switch(e.getActionMasked()){
      case android.view.MotionEvent.ACTION_DOWN:
        tapX=e.getRawX(); tapY=e.getRawY(); swX0=e.getX(); swY0=e.getY(); swiping=false; swDone=false; swView=null;
        swPos=lv.pointToPosition((int)e.getX(),(int)e.getY());
        if(swPos>=0) swView=swipeTarget(lv.getChildAt(swPos-lv.getFirstVisiblePosition()),swPos);
        return false;
      case android.view.MotionEvent.ACTION_MOVE: {
        if(swView==null) return false;
        float dx=e.getX()-swX0, dy=e.getY()-swY0;
        if(!swiping){
          if(dx<-UI.dp(me,14)&&Math.abs(dx)>Math.abs(dy)*1.8f){ swiping=true; lv.requestDisallowInterceptTouchEvent(true);
            android.view.MotionEvent cn=android.view.MotionEvent.obtain(e); cn.setAction(android.view.MotionEvent.ACTION_CANCEL); lv.onTouchEvent(cn); cn.recycle(); }
          else return false; }
        float max=UI.dp(me,90); float off2=Math.max(dx,-max); if(dx<-max) off2=-max-(float)Math.sqrt(-dx-max);
        swView.setTranslationX(off2);
        if(!swDone&&dx<-UI.dp(me,60)){ swDone=true; lv.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP); }
        return true; }
      case android.view.MotionEvent.ACTION_UP: case android.view.MotionEvent.ACTION_CANCEL:
        if(swiping&&swView!=null){
          swView.animate().translationX(0f).setDuration(260).setInterpolator(new android.view.animation.OvershootInterpolator(2.2f)).start();
          boolean go=swDone&&e.getActionMasked()==android.view.MotionEvent.ACTION_UP; swiping=false; swDone=false;
          if(go&&swPos>=0&&swPos<rows.size()) startReply(rows.get(swPos).get(0));
          return true; }
        return false;
    }
    return false; }
  void startReply(JSONObject m){
    if(et==null||m.optBoolean("sys")||m.optInt("once")==1) return;
    replyTo=Store.label(m); replyId=m.optString("id");
    replyTitle.setText(authorOf(m)); bar.setText(replyTo);
    Bitmap tb=thumb(m); if(tb!=null){ replyThumb.setImageBitmap(tb); replyThumb.setVisibility(View.VISIBLE); } else replyThumb.setVisibility(View.GONE);
    replyBox.setVisibility(View.VISIBLE); replyBox.setAlpha(0f); replyBox.setTranslationY(UI.dp(me,16)); replyBox.animate().alpha(1f).translationY(0f).setDuration(180).start();
    et.requestFocus(); }
  void askOnce(final String t){
    pickTtl("🔥 "+getString(R.string.once_title),60,false,s->doSend(t,s,true)); }

  static void wrapEditMarker(EditText ed,String marker){
    String val=ed.getText().toString();
    int s=Math.max(0,Math.min(ed.getSelectionStart(),ed.getSelectionEnd()));
    int e=Math.max(0,Math.max(ed.getSelectionStart(),ed.getSelectionEnd()));
    if(e>s){
      String sel=val.substring(s,e);
      if(sel.startsWith(marker)&&sel.endsWith(marker)&&sel.length()>=marker.length()*2){
        String in=sel.substring(marker.length(),sel.length()-marker.length());
        ed.setText(val.substring(0,s)+in+val.substring(e));
        ed.setSelection(s,s+in.length());
      } else {
        ed.setText(val.substring(0,s)+marker+sel+marker+val.substring(e));
        ed.setSelection(s,e+marker.length()*2);
      }
    } else if(!val.trim().isEmpty()){
      if(val.startsWith(marker)&&val.endsWith(marker)&&val.length()>=marker.length()*2){
        ed.setText(val.substring(marker.length(),val.length()-marker.length()));
      } else {
        ed.setText(marker+val+marker);
      }
      ed.setSelection(ed.getText().length());
    } else {
      ed.setText(marker+marker);
      ed.setSelection(marker.length());
    }
  }

  void openFormatSendDialog(){
    if(et==null) return;
    final String initVal=et.getText().toString();
    final int initS=Math.max(0,et.getSelectionStart()), initE=Math.max(0,et.getSelectionEnd());

    ScrollView sv=new ScrollView(this);
    LinearLayout box=new LinearLayout(this); box.setOrientation(LinearLayout.VERTICAL);
    int pd=UI.dp(this,18); box.setPadding(pd,UI.dp(this,10),pd,UI.dp(this,6));
    sv.addView(box);

    box.addView(UI.tv(this,getString(R.string.fmt_hint),12.5f,UI.GRAY,false));

    final EditText fed=new IncogEdit(this);
    fed.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_MULTI_LINE|InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
    fed.setText(initVal); fed.setMinLines(2); fed.setMaxLines(6);
    try{ fed.setSelection(Math.min(initS,initVal.length()),Math.min(initE,initVal.length())); }catch(Exception e){}

    final LinearLayout linkBox=new LinearLayout(this); linkBox.setOrientation(LinearLayout.VERTICAL);
    linkBox.setBackground(UI.rr(this,0xFF181818,14)); linkBox.setPadding(UI.dp(this,10),UI.dp(this,8),UI.dp(this,10),UI.dp(this,8));
    linkBox.setVisibility(View.GONE);
    final EditText linkLbl=new IncogEdit(this); linkLbl.setHint(R.string.fmt_link_text); linkLbl.setSingleLine(true);
    final EditText linkUrl=new IncogEdit(this); linkUrl.setHint(R.string.fmt_link_url); linkUrl.setText("https://"); linkUrl.setSingleLine(true);
    Button linkAddBtn=UI.btn(this,"+ "+getString(R.string.fmt_link),false);
    linkBox.addView(linkLbl); linkBox.addView(linkUrl); linkBox.addView(linkAddBtn);

    final TextView prev=UI.tvPlain(this,"",15,UI.WHITE,false);
    prev.setBackground(UI.rr(this,0xFF151A18,12)); prev.setPadding(UI.dp(this,12),UI.dp(this,10),UI.dp(this,12),UI.dp(this,10));
    final Runnable refreshPrev=new Runnable(){ public void run(){
      prev.setText(RichText.parse(fed.getText().toString(),"fmt_prev",()->prev.invalidate()));
    } };
    fed.addTextChangedListener(new android.text.TextWatcher(){
      public void beforeTextChanged(CharSequence s,int a,int b,int c){}
      public void onTextChanged(CharSequence s,int a,int b,int c){ refreshPrev.run(); }
      public void afterTextChanged(android.text.Editable s){} });

    HorizontalScrollView hs=new HorizontalScrollView(this); hs.setHorizontalScrollBarEnabled(false);
    LinearLayout barRow=new LinearLayout(this); barRow.setPadding(0,UI.dp(this,8),0,UI.dp(this,6));
    String[] bLabels={"👁 "+getString(R.string.fmt_spoiler),"U̲ "+getString(R.string.fmt_underline),"S̶ "+getString(R.string.fmt_strike),"B "+getString(R.string.fmt_bold),"I "+getString(R.string.fmt_italic),"<> "+getString(R.string.fmt_code),"📎 "+getString(R.string.fmt_link)};
    String[] bMarks={"||","__","~~","**","*","`","LINK"};
    for(int i=0;i<bLabels.length;i++){
      final String mk=bMarks[i];
      TextView chip=UI.tv(this,bLabels[i],13,UI.WHITE,true);
      chip.setPadding(UI.dp(this,11),UI.dp(this,7),UI.dp(this,11),UI.dp(this,7));
      chip.setBackground(UI.ring(this,0xFF444444,14,1));
      chip.setOnClickListener(v->{
        if("LINK".equals(mk)){
          int s=Math.max(0,Math.min(fed.getSelectionStart(),fed.getSelectionEnd()));
          int e=Math.max(0,Math.max(fed.getSelectionStart(),fed.getSelectionEnd()));
          String sel=e>s?fed.getText().toString().substring(s,e):fed.getText().toString().trim();
          if(!sel.isEmpty()&&linkLbl.getText().length()==0) linkLbl.setText(sel);
          linkBox.setVisibility(linkBox.getVisibility()==View.VISIBLE?View.GONE:View.VISIBLE);
        } else {
          wrapEditMarker(fed,mk);
          refreshPrev.run();
        }
      });
      LinearLayout.LayoutParams clp=new LinearLayout.LayoutParams(-2,-2); clp.rightMargin=UI.dp(this,6);
      barRow.addView(chip,clp);
    }
    hs.addView(barRow);

    linkAddBtn.setOnClickListener(v->{
      String u=linkUrl.getText().toString().trim(); if(u.isEmpty()) return;
      if(!u.matches("(?i)^https?://.*")) u="https://"+u;
      String lbl=linkLbl.getText().toString().trim(); if(lbl.isEmpty()) lbl=u;
      String md="["+lbl+"]("+u+")";
      String curTxt=fed.getText().toString();
      int s=Math.max(0,Math.min(fed.getSelectionStart(),fed.getSelectionEnd()));
      int e=Math.max(0,Math.max(fed.getSelectionStart(),fed.getSelectionEnd()));
      if(e>s) fed.setText(curTxt.substring(0,s)+md+curTxt.substring(e));
      else if(curTxt.trim().equals(lbl)) fed.setText(md);
      else fed.setText((curTxt.isEmpty()?"":curTxt+" ")+md);
      linkLbl.setText(""); linkUrl.setText("https://"); linkBox.setVisibility(View.GONE);
      refreshPrev.run();
    });

    box.addView(hs);
    box.addView(linkBox);
    box.addView(fed);
    TextView plbl=UI.tv(this,getString(R.string.fmt_preview),12.5f,UI.GRAY,false); plbl.setPadding(0,UI.dp(this,8),0,UI.dp(this,4));
    box.addView(plbl);
    box.addView(prev);

    final CheckBox onceChk=new CheckBox(this);
    onceChk.setText(Icons.rich(this,"🔥  "+getString(R.string.once_title)));
    onceChk.setTextColor(UI.WHITE);
    if(!off&&!isCh&&!saved){
      LinearLayout.LayoutParams olp=new LinearLayout.LayoutParams(-1,-2); olp.topMargin=UI.dp(this,8);
      box.addView(onceChk,olp);
    }
    refreshPrev.run();

    new AlertDialog.Builder(this)
      .setTitle(Icons.rich(this,"✎  "+getString(R.string.fmt_title)))
      .setView(sv)
      .setPositiveButton(R.string.send,(d,w)->{
        String out=fed.getText().toString().trim();
        if(out.isEmpty()&&draftMedia==null) return;
        if(onceChk.isChecked()&&!off&&!isCh&&!saved) askOnce(out);
        else doSend(out,-1,false);
      })
      .setNeutralButton(R.string.fmt_apply,(d,w)->{
        et.setText(fed.getText().toString());
        et.setSelection(et.getText().length());
      })
      .setNegativeButton(R.string.cancel,null)
      .show();
  }

  interface SecCb { void pick(int secs); }
  void pickTtl(String title,int cur,boolean withOff,final SecCb cb){
    final List<Integer> v=new ArrayList<>(); List<String> n=new ArrayList<>();
    if(withOff){ v.add(0); n.add(getString(R.string.t_off)); }
    for(int sc:Store.TTL){ v.add(sc); n.add(Store.ttlLabel(this,sc)); }
    new AlertDialog.Builder(this).setTitle(title).setSingleChoiceItems(n.toArray(new String[0]),v.indexOf(cur),(d,i)->{ d.dismiss(); cb.pick(v.get(i)); })
      .setNegativeButton(R.string.cancel,null).show(); }
  void chooseTtl(){
    pickTtl(getString(R.string.t_title),Store.ttl(chat),true,sc->{
      Store.setTtl(chat,sc); Store.addSys(chat,"ttl:"+sc);
      if(isSec) Net.sendSecretTtl(chat,sc);
      else if(!saved&&!isG&&!off) try{ Net.post(chat,new JSONObject().put("t","tt").put("s",sc)); }catch(Exception e){}
      load(); }); }

  /** Opens a view-once message: shown in a window that blocks screenshots; when it is closed (or its timer runs out) the content is destroyed. */
  void openOnce(final JSONObject m){
    final String id=m.optString("id"); final boolean media=m.has("k"); final File f=Store.mediaFile(id);
    if(media&&!f.exists()) return;
    View content;
    if(media){ ImageView iv=new ImageView(this); iv.setAdjustViewBounds(true); iv.setImageBitmap(decodeScaled(f.getPath(),2048)); content=iv; }
    else { TextView t=UI.tv(this,m.optString("text"),22,UI.WHITE,false); t.setPadding(UI.dp(this,20),UI.dp(this,16),UI.dp(this,20),UI.dp(this,16)); content=t; }
    ScrollView sv=new ScrollView(this); sv.addView(content);
    final int ttl=m.optInt("tl"); final long end=ttl>0?SystemClock.elapsedRealtime()+ttl*1000L:0;
    final AlertDialog dlg=new AlertDialog.Builder(this).setTitle("🔥").setView(sv).setPositiveButton("OK",null).create();
    if(isSec&&Store.blockShots()) dlg.getWindow().setFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE,android.view.WindowManager.LayoutParams.FLAG_SECURE);
    final Runnable[] r=new Runnable[1];
    r[0]=()->{
      if(end>0){ long left=end-SystemClock.elapsedRealtime(); if(left<=0){ dlg.dismiss(); return; } dlg.setTitle("🔥 "+Store.remFmt(left)); }
      h.postDelayed(r[0],500); };
    dlg.setOnDismissListener(d->{
      h.removeCallbacks(r[0]); onceDlg=null;
      if(Store.burn(chat,id,false)) Net.sendOp(chat,"b",id,null,null);
      cache.remove(id); load(); });
    onceDlg=dlg; dlg.show(); h.post(r[0]); }

  void setAvatar(){
    String tgt=isSec?secPeer:chat;
    boolean on=!saved&&!isG&&!off&&!Store.isBlocked(tgt)&&Store.isOnline(this,tgt);
    lastHeadOnline=on;
    avHolder.removeAllViews();
    avHolder.addView(UI.chatAvatarOnline(this,chat,Store.display(this,chat),44,on),new FrameLayout.LayoutParams(-1,-1)); }
  void setTitleRow(){
    titleBox.removeAllViews();
    LinearLayout tr=UI.titleRow(this,Store.display(this,chat),16,saved||off||Store.isVerified(isSec?secPeer:chat));
    if(isSec) ((TextView)tr.getChildAt(0)).setTextColor(UI.ACC);
    titleBox.addView(tr); titleBox.addView(sub); refreshSub(); }
  String vPrefix(String id){ try{ return Store.contactVerifiedAt(id)>0?getString(R.string.verified_label)+" · ":""; }catch(Exception e){ return ""; } }
  void refreshSub(){
    boolean route=Net.connected||!Mesh.conns.isEmpty();
    String tgt=isSec?secPeer:chat;
    boolean nowOn=!saved&&!isG&&!off&&!Store.isBlocked(tgt)&&Store.isOnline(me,tgt);
    if(nowOn!=lastHeadOnline) setAvatar();
    if(isSec){
      JSONObject sc=Store.secretChat(chat); String st=sc==null?"":sc.optString("state");
      if("wait".equals(st)){ sub.setText(Icons.rich(this,"🔒 "+getString(R.string.sec_wait))); sub.setTextColor(Look.grayOn(Look.bar())); }
      else if("closed".equals(st)){ sub.setText(Icons.rich(this,"🔒 "+getString(R.string.sec_ended))); sub.setTextColor(0xFFFF6666); }
      else if(Store.isBlocked(secPeer)){ sub.setText(Icons.rich(this,"🚫 "+getString(R.string.user_blocked_banner))); sub.setTextColor(0xFFFF6B6B); }
      else {
        String ls=Store.lastSeenText(me,secPeer);
        if(!ls.isEmpty()){ sub.setText(vPrefix(secPeer)+ls); sub.setTextColor(ls.equals(getString(R.string.ls_online))?Look.onlineColor():Look.grayOn(Look.bar())); }
        else { sub.setTextColor(route?UI.ACC:Look.grayOn(Look.bar())); sub.setText(route?Icons.rich(this,"🔒 "+getString(R.string.sec_active)):getString(R.string.no_route)); }
      }
      sub.setVisibility(View.VISIBLE); return;
    }
    JSONObject g=isG?Store.group(chat):null;
    if(isG&&g!=null&&route){ JSONArray ms=g.optJSONArray("members"); sub.setText(Icons.rich(this,(isCh?"📢 ":"👥 ")+(ms==null?0:ms.length()))); sub.setVisibility(View.VISIBLE); }
    else if(off){ sub.setText(Icons.rich(this,"📢 "+getString(R.string.official_sub))); sub.setVisibility(View.VISIBLE); }
    else if(!saved&&!isG&&!off&&Store.isBlocked(chat)){ sub.setText(Icons.rich(this,"🚫 "+getString(R.string.user_blocked_banner))); sub.setTextColor(0xFFFF6B6B); sub.setVisibility(View.VISIBLE); }
    else {
      String ls=(!saved&&!isG&&!off)?Store.lastSeenText(me,chat):"";
      if(!ls.isEmpty()){ sub.setText(vPrefix(chat)+ls); sub.setTextColor(ls.equals(getString(R.string.ls_online))?Look.onlineColor():Look.grayOn(Look.bar())); sub.setVisibility(View.VISIBLE); }
      else { sub.setTextColor(Look.grayOn(Look.bar())); sub.setText(getString(R.string.no_route)); sub.setVisibility(!saved&&!route?View.VISIBLE:View.GONE); } } }
  int tk; void pres(){ if(!saved&&!isG&&!off) Net.presence(isSec?secPeer:chat,true); }

  FrameLayout rootV; View inBar, attachOv; boolean firstLoad=true;

  void closeAttach(){ if(attachOv!=null){ rootV.removeView(attachOv); attachOv=null; } }

  boolean hasMediaPerm(){
    if(android.os.Build.VERSION.SDK_INT>=33)
      return checkSelfPermission(Manifest.permission.READ_MEDIA_IMAGES)==PackageManager.PERMISSION_GRANTED
          && checkSelfPermission(Manifest.permission.READ_MEDIA_VIDEO)==PackageManager.PERMISSION_GRANTED;
    return checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE)==PackageManager.PERMISSION_GRANTED; }

  void requestMediaPerm(){
    if(android.os.Build.VERSION.SDK_INT>=33)
      mediaPerms.launch(new String[]{Manifest.permission.READ_MEDIA_IMAGES,Manifest.permission.READ_MEDIA_VIDEO});
    else mediaPerms.launch(new String[]{Manifest.permission.READ_EXTERNAL_STORAGE}); }

  String mediaDur(long ms){
    long s=Math.max(0,ms/1000);
    return (s/60)+":"+String.format(Locale.US,"%02d",s%60); }

  LinearLayout.LayoutParams mediaTileLp(){
    LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(UI.dp(this,90),UI.dp(this,90));
    lp.rightMargin=UI.dp(this,6); return lp; }

  /** Signal-style attachment panel: recent media strip on top, four round actions below. */
  void showAttachSheet(){
    if(attachOv!=null){ closeAttach(); return; }
    final java.util.LinkedHashSet<Uri> picked=new java.util.LinkedHashSet<>();
    FrameLayout ov=new FrameLayout(this); ov.setBackgroundColor(0x99000000); ov.setOnClickListener(v->closeAttach());
    LinearLayout sheet=new LinearLayout(this); sheet.setOrientation(LinearLayout.VERTICAL);
    android.graphics.drawable.GradientDrawable surface=new android.graphics.drawable.GradientDrawable();
    surface.setColor(Look.bar());
    float r=UI.dp(this,20);
    surface.setCornerRadii(new float[]{r,r,r,r,0,0,0,0});
    sheet.setBackground(surface);
    int nav=0; try{ int rid=getResources().getIdentifier("navigation_bar_height","dimen","android");
      if(rid>0) nav=getResources().getDimensionPixelSize(rid); }catch(Exception e){}
    sheet.setPadding(0,UI.dp(this,6),0,nav+UI.dp(this,12));

    View handle=new View(this); handle.setBackground(UI.rr(this,Look.grayOn(Look.bar()),3));
    LinearLayout.LayoutParams hp=new LinearLayout.LayoutParams(UI.dp(this,36),UI.dp(this,4));
    hp.gravity=Gravity.CENTER_HORIZONTAL; hp.bottomMargin=UI.dp(this,8); sheet.addView(handle,hp);

    final HorizontalScrollView stripSc=new HorizontalScrollView(this); stripSc.setHorizontalScrollBarEnabled(false);
    final LinearLayout strip=new LinearLayout(this); strip.setGravity(Gravity.CENTER_VERTICAL);
    strip.setPadding(UI.dp(this,10),0,UI.dp(this,4),0); stripSc.addView(strip);
    final TextView sendBtn=UI.tv(this,getString(R.string.send),13,UI.DARKTXT,true); sendBtn.setGravity(Gravity.CENTER);
    sendBtn.setBackground(UI.ripple(this,UI.rr(this,UI.ACC,24),24));
    sendBtn.setPadding(UI.dp(this,16),UI.dp(this,10),UI.dp(this,16),UI.dp(this,10));
    sendBtn.setMinWidth(UI.dp(this,120));
    sendBtn.setVisibility(View.GONE);
    final TextView editBtn=UI.tv(this,getString(R.string.edit),13,UI.DARKTXT,true); editBtn.setGravity(Gravity.CENTER);
    editBtn.setBackground(UI.ripple(this,UI.rr(this,UI.ACC,24),24));
    editBtn.setPadding(UI.dp(this,16),UI.dp(this,10),UI.dp(this,16),UI.dp(this,10));
    editBtn.setMinWidth(UI.dp(this,120));
    editBtn.setVisibility(View.GONE);
    LinearLayout btns=new LinearLayout(this); btns.setOrientation(LinearLayout.VERTICAL); btns.setGravity(Gravity.CENTER);
    LinearLayout.LayoutParams b1=new LinearLayout.LayoutParams(-2,-2); b1.topMargin=UI.dp(this,4); b1.bottomMargin=UI.dp(this,4); btns.addView(sendBtn,b1);
    LinearLayout.LayoutParams b2=new LinearLayout.LayoutParams(-2,-2); b2.topMargin=UI.dp(this,4); b2.bottomMargin=UI.dp(this,4); btns.addView(editBtn,b2);
    LinearLayout stripRow=new LinearLayout(this); stripRow.setGravity(Gravity.CENTER_VERTICAL);
    stripRow.addView(stripSc,new LinearLayout.LayoutParams(0,-2,1));
    LinearLayout.LayoutParams sp=new LinearLayout.LayoutParams(-2,-1); sp.rightMargin=UI.dp(this,10);
    stripRow.addView(btns,sp);
    sheet.addView(stripRow,new LinearLayout.LayoutParams(-1,UI.dp(this,104)));

    final Runnable update=()->{
      int n=picked.size();
      sendBtn.setVisibility(n==0?View.GONE:View.VISIBLE);
      boolean canEdit=false;
      if(n==1){ try{ String ty=getContentResolver().getType(picked.iterator().next()); canEdit=ty!=null&&(ty.startsWith("image/")||ty.startsWith("video/")); }catch(Exception e){} }
      editBtn.setVisibility(canEdit?View.VISIBLE:View.GONE);
    };
    sendBtn.setOnClickListener(v->{ closeAttach(); onMediaPicked(new ArrayList<>(picked)); });
    editBtn.setOnClickListener(v->{
      if(picked.size()!=1) return;
      final Uri u=picked.iterator().next(); closeAttach();
      String ty=null; try{ ty=getContentResolver().getType(u); }catch(Exception e){}
      if(ty!=null&&ty.startsWith("video/")){                                   // video: timeline (cut) + sound on/off
        if(sizeOf(u)>MAX_MB){ Toast.makeText(this,getString(R.string.attach_too_big,25),Toast.LENGTH_LONG).show(); return; }
        new Thread(() -> { String p=saveVideo(u); runOnUiThread(() -> { if(p==null) Toast.makeText(me,R.string.too_big,Toast.LENGTH_LONG).show(); else launchVideoEditor(p); }); }).start();
        return; }
      new Thread(() -> { String p=savePhoto(u); runOnUiThread(() -> { if(p!=null) launchEditor(p,null); }); }).start();
    });

    final Runnable[] fill={null};
    fill[0]=()->{
      strip.removeAllViews(); picked.clear(); sendBtn.setVisibility(View.GONE); editBtn.setVisibility(View.GONE);
      FrameLayout camCell=new FrameLayout(this); camCell.setBackground(UI.rr(this,0xFF2B2B2B,12));
      camCell.addView(Icons.button(this,Icons.CAMERA,48,false,0,UI.WHITE),new FrameLayout.LayoutParams(-1,-1,Gravity.CENTER));
      camCell.setOnClickListener(v->{ closeAttach(); showCameraChooser(); });
      strip.addView(camCell,mediaTileLp());
      if(!hasMediaPerm()){
        TextView allow=UI.tv(this,getString(R.string.attach_allow_photos),13,UI.WHITE,true);
        allow.setGravity(Gravity.CENTER); allow.setBackground(UI.rr(this,UI.ACC,12));
        allow.setPadding(UI.dp(this,10),UI.dp(this,8),UI.dp(this,10),UI.dp(this,8));
        allow.setOnClickListener(v->requestMediaPerm());
        LinearLayout.LayoutParams alp=new LinearLayout.LayoutParams(UI.dp(this,160),UI.dp(this,90));
        alp.rightMargin=UI.dp(this,6); strip.addView(allow,alp); return;
      }
      String[] proj={android.provider.MediaStore.Files.FileColumns._ID,
        android.provider.MediaStore.Files.FileColumns.MEDIA_TYPE, android.provider.MediaStore.Files.FileColumns.DURATION};
      String where=android.provider.MediaStore.Files.FileColumns.MEDIA_TYPE+" IN ("
        +android.provider.MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE+","
        +android.provider.MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO+")";
      Cursor c=getContentResolver().query(android.provider.MediaStore.Files.getContentUri("external"),proj,where,null,
        android.provider.MediaStore.Files.FileColumns.DATE_ADDED+" DESC");
      if(c!=null){
        int lim=Math.min(24,c.getCount());
        for(int i=0;i<lim&&c.moveToNext();i++){
          long mid=c.getLong(0);
          int type=c.getInt(1);
          long dur=c.getLong(2);
          final Uri u=android.content.ContentUris.withAppendedId(
            type==android.provider.MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO
              ? android.provider.MediaStore.Video.Media.EXTERNAL_CONTENT_URI
              : android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI,mid);
          Bitmap bm=type==android.provider.MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO
            ? android.provider.MediaStore.Video.Thumbnails.getThumbnail(getContentResolver(),mid,android.provider.MediaStore.Video.Thumbnails.MINI_KIND,null)
            : android.provider.MediaStore.Images.Thumbnails.getThumbnail(getContentResolver(),mid,android.provider.MediaStore.Images.Thumbnails.MINI_KIND,null);
          FrameLayout cell=new FrameLayout(this); cell.setBackground(UI.rr(this,0xFF222222,10));
          ImageView iv=new ImageView(this); iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
          if(bm!=null) iv.setImageBitmap(bm); else iv.setBackgroundColor(0xFF333333);
          cell.addView(iv,new FrameLayout.LayoutParams(-1,-1));
          android.graphics.drawable.GradientDrawable circle=new android.graphics.drawable.GradientDrawable();
          circle.setShape(android.graphics.drawable.GradientDrawable.OVAL); circle.setColor(0x66000000);
          circle.setStroke(UI.dp(this,1.5f),UI.WHITE);
          final TextView num=UI.tv(this,"",12,UI.WHITE,true); num.setGravity(Gravity.CENTER);
          num.setBackground(circle); num.setVisibility(View.GONE);
          FrameLayout.LayoutParams nlp=new FrameLayout.LayoutParams(UI.dp(this,24),UI.dp(this,24),Gravity.TOP|Gravity.END);
          nlp.topMargin=UI.dp(this,5); nlp.rightMargin=UI.dp(this,5); cell.addView(num,nlp);
          if(type==android.provider.MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO){
            TextView db=UI.tv(this,mediaDur(dur),10,UI.WHITE,true);
            db.setBackground(UI.rr(this,0x99000000,6)); db.setPadding(UI.dp(this,4),0,UI.dp(this,4),0);
            FrameLayout.LayoutParams dlp=new FrameLayout.LayoutParams(-2,-2,Gravity.BOTTOM|Gravity.END);
            dlp.bottomMargin=UI.dp(this,4); dlp.rightMargin=UI.dp(this,4); cell.addView(db,dlp); }
          cell.setOnClickListener(v->{
            if(picked.contains(u)){ picked.remove(u); num.setVisibility(View.GONE); }
            else { if(picked.size()>=MAX_SEND){ Toast.makeText(this,R.string.attach_max_3,Toast.LENGTH_SHORT).show(); return; }
              picked.add(u); num.setVisibility(View.VISIBLE); num.setText(""+picked.size()); }
            update.run();
          });
          strip.addView(cell,mediaTileLp());
        }
        c.close();
      }
    };

    GridView grid=new GridView(this); grid.setNumColumns(4);
    grid.setHorizontalSpacing(UI.dp(this,6)); grid.setPadding(UI.dp(this,10),UI.dp(this,8),UI.dp(this,10),0);
    final int[] colors={0xFF3D5AFE,0xFF26A69A,0xFFFFA726,0xFFAB47BC};
    final int[] icons={Icons.IMAGE,Icons.CLIP,Icons.CAMERA,Icons.CHECK};
    final String[] labels={getString(R.string.attach_gallery),getString(R.string.attach_files),
      getString(R.string.attach_camera),getString(R.string.poll)};
    final Runnable[] acts={
      ()->{ closeAttach(); openMediaPicker(); },
      ()->{ closeAttach(); pickDocs.launch(new Intent(Intent.ACTION_OPEN_DOCUMENT)
             .addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
             .putExtra(Intent.EXTRA_ALLOW_MULTIPLE,true).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)); },
      ()->{ closeAttach(); showCameraChooser(); },
      ()->{ closeAttach(); openPollDialog(); }
    };
    grid.setAdapter(new BaseAdapter(){
      public int getCount(){ return 4; }
      public Object getItem(int i){ return i; }
      public long getItemId(int i){ return i; }
      public View getView(int pos,View cv,ViewGroup p){
        LinearLayout box=new LinearLayout(me); box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_HORIZONTAL); box.setPadding(0,UI.dp(me,4),0,UI.dp(me,6));
        box.addView(Icons.button(me,icons[pos],56,true,colors[pos],UI.DARKTXT));
        TextView lb=UI.tv(me,labels[pos],11,Look.barText(),false);
        lb.setGravity(Gravity.CENTER); lb.setPadding(0,UI.dp(me,6),0,0);
        box.addView(lb); return box; }
    });
    grid.setOnItemClickListener((p,v,pos,id)->acts[pos].run());
    sheet.addView(grid,new LinearLayout.LayoutParams(-1,UI.dp(this,104)));

    ov.addView(sheet,new FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM));
    rootV.addView(ov,new FrameLayout.LayoutParams(-1,-1)); attachOv=ov;
    fill[0].run();
    if(!hasMediaPerm()) requestMediaPerm();
  }

  void openPollDialog(){
    ScrollView sv=new ScrollView(this);
    LinearLayout box=new LinearLayout(this); box.setOrientation(LinearLayout.VERTICAL);
    int pd=UI.dp(this,16); box.setPadding(pd,pd,pd,pd);
    final EditText q=new IncogEdit(this); q.setHint(R.string.poll_question);
    q.setTextColor(Look.barText()); q.setHintTextColor(UI.GRAY); q.setSingleLine(true);
    q.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(64)});
    box.addView(q);
    final TextView qCount=UI.tv(this,getString(R.string.poll_counter,0,64),10,UI.GRAY,false); qCount.setGravity(Gravity.END); box.addView(qCount);
    final java.util.List<EditText> ins=new java.util.ArrayList<>();
    final LinearLayout optsBox=new LinearLayout(this); optsBox.setOrientation(LinearLayout.VERTICAL);
    box.addView(optsBox);
    final TextView more=UI.tv(this,getString(R.string.poll_add_option),14,UI.ACC,true);
    more.setPadding(0,UI.dp(this,12),0,UI.dp(this,4));
    box.addView(more);
    final android.widget.Switch multi=new android.widget.Switch(this); multi.setText(R.string.poll_allow_multiple);
    multi.setTextColor(Look.barText()); multi.setTextSize(14);
    box.addView(multi);
    sv.addView(box);
    final AlertDialog dlg=new AlertDialog.Builder(this).setTitle(R.string.poll)
      .setView(sv).setPositiveButton(R.string.create,null).setNegativeButton(R.string.cancel,null).create();
    final Runnable[] validate={null};
    final Runnable[] add={null};
    add[0]=()->{
      if(ins.size()>=10) return;
      final LinearLayout row=new LinearLayout(this); row.setGravity(Gravity.CENTER_VERTICAL);
      final EditText e=new IncogEdit(this); e.setHint(getString(R.string.poll_option,ins.size()+1));
      e.setTextColor(Look.barText()); e.setHintTextColor(UI.GRAY); e.setSingleLine(true);
      e.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(64)});
      row.addView(e,new LinearLayout.LayoutParams(0,-2,1));
      final View rm=Icons.bare(this,Icons.CLOSE,20,UI.GRAY,6);
      rm.setVisibility(ins.size()>=2?View.VISIBLE:View.GONE);
      LinearLayout.LayoutParams rlp=new LinearLayout.LayoutParams(UI.dp(this,32),UI.dp(this,32)); rlp.leftMargin=UI.dp(this,6);
      row.addView(rm,rlp);
      ins.add(e);
      optsBox.addView(row,new LinearLayout.LayoutParams(-1,-2));
      e.addTextChangedListener(new android.text.TextWatcher(){
        public void afterTextChanged(android.text.Editable s){ if(validate[0]!=null) validate[0].run(); }
        public void beforeTextChanged(CharSequence s,int a,int b,int c){}
        public void onTextChanged(CharSequence s,int a,int b,int c){} });
      rm.setOnClickListener(v->{
        if(ins.size()<=2) return;
        optsBox.removeView(row); ins.remove(e);
        more.setVisibility(ins.size()>=10?View.GONE:View.VISIBLE);
        if(validate[0]!=null) validate[0].run(); });
      more.setVisibility(ins.size()>=10?View.GONE:View.VISIBLE);
      if(validate[0]!=null) validate[0].run();
    };
    add[0].run(); add[0].run();
    more.setOnClickListener(v->add[0].run());
    q.addTextChangedListener(new android.text.TextWatcher(){
      public void afterTextChanged(android.text.Editable s){
        qCount.setText(getString(R.string.poll_counter,q.getText().length(),64)); if(validate[0]!=null) validate[0].run(); }
      public void beforeTextChanged(CharSequence s,int a,int b,int c){}
      public void onTextChanged(CharSequence s,int a,int b,int c){} });
    validate[0]=()->{
      int filled=0; for(EditText e:ins) if(e.getText().toString().trim().length()>0) filled++;
      boolean ok=q.getText().toString().trim().length()>0&&filled>=2;
      try{ dlg.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(ok); }catch(Exception ignored){}
    };
    dlg.setOnShowListener(d->{
      validate[0].run();
      dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
        String question=q.getText().toString().trim();
        java.util.List<String> vals=new java.util.ArrayList<>();
        for(EditText e:ins){ String s=e.getText().toString().trim(); if(!s.isEmpty()) vals.add(s); }
        if(question.isEmpty()||vals.size()<2){ Toast.makeText(me,R.string.poll_invalid,Toast.LENGTH_SHORT).show(); return; }
        try{
          JSONObject o=new JSONObject();
          o.put("id",UUID.randomUUID().toString().replace("-","").substring(0,12));
          o.put("q",question);
          JSONArray a=new JSONArray(); for(String s:vals) a.put(s);
          o.put("opts",a); o.put("multi",multi.isChecked());
          String text=POLL_MARK+o.toString()+"\n"+getString(R.string.poll_fallback,question);
          if(text.length()>Net.MAXTXT){ Toast.makeText(me,R.string.poll_invalid,Toast.LENGTH_SHORT).show(); return; }
          dlg.dismiss(); doSend(text,-1,false);
        }catch(Exception e){ Toast.makeText(me,R.string.poll_invalid,Toast.LENGTH_SHORT).show(); }
      });
    });
    dlg.show(); }

  void castVote(final String pid,final java.util.List<Integer> sel){
    try{
      JSONObject o=new JSONObject(); o.put("pid",pid);
      JSONArray a=new JSONArray(); for(Integer i:sel) a.put(i);
      o.put("sel",a);
      doSend(VOTE_MARK+o.toString(),-1,false);
    }catch(Exception e){} }

  void endPoll(final String pid){ doSend(POLLEND_MARK+pid,-1,false); }

  String senderOf(JSONObject m){
    if(m.optBoolean("out")) return Store.id();
    String au=m.optString("au","");
    return au.isEmpty()?(isSec?secPeer:chat):au; }

  JSONObject pollParse(String tx){
    try{ return new JSONObject(tx.substring(POLL_MARK.length()).split("\n")[0]); }
    catch(Exception e){ return null; } }

  boolean pollEnded(String pid){
    JSONArray all=Store.msgs(chat);
    for(int i=0;i<all.length();i++){
      JSONObject mm=all.optJSONObject(i); if(mm==null) continue;
      String t=mm.optString("text","");
      if(!t.startsWith(POLLEND_MARK)) continue;
      if(pid.equals(t.substring(POLLEND_MARK.length()).trim())) return true;
    }
    return false; }

  /** Latest vote per sender wins; a sender whose selection became empty is treated as not voted. */
  java.util.Map<String,int[]> pollVotes(String pid,int n){
    java.util.Map<String,int[]> votes=new java.util.LinkedHashMap<>();
    JSONArray all=Store.msgs(chat);
    for(int i=0;i<all.length();i++){
      JSONObject mm=all.optJSONObject(i); if(mm==null) continue;
      String t=mm.optString("text","");
      if(!t.startsWith(VOTE_MARK)) continue;
      try{
        JSONObject vo=new JSONObject(t.substring(VOTE_MARK.length()));
        if(!pid.equals(vo.optString("pid"))) continue;
        int[] s=new int[n]; JSONArray sa=vo.optJSONArray("sel");
        if(sa!=null) for(int j=0;j<sa.length();j++){ int x=sa.optInt(j); if(x>=0&&x<n) s[x]=1; }
        String snd=senderOf(mm);
        int sum=0; for(int v:s) sum+=v;
        if(sum==0) votes.remove(snd); else votes.put(snd,s);
      }catch(Exception ignored){}
    }
    return votes; }

  void sendSel(String pid,boolean[] sel){
    java.util.List<Integer> l=new java.util.ArrayList<>();
    for(int i=0;i<sel.length;i++) if(sel[i]) l.add(i);
    castVote(pid,l); }

  View circleView(boolean on,int col){
    FrameLayout f=new FrameLayout(this);
    android.graphics.drawable.GradientDrawable g=new android.graphics.drawable.GradientDrawable();
    g.setShape(android.graphics.drawable.GradientDrawable.OVAL);
    if(on) g.setColor(UI.ACC); else { g.setColor(0x00000000); g.setStroke(UI.dp(this,1.5f),col); }
    f.setBackground(g);
    if(on) f.addView(Icons.bare(this,Icons.CHECK,14,UI.DARKTXT,0),new FrameLayout.LayoutParams(-1,-1,Gravity.CENTER));
    return f; }

  View pollBubble(final JSONObject m,String tx,int fs,int col){
    JSONObject p=pollParse(tx);
    if(p==null){
      int nl=tx.indexOf('\n');
      return UI.tvPlain(me,nl<0?getString(R.string.poll):tx.substring(nl+1),fs,col,false); }
    final String pid=p.optString("id"), q=p.optString("q");
    final boolean multi=p.optBoolean("multi");
    JSONArray ja=p.optJSONArray("opts");
    final String[] opts=new String[ja==null?0:ja.length()];
    for(int i=0;i<opts.length;i++) opts[i]=ja.optString(i);
    final java.util.Map<String,int[]> votes=pollVotes(pid,opts.length);
    final int[] cnt=new int[opts.length];
    for(int[] s:votes.values()) for(int j=0;j<opts.length;j++) cnt[j]+=s[j];
    final int total=votes.size();
    final boolean ended=pollEnded(pid);
    final boolean author=m.optBoolean("out");
    final int[] mine=votes.get(Store.id());
    final boolean[] sel=new boolean[opts.length];
    if(mine!=null) for(int j=0;j<opts.length;j++) sel[j]=mine[j]==1;
    LinearLayout box=new LinearLayout(me); box.setOrientation(LinearLayout.VERTICAL);
    TextView qt=UI.tv(me,q,Math.max(fs,14),col,true); qt.setPadding(0,0,0,UI.dp(me,2)); box.addView(qt);
    TextView hint=UI.tv(me,getString(multi?R.string.poll_hint_multi:R.string.poll_hint_single),Math.max(10,fs-3),col,false);
    hint.setPadding(0,0,0,UI.dp(me,6)); box.addView(hint);
    for(int i=0;i<opts.length;i++){
      final int idx=i;
      LinearLayout row=new LinearLayout(me); row.setOrientation(LinearLayout.VERTICAL);
      row.setPadding(UI.dp(me,6),UI.dp(me,6),UI.dp(me,6),UI.dp(me,6));
      LinearLayout line=new LinearLayout(me); line.setGravity(Gravity.CENTER_VERTICAL);
      View circ=circleView(sel[idx],col);
      line.addView(circ,new LinearLayout.LayoutParams(UI.dp(me,24),UI.dp(me,24)));
      TextView name=UI.tv(me,opts[i],fs,col,false); name.setPadding(UI.dp(me,8),0,UI.dp(me,6),0);
      line.addView(name,new LinearLayout.LayoutParams(0,-2,1));
      line.addView(UI.tv(me,String.valueOf(cnt[i]),Math.max(10,fs-2),col,true));
      row.addView(line);
      int pct=total>0?(cnt[i]*100/total):0;
      LinearLayout bar=new LinearLayout(me); bar.setOrientation(LinearLayout.HORIZONTAL);
      bar.addView(new View(me),new LinearLayout.LayoutParams(0,UI.dp(me,4),pct));
      bar.addView(new View(me),new LinearLayout.LayoutParams(0,UI.dp(me,4),Math.max(0,100-pct)));
      ((View)bar.getChildAt(0)).setBackground(UI.rr(me,UI.ACC,3));
      LinearLayout.LayoutParams blp=new LinearLayout.LayoutParams(-1,UI.dp(me,4)); blp.topMargin=UI.dp(me,5);
      row.addView(bar,blp);
      row.setBackground(UI.rr(me,0x11000000,10));
      if(!ended){
        row.setOnClickListener(v->{
          if(multi){ sel[idx]=!sel[idx]; sendSel(pid,sel); }
          else { boolean[] ns=new boolean[opts.length]; if(!sel[idx]) ns[idx]=true; sendSel(pid,ns); }
        });
      }
      LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2); lp.topMargin=UI.dp(me,4);
      box.addView(row,lp);
    }
    TextView vv=UI.tv(me,getString(ended?R.string.poll_final:R.string.poll_view_votes),fs,UI.ACC,true);
    vv.setGravity(Gravity.CENTER);
    vv.setBackground(UI.ripple(me,UI.rr(me,0xFF000000,16),16));      // solid black: readable on yellow (own) and dark (received) bubbles
    vv.setPadding(UI.dp(me,10),UI.dp(me,9),UI.dp(me,10),UI.dp(me,9));
    vv.setOnClickListener(v->openPollResults(pid,q,opts,cnt,total,author));
    LinearLayout.LayoutParams vlp=new LinearLayout.LayoutParams(-1,-2); vlp.topMargin=UI.dp(me,8);
    box.addView(vv,vlp);
    return box; }

  /** Full-screen anonymous results: numbers only, no names. */
  void openPollResults(final String pid,String q,String[] opts,int[] cnt,int total,final boolean author){
    final boolean ended=pollEnded(pid);
    final android.app.Dialog dlg=new android.app.Dialog(this,android.R.style.Theme_Black_NoTitleBar_Fullscreen);
    LinearLayout root=new LinearLayout(this); root.setOrientation(LinearLayout.VERTICAL); root.setBackgroundColor(UI.BG);
    int sb=0; try{ int r=getResources().getIdentifier("status_bar_height","dimen","android"); if(r>0) sb=getResources().getDimensionPixelSize(r); }catch(Exception e){}
    LinearLayout top=new LinearLayout(this); top.setGravity(Gravity.CENTER_VERTICAL); top.setBackgroundColor(Look.bar());
    top.setPadding(UI.dp(this,6),sb+UI.dp(this,8),UI.dp(this,6),UI.dp(this,8));
    View x=Icons.bare(this,Icons.CLOSE,36,Look.barText(),8); x.setOnClickListener(v->dlg.dismiss()); top.addView(x);
    TextView title=UI.tv(this,getString(R.string.poll_results_title),17,Look.barText(),true);
    title.setGravity(Gravity.CENTER); top.addView(title,new LinearLayout.LayoutParams(0,-2,1));
    top.addView(new View(this),new LinearLayout.LayoutParams(UI.dp(this,36),1));
    root.addView(top);
    ScrollView sv=new ScrollView(this);
    LinearLayout body=new LinearLayout(this); body.setOrientation(LinearLayout.VERTICAL);
    int pd=UI.dp(this,18); body.setPadding(pd,pd,pd,pd);
    TextView qt=UI.tv(this,q,Math.max(16,Look.fs()+2),Look.barText(),true); body.addView(qt);
    int lead=-1,best=-1;
    for(int i=0;i<cnt.length;i++){ if(cnt[i]>best){ best=cnt[i]; lead=i; } }
    for(int i=0;i<opts.length;i++){
      LinearLayout row=new LinearLayout(this); row.setGravity(Gravity.CENTER_VERTICAL);
      row.setPadding(UI.dp(this,10),UI.dp(this,10),UI.dp(this,10),UI.dp(this,10));
      row.setBackground(UI.rr(this,UI.CARD,12));
      LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2); lp.topMargin=UI.dp(this,8);
      if(total>0&&i==lead){ row.addView(Icons.bare(this,Icons.STAR,18,UI.ACC,0),new LinearLayout.LayoutParams(UI.dp(this,22),UI.dp(this,22))); }
      TextView name=UI.tv(this,opts[i],Look.fs(),Look.barText(),false); name.setPadding(UI.dp(this,6),0,UI.dp(this,6),0);
      row.addView(name,new LinearLayout.LayoutParams(0,-2,1));
      row.addView(UI.tv(this,getString(R.string.poll_votes_count,cnt[i]),Math.max(11,Look.fs()-3),Look.grayOn(Look.bar()),false));
      body.addView(row,lp);
    }
    sv.addView(body); root.addView(sv,new LinearLayout.LayoutParams(-1,0,1));
    if(author&&!ended){
      TextView end=UI.tv(this,getString(R.string.poll_end),16,UI.DARKTXT,true);
      end.setGravity(Gravity.CENTER); end.setBackground(UI.rr(this,UI.ACC,24));
      end.setOnClickListener(v->{ endPoll(pid); dlg.dismiss(); });
      LinearLayout.LayoutParams elp=new LinearLayout.LayoutParams(-1,UI.dp(this,52));
      elp.setMargins(UI.dp(this,16),UI.dp(this,8),UI.dp(this,16),UI.dp(this,16)); root.addView(end,elp);
    }
    dlg.setContentView(root); dlg.show(); }

  void runAttach(int kind){
    switch(kind){
      case 0: pickPhotos.launch("image/*"); break;
      case 1: pickVideo.launch("video/*"); break;
      case 2: pickFile.launch("*/*"); break;
      case 6: openCamera(); break;
      case 7: openBuiltinGifs(); break;
      case 5: onceArmed=true;                                  // stays on until the message is sent (doSend turns it off)
        et.setHint("🔥 "+getString(R.string.once_title)); Toast.makeText(this,R.string.once_hint,Toast.LENGTH_LONG).show();
        break;
    } }

  @Override public void onBackPressed(){ if(attachOv!=null){ closeAttach(); return; } super.onBackPressed(); }

  interface EmojiCb { void pick(String e); }

  Uri shareCacheFile(java.io.File f) {
    return androidx.core.content.FileProvider.getUriForFile(this, getPackageName() + ".files", f);
  }

  void sendGraphicSticker(final String glyph) {
    new Thread(() -> {
      try {
        int sz = 320;
        android.graphics.Bitmap bmp = android.graphics.Bitmap.createBitmap(sz, sz, android.graphics.Bitmap.Config.ARGB_8888);
        android.graphics.Canvas cv = new android.graphics.Canvas(bmp);

        // Чистий стікер без фону та плашок, з білою стікерною обводкою і м'якою тінню
        android.graphics.Paint tp = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        tp.setTextAlign(android.graphics.Paint.Align.CENTER);
        tp.setTextSize(235);
        tp.setShadowLayer(12f, 0f, 5f, 0x77000000);
        cv.drawText(glyph, sz / 2f, sz * 0.78f, tp);

        java.io.File dir = new java.io.File(getCacheDir(), "cam");
        dir.mkdirs();
        java.io.File out = new java.io.File(dir, "stk_" + System.currentTimeMillis() + ".png");
        try (java.io.FileOutputStream fos = new java.io.FileOutputStream(out)) {
          bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, fos);
        }
        final Uri u = shareCacheFile(out);
        runOnUiThread(() -> {
          final String rp = replyTo, rd = replyId;
          clearReply();
          Net.sendMediaUri(chat, "img", u, out.getName(), 0, "", -1, false, rp, rd);
        });
      } catch (Exception ignored) {}
    }).start();
  }

  void sendRemoteGif(final String gifUrl) {
    if(gifUrl==null||!gifUrl.startsWith("https://")) return;
    Toast.makeText(this, "⬇ GIF...", Toast.LENGTH_SHORT).show();
    new Thread(() -> {
      try {
        java.net.HttpURLConnection conn = (java.net.HttpURLConnection) new java.net.URL(gifUrl).openConnection();
        conn.setInstanceFollowRedirects(false);
        conn.setConnectTimeout(10000);
        conn.setReadTimeout(15000);
        conn.setRequestProperty("User-Agent", "Mozilla/5.0");
        java.io.File dir = new java.io.File(getCacheDir(), "cam");
        dir.mkdirs();
        java.io.File out = new java.io.File(dir, "gif_" + System.currentTimeMillis() + ".gif");
        try (java.io.InputStream in = conn.getInputStream(); java.io.FileOutputStream fos = new java.io.FileOutputStream(out)) {
          byte[] buf = new byte[8192];
          int n;
          long tot = 0;
          while ((n = in.read(buf)) > 0) { tot += n; if (tot > 8L * 1024 * 1024) { fos.close(); out.delete(); return; } fos.write(buf, 0, n); }
        }
        if (out.length() < 100) return;
        final Uri u = shareCacheFile(out);
        runOnUiThread(() -> {
          final String rp = replyTo, rd = replyId;
          clearReply();
          Net.sendMediaUri(chat, "img", u, out.getName(), 0, "", -1, false, rp, rd);
        });
      } catch (Exception e) {
        runOnUiThread(() -> Toast.makeText(this, "Помилка завантаження GIF", Toast.LENGTH_SHORT).show());
      }
    }).start();
  }

  void emojiPicker(final EmojiCb cb){
    final String[] quick = {"👍","❤️","😂","😮","😢","🔥","🎉","🙏","💯","👏"};
    LinearLayout row = new LinearLayout(this);
    row.setOrientation(LinearLayout.HORIZONTAL);
    row.setPadding(UI.dp(this, 10), UI.dp(this, 12), UI.dp(this, 10), UI.dp(this, 12));
    final AlertDialog d = new AlertDialog.Builder(this).setView(row).create();
    for (final String q : quick) {
      TextView tv = Emoji.view(this, q, 24, UI.WHITE);
      tv.setGravity(Gravity.CENTER);
      tv.setOnClickListener(v -> { cb.pick(q); d.dismiss(); });
      row.addView(tv, new LinearLayout.LayoutParams(0, -2, 1));
    }
    d.show();
  }

  void clearReply(){ replyTo=null; replyId=null; if(replyBox!=null) replyBox.setVisibility(View.GONE); }

  void searchMessages(){
    final java.util.List<JSONObject> res=new ArrayList<>();
    final android.app.Dialog dlg=new android.app.Dialog(this);
    LinearLayout root=new LinearLayout(this); root.setOrientation(LinearLayout.VERTICAL); root.setBackgroundColor(UI.BG);
    int p=UI.dp(this,12); root.setPadding(p,p,p,p);
    final EditText q=new IncogEdit(this); q.setHint(R.string.search_messages); q.setSingleLine(true); q.setTextColor(UI.TXT()); q.setHintTextColor(UI.GRAY);
    root.addView(q,new LinearLayout.LayoutParams(-1,UI.dp(this,48)));
    final TextView info=UI.tv(this,"",13,UI.GRAY,false); info.setPadding(0,UI.dp(this,6),0,UI.dp(this,6)); root.addView(info);
    final ListView rl=new ListView(this); rl.setBackgroundColor(UI.BG); rl.setDividerHeight(0);
    final BaseAdapter ad=new BaseAdapter(){
      public int getCount(){ return res.size(); }
      public Object getItem(int i){ return res.get(i); }
      public long getItemId(int i){ return i; }
      public View getView(int i,View v,ViewGroup g){
        TextView t=(TextView)v; if(t==null){ t=new TextView(me); t.setTextSize(15); t.setTextColor(UI.TXT()); t.setPadding(0,UI.dp(me,9),0,UI.dp(me,9)); t.setSingleLine(false); }
        JSONObject m=res.get(i);
        t.setText(tf.format(new Date(m.optLong("ts")))+"  "+Store.label(m));
        return t; } };
    rl.setAdapter(ad);
    rl.setOnItemClickListener((a,v,i,id)->{ dlg.dismiss(); jumpTo(res.get(i).optString("id")); });
    final TextWatcher tw=new TextWatcher(){
      public void beforeTextChanged(CharSequence s,int st,int en,int af){}
      public void onTextChanged(CharSequence s,int st,int en,int af){}
      public void afterTextChanged(Editable e){
        String s=e.toString().trim(); res.clear();
        if(s.isEmpty()){ info.setText(""); ad.notifyDataSetChanged(); return; }
        String lq=s.toLowerCase(Locale.ROOT);
        JSONArray all=Store.msgs(chat);
        for(int i=all.length()-1;i>=0;i--){
          JSONObject m=all.optJSONObject(i); if(m==null||m.optBoolean("sys")) continue;
          String tx=m.optString("text","");
          if(tx.startsWith(VOTE_MARK)||tx.startsWith(POLLEND_MARK)) continue;
          String lb=Store.label(m);
          if(lb.toLowerCase(Locale.ROOT).contains(lq)) res.add(m);
        }
        info.setText(res.isEmpty()?getString(R.string.find_none):("🔎  "+res.size()));
        ad.notifyDataSetChanged(); } };
    q.addTextChangedListener(tw);
    root.addView(rl,new LinearLayout.LayoutParams(-1,0,1f));
    dlg.setContentView(root,new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.MATCH_PARENT));
    dlg.show();
    q.requestFocus();
    q.post(() -> { android.view.inputmethod.InputMethodManager imm=(android.view.inputmethod.InputMethodManager)getSystemService(Context.INPUT_METHOD_SERVICE); if(imm!=null) imm.showSoftInput(q,android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT); });
  }

  void menu(){
    final List<String> o=new ArrayList<>(); final List<Integer> k=new ArrayList<>();
    o.add("🔎  "+getString(R.string.search_messages)); k.add(30);
    if(isG){ o.add("⚙  "+getString(R.string.manage)); k.add(4); }
    if(!saved&&!off&&!isSec){ o.add("✎  "+getString(R.string.rename)); k.add(0); o.add("📷  "+getString(R.string.change_photo)); k.add(3); }
    if(isSec){ o.add("🔑  "+getString(R.string.sec_key)); k.add(11); }
    if(!saved&&!isG&&!off){ o.add("👤  "+getString(R.string.about_user)); k.add(10); }
    if(!saved&&!isG&&!off&&!isSec){ o.add("🔑  ID"); k.add(2); o.add("🔒  "+getString(R.string.sec_start)); k.add(12); }
    if(!off){ o.add("⏱  "+getString(R.string.t_title)+": "+Store.ttlLabel(this,Store.ttl(chat))); k.add(9); }
    if(Admin.isAdmin()&&!saved&&!off){
      String vId=isSec?secPeer:chat; boolean vOn=Store.isVerified(vId);
      o.add((vOn?"✅  ":"☑  ")+getString(vOn?R.string.verify_off:R.string.verify_on)); k.add(20); }
    o.add(Store.isPinned(chat)?"📌  "+getString(R.string.unpin):"📌  "+getString(R.string.pin)); k.add(7);
    if(!saved){ o.add(Store.isMuted(chat)?"🔔  "+getString(R.string.unmute):"🔕  "+getString(R.string.mute)); k.add(8); }
    o.add(Store.isArchived(chat)?"📤  "+getString(R.string.unarchive):"🗄  "+getString(R.string.archive)); k.add(6);
    if(!saved&&!isG&&!off){
      boolean blk=Store.isBlocked(isSec?secPeer:chat);
      o.add(blk?("✅  "+getString(R.string.unblock_user)):("🚫  "+getString(R.string.block_user))); k.add(14); }
    if(isSec){ o.add("🗑  "+getString(R.string.sec_delete)); k.add(13); }
    new AlertDialog.Builder(this).setItems(Icons.items(this,o),(d,i)->{
      int a=k.get(i);
      if(a==30){ searchMessages(); return; }
      if(a==14){
        final String tgt=isSec?secPeer:chat;
        if(Store.isBlocked(tgt)){ Store.setBlocked(tgt,false); updateBlockedBar(); setAvatar(); refreshSub(); }
        else new AlertDialog.Builder(this).setTitle(Icons.rich(this,"🚫  "+getString(R.string.block_user))).setMessage(R.string.block_confirm)
          .setPositiveButton("OK",(x,w)->{ Store.setBlocked(tgt,true); updateBlockedBar(); setAvatar(); refreshSub(); }).setNegativeButton(R.string.cancel,null).show();
      } else if(a==11){ showSecretKeyDialog();
      } else if(a==12){
        String sid=Net.startSecretChat(chat);
        if(sid!=null){ startActivity(new Intent(this,ChatActivity.class).putExtra("id",sid)); finish(); }
      } else if(a==13){
        new AlertDialog.Builder(this).setTitle(Icons.rich(this,"🗑  "+getString(R.string.sec_delete))).setMessage(R.string.sec_del_msg)
          .setPositiveButton("OK",(x,w)->{ Net.endSecretChat(chat); Store.deleteChat(chat); finish(); }).setNegativeButton(R.string.cancel,null).show();
      } else if(a==10){
        String tgt=isSec?secPeer:chat; String bi=Store.peerBio(tgt);
        new AlertDialog.Builder(this).setTitle(Icons.rich(this,Store.display(this,tgt))).setMessage((bi.isEmpty()?getString(R.string.bio_none):bi)+"\n\nID: "+fmt4(tgt)).setPositiveButton("OK",null).show();
      } else if(a==20){
        String vId=isSec?secPeer:chat; boolean vOn=Store.isVerified(vId);
        if(Store.setVerified(vId,!vOn)){ setTitleRow(); Toast.makeText(this,vOn?R.string.verify_off:R.string.verify_on,Toast.LENGTH_SHORT).show(); }
        else Toast.makeText(this,R.string.verify_limit,Toast.LENGTH_SHORT).show();
      } else if(a==9){ chooseTtl();
      } else if(a==7){ Store.toggleSet("pin",chat);
      } else if(a==8){ Store.toggleSet("mute",chat);
      } else if(a==6){ boolean ar=Store.isArchived(chat); Store.setArchived(chat,!ar); Toast.makeText(this,ar?R.string.unarchived_toast:R.string.archived_toast,Toast.LENGTH_SHORT).show(); if(!ar) finish();
      } else if(a==4){ startActivity(new Intent(this,ManageActivity.class).putExtra("id",chat));
      } else if(a==0){
        final EditText e=new IncogEdit(this); e.setText(Store.display(this,chat));
        new AlertDialog.Builder(this).setTitle(R.string.rename).setView(e)
          .setPositiveButton("OK",(x,w)->{ String n=e.getText().toString().trim(); if(!n.isEmpty()){ Store.renameChat(chat,n); setTitleRow(); setAvatar(); } }).setNegativeButton(R.string.cancel,null).show();
      } else if(a==3){ pickAv.launch("image/*");
      } else if(a==2){
        String sn; try{ sn=Crypto.safety(Crypto.unb64(Store.sp()),Crypto.unb64(Store.contacts().getJSONObject(chat).getString("sp"))); }catch(Exception ex){ sn="?"; }
        final String vId=isSec?secPeer:chat;
        final boolean verified=Store.contactVerifiedAt(vId)>0;
        final String snF=sn;
        new AlertDialog.Builder(this).setTitle(Icons.rich(this,"🔑 "+getString(R.string.safety_title)))
          .setMessage(sn+"\n\n"+getString(R.string.safety_compare)+"\n\n"+getString(R.string.safety_hint)+"\n\n"+Store.display(this,chat)+": "+fmt4(chat)+"\n"+Store.name()+": "+fmt4(Store.id()))
          .setPositiveButton(verified?R.string.safety_unmark_verified:R.string.safety_mark_verified,(x,w)->{ Store.setContactVerified(vId,!verified); refreshSub(); })
          .setNeutralButton(R.string.copy,(x,w)->{ SecureClip.copy(this,"Safety number",snF); Toast.makeText(this,R.string.copied,Toast.LENGTH_SHORT).show(); })
          .setNegativeButton(R.string.cancel,null).show();
      } }).show(); }
  static String fmt4(String s){ StringBuilder b=new StringBuilder(); for(int i=0;i<s.length();i++){ if(i>0&&i%4==0) b.append(' '); b.append(s.charAt(i)); } return b.toString(); }

  // ---------- message actions ----------
  void actions(final JSONObject m){ actions(m,null); }
  void actions(final JSONObject m,final List<JSONObject> grp){
    if(m.optBoolean("sys")) return;
    final boolean media=m.has("k"), mine=m.optBoolean("out"), once=m.optInt("once")==1;
    final JSONObject grpObj=Store.group(chat); final boolean chOwner=grpObj!=null&&isCh&&grpObj.optString("owner").equals(Store.id());
    final List<String> o=new ArrayList<>(); final List<Integer> k=new ArrayList<>();
    if(et!=null&&!once){ o.add("↩  "+getString(R.string.reply)); k.add(1); }
    if(!once&&!isSec){ o.add("↪  "+getString(R.string.forward)); k.add(2); }
    if(!media&&!once){ o.add("⧉  "+getString(R.string.copy)); k.add(3); }
    if(mine&&!media&&!once&&Store.canPost(chat)){ o.add("✏️  "+getString(R.string.edit)); k.add(4); }
    if(saved&&media&&!once&&m.optString("k").equals("img")&&Store.mediaFile(m.optString("id")).exists()){ o.add("🖼  "+getString(R.string.edit)+" / "+getString(R.string.add_text)); k.add(6); }
    if(media&&!once&&Store.mediaFile(m.optString("id")).exists()){ o.add("⬇  "+getString(R.string.save_media)); k.add(7); }
    if(!off||Official.isOwner()){ o.add("🗑  "+getString(R.string.delete)); k.add(5); }
    final boolean pinned=Store.isMsgPinned(chat,m.optString("id"));
    if(!once&&canPinAction()){ o.add("📌  "+getString(pinned?R.string.unpin_msg:R.string.pin_msg)); k.add(8); }
    MsgMenu.show(this,mine,!off&&!once,QUICK,o,k,new MsgMenu.Cb(){
      public void react(String e){ doReact(m,e); }
      public void act(int key){
        switch(key){
          case 1: startReply(m); break;
          case 2: forward(m); break;
          case 3: ((ClipboardManager)getSystemService(Context.CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("Nortix Talk",m.optString("text"))); break;
          case 4: edit(m); break;
          case 5:
            if(grp!=null&&grp.size()>1){ for(JSONObject gm:grp) delete(gm,chOwner); }
            else delete(m,chOwner);
            break;
          case 6: launchEditor(Store.mediaFile(m.optString("id")).getPath(),m.optString("id")); break;
          case 7: saveMedia(m); break;
          case 8: togglePin(m,pinned); break;
        } } }); }

  boolean canPinAction(){
    if(off) return Official.isOwner();
    if(isCh) return Store.canPost(chat);
    return true; }
  void togglePin(final JSONObject m,final boolean pinned){
    final String id=m.optString("id");
    if(!saved&&!isG&&!isSec&&!off){
      if(pinned){
        String[] opts={getString(R.string.unpin_for_both),getString(R.string.unpin_only_me)};
        new AlertDialog.Builder(this).setTitle(R.string.unpin_q).setItems(opts,(d,w)->doPin(id,m,false,w==0)).setNegativeButton(R.string.cancel,null).show();
      } else {
        String[] opts={getString(R.string.pin_for_both,Store.display(this,chat)),getString(R.string.pin_only_me)};
        new AlertDialog.Builder(this).setTitle(R.string.pin_msg).setItems(opts,(d,w)->doPin(id,m,true,w==0)).setNegativeButton(R.string.cancel,null).show();
      }
      return;
    }
    doPin(id,m,!pinned,true); }
  void doPin(String id,JSONObject m,boolean pin,boolean forBoth){
    if(Store.setPinMsg(chat,id,pin)){
      if(pin){ Store.addSys(chat,"pin:"+Store.pinPreview(m)); pinIdx=0; }
      Net.sendPin(chat,id,pin,forBoth); load();
    } }
  void renderPinBar(){
    if(pinBar==null) return;
    final List<JSONObject> pins=Store.pinnedMessages(chat);
    if(pins.isEmpty()){ pinBar.setVisibility(View.GONE); pinIdx=0; return; }
    if(pinIdx>=pins.size()) pinIdx=0;
    final JSONObject cur=pins.get(pinIdx);
    pinBar.setVisibility(View.VISIBLE);
    pinTitle.setText(Icons.rich(this,pins.size()>1?("📌 "+getString(R.string.pin_bar_multi,pins.size())+" ("+(pinIdx+1)+"/"+pins.size()+")"):("📌 "+getString(R.string.pin_bar_title))));
    pinPrev.setText(Store.pinPreview(cur));
    Bitmap tb=thumb(cur);
    if(tb!=null){ pinThumb.setImageBitmap(tb); pinThumb.setVisibility(View.VISIBLE); } else pinThumb.setVisibility(View.GONE);
    pinBar.setOnClickListener(v->{ jumpTo(cur.optString("id")); if(pins.size()>1){ pinIdx=(pinIdx+1)%pins.size(); renderPinBar(); } });
    pinBar.setOnLongClickListener(v->{
      if(pins.size()<=1) return false;
      String[] items=new String[pins.size()];
      for(int i=0;i<pins.size();i++) items[i]=Store.pinPreview(pins.get(i));
      new AlertDialog.Builder(this).setTitle(R.string.pin_list_title).setItems(items,(d,w)->{ pinIdx=w; renderPinBar(); jumpTo(pins.get(w).optString("id")); }).show();
      return true; });
    if(canPinAction()){
      pinX.setVisibility(View.VISIBLE);
      pinX.setOnClickListener(v->{
        if(!saved&&!isG&&!isSec&&!off) togglePin(cur,true);
        else new AlertDialog.Builder(this).setTitle(R.string.unpin_q)
          .setPositiveButton(R.string.unpin_msg,(d,w)->doPin(cur.optString("id"),cur,false,true))
          .setNegativeButton(R.string.cancel,null).show();
      });
    } else pinX.setVisibility(View.GONE); }

  void react(final JSONObject m){ emojiPicker(new EmojiCb(){ public void pick(String e){ doReact(m,e); } }); }
  void doReact(final JSONObject m,String e){
    { JSONObject rx=m.optJSONObject("rx"); String cur=rx==null?"":rx.optString(Store.id(),"");
      String now=cur.equals(e)?"":e;                                   // same emoji again removes it
      Store.setReaction(chat,m.optString("id"),Store.id(),now);
      Net.sendOp(chat,"r",m.optString("id"),null,now); load(); } }

  void edit(final JSONObject m){
    final EditText e=new IncogEdit(this); e.setText(m.optString("text")); e.setSelection(e.getText().length());
    new AlertDialog.Builder(this).setTitle(R.string.edit).setView(e)
      .setPositiveButton("OK",(d,w)->{
        String t=e.getText().toString().trim(); if(t.isEmpty()||t.length()>Net.MAXTXT||t.equals(m.optString("text"))) return;
        if(Store.editMsg(chat,m.optString("id"),t,null)){ Net.sendOp(chat,"e",m.optString("id"),t,null); load(); } })
      .setNegativeButton(R.string.cancel,null).show(); }

  void delete(final JSONObject m,final boolean chOwner){
    final boolean everyone=m.optBoolean("out")||chOwner;          // only the author (or channel owner) can remove it for others
    final String id=m.optString("id");
    final List<String> o=new ArrayList<>(); o.add(getString(R.string.delete_me));
    if(everyone) o.add(getString(R.string.delete_all));
    new AlertDialog.Builder(this).setItems(o.toArray(new String[0]),(d,i)->{
      if(Store.deleteMsg(chat,id,null)){
        if(i==1) Net.sendOp(chat,"x",id,null,null);               // 0 = only on this phone, 1 = also for everyone
        load(); } })
      .setNegativeButton(R.string.cancel,null).show(); }

  void forward(final JSONObject m){
    final List<String> allIds=new ArrayList<>();
    for(String id:Store.allChats()) if(!Store.isSecret(id)&&Store.canPost(id)) allIds.add(id);

    final android.app.Dialog dlg=new android.app.Dialog(this,android.R.style.Theme_DeviceDefault_NoActionBar);
    LinearLayout root=new LinearLayout(this); root.setOrientation(LinearLayout.VERTICAL); root.setBackgroundColor(UI.BG);

    LinearLayout hdr=new LinearLayout(this); hdr.setOrientation(LinearLayout.HORIZONTAL); hdr.setGravity(Gravity.CENTER_VERTICAL);
    hdr.setBackgroundColor(UI.CARD); hdr.setPadding(UI.dp(this,8),UI.dp(this,10),UI.dp(this,12),UI.dp(this,10));
    TextView bBack=UI.tv(this,"←",22,0xFFF5F7FB,true); bBack.setPadding(UI.dp(this,10),UI.dp(this,6),UI.dp(this,14),UI.dp(this,6));
    bBack.setOnClickListener(v->dlg.dismiss());
    TextView ttl=UI.tv(this,getString(R.string.forward)+"…",19,0xFFF5F7FB,true);
    final EditText searchIn=new EditText(this); searchIn.setHint(R.string.search); searchIn.setTextColor(0xFFF5F7FB);
    searchIn.setHintTextColor(UI.GRAY); searchIn.setBackgroundColor(android.graphics.Color.TRANSPARENT); searchIn.setSingleLine(true);
    searchIn.setVisibility(View.GONE);
    TextView bSearch=UI.tv(this,"🔍",18,0xFFF5F7FB,false); bSearch.setPadding(UI.dp(this,10),UI.dp(this,6),UI.dp(this,8),UI.dp(this,6));
    bSearch.setOnClickListener(v->{
      boolean show=searchIn.getVisibility()!=View.VISIBLE;
      searchIn.setVisibility(show?View.VISIBLE:View.GONE);
      ttl.setVisibility(show?View.GONE:View.VISIBLE);
      if(show) searchIn.requestFocus(); else searchIn.setText("");
    });
    hdr.addView(bBack);
    hdr.addView(ttl,new LinearLayout.LayoutParams(0,-2,1));
    hdr.addView(searchIn,new LinearLayout.LayoutParams(0,-2,1));
    hdr.addView(bSearch);
    root.addView(hdr,new LinearLayout.LayoutParams(-1,-2));

    ScrollView sv=new ScrollView(this);
    final LinearLayout list=new LinearLayout(this); list.setOrientation(LinearLayout.VERTICAL);
    sv.addView(list);
    root.addView(sv,new LinearLayout.LayoutParams(-1,0,1));

    final java.text.SimpleDateFormat tf=new java.text.SimpleDateFormat("HH:mm",Locale.getDefault());
    final Runnable render=()->{
      list.removeAllViews();
      String q=searchIn.getText().toString().trim().toLowerCase(Locale.ROOT);
      for(final String to:allIds){
        String title=Store.display(me,to);
        if(!q.isEmpty()&&!title.toLowerCase(Locale.ROOT).contains(q)) continue;
        LinearLayout row=new LinearLayout(me); row.setOrientation(LinearLayout.HORIZONTAL); row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(UI.dp(me,14),UI.dp(me,10),UI.dp(me,14),UI.dp(me,10));
        View av=UI.chatAvatar(me,to,title,48);
        LinearLayout.LayoutParams avl=new LinearLayout.LayoutParams(UI.dp(me,48),UI.dp(me,48)); avl.rightMargin=UI.dp(me,12);
        row.addView(av,avl);

        LinearLayout mid=new LinearLayout(me); mid.setOrientation(LinearLayout.VERTICAL);
        LinearLayout top=new LinearLayout(me); top.setOrientation(LinearLayout.HORIZONTAL); top.setGravity(Gravity.CENTER_VERTICAL);
        TextView nm=UI.tv(me,title,16,0xFFF5F7FB,true); nm.setSingleLine(true); nm.setEllipsize(android.text.TextUtils.TruncateAt.END);
        top.addView(nm,new LinearLayout.LayoutParams(0,-2,1));

        org.json.JSONArray msgs=Store.msgs(to);
        JSONObject last=msgs.length()==0?null:msgs.optJSONObject(msgs.length()-1);
        String preview=""; String tsStr="";
        if(last!=null){
          long ts=last.optLong("ts",0);
          if(ts>0) tsStr=tf.format(new java.util.Date(ts));
          preview=last.optString("text","");
          if(preview.isEmpty()&&last.has("k")) preview="📎 "+last.optString("fn","Media");
        }
        TextView tm=UI.tv(me,tsStr,12,UI.GRAY,false);
        top.addView(tm);
        mid.addView(top);

        TextView sub=UI.tvPlain(me,preview,14,UI.GRAY,false); sub.setSingleLine(true); sub.setEllipsize(android.text.TextUtils.TruncateAt.END);
        sub.setPadding(0,UI.dp(me,2),0,0);
        mid.addView(sub);
        row.addView(mid,new LinearLayout.LayoutParams(0,-2,1));

        row.setOnClickListener(v->{
          dlg.dismiss();
          if(m.has("k")){
            final File f=Store.mediaFile(m.optString("id"));
            if(f.exists()) Net.sendMediaFile(to,m.optString("k"),f,m.optString("fn"),m.optInt("d"),m.optString("text"),-1,false,null,null,false);
          } else if(m.optString("text","").startsWith(POLL_MARK)){ Net.sendChat(to,m.optString("text"),null); if(to.equals(chat)) load(); }
          else { Net.sendChat(to,"↪ "+m.optString("text"),null); if(to.equals(chat)) load(); }
        });
        list.addView(row);

        View div=new View(me); div.setBackgroundColor(0x18FFFFFF);
        LinearLayout.LayoutParams dlp=new LinearLayout.LayoutParams(-1,1); dlp.leftMargin=UI.dp(me,74);
        list.addView(div,dlp);
      }
    };
    render.run();
    searchIn.addTextChangedListener(new android.text.TextWatcher(){
      @Override public void beforeTextChanged(CharSequence s,int a,int b,int c){}
      @Override public void onTextChanged(CharSequence s,int a,int b,int c){ render.run(); }
      @Override public void afterTextChanged(android.text.Editable s){}
    });

    dlg.setContentView(root);
    dlg.show(); }

  static Bitmap decodeScaled(String path,int maxDim){
    try{
      BitmapFactory.Options o=new BitmapFactory.Options(); o.inJustDecodeBounds=true;
      BitmapFactory.decodeFile(path,o);
      int ss=1; while(Math.max(o.outWidth,o.outHeight)/ss>maxDim) ss*=2;
      BitmapFactory.Options o2=new BitmapFactory.Options(); o2.inSampleSize=ss;
      return BitmapFactory.decodeFile(path,o2);
    }catch(Exception e){ return null; } }

  void showSecretKeyDialog(){
    JSONObject sc=Store.secretChat(chat); if(sc==null) return;
    final byte[] fp=Store.secFp(sc.optString("myDhPub",""),sc.optString("pdh",""));
    final int[] cols={0xFF0A0F0C,0xFF3DF0A6,0xFF2AABEE,0xFFFFFFFF};
    LinearLayout box=new LinearLayout(this); box.setOrientation(LinearLayout.VERTICAL); box.setGravity(Gravity.CENTER_HORIZONTAL);
    int pd=UI.dp(this,20); box.setPadding(pd,pd,pd,UI.dp(this,12));
    View grid=new View(this){
      final android.graphics.Paint p=new android.graphics.Paint();
      @Override protected void onMeasure(int w,int h){ int sz=UI.dp(me,192); setMeasuredDimension(sz,sz); }
      @Override protected void onDraw(android.graphics.Canvas c){
        float cell=getWidth()/8f;
        for(int r=0;r<8;r++) for(int k=0;k<8;k++){
          int bit=(r*8+k)*2; int idx=((fp[bit>>3]&0xFF)>>(bit&7))&3;
          p.setColor(cols[idx]); c.drawRect(k*cell,r*cell,(k+1)*cell,(r+1)*cell,p);
        }
      }
    };
    box.addView(grid);
    String hx=Crypto.hex(fp,32).toUpperCase(Locale.US);
    StringBuilder sb=new StringBuilder();
    for(int i=0;i<hx.length();i+=4){ if(i>0) sb.append((i%16==0)?'\n':' '); sb.append(hx,i,Math.min(hx.length(),i+4)); }
    TextView fv=UI.tv(this,sb.toString(),14,UI.ACC,true); fv.setTypeface(android.graphics.Typeface.MONOSPACE);
    fv.setGravity(Gravity.CENTER); fv.setPadding(0,UI.dp(this,14),0,UI.dp(this,10)); box.addView(fv);
    TextView inf=UI.tv(this,getString(R.string.sec_key_info,Store.display(this,secPeer)),13,UI.GRAY,false);
    inf.setGravity(Gravity.CENTER); box.addView(inf);
    new AlertDialog.Builder(this).setTitle("🔑  "+getString(R.string.sec_key)).setView(box).setPositiveButton("OK",null).show(); }

  @androidx.annotation.RequiresApi(34)
  private static final class Api34 {
    static Object reg(android.app.Activity a,final Runnable cb){
      android.app.Activity.ScreenCaptureCallback s=cb::run;
      a.registerScreenCaptureCallback(a.getMainExecutor(),s); return s; }
    static void unreg(android.app.Activity a,Object o){
      if(o instanceof android.app.Activity.ScreenCaptureCallback) a.unregisterScreenCaptureCallback((android.app.Activity.ScreenCaptureCallback)o); }
  }

  void load(){
    if(isG&&Store.group(chat)==null){ finish(); return; }
    if(isSec){
      if(Store.secretChat(chat)==null){ finish(); return; }
      if(inBar!=null) inBar.setVisibility(Store.canPost(chat)?View.VISIBLE:View.GONE);
      refreshSub();
    }
    List<String> ids=Store.markAllRd(chat);
    if(isG&&!ids.isEmpty()){                                   // I have just seen these posts: count my view, tell the others (unless read receipts are off)
      Store.addViews(chat,ids,Store.id());
      if(Store.b("rr",true)) Net.sendViews(chat,ids); }
    int oldN=rows.size();
    boolean atBottom=forceBottom||(loadedOnce&&lv!=null&&(rows.isEmpty()||lv.getLastVisiblePosition()>=rows.size()-1));
    list.clear(); JSONArray a=Store.msgs(chat);
    hasTimers=false;
    for(int i=0;i<a.length();i++){ JSONObject o=a.optJSONObject(i); if(o==null) continue;
      if(o.optString("text","").startsWith(VOTE_MARK)||o.optString("text","").startsWith(POLLEND_MARK)) continue;
      list.add(o); if(o.optLong("xat",0)>0) hasTimers=true; }
    rebuildRows();
    if(loadedOnce&&rows.size()>oldN) animFrom=Math.min(animFrom,oldN); else if(rows.size()<oldN) animFrom=Integer.MAX_VALUE;
    loadedOnce=true;
    updateBlockedBar();
    renderPinBar();
    ad.notifyDataSetChanged();
    if(firstLoad&&lv!=null&&!rows.isEmpty()){ firstLoad=false; lv.post(()->lv.setSelection(rows.size()-1)); }   // the dialog opens at the newest message
    else if(atBottom&&lv!=null&&!rows.isEmpty()){ lv.post(()->lv.setSelection(rows.size()-1)); }
    forceBottom=false;
    if(!saved&&!isG&&!off) for(String id:ids) Net.ackRead(chat,id); }

  @Override protected void onStart(){
    super.onStart();
    if(isSec&&android.os.Build.VERSION.SDK_INT>=34&&capCb==null){
      try{ capCb=Api34.reg(this,()->Net.sendSecretShot(chat)); }catch(Exception e){} } }
  @Override protected void onStop(){
    if(capCb!=null&&android.os.Build.VERSION.SDK_INT>=34){
      try{ Api34.unreg(this,capCb); }catch(Exception e){} capCb=null; }
    super.onStop(); }
  @Override protected void onResume(){
    super.onResume(); Net.openChat=chat; Net.listener=c->{ if(c.equals(chat)) runOnUiThread(this::load); }; load(); pres(); h.post(tick); h.post(exTick); }
  @Override protected void onPause(){
    super.onPause(); closeAttach(); Net.openChat=null; Net.listener=null; h.removeCallbacks(tick); h.removeCallbacks(exTick);
    if(onceDlg!=null) onceDlg.dismiss();                       // leaving the chat burns an opened view-once message
    if(mp!=null){ mp.release(); mp=null; playing=null; } }
}
