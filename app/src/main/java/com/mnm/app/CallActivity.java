package com.mnm.app;
import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioAttributes;
import android.media.AudioDeviceInfo;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.Ringtone;
import android.media.RingtoneManager;
import android.media.ToneGenerator;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.os.Vibrator;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.core.content.ContextCompat;
import org.json.JSONObject;
import org.webrtc.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Audio or video call (WebRTC). Signaling = signed, end-to-end encrypted messages. Video uses the same worldwide path as voice. */
public class CallActivity extends BaseAct {
  @Override protected boolean canRecreate(){ return false; }
  String peer, offer, localSdp, remoteSdp, callCode; boolean incoming, remoteSet, accepted, connectedOnce, ended, declined, muted, speaker, video, camOn=true, frontCam=true;
  TextView encBtn, encDialogCode; androidx.appcompat.app.AlertDialog encDlg;
  long connT; int restarts; boolean recovering;
  // ---- video quality (v2.2.9 HD fast ramp) ----
  static final int V_MIN=500000, V_MAX_720=3200000, V_MAX_1080=5500000;   // bit/s: crisp floor, 720p30 ceiling, 1080p30 ceiling
  static final int V_START=2200000;                                       // start sharp immediately without blurry ramp-up
  static final boolean ALLOW_1080=true;                                   // step up to 1080p only on a fat, clean link
  static volatile boolean PREF_H264=false;                                // phone has a hardware H.264 encoder -> prefer it (cool, fast, sharp)
  int capW=1280, vMax=V_MAX_720, qHi, qLo;
  PeerConnectionFactory f; PeerConnection pc; org.webrtc.AudioTrack track;
  VideoTrack rvt; EglBase egl; SurfaceViewRenderer remoteV, localV; VideoTrack vtrack; VideoCapturer capturer; SurfaceTextureHelper sth; VideoSource vsrc; RtpSender videoSender;
  boolean noCam;   // the other side is only SHARING HIS SCREEN: do not switch my camera on
  boolean sharing; VideoCapturer screenCapturer; VideoSource screenSource; VideoTrack screenTrack; SurfaceTextureHelper screenSth; android.media.projection.MediaProjectionManager mpm;
  androidx.activity.result.ActivityResultLauncher<Intent> screenLauncher=registerForActivityResult(new androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult(), r->{
    if(r.getResultCode()==RESULT_OK&&r.getData()!=null) startScreenShare(r.getData()); });
  TextView st, dbg; LinearLayout ctl; Runnable after; String connState="", iceState="";
  static long num(Object o){ return o instanceof Number?((Number)o).longValue():-1; }
  /** Diagnostics line under the timer: is sound arriving from the other side (bytes in) and is it audible (level)? */
  final Runnable statsTick=new Runnable(){ public void run(){
    if(ended||pc==null) return;
    try{ pc.getStats(rep->{
      long inB=-1,inP=-1,outB=-1,lost=-1; double lvl=-1, rtt=-1; String lid=null,rid=null; int lh=0,ls=0,lr=0,rc=0;
      java.util.Map<String,String> ctype=new java.util.HashMap<>();
      for(RTCStats x:rep.getStatsMap().values()){ java.util.Map<String,Object> m=x.getMembers(); String ty=x.getType();
        if(ty.equals("inbound-rtp")&&"audio".equals(m.get("kind"))){ inB=num(m.get("bytesReceived")); inP=num(m.get("packetsReceived")); lost=num(m.get("packetsLost")); Object l=m.get("audioLevel"); if(l instanceof Number) lvl=((Number)l).doubleValue(); }
        else if(ty.equals("outbound-rtp")&&"audio".equals(m.get("kind"))) outB=num(m.get("bytesSent"));
        else if(ty.equals("candidate-pair")&&Boolean.TRUE.equals(m.get("nominated"))&&"succeeded".equals(m.get("state"))){ lid=String.valueOf(m.get("localCandidateId")); rid=String.valueOf(m.get("remoteCandidateId")); Object rt=m.get("currentRoundTripTime"); if(rt instanceof Number) rtt=((Number)rt).doubleValue()*1000; }
        else if(ty.equals("local-candidate")||ty.equals("remote-candidate")){ String ct=String.valueOf(m.get("candidateType")); ctype.put(x.getId(),ct);
          if(ty.equals("remote-candidate")) rc++; else if(ct.equals("host")) lh++; else if(ct.equals("srflx")) ls++; else if(ct.equals("relay")) lr++; } }
      final String path=lid==null?"no path yet":ctype.get(lid)+" \u2194 "+ctype.get(rid);
      final String t="ice: "+iceState+" | pc: "+connState+"\n"+path+"\nmy cand: host "+lh+" srflx "+ls+" relay "+lr+" | their: "+rc+"\n\u2193 "+(inB<0?"-":inB/1024+" KB")+" ("+inP+" pkt)  lvl "+(lvl<0?"-":String.format(Locale.US,"%.2f",lvl))+"   \u2191 "+(outB<0?"-":outB/1024+" KB");
      double lp=(lost>=0&&inP>=0&&inP+lost>0)?100.0*lost/(inP+lost):0;
      final String qs; final int qc;
      if(inP<0||rtt<0&&inP==0){ qs=""; qc=UI.GRAY; }
      else if(rtt<250&&lp<3){ qs="●  "+getString(R.string.q_good); qc=0xFF2ECC71; }
      else if(rtt<500&&lp<9){ qs="●  "+getString(R.string.q_ok); qc=0xFFFFC107; }
      else { qs="●  "+getString(R.string.q_bad); qc=0xFFE53935; }
      runOnUiThread(() -> { if(dbg!=null&&!ended){ dbg.setText(showTech?t:qs); dbg.setTextColor(showTech?UI.GRAY:qc); } }); }); }catch(Exception e){}
    h.postDelayed(this,1500); } };
  boolean showTech;
  Ringtone ring; Vibrator vib; ToneGenerator tone; PowerManager.WakeLock prox; AudioManager am;
  final List<IceCandidate> buf=new ArrayList<>();
  final Handler h=new Handler(Looper.getMainLooper());
  final Runnable timer=new Runnable(){ public void run(){
    if(ended) return; long s=(SystemClock.elapsedRealtime()-connT)/1000;
    st.setText(Icons.rich(CallActivity.this,String.format(Locale.US,"\uD83D\uDD12 %d:%02d",s/60,s%60))); h.postDelayed(this,1000); } };
  final Runnable timeout=new Runnable(){ public void run(){ if(!connectedOnce&&!ended) end(true); } };
  final Runnable discCheck=new Runnable(){ public void run(){ if(!ended&&pc!=null&&pc.iceConnectionState()!=PeerConnection.IceConnectionState.CONNECTED
      &&pc.iceConnectionState()!=PeerConnection.IceConnectionState.COMPLETED) end(true); } };
  final Runnable recover=new Runnable(){ public void run(){ recovering=false; recoverNow(); } };

  static JSONObject J(Object... kv){ JSONObject o=new JSONObject(); try{ for(int i=0;i<kv.length;i+=2) o.put((String)kv[i],kv[i+1]); }catch(Exception e){} return o; }
  /** Calls are DTLS-SRTP only: refuse any SDP without a fingerprint or with plain SDES keys (they would travel through the signalling in the clear). */
  static boolean secureSdp(String sdp){ return sdp!=null&&sdp.contains("a=fingerprint:sha-256")&&!sdp.contains("a=crypto:"); }
  static final String SAS_ALPHA="0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz!@#$%&*+-=?^~";
  static String extractFp(String sdp){
    if(sdp==null) return "";
    for(String line:sdp.split("\\r?\\n")){
      String t=line.trim();
      if(t.toLowerCase(Locale.US).startsWith("a=fingerprint:sha-256 ")) return t.substring(22).trim().toUpperCase(Locale.US);
    }
    return ""; }
  /** Deterministic 75-character verification code (digits, letters, symbols) identical on Android and Desktop.
   *  Signal-style SAS: bound to the long-term identity keys AND the DTLS-SRTP media fingerprints. */
  static String deriveCallCode(String sdpA,String sdpB,String spA,String spB){
    String fpA=extractFp(sdpA), fpB=extractFp(sdpB);
    if(fpA.isEmpty()||fpB.isEmpty()) return null;
    String loFp=fpA.compareTo(fpB)<=0?fpA:fpB, hiFp=fpA.compareTo(fpB)<=0?fpB:fpA;
    String seed;
    if(spA!=null&&!spA.isEmpty()&&spB!=null&&!spB.isEmpty()){
      String loSp=spA.compareTo(spB)<=0?spA:spB, hiSp=spA.compareTo(spB)<=0?spB:spA;
      seed="nortix-call-sas-v2|"+loSp+"|"+hiSp+"|"+loFp+"|"+hiFp;
    } else seed="nortix-call-sas-v1|"+loFp+"|"+hiFp;
    try{
      java.security.MessageDigest md=java.security.MessageDigest.getInstance("SHA-256");
      byte[] pool=new byte[96];
      for(int c=0;c<3;c++){
        md.reset();
        byte[] d=md.digest((seed+"|"+c).getBytes(java.nio.charset.StandardCharsets.UTF_8));
        System.arraycopy(d,0,pool,c*32,32);
      }
      StringBuilder sb=new StringBuilder(75);
      int n=SAS_ALPHA.length();
      for(int i=0;i<75;i++) sb.append(SAS_ALPHA.charAt((pool[i]&0xFF)%n));
      return sb.toString();
    }catch(Exception e){ return null; } }
  static String formatCode75(String code){
    if(code==null) return "";
    StringBuilder sb=new StringBuilder();
    for(int i=0;i<code.length();i++){
      if(i>0){ if(i%15==0) sb.append('\n'); else if(i%5==0) sb.append(' '); }
      sb.append(code.charAt(i));
    }
    return sb.toString(); }
  String peerSp(){ try{ org.json.JSONObject o=Store.contacts().optJSONObject(peer); return o==null?"":o.optString("sp",""); }catch(Exception e){ return ""; } }
  void refreshEncCode(){
    final String c=deriveCallCode(localSdp,remoteSdp,Store.sp(),peerSp());
    callCode=c;
    runOnUiThread(() -> {
      if(ended) return;
      if(encDialogCode!=null){
        encDialogCode.setText(callCode!=null?formatCode75(callCode):getString(R.string.call_enc_wait));
      }
    }); }
  void showEncDialog(){
    if(ended) return;
    LinearLayout box=new LinearLayout(this); box.setOrientation(LinearLayout.VERTICAL); box.setGravity(Gravity.CENTER_HORIZONTAL);
    box.setBackgroundColor(0xFF14161A); int pd=UI.dp(this,20); box.setPadding(pd,pd,pd,pd);
    TextView ti=UI.tv(this,"🔒 "+getString(R.string.call_enc_title),19,UI.WHITE,true); ti.setGravity(Gravity.CENTER); box.addView(ti);
    TextView ds=UI.tv(this,getString(R.string.call_enc_desc),14,0xFFCCCCCC,false); ds.setGravity(Gravity.CENTER);
    ds.setPadding(0,UI.dp(this,8),0,UI.dp(this,14)); box.addView(ds);
    TextView cd=UI.tv(this,callCode!=null?formatCode75(callCode):getString(R.string.call_enc_wait),15,UI.ACC,true);
    cd.setTypeface(android.graphics.Typeface.MONOSPACE,android.graphics.Typeface.BOLD);
    cd.setGravity(Gravity.CENTER); cd.setTextIsSelectable(true); cd.setLineSpacing(UI.dp(this,4),1f);
    cd.setBackground(UI.rr(this,0xFF0A0C0F,14)); cd.setPadding(UI.dp(this,12),UI.dp(this,14),UI.dp(this,12),UI.dp(this,14));
    box.addView(cd,new LinearLayout.LayoutParams(-1,-2));
    encDialogCode=cd;
    TextView cnt=UI.tv(this,getString(R.string.call_enc_chars),12,UI.GRAY,false); cnt.setGravity(Gravity.CENTER); cnt.setPadding(0,UI.dp(this,8),0,0); box.addView(cnt);
    androidx.appcompat.app.AlertDialog.Builder bd=new androidx.appcompat.app.AlertDialog.Builder(this).setView(box)
      .setPositiveButton("OK",null)
      .setNeutralButton(R.string.copy,(d,w)->{
        if(callCode!=null){
          SecureClip.copy(this,"Call Code",callCode);
          android.widget.Toast.makeText(this,"✓",android.widget.Toast.LENGTH_SHORT).show();
        }
      });
    encDlg=bd.create();
    encDlg.setOnDismissListener(d->{ encDialogCode=null; encDlg=null; });
    encDlg.show(); }
  static IceCandidate ice(JSONObject j){ return new IceCandidate(j.optString("mid"),j.optInt("idx"),j.optString("sdp")); }
  /** Candidates the other side sends are used only if they are local-network host addresses (nothing else can be a same-network path). */
  static boolean lanIce(JSONObject j){ return Net.lanCandidate(j.optString("sdp")); }

  @Override protected boolean isSecure(){ try{ return Store.blockShots(); }catch(Throwable t){ return true; } }
  TextView cbtn(String t,int bg,int fg){
    int n=video?5:(incoming&&!accepted?2:4);
    int screen=getResources().getDisplayMetrics().widthPixels;
    int gap=UI.dp(this,8);
    int want=UI.dp(this,Math.round(62f*Look.btnPct()/100f));
    int fit=(screen-UI.dp(this,24)-gap*n)/Math.max(1,n);
    int px=Math.max(UI.dp(this,42),Math.min(want,fit));
    TextView v=UI.tv(this,t,px/getResources().getDisplayMetrics().density*0.36f,fg,true); v.setGravity(Gravity.CENTER);
    GradientDrawable g=new GradientDrawable(); g.setShape(GradientDrawable.OVAL); g.setColor(bg); v.setBackground(g);
    LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(px,px); lp.setMargins(gap/2,0,gap/2,0); v.setLayoutParams(lp); return v; }
  /** Round call button with a smooth vector icon. */
  View cbtn(int icon,int bg,int fg){
    int n=video?5:(incoming&&!accepted?2:4);
    int screen=getResources().getDisplayMetrics().widthPixels; int gap=UI.dp(this,8);
    int want=UI.dp(this,Math.round(62f*Look.btnPct()/100f)); int fit=(screen-UI.dp(this,24)-gap*n)/Math.max(1,n);
    int px=Math.max(UI.dp(this,42),Math.min(want,fit));
    View v=Icons.button(this,icon,Math.round(px/getResources().getDisplayMetrics().density),true,bg,fg); v.setElevation(UI.dp(this,4));
    LinearLayout.LayoutParams lp=(LinearLayout.LayoutParams)v.getLayoutParams(); lp.setMargins(gap/2,0,gap/2,0); return v; }
  int btnFill(){ return Look.btnColor(); }

  @Override protected void onCreate(Bundle b){
    super.onCreate(b); Store.init(this);
    peer=getIntent().getStringExtra("peer"); incoming=getIntent().getBooleanExtra("in",false); video=getIntent().getBooleanExtra("video",false);
    CallActivity other=CallManager.cur;
    if(peer==null||(other!=null&&other!=this&&!other.ended)){ ended=true; finish(); return; }
    getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON|WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED|WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON);
    am=(AudioManager)getSystemService(AUDIO_SERVICE); setVolumeControlStream(AudioManager.STREAM_VOICE_CALL);
    mpm=(android.media.projection.MediaProjectionManager)getSystemService(MEDIA_PROJECTION_SERVICE);
    if(incoming){
      long ts=0;
      synchronized(CallManager.class){
        for(JSONObject j:CallManager.pending){ if(j.optString("t").equals("c_offer")){ offer=j.optString("sdp"); ts=j.optLong("ts"); if(j.optInt("vid")==1) video=true; if(j.optInt("scr")==1){ noCam=true; camOn=false; } } else if(lanIce(j)) buf.add(ice(j)); }
        CallManager.pending.clear(); }
      if(offer==null||System.currentTimeMillis()-ts>60000){ ended=true; NetService.callCancel(this); finish(); return; } }
    if(video) speaker=true;
    buildCallUi();
    CallManager.cur=this;
    if(incoming){ st.setText(video?R.string.incoming_video:R.string.incoming); startRing(); h.postDelayed(timeout,45000); }
    else { st.setText(video?R.string.video_calling:R.string.calling); h.postDelayed(timeout,45000); needMedia(this::startCall); }
    buildControls();
  }

  void buildCallUi(){ buildCallUi0(); addMinimize(); }

  /** Top-left button: the call shrinks into a small floating island above all apps. */
  void addMinimize(){
    if(ended) return;
    int sz=UI.dp(this,44), sb=0; try{ int r=getResources().getIdentifier("status_bar_height","dimen","android"); if(r>0) sb=getResources().getDimensionPixelSize(r); }catch(Exception e){}
    final android.graphics.Paint p=new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG); p.setStyle(android.graphics.Paint.Style.STROKE); p.setStrokeCap(android.graphics.Paint.Cap.ROUND); p.setStrokeJoin(android.graphics.Paint.Join.ROUND); p.setStrokeWidth(UI.dp(this,2)); p.setColor(0xFFFFFFFF);
    View b=new View(this){ @Override protected void onDraw(android.graphics.Canvas cv){ float s=getWidth(); android.graphics.Path a=new android.graphics.Path();
      a.moveTo(.20f*s,.45f*s); a.lineTo(.45f*s,.45f*s); a.lineTo(.45f*s,.20f*s); a.moveTo(.45f*s,.45f*s); a.lineTo(.15f*s,.15f*s);
      a.moveTo(.80f*s,.55f*s); a.lineTo(.55f*s,.55f*s); a.lineTo(.55f*s,.80f*s); a.moveTo(.55f*s,.55f*s); a.lineTo(.85f*s,.85f*s); cv.drawPath(a,p); } };
    b.setBackground(UI.rr(this,0x66000000,22)); b.setOnClickListener(v->minimize());
    FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(sz,sz,Gravity.TOP|Gravity.START); lp.setMargins(UI.dp(this,12),sb+UI.dp(this,8),0,0); addContentView(b,lp);
    // Top-center clickable pill: "Verify call encryption" -> opens 75-character code modal
    TextView eb=UI.tv(this,"🔒 "+getString(R.string.call_verify_enc),13,UI.WHITE,true);
    eb.setGravity(Gravity.CENTER); eb.setSingleLine(true); eb.setEllipsize(android.text.TextUtils.TruncateAt.END);
    eb.setBackground(UI.rr(this,0x77000000,18)); eb.setPadding(UI.dp(this,14),UI.dp(this,8),UI.dp(this,14),UI.dp(this,8));
    eb.setOnClickListener(v->showEncDialog());
    FrameLayout.LayoutParams elp=new FrameLayout.LayoutParams(-2,-2,Gravity.TOP|Gravity.CENTER_HORIZONTAL);
    elp.setMargins(UI.dp(this,64),sb+UI.dp(this,12),UI.dp(this,64),0);
    encBtn=eb; addContentView(eb,elp); }

  void minimize(){
    if(ended||(incoming&&!accepted)) return;
    if(!CallBubble.canShow(this)){ android.widget.Toast.makeText(this,R.string.call_island_perm,android.widget.Toast.LENGTH_LONG).show(); CallBubble.askPermission(this); return; }
    // Return to the app (chat / main list) and keep the call running; the single draggable floating island stays above all apps.
    if(CallManager.backChat!=null&&!CallManager.backChat.isEmpty()){
      startActivity(new Intent(this,ChatActivity.class).putExtra("id",CallManager.backChat).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT|Intent.FLAG_ACTIVITY_SINGLE_TOP));
    } else {
      startActivity(new Intent(this,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT|Intent.FLAG_ACTIVITY_SINGLE_TOP));
    } }
  @Override protected void onStart(){ super.onStart(); CallBubble.hide(); }
  @Override protected void onStop(){ super.onStop(); if(!ended&&!isFinishing()&&CallManager.cur==this&&!(incoming&&!accepted)&&CallBubble.canShow(this)) CallBubble.show(this); }

  void buildCallUi0(){
    String title=Store.display(this,peer);
    if(!video){
      LinearLayout root=new LinearLayout(this); root.setOrientation(LinearLayout.VERTICAL); root.setBackgroundColor(UI.BG);
      LinearLayout mid=new LinearLayout(this); mid.setOrientation(LinearLayout.VERTICAL); mid.setGravity(Gravity.CENTER);
      LinearLayout.LayoutParams al=new LinearLayout.LayoutParams(UI.dp(this,140),UI.dp(this,140)); al.bottomMargin=UI.dp(this,24);
      mid.addView(UI.chatAvatar(this,peer,title,140),al);
      TextView nm=UI.tv(this,title,30,UI.WHITE,true); nm.setGravity(Gravity.CENTER); mid.addView(nm);
      st=UI.tv(this,"",18,UI.GRAY,false); st.setGravity(Gravity.CENTER); st.setPadding(0,UI.dp(this,8),0,0); mid.addView(st);
      dbg=UI.tv(this,"",12,UI.GRAY,false); dbg.setGravity(Gravity.CENTER); dbg.setPadding(0,UI.dp(this,10),0,0); mid.addView(dbg); dbg.setOnClickListener(v->showTech=!showTech);
      root.addView(mid,new LinearLayout.LayoutParams(-1,0,1));
      ctl=new LinearLayout(this); ctl.setGravity(Gravity.CENTER); ctl.setPadding(UI.dp(this,8),UI.dp(this,16),UI.dp(this,8),UI.dp(this,36)); root.addView(ctl);
      setContentView(root); return; }
    FrameLayout root=new FrameLayout(this); root.setBackgroundColor(0xFF000000);
    try{ if(remoteV!=null){ remoteV.release(); remoteV=null; } if(localV!=null){ localV.release(); localV=null; } }catch(Exception e){}
    if(egl==null) egl=EglBase.create();     // ONE EGL context for encoder, decoder and both renderers (a second one = black video)
    remoteV=new SurfaceViewRenderer(this); remoteV.init(egl.getEglBaseContext(),null); remoteV.setEnableHardwareScaler(true); remoteV.setMirror(false);
    remoteV.setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FILL,RendererCommon.ScalingType.SCALE_ASPECT_FIT);   // fill the screen when orientations match, never stretch
    localV=new SurfaceViewRenderer(this); localV.init(egl.getEglBaseContext(),null); localV.setMirror(true); localV.setZOrderMediaOverlay(true); localV.setEnableHardwareScaler(true);
    localV.setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FILL);
    root.addView(remoteV,new FrameLayout.LayoutParams(-1,-1));
    FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(UI.dp(this,112),UI.dp(this,160),Gravity.TOP|Gravity.END);
    lp.topMargin=UI.dp(this,36); lp.rightMargin=UI.dp(this,12); root.addView(localV,lp);
    final float[] dr=new float[2];                                       // my preview can be dragged anywhere (like Viber)
    localV.setOnTouchListener((v,e)->{
      View par=(View)v.getParent(); if(par==null) return false;
      switch(e.getActionMasked()){
        case MotionEvent.ACTION_DOWN: dr[0]=e.getRawX()-v.getTranslationX(); dr[1]=e.getRawY()-v.getTranslationY(); return true;
        case MotionEvent.ACTION_MOVE: {
          float tx=e.getRawX()-dr[0], ty=e.getRawY()-dr[1];
          tx=Math.max(-v.getLeft(),Math.min(par.getWidth()-v.getRight(),tx)); ty=Math.max(-v.getTop(),Math.min(par.getHeight()-v.getBottom(),ty));
          v.setTranslationX(tx); v.setTranslationY(ty); return true; } }
      return false; });
    LinearLayout mid=new LinearLayout(this); mid.setOrientation(LinearLayout.VERTICAL); mid.setGravity(Gravity.CENTER_HORIZONTAL);
    mid.setPadding(UI.dp(this,16),UI.dp(this,76),UI.dp(this,16),0);
    TextView nm=UI.tv(this,title,22,UI.WHITE,true); nm.setGravity(Gravity.CENTER); mid.addView(nm);
    st=UI.tv(this,"",16,UI.WHITE,false); st.setGravity(Gravity.CENTER); mid.addView(st);
    dbg=UI.tv(this,"",11,0xFFCCCCCC,false); dbg.setGravity(Gravity.CENTER); mid.addView(dbg); dbg.setOnClickListener(v->showTech=!showTech);
    root.addView(mid,new FrameLayout.LayoutParams(-1,-2,Gravity.TOP));
    ctl=new LinearLayout(this); ctl.setGravity(Gravity.CENTER); ctl.setPadding(UI.dp(this,8),UI.dp(this,12),UI.dp(this,8),UI.dp(this,28));
    root.addView(ctl,new FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM));
    setContentView(root);
    try{ if(rvt!=null) rvt.addSink(remoteV); if(vtrack!=null) vtrack.addSink(localV); }catch(Exception e){} }

  void buildControls(){
    ctl.removeAllViews();
    if(incoming&&!accepted){
      View dc=cbtn(Icons.HANGUP,0xFFE53935,UI.WHITE), ac=cbtn(video?Icons.VIDEO:Icons.PHONE,0xFF2ECC71,0xFF111111);
      dc.setOnClickListener(v->{ declined=true; end(true); });
      ac.setOnClickListener(v->accept());
      ctl.addView(dc); ctl.addView(ac); return; }
    View mu=cbtn(muted?Icons.MICOFF:Icons.MIC,muted?UI.WHITE:btnFill(),muted?0xFF111111:UI.WHITE);
    View sp=cbtn(speaker?Icons.SPEAKER:Icons.SPKOFF,speaker?UI.WHITE:btnFill(),speaker?0xFF111111:UI.WHITE);
    View hg=cbtn(Icons.HANGUP,0xFFE53935,UI.WHITE);
    mu.setOnClickListener(v->{ muted=!muted; if(track!=null) track.setEnabled(!muted); buildControls(); });
    sp.setOnClickListener(v->{ speaker=!speaker; route(speaker); updProx(); buildControls(); });
    hg.setOnClickListener(v->end(true));
    ctl.addView(mu);
    if(!video){
      View vid=cbtn(Icons.VIDEO,btnFill(),UI.WHITE);
      vid.setOnClickListener(v->upgradeVideo()); ctl.addView(vid); }
    if(video){
      View cam=cbtn(camOn?Icons.VIDEO:Icons.CAMOFF,camOn?btnFill():UI.WHITE,camOn?UI.WHITE:0xFF111111);
      View flip=cbtn(Icons.FLIP,btnFill(),UI.WHITE);
      cam.setOnClickListener(v->{ if(vtrack==null){ if(sharing) return; camOn=true; buildControls(); enableCam(); return; } camOn=!camOn; if(vtrack!=null) vtrack.setEnabled(camOn); if(localV!=null) localV.setVisibility(camOn?View.VISIBLE:View.INVISIBLE); buildControls(); });
      flip.setOnClickListener(v->{ if(capturer instanceof CameraVideoCapturer) ((CameraVideoCapturer)capturer).switchCamera(null); frontCam=!frontCam; if(localV!=null) localV.setMirror(frontCam); });
      ctl.addView(cam); ctl.addView(flip); }
    View scr=cbtn("🖥", sharing?btnFill():UI.WHITE, sharing?UI.WHITE:0xFF111111);
    scr.setOnClickListener(v->toggleScreen());
    ctl.addView(scr);
    ctl.addView(sp); ctl.addView(hg); }

  /** Turns my camera on in a call that has no camera track yet (e.g. he shares his screen) and renegotiates. */
  void enableCam(){
    if(ended||pc==null||vtrack!=null) return;
    needMedia(() -> {
      noCam=false; camOn=true; addCamera(); route(true); buildControls();
      pc.createOffer(new SdpA(){ @Override public void onCreateSuccess(SessionDescription d){
        d=tuned(d); localSdp=d.description; refreshEncCode(); pc.setLocalDescription(new SdpA(),d); Net.post(peer,J("t",remoteSet?"c_re":"c_offer","sdp",d.description,"vid",1)); } },new MediaConstraints());
    }); }

  /** Voice call screen: switch this dial into a video call without hanging up. */
  void upgradeVideo(){
    if(video||ended) return;
    video=true; speaker=true;
    needMedia(() -> {
      buildCallUi(); buildControls(); st.setText(connectedOnce?"":getString(R.string.video_calling));
      if(pc==null){ startCall(); return; }
      addCamera(); route(true);
      MediaConstraints mc=new MediaConstraints();
      pc.createOffer(new SdpA(){ @Override public void onCreateSuccess(SessionDescription d){
        d=tuned(d); localSdp=d.description; refreshEncCode(); pc.setLocalDescription(new SdpA(),d); Net.post(peer,J("t",remoteSet?"c_re":"c_offer","sdp",d.description,"vid",1)); } },mc);
    }); }

  // ---- ringing ----
  void startRing(){
    try{
      if(am.getRingerMode()==AudioManager.RINGER_MODE_NORMAL){
        ring=RingtoneManager.getRingtone(this,RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE));
        if(ring!=null){ if(Build.VERSION.SDK_INT>=28) ring.setLooping(true); ring.play(); } }
      if(am.getRingerMode()!=AudioManager.RINGER_MODE_SILENT){ vib=(Vibrator)getSystemService(VIBRATOR_SERVICE); if(vib!=null) vib.vibrate(new long[]{0,700,900},0); }
    }catch(Exception e){} }
  void stopRing(){
    try{ if(ring!=null){ ring.stop(); ring=null; } }catch(Exception e){}
    try{ if(vib!=null){ vib.cancel(); vib=null; } }catch(Exception e){} }
  void startTone(){ try{ tone=new ToneGenerator(AudioManager.STREAM_VOICE_CALL,70); tone.startTone(ToneGenerator.TONE_SUP_RINGTONE); }catch(Exception e){ tone=null; } }
  void stopTone(){ try{ if(tone!=null){ tone.stopTone(); tone.release(); tone=null; } }catch(Exception e){} }

  void accept(){
    accepted=true; stopRing(); NetService.callCancel(this); buildControls(); st.setText("…");
    h.removeCallbacks(timeout); h.postDelayed(timeout,30000); needMedia(this::answer); }

  void needMedia(Runnable r){
    java.util.ArrayList<String> need=new java.util.ArrayList<>();
    if(checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED) need.add(Manifest.permission.RECORD_AUDIO);
    if(video&&checkSelfPermission(Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED) need.add(Manifest.permission.CAMERA);
    if(need.isEmpty()) r.run(); else { after=r; requestPermissions(need.toArray(new String[0]),7); } }
  @Override public void onRequestPermissionsResult(int rc,String[] p,int[] res){
    super.onRequestPermissionsResult(rc,p,res);
    boolean ok=res.length>0; for(int x:res) if(x!=PackageManager.PERMISSION_GRANTED) ok=false;
    if(ok&&after!=null) after.run(); else { declined=true; end(true); } }

  // ---- audio routing (earpiece / speaker / headset) ----
  AudioManager.OnAudioFocusChangeListener afl=c->{}; Object focusReq;
  void audioOn(){
    try{
      am.setMode(AudioManager.MODE_IN_COMMUNICATION);
      if(Build.VERSION.SDK_INT>=26){
        AudioFocusRequest r=new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
          .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
          .setOnAudioFocusChangeListener(afl).build();
        focusReq=r; am.requestAudioFocus(r);
      } else am.requestAudioFocus(afl,AudioManager.STREAM_VOICE_CALL,AudioManager.AUDIOFOCUS_GAIN_TRANSIENT);
      am.setMicrophoneMute(false);
      int max=am.getStreamMaxVolume(AudioManager.STREAM_VOICE_CALL), cur=am.getStreamVolume(AudioManager.STREAM_VOICE_CALL);
      if(cur<=max/3) am.setStreamVolume(AudioManager.STREAM_VOICE_CALL,Math.max(1,(max*2)/3),0);   // a nearly muted call volume = "I hear nothing"
    }catch(Exception e){}
    route(speaker); }
  void route(boolean spk){
    try{
      if(Build.VERSION.SDK_INT>=31){
        AudioDeviceInfo pick=null, ear=null, head=null;
        for(AudioDeviceInfo d:am.getAvailableCommunicationDevices()){ int t=d.getType();
          if(t==AudioDeviceInfo.TYPE_BUILTIN_SPEAKER&&spk) pick=d;
          if(t==AudioDeviceInfo.TYPE_BUILTIN_EARPIECE) ear=d;
          if(t==AudioDeviceInfo.TYPE_BLUETOOTH_SCO||t==AudioDeviceInfo.TYPE_BLE_HEADSET||t==AudioDeviceInfo.TYPE_WIRED_HEADSET||t==AudioDeviceInfo.TYPE_WIRED_HEADPHONES||t==AudioDeviceInfo.TYPE_USB_HEADSET) head=d; }
        if(!spk) pick=head!=null?head:ear;
        if(pick!=null&&am.setCommunicationDevice(pick)) return;
      }
      am.setSpeakerphoneOn(spk);
    }catch(Exception e){ try{ am.setSpeakerphoneOn(spk); }catch(Exception x){} } }
  org.webrtc.audio.JavaAudioDeviceModule adm;
  void audioErr(final String m){ runOnUiThread(() -> android.widget.Toast.makeText(this,"audio: "+m,android.widget.Toast.LENGTH_LONG).show()); }
  void audioOff(){
    try{
      if(Build.VERSION.SDK_INT>=31) am.clearCommunicationDevice();
      if(Build.VERSION.SDK_INT>=26&&focusReq instanceof AudioFocusRequest) am.abandonAudioFocusRequest((AudioFocusRequest)focusReq); else am.abandonAudioFocus(afl);
      am.setMode(AudioManager.MODE_NORMAL); am.setSpeakerphoneOn(false);
    }catch(Exception e){} }

  // ---- WebRTC ----
  void init(){
    audioOn();
    ContextCompat.startForegroundService(this,new Intent(this,CallService.class).putExtra("peer",peer).putExtra("video",video));
    PeerConnectionFactory.initialize(PeerConnectionFactory.InitializationOptions.builder(getApplicationContext()).createInitializationOptions());
    // explicit audio device module: the default one can leave remote sound unplayed. Software echo/noise cancelling (hardware ones are silent on some phones).
    adm=org.webrtc.audio.JavaAudioDeviceModule.builder(getApplicationContext())
      .setUseHardwareAcousticEchoCanceler(false).setUseHardwareNoiseSuppressor(false)
      .setAudioRecordErrorCallback(new org.webrtc.audio.JavaAudioDeviceModule.AudioRecordErrorCallback(){
        public void onWebRtcAudioRecordInitError(String m){ audioErr("mic init: "+m); }
        public void onWebRtcAudioRecordStartError(org.webrtc.audio.JavaAudioDeviceModule.AudioRecordStartErrorCode c,String m){ audioErr("mic start: "+m); }
        public void onWebRtcAudioRecordError(String m){ audioErr("mic: "+m); } })
      .setAudioTrackErrorCallback(new org.webrtc.audio.JavaAudioDeviceModule.AudioTrackErrorCallback(){
        public void onWebRtcAudioTrackInitError(String m){ audioErr("spk init: "+m); }
        public void onWebRtcAudioTrackStartError(org.webrtc.audio.JavaAudioDeviceModule.AudioTrackStartErrorCode c,String m){ audioErr("spk start: "+m); }
        public void onWebRtcAudioTrackError(String m){ audioErr("spk: "+m); } })
      .createAudioDeviceModule();
    adm.setSpeakerMute(false); adm.setMicrophoneMute(false);
    PeerConnectionFactory.Builder bld=PeerConnectionFactory.builder().setAudioDeviceModule(adm);
    if(video){
      if(egl==null) egl=EglBase.create();
      bld.setVideoEncoderFactory(new DefaultVideoEncoderFactory(egl.getEglBaseContext(),true,true));
      bld.setVideoDecoderFactory(new DefaultVideoDecoderFactory(egl.getEglBaseContext())); }
    else {
      if(egl==null) egl=EglBase.create();
      bld.setVideoEncoderFactory(new DefaultVideoEncoderFactory(egl.getEglBaseContext(),true,true));
      bld.setVideoDecoderFactory(new DefaultVideoDecoderFactory(egl.getEglBaseContext())); }
    f=bld.createPeerConnectionFactory();
    try{ for(VideoCodecInfo ci:new HardwareVideoEncoderFactory(egl.getEglBaseContext(),true,true).getSupportedCodecs()) if("H264".equalsIgnoreCase(ci.name)) PREF_H264=true; }catch(Throwable t){}
    boolean useWorld=Net.worldCalls()&&Conn.authed&&Net.online();
    final boolean relay=useWorld&&Net.relayActive();   // relay only when TURN is actually configured
    List<PeerConnection.IceServer> ice=useWorld?Net.iceServers():new ArrayList<PeerConnection.IceServer>();   // EMPTY when offline on LAN or worldwide calls are off
    PeerConnection.RTCConfiguration cfg=new PeerConnection.RTCConfiguration(ice);
    cfg.sdpSemantics=PeerConnection.SdpSemantics.UNIFIED_PLAN;
    if(relay) cfg.iceTransportsType=PeerConnection.IceTransportsType.RELAY;   // hide my IP from the other side
    cfg.continualGatheringPolicy=PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY;   // survives Wi-Fi <-> Wi-Fi switches inside the network
    cfg.tcpCandidatePolicy=PeerConnection.TcpCandidatePolicy.ENABLED;
    cfg.bundlePolicy=PeerConnection.BundlePolicy.MAXBUNDLE; cfg.rtcpMuxPolicy=PeerConnection.RtcpMuxPolicy.REQUIRE;
    cfg.keyType=PeerConnection.KeyType.ECDSA;               // DTLS-SRTP: media keys are negotiated per call and authenticated by the signed SDP fingerprint
    cfg.iceCandidatePoolSize=4;                              // pre-gather ICE candidates for instant call setup
    cfg.enableDscp=true;                                     // mark voice/video packets as high priority for routers that honour it
    cfg.audioJitterBufferFastAccelerate=true;                // catch up quickly after a burst of late packets (less delay on a bad link)
    pc=f.createPeerConnection(cfg,new PeerConnection.Observer(){
      public void onSignalingChange(PeerConnection.SignalingState s){}
      public void onIceConnectionChange(final PeerConnection.IceConnectionState s){
        iceState=s.name();
        runOnUiThread(() -> {
          if(s==PeerConnection.IceConnectionState.CONNECTED||s==PeerConnection.IceConnectionState.COMPLETED){ h.removeCallbacks(discCheck); restarts=0; onConnected(); }
          else if(s==PeerConnection.IceConnectionState.DISCONNECTED){ h.removeCallbacks(discCheck); h.postDelayed(discCheck,35000); scheduleRecover(3000); }
          else if(s==PeerConnection.IceConnectionState.FAILED){
            if(connectedOnce&&restarts<6){ h.removeCallbacks(discCheck); h.postDelayed(discCheck,35000); scheduleRecover(500); }
            else end(true); } }); }
      public void onIceConnectionReceivingChange(boolean b){}
      public void onConnectionChange(PeerConnection.PeerConnectionState s){ connState=s.name(); }
      public void onIceGatheringChange(PeerConnection.IceGatheringState s){}
      public void onIceCandidate(IceCandidate c){ if(!Net.outgoingCandidate(c.sdp,useWorld,relay)) return; Net.post(peer,J("t","c_ice","mid",c.sdpMid,"idx",c.sdpMLineIndex,"sdp",c.sdp)); }
      public void onIceCandidatesRemoved(IceCandidate[] c){}
      public void onAddStream(MediaStream m){
        try{
          for(org.webrtc.AudioTrack at:m.audioTracks) at.setEnabled(true);
          if(!m.videoTracks.isEmpty()){
            VideoTrack vt=m.videoTracks.get(0); rvt=vt;
            runOnUiThread(() -> { try{ if(remoteV!=null) vt.addSink(remoteV); }catch(Exception e){} });
          }
        }catch(Exception e){}
      }
      public void onRemoveStream(MediaStream m){}
      public void onDataChannel(DataChannel d){}
      public void onRenegotiationNeeded(){}
      public void onAddTrack(RtpReceiver receiver, MediaStream[] mediaStreams){
        try{
          MediaStreamTrack mt=receiver.track();
          if(mt instanceof org.webrtc.AudioTrack) mt.setEnabled(true);
          else if(mt instanceof VideoTrack){
            VideoTrack vt=(VideoTrack)mt; rvt=vt;
            runOnUiThread(() -> { try{ if(remoteV!=null) vt.addSink(remoteV); }catch(Exception e){} });
          }
        }catch(Exception e){}
      }
      public void onTrack(RtpTransceiver t){ try{ MediaStreamTrack mt=t.getReceiver().track(); if(mt instanceof org.webrtc.AudioTrack) mt.setEnabled(true); else if(mt instanceof VideoTrack){ VideoTrack vt=(VideoTrack)mt; rvt=vt; runOnUiThread(() -> { try{ if(remoteV!=null) vt.addSink(remoteV); }catch(Exception e){} }); } }catch(Exception e){} }
    });
    h.removeCallbacks(statsTick); h.post(statsTick);   // call diagnostics from the first second
    MediaConstraints ac=new MediaConstraints();
    for(String k:new String[]{"googEchoCancellation","googEchoCancellation2","googAutoGainControl","googNoiseSuppression","googHighpassFilter","googTypingNoiseDetection"}) ac.optional.add(new MediaConstraints.KeyValuePair(k,"true"));
    AudioSource src=f.createAudioSource(ac);
    track=f.createAudioTrack("a0",src);
    pc.addTrack(track,java.util.Collections.singletonList("s0"));
    if(video&&!noCam) addCamera();
    if(speaker) route(true);
  }

  void addCamera(){
    try{ ContextCompat.startForegroundService(this,new Intent(this,CallService.class).putExtra("peer",peer).putExtra("video",true)); }catch(Exception e){}   // camera type for the foreground service (voice -> video upgrade)
    try{
      if(pc==null||f==null||egl==null) return;
      if(capturer!=null){ try{ capturer.stopCapture(); capturer.dispose(); }catch(Exception e){} capturer=null; }
      if(vtrack!=null){ try{ if(localV!=null) vtrack.removeSink(localV); vtrack.dispose(); }catch(Exception e){} vtrack=null; }
      Camera2Enumerator en=new Camera2Enumerator(this); String front=null, back=null;
      for(String n:en.getDeviceNames()){ if(en.isFrontFacing(n)) front=n; else back=n; }
      String use=front!=null?front:back; if(use==null) return;
      capturer=en.createCapturer(use,null); if(capturer==null) return;
      if(sth==null) sth=SurfaceTextureHelper.create("cap",egl.getEglBaseContext());
      if(vsrc==null) vsrc=f.createVideoSource(capturer.isScreencast());
      capturer.initialize(sth,this,vsrc.getCapturerObserver());
      capturer.startCapture(1280,720,30); capW=1280; vMax=V_MAX_720; qHi=0; qLo=0;
      vtrack=f.createVideoTrack("v0",vsrc); vtrack.setEnabled(camOn);
      if(videoSender==null) videoSender=pc.addTrack(vtrack,java.util.Collections.singletonList("s0"));
      else if(!videoSender.setTrack(vtrack,false)) videoSender=pc.addTrack(vtrack,java.util.Collections.singletonList("s0"));
      tuneSenders();
      if(localV!=null){ localV.setMirror(frontCam); localV.setVisibility(camOn?View.VISIBLE:View.INVISIBLE); vtrack.addSink(localV); }
    }catch(Exception e){} }

  void toggleScreen(){
    if(ended) return;
    if(sharing){ stopScreen(); return; }
    if(mpm==null) mpm=(android.media.projection.MediaProjectionManager)getSystemService(MEDIA_PROJECTION_SERVICE);
    try{ screenLauncher.launch(mpm.createScreenCaptureIntent()); }catch(Exception e){}
  }
  void cleanupScreen(){
    sharing=false;
    try{ if(videoSender!=null&&vtrack==null) videoSender.setTrack(null,false); }catch(Exception e){}
    try{ if(screenCapturer!=null){ screenCapturer.stopCapture(); screenCapturer.dispose(); screenCapturer=null; } }catch(Exception e){}
    try{ if(screenTrack!=null){ if(localV!=null) screenTrack.removeSink(localV); screenTrack.dispose(); screenTrack=null; }
      if(screenSource!=null){ screenSource.dispose(); screenSource=null; }
      if(screenSth!=null){ screenSth.dispose(); screenSth=null; } }catch(Exception e){}
  }
  void stopScreen(){
    cleanupScreen();
    if(video&&!ended){
      if(videoSender!=null&&vtrack!=null&&capturer!=null){
        try{
          videoSender.setTrack(vtrack,false);
          vtrack.setEnabled(camOn);
          capturer.startCapture(1280,720,30); capW=1280; vMax=V_MAX_720; qHi=0; qLo=0;
          if(localV!=null){ localV.setMirror(frontCam); localV.setVisibility(camOn?View.VISIBLE:View.INVISIBLE); vtrack.addSink(localV); }
          tuneSenders();
        }catch(Exception e){ if(camOn) addCamera(); }
      } else if(camOn) addCamera();
    } else if(localV!=null) localV.setVisibility(camOn?View.VISIBLE:View.INVISIBLE);
    buildControls();
  }
  void startScreenShare(Intent data){
    if(ended) return;
    CallService.screenCb=ok -> { if(ok) beginScreenShare(data); else stopScreen(); };
    try{ ContextCompat.startForegroundService(this,new Intent(this,CallService.class).putExtra("peer",peer).putExtra("video",video).putExtra("screen",true)); }
    catch(Exception e){ CallService.screenCb=null; stopScreen(); }
  }
  void beginScreenShare(Intent data){
    if(ended||pc==null||f==null||egl==null){ stopScreen(); return; }
    final boolean wasVideo=video;
    try{
      cleanupScreen();
      if(capturer!=null){ try{ capturer.stopCapture(); }catch(Exception e){} }
      if(vtrack!=null){ try{ vtrack.setEnabled(false); if(localV!=null) vtrack.removeSink(localV); }catch(Exception e){} }
      screenCapturer=new ScreenCapturerAndroid(data, new android.media.projection.MediaProjection.Callback(){
        @Override public void onStop(){ runOnUiThread(() -> { if(sharing) stopScreen(); }); } });
      android.util.DisplayMetrics dm=new android.util.DisplayMetrics();
      try{ getWindowManager().getDefaultDisplay().getRealMetrics(dm); }catch(Exception e){ dm=getResources().getDisplayMetrics(); }
      int dw=Math.max(1,dm.widthPixels), dh=Math.max(1,dm.heightPixels);
      float sc=1280f/Math.max(dw,dh); if(sc>1f) sc=1f;
      int sw=Math.max(2,((int)(dw*sc))&~1), sh=Math.max(2,((int)(dh*sc))&~1);
      screenSth=SurfaceTextureHelper.create("scr", egl.getEglBaseContext());
      screenSource=f.createVideoSource(true);
      screenCapturer.initialize(screenSth, this, screenSource.getCapturerObserver());
      screenCapturer.startCapture(sw,sh,30);
      screenTrack=f.createVideoTrack("scr0", screenSource);
      boolean negotiated=false;
      if(videoSender==null||!videoSender.setTrack(screenTrack,false)){
        videoSender=pc.addTrack(screenTrack, java.util.Collections.singletonList("s0"));
        negotiated=true; }
      if(!wasVideo){ video=true; speaker=true; camOn=false; buildCallUi(); }
      if(localV!=null){ localV.setMirror(false); localV.setVisibility(View.VISIBLE); screenTrack.addSink(localV); }
      sharing=true;
      tuneSenders();
      if(negotiated){
        MediaConstraints mc=new MediaConstraints();
        pc.createOffer(new SdpA(){ @Override public void onCreateSuccess(SessionDescription d){
          d=tuned(d); localSdp=d.description; refreshEncCode(); pc.setLocalDescription(new SdpA(),d);
          Net.post(peer,J("t",remoteSet?"c_re":"c_offer","sdp",d.description,"vid",1,"scr",1)); } },mc);
      }
      buildControls();
    }catch(Exception e){ stopScreen(); }
  }

  void startCall(){
    init(); startTone();
    pc.createOffer(new SdpA(){ @Override public void onCreateSuccess(SessionDescription d){
      d=tuned(d); localSdp=d.description; refreshEncCode(); pc.setLocalDescription(new SdpA(),d); Net.post(peer,J("t","c_offer","sdp",d.description,"vid",video?1:0)); } },new MediaConstraints()); }

  void answer(){
    if(offer==null||!secureSdp(offer)){ end(true); return; }
    init(); remoteSdp=offer;
    pc.setRemoteDescription(new SdpA(){ @Override public void onSetSuccess(){
      remoteSet=true; runOnUiThread(() -> drain());
      pc.createAnswer(new SdpA(){ @Override public void onCreateSuccess(SessionDescription d){
        d=tuned(d); localSdp=d.description; refreshEncCode(); pc.setLocalDescription(new SdpA(),d); Net.post(peer,J("t","c_answer","sdp",d.description)); } },new MediaConstraints());
    } },new SessionDescription(SessionDescription.Type.OFFER,offer)); }

  /** Opus tuned for crystal-clear fullband HD voice: in-band FEC, 20 ms framing (low jitter/overhead), VBR up to 96 kbit/s. */
  static String tune(String sdp){
    try{
      String opus=null;
      for(String l:sdp.split("\r\n")) if(l.startsWith("a=rtpmap:")&&l.toLowerCase(Locale.ROOT).contains("opus/48000")){ opus=l.substring(9,l.indexOf(' ')); break; }
      if(opus==null) return sdp;
      final String fp="a=fmtp:"+opus+" ", par=fp+"minptime=10;ptime=20;useinbandfec=1;usedtx=0;stereo=0;sprop-stereo=0;maxaveragebitrate=96000;maxplaybackrate=48000;cbr=0";
      boolean has=sdp.contains(fp); StringBuilder o=new StringBuilder();
      for(String l:sdp.split("\r\n")){
        if(l.startsWith(fp)){ o.append(par).append("\r\n"); continue; }
        o.append(l).append("\r\n");
        if(!has&&l.startsWith("a=rtpmap:"+opus+" ")) o.append(par).append("\r\n"); }
      return o.toString();
    }catch(Exception e){ return sdp; } }
  /** Video codec order: hardware H.264 (High profile first) before VP8/VP9 when this phone can encode it in hardware. Same quality at lower bitrate, no overheating. */
  static String preferVideo(String sdp){
    if(!PREF_H264) return sdp;
    try{
      String[] ls=sdp.split("\r\n"); java.util.Map<String,String> nm=new java.util.HashMap<>(), fm=new java.util.HashMap<>(); boolean inV=false;
      for(String l:ls){ if(l.startsWith("m=")) inV=l.startsWith("m=video"); if(!inV) continue;
        if(l.startsWith("a=rtpmap:")){ int sp=l.indexOf(' '); if(sp>9) nm.put(l.substring(9,sp),l.substring(sp+1).split("/")[0].toUpperCase(Locale.ROOT)); }
        else if(l.startsWith("a=fmtp:")){ int sp=l.indexOf(' '); if(sp>7) fm.put(l.substring(7,sp),l.substring(sp+1).toLowerCase(Locale.ROOT)); } }
      StringBuilder o=new StringBuilder();
      for(String l:ls){
        if(l.startsWith("m=video ")){
          String[] t=l.split(" ");
          if(t.length>4){
            ArrayList<String> hi=new ArrayList<>(), mid=new ArrayList<>(), rest=new ArrayList<>();
            for(int i=3;i<t.length;i++){ String pt=t[i], fp=fm.get(pt)==null?"":fm.get(pt);
              if("H264".equals(nm.get(pt))&&fp.contains("packetization-mode=1")){ if(fp.contains("profile-level-id=64")) hi.add(pt); else mid.add(pt); } else rest.add(pt); }
            if(!hi.isEmpty()||!mid.isEmpty()){
              hi.addAll(mid); hi.addAll(rest);
              o.append(t[0]).append(' ').append(t[1]).append(' ').append(t[2]); for(String pt:hi) o.append(' ').append(pt); o.append("\r\n"); continue; } } }
        o.append(l).append("\r\n"); }
      return o.toString();
    }catch(Exception e){ return sdp; } }
  static SessionDescription tuned(SessionDescription d){ try{ return new SessionDescription(d.type,preferVideo(tune(d.description))); }catch(Exception e){ return d; } }
  /** Sender caps: HD fullband voice 96 kbit/s; video 0.5 .. 3.2 Mbit/s (5.5 at 1080p), 30 fps, maintain crisp resolution. */
  void tuneSenders(){
    try{
      for(RtpSender sn:pc.getSenders()){
        RtpParameters rp=sn.getParameters(); if(rp.encodings==null||rp.encodings.isEmpty()) continue;
        boolean aud=sn.track()!=null&&"audio".equals(sn.track().kind());
        if(!aud&&(sn.track()==null||!"video".equals(sn.track().kind()))) continue;
        for(RtpParameters.Encoding en:rp.encodings){
          en.maxBitrateBps=aud?96000:vMax;
          if(!aud){ en.minBitrateBps=V_MIN; en.maxFramerate=30; en.scaleResolutionDownBy=1.0; } }
        if(!aud){ try{ Class<?> c=Class.forName("org.webrtc.RtpParameters$DegradationPreference"); Object v=Enum.valueOf((Class)c,"MAINTAIN_RESOLUTION"); rp.getClass().getField("degradationPreference").set(rp,v); }catch(Throwable t){} }
        sn.setParameters(rp); }
      if(video) pc.setBitrate(V_MIN,V_START,vMax);                        // starting estimate: begin sharp instead of at 300 kbit/s
    }catch(Exception e){} }

  /** Every 2 s: if the link is fat and clean -> 1080p; if it is thin or the phone is hot -> back to 720p. */
  final Runnable qosTick=new Runnable(){ public void run(){
    if(ended||pc==null) return;
    try{ if(video&&vtrack!=null&&capturer!=null&&camOn) pc.getStats(rep->{
      double avail=-1; String why="none"; boolean haveV=false;
      for(RTCStats x:rep.getStatsMap().values()){ java.util.Map<String,Object> m=x.getMembers(); String ty=x.getType();
        if(ty.equals("outbound-rtp")&&"video".equals(m.get("kind"))){ haveV=true; Object r=m.get("qualityLimitationReason"); if(r!=null) why=String.valueOf(r); }
        else if(ty.equals("candidate-pair")&&Boolean.TRUE.equals(m.get("nominated"))){ Object a=m.get("availableOutgoingBitrate"); if(a instanceof Number) avail=((Number)a).doubleValue(); } }
      if(!haveV||avail<0) return;
      boolean good=avail>3600000&&why.equals("none"), bad=avail<2200000||why.equals("bandwidth")||why.equals("cpu");
      qHi=good?qHi+1:0; qLo=bad?qLo+1:0;
      if(ALLOW_1080&&capW<1920&&qHi>=2) setCap(1920,1080,V_MAX_1080);
      else if(capW>1280&&qLo>=2) setCap(1280,720,V_MAX_720);
    }); }catch(Exception e){}
    h.postDelayed(this,2000); } };
  void setCap(int w,int hh,int bps){
    try{ if(capturer==null) return; capturer.changeCaptureFormat(w,hh,30); capW=w; vMax=bps; qHi=0; qLo=0; tuneSenders(); }catch(Exception e){} }

  void drain(){ if(pc==null) return; for(IceCandidate c:buf) pc.addIceCandidate(c); buf.clear(); }

  void onConnected(){
    if(connectedOnce||ended) return;
    connectedOnce=true; connT=SystemClock.elapsedRealtime(); tuneSenders(); h.postDelayed(qosTick,2500); stopTone(); h.removeCallbacks(timeout); h.post(timer); updProx(); buildControls(); }

  void updProx(){
    try{
      if(connectedOnce&&!speaker&&!ended){
        if(prox==null){ PowerManager pm=(PowerManager)getSystemService(POWER_SERVICE);
          if(pm.isWakeLockLevelSupported(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK)) prox=pm.newWakeLock(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK,"lockq:call"); }
        if(prox!=null&&!prox.isHeld()) prox.acquire(4*60*60*1000L);
      } else if(prox!=null&&prox.isHeld()) prox.release();
    }catch(Exception e){} }

  void signal(JSONObject j){
    if(ended) return;
    String t=j.optString("t");
    if((t.equals("c_answer")||t.equals("c_re")||t.equals("c_reans"))&&!secureSdp(j.optString("sdp"))){ end(true); return; }
    if(t.equals("c_offer")&&incoming&&!accepted){
      if(!secureSdp(j.optString("sdp"))) return;
      offer=j.optString("sdp");
      if(j.optInt("scr")==1){ noCam=true; camOn=false; }
      if(j.optInt("vid")==1&&!video){ video=true; speaker=true; buildCallUi(); buildControls(); st.setText(R.string.incoming_video); }
      return; }
    if(t.equals("c_answer")&&!remoteSet&&pc!=null){
      stopTone(); st.setText("…");
      remoteSdp=j.optString("sdp"); refreshEncCode();
      pc.setRemoteDescription(new SdpA(){ @Override public void onSetSuccess(){ remoteSet=true; runOnUiThread(() -> drain()); } },
        new SessionDescription(SessionDescription.Type.ANSWER,remoteSdp));
    } else if(t.equals("c_ice")){
      if(!lanIce(j)) return; IceCandidate c=ice(j); if(remoteSet&&pc!=null) pc.addIceCandidate(c); else buf.add(c);
    } else if(t.equals("c_re")&&pc!=null){                              // ICE restart (network changed) OR the other side switched on his camera: answer it
      final String sdp=j.optString("sdp");
      if(j.optInt("scr")==1&&!video){                                  // he only shares his screen: show it, but keep MY camera off
        video=true; speaker=true; noCam=true; camOn=false;
        buildCallUi(); buildControls(); reAnswer(sdp,false);
      } else if(j.optInt("vid")==1&&!video){                           // voice call -> video call started by the other side (like Viber)
        video=true; speaker=true;
        needMedia(() -> { buildCallUi(); buildControls(); reAnswer(sdp,true); });
      } else reAnswer(sdp,false);
    } else if(t.equals("c_reans")&&pc!=null){
      remoteSdp=j.optString("sdp"); refreshEncCode();
      pc.setRemoteDescription(new SdpA(){ @Override public void onSetSuccess(){ h.postDelayed(() -> tuneSenders(),800); } },new SessionDescription(SessionDescription.Type.ANSWER,remoteSdp));
    } else if(t.equals("c_rq")&&pc!=null&&!incoming){ restartIce();       // callee asks the caller to restart ICE
    } else if(t.equals("c_bye")){ end(false); } }

  /** Applies the other side's re-offer and answers it. cam=true: first attach my camera to the new video line. */
  void reAnswer(final String sdp,final boolean cam){
    if(pc==null||ended) return;
    remoteSdp=sdp;
    pc.setRemoteDescription(new SdpA(){ @Override public void onSetSuccess(){
      runOnUiThread(() -> {
        if(pc==null||ended) return;
        if(cam){ addCamera(); route(true); }
        pc.createAnswer(new SdpA(){ @Override public void onCreateSuccess(SessionDescription d){
          d=tuned(d); localSdp=d.description; refreshEncCode(); pc.setLocalDescription(new SdpA(),d); Net.post(peer,J("t","c_reans","sdp",d.description)); h.postDelayed(() -> tuneSenders(),800); } },new MediaConstraints()); }); } },
      new SessionDescription(SessionDescription.Type.OFFER,sdp)); }

  /** Both people pressed "call" at the same moment. The one with the lower ID stays the caller; this phone (higher ID) drops its own offer and answers his, no ringing. */
  void yieldTo(JSONObject j){
    if(ended||incoming||remoteSet||connectedOnce) return;
    String sdp=j.optString("sdp"); if(!secureSdp(sdp)) return;
    boolean vid=j.optInt("vid")==1, was=video;
    stopTone(); h.removeCallbacks(timeout);
    teardownPc();
    incoming=true; accepted=true; offer=sdp; remoteSet=false; video=vid; speaker=vid;
    if(was!=video||(video&&remoteV==null)) buildCallUi();
    buildControls(); st.setText("…");
    h.postDelayed(timeout,30000);
    needMedia(this::answer); }
  /** Closes the current PeerConnection + camera but keeps the screen (used when a glare is resolved). */
  void teardownPc(){
    h.removeCallbacks(statsTick); h.removeCallbacks(qosTick);
    cleanupScreen();
    try{ if(pc!=null){ pc.close(); pc.dispose(); pc=null; } }catch(Exception e){}
    try{ if(capturer!=null){ capturer.stopCapture(); capturer.dispose(); capturer=null; } }catch(Exception e){}
    try{ if(vtrack!=null){ if(localV!=null) vtrack.removeSink(localV); vtrack.dispose(); vtrack=null; } if(vsrc!=null){ vsrc.dispose(); vsrc=null; } if(sth!=null){ sth.dispose(); sth=null; } }catch(Exception e){}
    try{ if(f!=null){ f.dispose(); f=null; } if(adm!=null){ adm.release(); adm=null; } }catch(Exception e){}
    videoSender=null; rvt=null; track=null; remoteSet=false; iceState=""; connState=""; }

  // ---- network changes (Wi-Fi <-> mobile data, mobile <-> mobile, Wi-Fi <-> Wi-Fi) ----
  /** Called by NetService when the default network changes. */
  void netChanged(){ runOnUiThread(() -> { if(connectedOnce&&!ended){ netJustChanged=true; scheduleRecover(1500); } }); }
  void scheduleRecover(long ms){ if(recovering||ended) return; recovering=true; h.postDelayed(recover,ms); }
  /** The caller owns the offer, so it restarts ICE; the callee asks it to. Candidates found on the new network are sent as usual (continual gathering). */
  void recoverNow(){
    if(ended||pc==null||!connectedOnce) return;
    PeerConnection.IceConnectionState s=pc.iceConnectionState();
    if(s==PeerConnection.IceConnectionState.CONNECTED||s==PeerConnection.IceConnectionState.COMPLETED){
      if(!netJustChanged) return; }
    netJustChanged=false;
    if(incoming) Net.post(peer,J("t","c_rq")); else restartIce(); }
  boolean netJustChanged;
  void restartIce(){
    if(ended||pc==null||incoming||!remoteSet||restarts>=6) return;
    restarts++;
    MediaConstraints mc=new MediaConstraints(); mc.mandatory.add(new MediaConstraints.KeyValuePair("IceRestart","true"));
    pc.createOffer(new SdpA(){ @Override public void onCreateSuccess(SessionDescription d){
      d=tuned(d); localSdp=d.description; refreshEncCode(); pc.setLocalDescription(new SdpA(),d); Net.post(peer,J("t","c_re","sdp",d.description)); } },mc); }

  /** Ends the call once: stops sound, tells the other side (if asked), writes the call log, closes the screen. */
  void end(boolean notify){
    if(ended) return; ended=true; CallBubble.hide();
    try{ if(encDlg!=null){ encDlg.dismiss(); encDlg=null; encDialogCode=null; } }catch(Exception e){}
    stopRing(); stopTone(); h.removeCallbacksAndMessages(null); NetService.callCancel(this);
    if(notify) Net.post(peer,J("t","c_bye"));
    if(!(incoming&&!accepted&&declined)){
      String code=connectedOnce? ((video?"vcall:":"call:")+((SystemClock.elapsedRealtime()-connT)/1000)) : (incoming&&!accepted? "missed":"noans");
      Store.addSys(peer,code); Net.ping(peer); }
    finish(); }

  @Override public void onBackPressed(){ if(connectedOnce&&!ended) moveTaskToBack(true); else end(true); }

  @Override protected void onDestroy(){
    super.onDestroy();
    boolean mine=CallManager.cur==this;
    if(!ended) end(true);
    if(!mine) return;
    CallManager.cur=null; CallBubble.hide();
    try{ if(prox!=null&&prox.isHeld()) prox.release(); }catch(Exception e){}
    try{ if(capturer!=null){ capturer.stopCapture(); capturer.dispose(); } }catch(Exception e){}
    cleanupScreen();
    try{ if(vtrack!=null) vtrack.dispose(); if(vsrc!=null) vsrc.dispose(); if(sth!=null) sth.dispose(); }catch(Exception e){}
    try{ if(remoteV!=null) remoteV.release(); if(localV!=null) localV.release(); }catch(Exception e){}
    try{ if(egl!=null) egl.release(); }catch(Exception e){}
    try{ if(pc!=null){ pc.close(); pc.dispose(); } if(f!=null) f.dispose(); if(adm!=null){ adm.release(); adm=null; } }catch(Exception e){}
    try{ stopService(new Intent(this,CallService.class)); }catch(Exception e){}
    if(am!=null) audioOff();
  }
}
