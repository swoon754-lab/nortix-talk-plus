package com.mnm.app;
import android.content.Intent;
import android.graphics.Bitmap;
import android.media.*;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import java.io.File;
import java.nio.ByteBuffer;

/**
 * Video editor: a timeline of frames with two handles (cut the beginning / the end, shorten the video), a play button that plays only
 * the chosen part, and a small speaker button (sound on / off, like the other tools). Cutting does not re-encode the video.
 * Result extra "out" is the edited file (or the original if nothing was changed).
 */
public class VideoEditActivity extends BaseAct {
  String inPath, outPath; VideoView vv; TrimBar bar; TextView label; ImageView snd; MediaPlayer mp;
  int dur; boolean muted, hasAudio; final android.os.Handler hh=new android.os.Handler(android.os.Looper.getMainLooper());
  boolean playing;

  @Override protected boolean canRecreate(){ return false; }

  @Override protected void onCreate(Bundle b){
    super.onCreate(b);
    inPath=getIntent().getStringExtra("in"); outPath=getIntent().getStringExtra("out");
    if(inPath==null||outPath==null||!new File(inPath).exists()){ finish(); return; }
    dur=Math.max(durationMs(inPath),1000); hasAudio=hasAudio(inPath);

    LinearLayout root=new LinearLayout(this); root.setOrientation(LinearLayout.VERTICAL); root.setBackgroundColor(UI.BG);
    LinearLayout top=new LinearLayout(this); top.setGravity(Gravity.CENTER_VERTICAL); top.setPadding(UI.dp(this,12),UI.dp(this,8),UI.dp(this,12),UI.dp(this,8));
    TextView x=UI.tv(this,"✕",26,UI.WHITE,true); x.setPadding(UI.dp(this,10),UI.dp(this,6),UI.dp(this,20),UI.dp(this,6));
    x.setOnClickListener(v->{ setResult(RESULT_CANCELED); finish(); }); top.addView(x);
    top.addView(UI.tv(this,getString(R.string.edit)+" · "+getString(R.string.video),18,UI.WHITE,true),new LinearLayout.LayoutParams(0,-2,1));
    snd=new ImageView(this); snd.setScaleType(ImageView.ScaleType.CENTER); snd.setPadding(UI.dp(this,8),UI.dp(this,8),UI.dp(this,8),UI.dp(this,8));
    snd.setOnClickListener(v->{ muted=!muted; paintSound(); applyVolume(); });
    LinearLayout.LayoutParams sl=new LinearLayout.LayoutParams(UI.dp(this,46),UI.dp(this,46)); sl.rightMargin=UI.dp(this,8);
    snd.setVisibility(hasAudio?View.VISIBLE:View.GONE); paintSound(); top.addView(snd,sl);
    TextView ok=UI.circle(this,"✔",true,46); ok.setOnClickListener(v->done()); top.addView(ok);
    root.addView(top);

    vv=new VideoView(this); vv.setVideoPath(inPath);
    vv.setOnPreparedListener(m->{ mp=m; applyVolume(); vv.seekTo(bar==null?0:bar.from); });
    vv.setOnCompletionListener(m->{ playing=false; });
    root.addView(vv,new LinearLayout.LayoutParams(-1,0,1));

    LinearLayout box=new LinearLayout(this); box.setOrientation(LinearLayout.VERTICAL); box.setBackgroundColor(0xFF181818);
    box.setPadding(UI.dp(this,10),UI.dp(this,10),UI.dp(this,10),UI.dp(this,14));
    label=UI.tv(this,"",14,UI.GRAY,false); label.setGravity(Gravity.CENTER); box.addView(label);
    bar=new TrimBar(this); bar.setDuration(dur);
    bar.listener=(a,z,fromChanged,fin)->{ paint(); pause();
      try{ vv.seekTo(fromChanged?a:Math.max(a,z-300)); }catch(Exception e){} };
    LinearLayout.LayoutParams bl=new LinearLayout.LayoutParams(-1,UI.dp(this,64)); bl.topMargin=UI.dp(this,8); box.addView(bar,bl);
    Button play=UI.btn(this,"▶",false); play.setOnClickListener(v->{ if(playing) pause(); else preview(); });
    LinearLayout.LayoutParams pl=new LinearLayout.LayoutParams(-1,UI.dp(this,48)); pl.topMargin=UI.dp(this,10); box.addView(play,pl);
    root.addView(box); setContentView(root); paint();
    loadFrames(); }

  void paintSound(){
    snd.setImageResource(muted?R.drawable.ic_st_volume_off:R.drawable.ic_st_volume);
    snd.setColorFilter(muted?UI.GRAY:UI.ACC);
    snd.setBackground(UI.ring(this,muted?0xFF444444:UI.ACC,23,1)); }
  void applyVolume(){ try{ if(mp!=null) mp.setVolume(muted?0f:1f,muted?0f:1f); }catch(Exception e){} }

  void paint(){
    int a=bar.from, z=bar.to;
    label.setText(fmt(a)+"  —  "+fmt(z)+"   ·   "+fmt(z-a)+(muted?"   ·   🔇":"")); }
  static String fmt(int ms){ int s=Math.max(0,ms)/1000; return String.format("%d:%02d",s/60,s%60); }

  void preview(){
    playing=true; vv.seekTo(bar.from); applyVolume(); vv.start();
    hh.postDelayed(new Runnable(){ public void run(){
      if(!playing||vv==null) return;
      int pos=vv.getCurrentPosition(); bar.setPlayhead(pos);
      if(pos>=bar.to){ pause(); vv.seekTo(bar.from); return; }
      hh.postDelayed(this,80); } },80); }
  void pause(){ playing=false; bar.setPlayhead(-1); try{ if(vv.isPlaying()) vv.pause(); }catch(Exception e){} }

  /** A row of frames for the timeline, taken in the background. */
  void loadFrames(){
    final int n=10, d=dur; final String path=inPath;
    new Thread(() -> {
      MediaMetadataRetriever r=new MediaMetadataRetriever(); Bitmap[] fr=new Bitmap[n];
      try{
        r.setDataSource(path);
        for(int i=0;i<n;i++){
          Bitmap f=r.getFrameAtTime((long)d*1000L*i/n,MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
          if(f!=null){ float s=160f/Math.max(f.getWidth(),f.getHeight()); if(s<1f) f=Bitmap.createScaledBitmap(f,Math.max(1,Math.round(f.getWidth()*s)),Math.max(1,Math.round(f.getHeight()*s)),true); }
          fr[i]=f; if(bar!=null) bar.setFrames(fr.clone()); }
      }catch(Exception e){}
      finally { try{ r.release(); }catch(Exception e){} } }).start(); }

  void done(){
    final int a=bar.from, z=bar.to; final boolean mute=muted;
    if(!mute&&a<=300&&z>=dur-300){ setResult(RESULT_OK,new Intent().putExtra("out",inPath)); finish(); return; }
    pause();
    new Thread(() -> {
      boolean ok=trim(inPath,outPath,a*1000L,z*1000L,mute);
      runOnUiThread(() -> {
        if(!ok){ Toast.makeText(this,R.string.too_big,Toast.LENGTH_SHORT).show(); setResult(RESULT_CANCELED); }
        else setResult(RESULT_OK,new Intent().putExtra("out",outPath));
        finish(); });
    }).start(); }

  @Override protected void onPause(){ super.onPause(); try{ pause(); }catch(Exception e){} }
  @Override protected void onDestroy(){ playing=false; hh.removeCallbacksAndMessages(null); super.onDestroy(); }

  static int durationMs(String path){
    MediaMetadataRetriever r=new MediaMetadataRetriever();
    try{ r.setDataSource(path); String d=r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION); return d==null?0:Integer.parseInt(d); }
    catch(Exception e){ return 0; }
    finally { try{ r.release(); }catch(Exception e){} } }

  static boolean hasAudio(String path){
    MediaExtractor ex=new MediaExtractor();
    try{ ex.setDataSource(path);
      for(int i=0;i<ex.getTrackCount();i++){ String m=ex.getTrackFormat(i).getString(MediaFormat.KEY_MIME); if(m!=null&&m.startsWith("audio/")) return true; }
      return false;
    }catch(Exception e){ return false; }
    finally { try{ ex.release(); }catch(Exception e){} } }

  static boolean trim(String in,String out,long startUs,long endUs){ return trim(in,out,startUs,endUs,false); }

  /** Cuts [startUs, endUs] without re-encoding (mute = leave the sound out). Returns false if the file cannot be muxed. */
  static boolean trim(String in,String out,long startUs,long endUs,boolean mute){
    MediaExtractor ex=new MediaExtractor(); MediaMuxer mux=null;
    try{
      ex.setDataSource(in); int n=ex.getTrackCount(); int[] map=new int[n];
      mux=new MediaMuxer(out,MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
      int rot=0; MediaMetadataRetriever mr=new MediaMetadataRetriever();
      try{ mr.setDataSource(in); String rs=mr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION); if(rs!=null) rot=Integer.parseInt(rs); }catch(Exception e){} finally { try{ mr.release(); }catch(Exception e){} }
      if(rot==90||rot==180||rot==270) mux.setOrientationHint(rot);                     // keep portrait videos upright
      int used=0, video=0;
      for(int i=0;i<n;i++){
        MediaFormat f=ex.getTrackFormat(i); String mime=f.getString(MediaFormat.KEY_MIME);
        boolean v=mime!=null&&mime.startsWith("video/"), a=mime!=null&&mime.startsWith("audio/");
        if(v||(a&&!mute)){ ex.selectTrack(i); map[i]=mux.addTrack(f); used++; if(v) video++; }
        else map[i]=-1; }
      if(used==0||video==0) return false;
      mux.start(); ByteBuffer buf=ByteBuffer.allocate(2*1024*1024); MediaCodec.BufferInfo info=new MediaCodec.BufferInfo();
      ex.seekTo(startUs,MediaExtractor.SEEK_TO_PREVIOUS_SYNC);
      long base=ex.getSampleTime(); if(base<0) base=0;       // start at the key frame before the chosen point: the picture never starts grey
      while(true){
        int t=ex.getSampleTrackIndex(); if(t<0) break;
        if(map[t]<0){ ex.advance(); continue; }
        long pts=ex.getSampleTime(); if(pts<0||pts>endUs) break;
        info.size=ex.readSampleData(buf,0); if(info.size<0) break;
        if(pts>=base){ info.offset=0; info.presentationTimeUs=pts-base; info.flags=ex.getSampleFlags(); mux.writeSampleData(map[t],buf,info); }
        ex.advance(); }
      mux.stop(); return new File(out).length()>0;
    }catch(Exception e){ new File(out).delete(); return false; }
    finally { try{ ex.release(); }catch(Exception e){} try{ if(mux!=null) mux.release(); }catch(Exception e){} } }
}
