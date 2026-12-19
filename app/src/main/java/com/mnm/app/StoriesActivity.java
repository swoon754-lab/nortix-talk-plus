package com.mnm.app;
import android.content.Intent;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import org.json.JSONObject;
import java.io.File;
import java.util.*;

/** Full Stories screen: my story + unseen-first contact stories, with the persistent bottom navigation. */
public class StoriesActivity extends BaseAct {
  final StoriesActivity me=this;
  LinearLayout box; TextView empty;
  ActivityResultLauncher<String> pickStory=registerForActivityResult(new ActivityResultContracts.GetContent(),this::onStoryPhoto);
  ActivityResultLauncher<Intent> storyEdit=registerForActivityResult(new ActivityResultContracts.StartActivityForResult(),r->{
    if(r.getResultCode()!=RESULT_OK||r.getData()==null) return; final String out=r.getData().getStringExtra("out"); if(out==null) return;
    new Thread(() -> { try{ final byte[] b=Net.readAll(new File(out)); new File(out).delete(); runOnUiThread(() -> Stories.photoPost(this,b)); }catch(Exception e){} }).start(); });
  void onStoryPhoto(final Uri u){
    if(u==null) return;
    new Thread(() -> { final String in=UI.prepPhoto(this,u,"story_in.jpg",1600); if(in==null) return;
      runOnUiThread(() -> storyEdit.launch(new Intent(this,PhotoEditActivity.class).putExtra("in",in).putExtra("out",new File(getCacheDir(),"story_out.jpg").getPath()))); }).start(); }

  @Override protected void onCreate(Bundle b){
    super.onCreate(b); Store.init(this);
    LinearLayout col=new LinearLayout(this); col.setOrientation(LinearLayout.VERTICAL); col.setBackgroundColor(UI.BG);
    int p=UI.dp(this,16); col.setPadding(p,p,p,0);
    col.addView(UI.header(this,getString(R.string.stories)));
    ScrollView sv=new ScrollView(this); sv.setFillViewport(true);
    box=new LinearLayout(this); box.setOrientation(LinearLayout.VERTICAL); box.setPadding(0,UI.dp(this,6),0,UI.dp(this,20));
    empty=UI.tv(this,getString(R.string.no_stories),15,UI.GRAY,false); empty.setGravity(Gravity.CENTER); empty.setPadding(0,UI.dp(this,30),0,0); empty.setVisibility(View.GONE);
    sv.addView(box); col.addView(sv,new LinearLayout.LayoutParams(-1,0,1));
    col.addView(NavBar.build(this,2),new LinearLayout.LayoutParams(-1,NavBar.height(this)));
    setContentView(col);
    refreshStories(); }

  @Override protected void onResume(){ super.onResume(); refreshStories(); }

  void addMenu(){
    new AlertDialog.Builder(this).setItems(Icons.items(this,new String[]{"📷  "+getString(R.string.story_photo),"✍  "+getString(R.string.story_text)}),(d,i)->{
      if(i==0) pickStory.launch("image/*"); else Stories.textStory(this); }).show(); }

  void refreshStories(){
    if(box==null) return;
    box.removeAllViews();
    final List<JSONObject> mine=Store.storiesOf(Store.id());
    box.addView(row(Store.id(),Store.name(),true,false,!mine.isEmpty(),false,v->{
      if(mine.isEmpty()) addMenu();
      else new AlertDialog.Builder(this).setItems(Icons.items(this,new String[]{"👁  "+getString(R.string.story_view),"📷  "+getString(R.string.story_photo),"✍  "+getString(R.string.story_text)}),(d,i)->{
        if(i==0) Stories.open(this,Store.id()); else if(i==1) pickStory.launch("image/*"); else Stories.textStory(this); }).show(); }));
    List<String> authors=Store.storyAuthors();
    for(final String au:authors){
      box.addView(row(au,Store.display(this,au),false,Store.hasUnseen(au),true,true,v->Stories.open(this,au)));
    }
    empty.setVisibility(authors.isEmpty()&&mine.isEmpty()?View.VISIBLE:View.GONE);
    box.addView(empty); }

  View row(String id,String title,boolean self,boolean unseen,boolean any,boolean other,View.OnClickListener click){
    LinearLayout r=new LinearLayout(this); r.setGravity(Gravity.CENTER_VERTICAL); r.setPadding(UI.dp(this,4),UI.dp(this,8),UI.dp(this,4),UI.dp(this,8));
    r.setBackground(UI.ripple(this,null,16)); r.setOnClickListener(click);
    FrameLayout ring=new FrameLayout(this); GradientDrawable g=new GradientDrawable(); g.setShape(GradientDrawable.OVAL); g.setColor(0);
    if(any) g.setStroke(UI.dp(this,unseen?2.5f:2f),unseen||self?UI.ACC:0x33555555); else g.setStroke(UI.dp(this,2),0x33333333);
    ring.setBackground(g); int pad=UI.dp(this,4); ring.setPadding(pad,pad,pad,pad);
    View av=self?UI.avatar(this,Store.name(),50,true,false):UI.chatAvatar(this,id,title,50);
    ring.addView(av,new FrameLayout.LayoutParams(-1,-1));
    if(self&&!any){ FrameLayout plus=new FrameLayout(this); plus.setBackground(UI.rr(this,UI.ACC,11)); Icons ic=new Icons(this,Icons.PLUS,UI.DARKTXT); plus.setPadding(UI.dp(this,4),UI.dp(this,4),UI.dp(this,4),UI.dp(this,4));
      plus.addView(ic,new FrameLayout.LayoutParams(-1,-1,Gravity.CENTER)); FrameLayout.LayoutParams pl=new FrameLayout.LayoutParams(UI.dp(this,22),UI.dp(this,22),Gravity.END|Gravity.BOTTOM); ring.addView(plus,pl); }
    r.addView(ring,new LinearLayout.LayoutParams(UI.dp(this,58),UI.dp(this,58)));
    LinearLayout c=new LinearLayout(this); c.setOrientation(LinearLayout.VERTICAL); c.setPadding(UI.dp(this,14),0,0,0);
    c.addView(UI.tv(this,self?getString(R.string.my_story):title,17,UI.TXT(),true));
    String sub=self?(any?getString(R.string.story_view):getString(R.string.story_tap_add)):(unseen?getString(R.string.story_new):getString(R.string.story_seen));
    TextView s=UI.tv(this,sub,13,unseen||self?UI.ACC:UI.GRAY,false); c.addView(s);
    r.addView(c,new LinearLayout.LayoutParams(0,-2,1));
    View arrow=Icons.bare(this,Icons.ARROW_RIGHT,26,UI.GRAY,9); r.addView(arrow);
    return r; }
}
