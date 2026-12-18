package com.mnm.app;
import android.content.Intent;
import android.media.*;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.*;
import java.io.File;
import java.nio.ByteBuffer;

/** Trim a video before sending. Result extra "out" is the trimmed file (or the original if unchanged). */
public class VideoEditActivity extends BaseAct {
  String inPath, outPath; VideoView vv; SeekBar from, to; TextView label; int dur;

  @Override protected boolean canRecreate(){ return false; }

  @Override protected void onCreate(Bundle b){
    super.onCreate(b);
    inPath=getIntent().getStringExtra("in"); outPath=getIntent().getStringExtra("out");
    if(inPath==null||outPath==null||!new File(inPath).exists()){ finish(); return; }
    dur=Math.max(durationMs(inPath),1000);

    LinearLayout root=new LinearLayout(this); root.setOrientation(LinearLayout.VERTICAL); root.setBackgroundColor(UI.BG);
    LinearLayout top=new LinearLayout(this); top.setGravity(Gravity.CENTER_VERTICAL); top.setPadding(UI.dp(this,12),UI.dp(this,8),UI.dp(this,12),UI.dp(this,8));
    TextView x=UI.tv(this,"✕",26,UI.WHITE,true); x.setPadding(UI.dp(this,10),UI.dp(this,6),UI.dp(this,20),UI.dp(this,6));
    x.setOnClickListener(v->{ setResult(RESULT_CANCELED); finish(); }); top.addView(x);
    top.addView(UI.tv(this,getString(R.string.edit)+" · "+getString(R.string.video),18,UI.WHITE,true),new LinearLayout.LayoutParams(0,-2,1));
    TextView ok=UI.circle(this,"✔",true,52); ok.setOnClickListener(v->done()); top.addView(ok);
    root.addView(top);

    vv=new VideoView(this); vv.setVideoPath(inPath); vv.setOnPreparedListener(mp->vv.seekTo(from.getProgress()));
    root.addView(vv,new LinearLayout.LayoutParams(-1,0,1));

    LinearLayout box=new LinearLayout(this); box.setOrientation(LinearLayout.VERTICAL); box.setPadding(UI.dp(this,16),UI.dp(this,8),UI.dp(this,16),UI.dp(this,16));
    label=UI.tv(this,"",14,UI.GRAY,false); box.addView(label);
    box.addView(UI.tv(this,getString(R.string.vid_from),13,UI.WHITE,false));
    from=bar(); box.addView(from);
    box.addView(UI.tv(this,getString(R.string.vid_to),13,UI.WHITE,false));
    to=bar(); to.setProgress(dur); box.addView(to);
    Button play=UI.btn(this,"▶",false); play.setOnClickListener(v->preview()); box.addView(play);
    root.addView(box); setContentView(root); paint(); }

  SeekBar bar(){
    SeekBar s=new SeekBar(this); s.setMax(dur);
    s.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
      public void onProgressChanged(SeekBar sb,int p,boolean fromUser){ if(fromUser){ clamp(); paint(); try{ vv.seekTo(from.getProgress()); }catch(Exception e){} } }
      public void onStartTrackingTouch(SeekBar sb){} public void onStopTrackingTouch(SeekBar sb){} });
    return s; }

  void clamp(){
    if(to.getProgress()-from.getProgress()<400){
      if(from.getProgress()+400<=dur) to.setProgress(from.getProgress()+400); else from.setProgress(Math.max(0,to.getProgress()-400)); } }
  void paint(){ label.setText(fmt(from.getProgress())+"  —  "+fmt(to.getProgress())); }
  static String fmt(int ms){ int s=Math.max(0,ms)/1000; return String.format("%d:%02d",s/60,s%60); }

  void preview(){
    vv.seekTo(from.getProgress()); vv.start();
    vv.setOnCompletionListener(mp->{}); 
    final int end=to.getProgress();
    vv.postDelayed(new Runnable(){ public void run(){ if(!vv.isPlaying()) return; if(vv.getCurrentPosition()>=end){ vv.pause(); return; } vv.postDelayed(this,120); } },120); }

  void done(){
    final int a=from.getProgress(), z=to.getProgress();
    if(a<=300&&z>=dur-300){ setResult(RESULT_OK,new Intent().putExtra("out",inPath)); finish(); return; }
    new Thread(() -> {
      boolean ok=trim(inPath,outPath,a*1000L,z*1000L);
      runOnUiThread(() -> {
        if(!ok){ Toast.makeText(this,R.string.too_big,Toast.LENGTH_SHORT).show(); setResult(RESULT_CANCELED); }
        else setResult(RESULT_OK,new Intent().putExtra("out",outPath));
        finish(); });
    }).start(); }

  static int durationMs(String path){
    MediaMetadataRetriever r=new MediaMetadataRetriever();
    try{ r.setDataSource(path); String d=r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION); return d==null?0:Integer.parseInt(d); }
    catch(Exception e){ return 0; }
    finally { try{ r.release(); }catch(Exception e){} } }

  /** Cuts [startUs, endUs] without re-encoding. Returns false if the file cannot be muxed. */
  static boolean trim(String in,String out,long startUs,long endUs){
    MediaExtractor ex=new MediaExtractor(); MediaMuxer mux=null;
    try{
      ex.setDataSource(in); int n=ex.getTrackCount(); int[] map=new int[n];
      mux=new MediaMuxer(out,MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
      int used=0;
      for(int i=0;i<n;i++){
        MediaFormat f=ex.getTrackFormat(i); String mime=f.getString(MediaFormat.KEY_MIME);
        if(mime!=null&&(mime.startsWith("video/")||mime.startsWith("audio/"))){ ex.selectTrack(i); map[i]=mux.addTrack(f); used++; }
        else map[i]=-1; }
      if(used==0) return false;
      mux.start(); ByteBuffer buf=ByteBuffer.allocate(1024*1024); MediaCodec.BufferInfo info=new MediaCodec.BufferInfo();
      ex.seekTo(startUs,MediaExtractor.SEEK_TO_PREVIOUS_SYNC);
      while(true){
        int t=ex.getSampleTrackIndex(); if(t<0||map[t]<0){ if(t<0) break; ex.advance(); continue; }
        long pts=ex.getSampleTime(); if(pts<0||pts>endUs) break;
        info.size=ex.readSampleData(buf,0); if(info.size<0) break;
        if(pts>=startUs){ info.offset=0; info.presentationTimeUs=pts-startUs; info.flags=ex.getSampleFlags(); mux.writeSampleData(map[t],buf,info); }
        ex.advance(); }
      mux.stop(); return new File(out).length()>0;
    }catch(Exception e){ new File(out).delete(); return false; }
    finally { try{ ex.release(); }catch(Exception e){} try{ if(mux!=null) mux.release(); }catch(Exception e){} } }
}
