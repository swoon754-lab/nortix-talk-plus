package com.mnm.app;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import java.io.File;
import java.io.FileOutputStream;

public class SettingsActivity extends BaseAct {
  LinearLayout col;
  final ActivityResultLauncher<android.content.Intent> gLauncher=registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), r -> {
    String acc=DriveBackup.accountFrom(r.getData());
    if(acc==null){ Toast.makeText(this,R.string.nx_gdrive_failed,Toast.LENGTH_LONG).show(); return; }
    DriveBackup.setAccount(acc); DriveBackup.nowAsync(); build(); });
  ActivityResultLauncher<String> pickAv=registerForActivityResult(new ActivityResultContracts.GetContent(),this::saveAvatar);

  @Override protected void onCreate(Bundle b){
    super.onCreate(b); Store.init(this);
    LinearLayout root=new LinearLayout(this); root.setOrientation(LinearLayout.VERTICAL); root.setBackgroundColor(UI.BG);
    ScrollView sv=new ScrollView(this); sv.setBackgroundColor(UI.BG);
    col=new LinearLayout(this); col.setOrientation(LinearLayout.VERTICAL); int p=UI.dp(this,16); col.setPadding(p,p,p,p);
    sv.addView(col); root.addView(sv,new LinearLayout.LayoutParams(-1,0,1));
    root.addView(NavBar.build(this,3),new LinearLayout.LayoutParams(-1,NavBar.height(this)));
    setContentView(root);
  }
  @Override protected void onResume(){ super.onResume(); build(); }

  void row(LinearLayout card,int iconKind,String t,boolean div,final Runnable r){
    row(card,iconKind,t,div,false,r); }
  void row(LinearLayout card,int iconKind,String t,boolean div,boolean danger,final Runnable r){
    if(div){ View d=new View(this); d.setBackgroundColor(0xFF2C2C2C); card.addView(d,new LinearLayout.LayoutParams(-1,UI.dp(this,1))); }
    LinearLayout h=new LinearLayout(this); h.setOrientation(LinearLayout.HORIZONTAL); h.setGravity(Gravity.CENTER_VERTICAL);
    h.setPadding(UI.dp(this,8),UI.dp(this,18),UI.dp(this,8),UI.dp(this,18));
    Icons ic=new Icons(this,iconKind,danger?0xFFFF6B6B:UI.ACC);
    LinearLayout.LayoutParams il=new LinearLayout.LayoutParams(UI.dp(this,22),UI.dp(this,22)); il.rightMargin=UI.dp(this,12);
    h.addView(ic,il);
    TextView v=UI.tv(this,t,20,danger?0xFFFF6B6B:UI.TXT(),true);
    v.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
    h.addView(v,new LinearLayout.LayoutParams(0,-2,1f));
    h.setOnClickListener(x->r.run()); UI.press(h); card.addView(h); }
  void page(final String pg){ startActivity(new Intent(this,PageActivity.class).putExtra("p",pg)); }

  void build(){
    col.removeAllViews(); col.addView(UI.header(this,getString(R.string.settings)));
    LinearLayout pc=UI.card(this); pc.setOrientation(LinearLayout.HORIZONTAL); pc.setGravity(Gravity.CENTER_VERTICAL); pc.setPadding(UI.dp(this,18),UI.dp(this,18),UI.dp(this,18),UI.dp(this,18));
    LinearLayout.LayoutParams al=new LinearLayout.LayoutParams(UI.dp(this,72),UI.dp(this,72)); al.rightMargin=UI.dp(this,18);
    pc.addView(UI.avatar(this,Store.name(),72,true,false),al);
    LinearLayout pt=new LinearLayout(this); pt.setOrientation(LinearLayout.VERTICAL);
    pt.addView(UI.tv(this,Store.name(),30,UI.TXT(),true));
    String about=Store.bio(); pt.addView(about.isEmpty()?UI.tv(this,getString(R.string.profile),18,UI.ACC,false):UI.tv(this,about,16,UI.GRAY,false)); pc.addView(pt,new LinearLayout.LayoutParams(0,-2,1f));
    pc.setOnClickListener(v->profile()); col.addView(pc);

    LinearLayout ic=UI.card(this); row(ic,Icons.SHARE,getString(R.string.invite),false,()->Qr.show(this,Store.name(),Store.myLink("mnm2"))); col.addView(ic);

    LinearLayout c=UI.card(this);
    row(c,Icons.SERVER,getString(R.string.connection),false,()->page("connection"));
    row(c,Icons.WIFI,getString(R.string.mesh),true,()->page("mesh"));
    row(c,Icons.ACTIVITY,getString(R.string.route),true,()->page("route"));
    row(c,Icons.SHIELD,getString(R.string.privacy),true,()->page("privacy"));
    row(c,Icons.FOLDER,getString(R.string.storage),true,()->page("storage"));
    row(c,Icons.BELL,getString(R.string.notifications),true,()->page("notifications"));
    row(c,Icons.SUN,getString(R.string.appearance),true,()->page("appearance"));
    row(c,Icons.GLOBE,getString(R.string.language),true,()->langDialog());
    row(c,Icons.SMARTPHONE,getString(R.string.devices),true,()->page("devices"));
    col.addView(c);

    LinearLayout hc=UI.card(this); row(hc,Icons.CHAT,getString(R.string.help),false,()->page("help")); row(hc,Icons.INFO,getString(R.string.faq),true,()->page("faq")); row(hc,Icons.SHIELD,Tx.s(this,"Демо: Double Ratchet","Double Ratchet demo"),true,()->startActivity(new Intent(this,ProtocolDemoActivity.class))); if(Donate.available()) row(hc,Icons.HEART,getString(R.string.donate),true,()->Donate.show(this)); col.addView(hc);
    if(DriveBackup.supported()){
      LinearLayout bc=UI.card(this); row(bc,Icons.CLOUD,getString(R.string.nx_gdrive_title)+": "+(DriveBackup.enabled()?DriveBackup.account():getString(R.string.nx_gdrive_off)),false,()->DriveBackup.choose(this,gLauncher));
      if(DriveBackup.enabled()){ long t=DriveBackup.lastOk(); row(bc,Icons.UPLOAD,t==0?getString(R.string.nx_gdrive_never):getString(R.string.nx_gdrive_last,java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT,java.text.DateFormat.SHORT).format(new java.util.Date(t))),true,()->{ DriveBackup.nowAsync(); Toast.makeText(this,R.string.nx_gdrive_started,Toast.LENGTH_SHORT).show(); }); }
      col.addView(bc);
    }
    LinearLayout lo=UI.card(this); row(lo,Icons.POWER,getString(R.string.nx_logout),false,true,()->new AlertDialog.Builder(this).setMessage(R.string.nx_logout_q).setPositiveButton(R.string.nx_logout,(d,w)->Auth.logout()).setNegativeButton(R.string.cancel,null).show()); col.addView(lo);
    TextView ver=UI.tv(this,"Nortix Talk+ v"+BuildConfig.VERSION_NAME,13,UI.GRAY,false);
    ver.setGravity(Gravity.CENTER); ver.setPadding(0,UI.dp(this,12),0,UI.dp(this,20)); col.addView(ver);
  }

  void profile(){
    LinearLayout box=new LinearLayout(this); box.setOrientation(LinearLayout.VERTICAL); int p=UI.dp(this,20); box.setPadding(p,p,p,p);
    final EditText e=new IncogEdit(this); e.setText(Store.name()); e.setSingleLine(true); e.setHint(R.string.name); box.addView(e);
    final EditText bio=new IncogEdit(this); bio.setText(Store.bio()); bio.setHint(R.string.bio_hint); bio.setMaxLines(3);
    bio.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(Store.BIO_MAX)}); box.addView(bio);
    TextView bh=UI.tv(this,getString(R.string.bio_info,Store.BIO_MAX),12,UI.GRAY,false); bh.setPadding(UI.dp(this,4),UI.dp(this,2),0,UI.dp(this,10)); box.addView(bh);
    box.addView(UI.tv(this,"ID: "+Store.id(),13,UI.GRAY,false));
    Button ph=UI.btn(this,getString(R.string.change_photo),false); ph.setOnClickListener(v->pickAv.launch("image/*")); box.addView(ph);
    new AlertDialog.Builder(this).setTitle(R.string.profile).setView(box)
      .setPositiveButton("OK",(d,w)->{
        String n=e.getText().toString().trim(); String oldN=Store.name(), oldB=Store.bio(), nb=Store.cleanBio(bio.getText().toString());
        if(!n.isEmpty()) Store.setName(n); Store.setBio(nb);
        if(!Store.name().equals(oldN)||!nb.equals(oldB)){ Net.announce(); Conn.sendCardAsync(); if(Store.findMode().equals("all")) Net.publishMe(false); }     // contacts get the new name / about text, the people directory too
        build(); })
      .setNegativeButton(R.string.cancel,null).show(); }

  void saveAvatar(Uri u){
    if(u==null) return;
    try{
      BitmapFactory.Options o=new BitmapFactory.Options(); o.inSampleSize=2;
      Bitmap b=BitmapFactory.decodeStream(getContentResolver().openInputStream(u),null,o);
      int m=Math.min(b.getWidth(),b.getHeight());
      Bitmap sq=Bitmap.createBitmap(b,(b.getWidth()-m)/2,(b.getHeight()-m)/2,m,m);
      Bitmap sc=Bitmap.createScaledBitmap(sq,256,256,true);
      FileOutputStream f=new FileOutputStream(new File(getFilesDir(),"avatar.png")); sc.compress(Bitmap.CompressFormat.PNG,100,f); f.close(); build();
    }catch(Exception e){} }

  void langDialog(){ showLangDialog(this); }
  static void showLangDialog(final android.app.Activity a){
    final String[] code={"","uk","en","es","fr","zh","ar","ru","de","it","pl","pt","tr","nl","cs","ro","bg","el","hu","sv","he","hi","ja","ko","vi","id","kk"};
    final String[] name={
      a.getString(R.string.system),
      "Українська","English","Español","Français","中文 (简体)","العربية","Русский",
      "Deutsch","Italiano","Polski","Português","Türkçe","Nederlands","Čeština",
      "Română","Български","Ελληνικά","Magyar","Svenska","עברית","हिन्दी",
      "日本語","한국어","Tiếng Việt","Bahasa Indonesia","Қазақша"
    };
    int cur=0; String l=Store.s("lang",""); for(int i=0;i<code.length;i++) if(code[i].equals(l)) cur=i;
    new AlertDialog.Builder(a).setTitle(Icons.rich(a,"🌐  "+a.getString(R.string.language))).setSingleChoiceItems(name,cur,(d,i)->{
      Store.ps("lang",code[i]); d.dismiss();
      a.startActivity(new Intent(a,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TASK));
    }).setNegativeButton(R.string.cancel,null).show(); }
}
