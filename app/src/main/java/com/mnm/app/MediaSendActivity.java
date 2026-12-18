package com.mnm.app;
import android.content.Intent;
import android.graphics.BitmapFactory;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import java.io.*;
import java.util.ArrayList;

/** Preview before sending. Only two actions: Send and Edit. Up to 10 photos, or one video. */
public class MediaSendActivity extends BaseAct {
  static final int MAX_PHOTOS=10;
  String chat, kind;
  ArrayList<String> paths=new ArrayList<>();
  int sel;
  ImageView big;
  VideoView vv;
  LinearLayout thumbs;
  HorizontalScrollView strip;
  EditText caption;
  TextView counter;
  ActivityResultLauncher<Intent> editLauncher=registerForActivityResult(new ActivityResultContracts.StartActivityForResult(),r->{
    if(r.getResultCode()!=RESULT_OK||r.getData()==null) return;
    String out=r.getData().getStringExtra("out"); if(out==null||sel<0||sel>=paths.size()) return;
    paths.set(sel,out); showSel(); });

  @Override protected boolean canRecreate(){ return false; }

  @Override protected void onCreate(Bundle b){
    super.onCreate(b); Store.init(this);
    chat=getIntent().getStringExtra("chat"); kind=getIntent().getStringExtra("kind");
    ArrayList<String> in=getIntent().getStringArrayListExtra("paths");
    if(chat==null||kind==null||in==null||in.isEmpty()){ finish(); return; }
    for(String p:in) if(new File(p).exists()) paths.add(p);
    if(paths.isEmpty()){ finish(); return; }
    if(paths.size()>MAX_PHOTOS) paths=new ArrayList<>(paths.subList(0,MAX_PHOTOS));

    LinearLayout root=new LinearLayout(this); root.setOrientation(LinearLayout.VERTICAL); root.setBackgroundColor(UI.BG);
    root.setPadding(UI.dp(this,12),UI.dp(this,8),UI.dp(this,12),UI.dp(this,12));

    LinearLayout top=new LinearLayout(this); top.setGravity(Gravity.CENTER_VERTICAL);
    TextView x=UI.tv(this,"✕",26,UI.WHITE,true); x.setPadding(UI.dp(this,6),UI.dp(this,4),UI.dp(this,16),UI.dp(this,4));
    x.setOnClickListener(v->finish()); top.addView(x);
    counter=UI.tv(this,"",16,UI.WHITE,true); top.addView(counter,new LinearLayout.LayoutParams(0,-2,1));
    root.addView(top);

    FrameLayout stage=new FrameLayout(this); stage.setBackgroundColor(0xFF000000);
    big=new ImageView(this); big.setScaleType(ImageView.ScaleType.FIT_CENTER);
    vv=new VideoView(this); vv.setVisibility(View.GONE);
    stage.addView(big,new FrameLayout.LayoutParams(-1,-1));
    stage.addView(vv,new FrameLayout.LayoutParams(-1,-1,Gravity.CENTER));
    root.addView(stage,new LinearLayout.LayoutParams(-1,0,1));

    strip=new HorizontalScrollView(this); strip.setHorizontalScrollBarEnabled(false);
    thumbs=new LinearLayout(this); thumbs.setOrientation(LinearLayout.HORIZONTAL); thumbs.setPadding(0,UI.dp(this,10),0,UI.dp(this,4));
    strip.addView(thumbs); root.addView(strip);

    caption=new EditText(this); caption.setHint(R.string.media_caption); caption.setTextColor(UI.WHITE); caption.setHintTextColor(UI.GRAY);
    caption.setBackground(UI.rr(this,UI.CARD,18)); caption.setPadding(UI.dp(this,14),UI.dp(this,10),UI.dp(this,14),UI.dp(this,10));
    caption.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_CAP_SENTENCES); caption.setMaxLines(3);
    LinearLayout.LayoutParams cl=new LinearLayout.LayoutParams(-1,-2); cl.topMargin=UI.dp(this,8); root.addView(caption,cl);

    LinearLayout row=new LinearLayout(this); row.setOrientation(LinearLayout.HORIZONTAL);
    Button send=UI.btn(this,getString(R.string.media_send),true); send.setLayoutParams(new LinearLayout.LayoutParams(0,UI.dp(this,52),1));
    Button edit=UI.btn(this,getString(R.string.edit),false);
    LinearLayout.LayoutParams el=new LinearLayout.LayoutParams(0,UI.dp(this,52),1); el.leftMargin=UI.dp(this,10); edit.setLayoutParams(el);
    ((LinearLayout.LayoutParams)send.getLayoutParams()).topMargin=UI.dp(this,12);
    ((LinearLayout.LayoutParams)edit.getLayoutParams()).topMargin=UI.dp(this,12);
    send.setOnClickListener(v->sendAll()); edit.setOnClickListener(v->editCurrent());
    row.addView(send); row.addView(edit); root.addView(row);
    setContentView(root); showSel(); }

  void showSel(){
    if(paths.isEmpty()){ finish(); return; }
    if(sel>=paths.size()) sel=paths.size()-1;
    boolean vid=kind.equals("vid");
    counter.setText(vid?getString(R.string.video):(paths.size()==1?getString(R.string.photo):(sel+1)+" / "+paths.size()));
    strip.setVisibility(paths.size()>1?View.VISIBLE:View.GONE);
    if(vid){
      big.setVisibility(View.GONE); vv.setVisibility(View.VISIBLE);
      vv.setVideoPath(paths.get(sel)); vv.seekTo(1);
      vv.setOnPreparedListener(mp->{ mp.setLooping(true); mp.setVideoScalingMode(MediaPlayer.VIDEO_SCALING_MODE_SCALE_TO_FIT); vv.start(); });
    } else {
      vv.stopPlayback(); vv.setVisibility(View.GONE); big.setVisibility(View.VISIBLE);
      big.setImageBitmap(BitmapFactory.decodeFile(paths.get(sel))); }
    buildThumbs(); }

  void buildThumbs(){
    thumbs.removeAllViews(); if(paths.size()<2) return;
    for(int i=0;i<paths.size();i++){
      final int idx=i;
      FrameLayout box=new FrameLayout(this);
      ImageView iv=new ImageView(this); iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
      iv.setImageBitmap(BitmapFactory.decodeFile(paths.get(i)));
      box.addView(iv,new FrameLayout.LayoutParams(UI.dp(this,64),UI.dp(this,64)));
      box.setBackground(i==sel?UI.ring(this,UI.ACC,12,2):UI.rr(this,0xFF000000,12)); box.setPadding(UI.dp(this,2),UI.dp(this,2),UI.dp(this,2),UI.dp(this,2));
      TextView rm=UI.tv(this,"✕",12,UI.WHITE,true); rm.setGravity(Gravity.CENTER); rm.setBackground(UI.rr(this,0xCC000000,10));
      rm.setPadding(UI.dp(this,5),0,UI.dp(this,5),0);
      FrameLayout.LayoutParams rp=new FrameLayout.LayoutParams(-2,-2,Gravity.TOP|Gravity.END); box.addView(rm,rp);
      rm.setOnClickListener(v->{ paths.remove(idx); if(sel>=paths.size()) sel=Math.max(0,paths.size()-1); showSel(); });
      box.setOnClickListener(v->{ sel=idx; showSel(); });
      LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(UI.dp(this,68),UI.dp(this,68)); lp.rightMargin=UI.dp(this,8);
      thumbs.addView(box,lp); } }

  void editCurrent(){
    if(sel<0||sel>=paths.size()) return;
    String in=paths.get(sel);
    if(kind.equals("vid")){
      String out=new File(getCacheDir(),"edit_vid_"+System.currentTimeMillis()+".mp4").getPath();
      editLauncher.launch(new Intent(this,VideoEditActivity.class).putExtra("in",in).putExtra("out",out));
    } else {
      String out=new File(getCacheDir(),"edit_out_"+System.currentTimeMillis()+".jpg").getPath();
      editLauncher.launch(new Intent(this,PhotoEditActivity.class).putExtra("in",in).putExtra("out",out)); } }

  void sendAll(){
    final String cap=caption.getText().toString().trim(); final String rp=getIntent().getStringExtra("reply"), rd=getIntent().getStringExtra("rid");
    final ArrayList<String> ps=new ArrayList<>(paths); final String k=kind, c=chat;
    Toast.makeText(this,R.string.media_send,Toast.LENGTH_SHORT).show();
    new Thread(() -> {
      int sent=0;
      final String alb=(k.equals("img")&&ps.size()>1)?java.util.UUID.randomUUID().toString():null;
      for(int i=0;i<ps.size();i++){
        try{
          File f=new File(ps.get(i));
          if(!f.exists()||f.length()>Net.MAXF){ runOnUiThread(() -> Toast.makeText(MediaSendActivity.this,R.string.too_big,Toast.LENGTH_LONG).show()); continue; }
          int dur=k.equals("vid")?VideoEditActivity.durationMs(ps.get(i))/1000:0;
          String name=k.equals("vid")?"video.mp4":"photo.jpg";
          Net.sendMediaFile(c,k,f,name,dur,i==0?cap:"",-1,false,i==0?rp:null,i==0?rd:null,true,alb);
          sent++; try{ Thread.sleep(40); }catch(Exception e){}
        }catch(Exception e){} }
      final int n=sent; runOnUiThread(() -> { if(n>0) setResult(RESULT_OK); finish(); });
    }).start(); }

  @Override protected void onPause(){ super.onPause(); try{ vv.pause(); }catch(Exception e){} }
}
