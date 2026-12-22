package com.mnm.app;
import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import java.security.KeyPair;
import java.security.PrivateKey;
import java.security.PublicKey;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import org.json.JSONObject;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.widget.SwitchCompat;
import java.io.File;
import java.io.FileOutputStream;
import java.util.*;

@SuppressLint("MissingPermission")
public class PageActivity extends BaseAct {
  LinearLayout col; String page; TextView routeTv;
  final Handler h=new Handler(Looper.getMainLooper());
  final Runnable tick=new Runnable(){ public void run(){ updRoute(); h.postDelayed(this,2000); } };
  ActivityResultLauncher<String> pickWall=registerForActivityResult(new ActivityResultContracts.GetContent(),this::saveWall);
  ActivityResultLauncher<String> pickImp=registerForActivityResult(new ActivityResultContracts.GetContent(),this::impPicked);
  byte[] pendingExport; static final int REQ_EXPORT=41;

  @Override protected void onCreate(Bundle b){
    super.onCreate(b); Store.init(this); page=getIntent().getStringExtra("p");
    ScrollView sv=new ScrollView(this); sv.setBackgroundColor(UI.BG);
    col=new LinearLayout(this); col.setOrientation(LinearLayout.VERTICAL); int p=UI.dp(this,16); col.setPadding(p,p,p,p);
    sv.addView(col); setContentView(sv);
  }
  @Override protected void onResume(){ super.onResume(); build(); }
  @Override protected void onPause(){ super.onPause(); h.removeCallbacks(tick); }

  TextView desc(String t){ TextView d=UI.tv(this,t,17,UI.GRAY,false); d.setPadding(UI.dp(this,4),UI.dp(this,8),UI.dp(this,4),UI.dp(this,4)); return d; }
  EditText field(String v){ EditText e=new IncogEdit(this); e.setText(v); e.setSingleLine(true); e.setTextColor(UI.TXT()); return e; }
  int titleRes(){
    switch(page){ case "connection": case "connection_adv": return R.string.connection; case "mesh": return R.string.mesh; case "route": return R.string.route;
      case "privacy": return R.string.privacy; case "storage": return R.string.storage; case "sessions": return R.string.ds_sessions; case "linked": return R.string.dev_title; case "devices": return R.string.devices; case "notifications": return R.string.notifications; case "appearance": return R.string.appearance; case "faq": return R.string.faq; default: return R.string.help; } }
  SwitchCompat sw(String t,boolean on){
    SwitchCompat s=new SwitchCompat(this); s.setText(t); s.setTextSize(18); s.setTextColor(UI.TXT()); s.setChecked(on); s.setPadding(0,UI.dp(this,14),0,UI.dp(this,14)); return s; }

  void build(){
    col.removeAllViews(); h.removeCallbacks(tick); col.addView(UI.header(this,page.equals("dev")?"Developer":getString(titleRes())));
    LinearLayout c=UI.card(this);
    switch(page){
      case "connection": {
        Button bb=UI.btn(this,getString(R.string.battery),true); bb.setOnClickListener(v->startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)));
        Button adv=UI.btn(this,"⚙ "+getString(R.string.advanced),false); adv.setOnClickListener(v->startActivity(new Intent(this,PageActivity.class).putExtra("p","connection_adv")));
        c.addView(bb); c.addView(adv); col.addView(c); break; }
      case "connection_adv": {
        col.addView(desc(getString(R.string.conn_note)));
        c.addView(UI.tv(this,getString(R.string.server),16,UI.GRAY,false));
        final EditText e=field(Store.s("server",Net.DEF)); e.setHint(getString(R.string.server_hint)); c.addView(e);
        c.addView(desc(getString(R.string.server_multi)));
        Button s=UI.btn(this,"OK",true);
        s.setOnClickListener(v->{
          String x=e.getText().toString().trim(); if(!x.startsWith("http")) return;
          Store.ps("server",x);
          Net.kick(); Toast.makeText(this,"✓",Toast.LENGTH_SHORT).show(); });
        Button bb=UI.btn(this,getString(R.string.battery),false); bb.setOnClickListener(v->startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)));
        c.addView(s); c.addView(bb); col.addView(c); break; }
      case "mesh": {
        col.addView(desc(getString(R.string.mesh_desc)));
        final boolean on=Store.b("mesh",false);
        c.addView(UI.tv(this,getString(R.string.mesh)+": "+(on?"✓ ":"✗ ")+Mesh.conns.size(),22,UI.TXT(),true));
        Button t=UI.btn(this,getString(on?R.string.mesh_off:R.string.mesh_on),true);
        t.setOnClickListener(v->{ if(on){ Store.pb("mesh",false); Mesh.enabled=false; Mesh.stop(); build(); } else {
          new AlertDialog.Builder(this).setTitle(R.string.mesh_warn_title).setMessage(R.string.mesh_warn_msg)
            .setPositiveButton(R.string.mesh_warn_enable,(d,i)->{ Store.pb("mesh",true); Mesh.enabled=true; LanMesh.start(getApplicationContext()); Mesh.start(getApplicationContext()); build(); })
            .setNegativeButton(R.string.cancel,null).show(); } });
        Button pr=UI.btn(this,getString(R.string.mesh_partners),false); pr.setOnClickListener(v->partners());
        Button pa=UI.btn(this,getString(R.string.pair_bt),false); pa.setOnClickListener(v->startActivity(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS)));
        final boolean mailbox=Store.b("mesh_mailbox",false);
        SwitchCompat mb=sw(getString(R.string.mesh_mailbox),mailbox);
        mb.setOnCheckedChangeListener((v,x)->{ Store.pb("mesh_mailbox",x); build(); });
        c.addView(t); c.addView(pr); c.addView(pa); c.addView(mb); c.addView(desc(getString(R.string.mesh_mailbox_desc)));
        if(mailbox){
          Button qr=UI.btn(this,getString(R.string.mesh_mailbox_qr),false);
          qr.setOnClickListener(v->{ Qr.show(this,getString(R.string.mesh_mailbox),Store.myLink("mnmm")); });
          c.addView(qr);
        }
        col.addView(c); break; }
      case "route": {
        routeTv=UI.tv(this,"",20,UI.TXT(),false); routeTv.setLineSpacing(0,1.3f); c.addView(routeTv); col.addView(c); updRoute(); h.postDelayed(tick,2000); break; }
      case "privacy": {
        modeRow(c,getString(R.string.find_title),Store.findMode(),getString(R.string.find_d_all),getString(R.string.find_d_contacts),getString(R.string.find_d_nobody),false,v->{
          String prev=Store.findMode(); if(prev.equals(v)) return; Store.ps("find",v);
          if(v.equals("all")) Net.publishMe(false); else if(prev.equals("all")){ Net.publishMe(true); Store.p.edit().putLong("pplast",0).apply(); }
          build(); });
        modeRow(c,getString(R.string.call_title),Store.callMode(),getString(R.string.call_d_all),getString(R.string.call_d_contacts),getString(R.string.call_d_nobody),true,v->{ Store.ps("callm",v); build(); });
        SwitchCompat wc=sw(getString(R.string.world_calls),Net.worldCalls()); wc.setOnCheckedChangeListener((v,x)->{ Store.pb("wcalls",x); build(); }); c.addView(wc);
        c.addView(desc(getString(R.string.world_calls_d)));
        if(Net.worldCalls()){
          SwitchCompat wr=sw(getString(R.string.world_relay),Net.relayOnly());
          wr.setOnCheckedChangeListener((v,x)->{
            if(x){ Store.pb("wrelay",true); build(); return; }
            new AlertDialog.Builder(this).setTitle(R.string.p2p_title).setMessage(R.string.p2p_warning)
              .setPositiveButton(R.string.p2p_enable,(d,i)->{ Store.pb("wrelay",false); build(); })
              .setNegativeButton(R.string.cancel,(d,i)->{ v.setOnCheckedChangeListener(null); v.setChecked(true); })
              .setOnCancelListener(d->{ v.setOnCheckedChangeListener(null); v.setChecked(true); }).show();
          });
          c.addView(wr);
          if(!Net.relayOnly()) c.addView(UI.tv(this,getString(R.string.p2p_warning),14,0xFFFFB74D,false));
          if(Net.relayOnly()&&!Net.hasTurn()) c.addView(UI.tv(this,getString(R.string.turn_missing),14,0xFFFFB74D,false));
          Button we=UI.btn(this,getString(R.string.world_servers),false);
          we.setOnClickListener(v->{ final android.widget.EditText et=new android.widget.EditText(this); et.setText(Store.s("wice","")); et.setHint("stun:host:3478\nturn:host:3478 user pass"); et.setMinLines(4); et.setGravity(Gravity.TOP);
            new AlertDialog.Builder(this).setTitle(R.string.world_servers).setView(et)
              .setPositiveButton("OK",(d,i)->Store.ps("wice",et.getText().toString().trim())).setNegativeButton(R.string.cancel,null).show(); });
          c.addView(we); }
        View dve=new View(this); dve.setBackgroundColor(0xFF2C2C2C); c.addView(dve,new LinearLayout.LayoutParams(-1,UI.dp(this,1)));
        LinearLayout er=new LinearLayout(this); er.setOrientation(LinearLayout.VERTICAL); er.setPadding(0,UI.dp(this,14),0,UI.dp(this,14));
        er.addView(UI.tv(this,"✉️  "+getString(R.string.change_email),18,UI.TXT(),false));
        er.addView(UI.tv(this,getString(R.string.change_email_desc),14,UI.GRAY,false));
        er.setOnClickListener(v->changeEmailDialog()); c.addView(er);
        View drec=new View(this); drec.setBackgroundColor(0xFF2C2C2C); c.addView(drec,new LinearLayout.LayoutParams(-1,UI.dp(this,1)));
        if(!Store.isLinked()){
        LinearLayout rr=new LinearLayout(this); rr.setOrientation(LinearLayout.VERTICAL); rr.setPadding(0,UI.dp(this,14),0,UI.dp(this,14));
        rr.addView(UI.tv(this,"🔑  "+Tx.s(this,"Фраза відновлення","Recovery phrase"),18,UI.TXT(),false));
        boolean hasRec=Store.b("rec_done",false)||Store.p.getBoolean("rv_on",false);
        rr.addView(UI.tv(this,hasRec?Tx.s(this,"Фраза налаштована · вхід без пароля","Phrase is set · passwordless sign-in"):Tx.s(this,"Не налаштована","Not set up"),15,hasRec?UI.ACC:0xFFFFB74D,false));
        rr.setOnClickListener(v->recoveryRow()); c.addView(rr);
        if(hasRec) twofaRow(c);
        View dv=new View(this); dv.setBackgroundColor(0xFF2C2C2C); c.addView(dv,new LinearLayout.LayoutParams(-1,UI.dp(this,1))); }
        LinearLayout lr=new LinearLayout(this); lr.setOrientation(LinearLayout.VERTICAL); lr.setPadding(0,UI.dp(this,14),0,UI.dp(this,14));
        lr.addView(UI.tv(this,"🔒  "+getString(R.string.lock_title),18,UI.TXT(),false));
        lr.addView(UI.tv(this,Lock.enabled()?getString(R.string.lock_on)+" · "+autoLabel():getString(R.string.lock_off_state),15,UI.ACC,false));
        lr.setOnClickListener(v->pinMenu()); c.addView(lr);
        View dv2=new View(this); dv2.setBackgroundColor(0xFF2C2C2C); c.addView(dv2,new LinearLayout.LayoutParams(-1,UI.dp(this,1)));
        LinearLayout sr=new LinearLayout(this); sr.setOrientation(LinearLayout.VERTICAL); sr.setPadding(0,UI.dp(this,14),0,UI.dp(this,14));
        sr.addView(UI.tv(this,"🖥  "+getString(R.string.ds_sessions),18,UI.TXT(),false));
        int on=DevSec.others()+Conn.getAlerts().size(); sr.addView(UI.tv(this,on==0?getString(R.string.ds_only_this):getString(R.string.ds_others,on),15,on==0?UI.ACC:0xFFFFB74D,false));
        sr.setOnClickListener(v->page("sessions")); c.addView(sr);
        LinearLayout dr=new LinearLayout(this); dr.setOrientation(LinearLayout.VERTICAL); dr.setPadding(0,UI.dp(this,14),0,UI.dp(this,14));
        dr.addView(UI.tv(this,"💻  "+getString(R.string.dev_title),18,UI.TXT(),false));
        dr.addView(UI.tv(this,Devices.pendingCount>0?getString(R.string.dev_pending,Devices.pendingCount):getString(R.string.dev_sub),15,Devices.pendingCount>0?0xFFFFB74D:UI.GRAY,false));
        dr.setOnClickListener(v->page("linked")); c.addView(dr);
        LinearLayout br=new LinearLayout(this); br.setOrientation(LinearLayout.VERTICAL); br.setPadding(0,UI.dp(this,14),0,UI.dp(this,14));
        br.addView(UI.tv(this,"🚫  "+getString(R.string.blocked_users),18,UI.TXT(),false));
        final java.util.List<String> bl=Store.blockedList();
        br.addView(UI.tv(this,bl.isEmpty()?getString(R.string.blocked_none):getString(R.string.blocked_count,bl.size()),15,bl.isEmpty()?UI.GRAY:0xFFFF6B6B,false));
        br.setOnClickListener(v->blockedDialog()); c.addView(br);
        SwitchCompat lsw=sw(getString(R.string.ls_title),Store.b("lsv",true)); lsw.setOnCheckedChangeListener((v,x)->Store.pb("lsv",x)); c.addView(lsw); c.addView(desc(getString(R.string.ls_desc)));
        SwitchCompat s=sw(getString(R.string.read_receipts),Store.b("rr",true)); s.setOnCheckedChangeListener((v,x)->Store.pb("rr",x)); c.addView(s);
        SwitchCompat ik=sw(getString(R.string.incognito),Store.b("incog",false)); ik.setOnCheckedChangeListener((v,x)->Store.pb("incog",x)); c.addView(ik);
        SwitchCompat sg=sw(getString(R.string.screen_guard),Store.b("secscreen",false)); sg.setOnCheckedChangeListener((v,x)->{
          Store.pb("secscreen",x);
          // Disabled by default - FLAG_SECURE is now OFF by default
          // if(x) getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE); else getWindow().clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE);
          build(); });
        c.addView(sg); c.addView(desc(getString(R.string.screen_guard_desc)));
        SwitchCompat bs=sw(getString(R.string.block_screenshots),Store.blockShots()); bs.setOnCheckedChangeListener((v,x)->{ Store.setBlockShots(x); build(); }); c.addView(bs); c.addView(desc(getString(R.string.block_screenshots_desc)));
        SwitchCompat wt=sw(getString(R.string.widget_text),Store.b("widget_text",false)); wt.setOnCheckedChangeListener((v,x)->{ Store.pb("widget_text",x); ChatsWidget.refresh(getApplicationContext()); }); c.addView(wt);
        Button w=UI.btn(this,getString(R.string.clear_data),false); w.setTextColor(0xFFFF6B6B); w.setBackground(UI.ring(this,0xFFFF6B6B,30,2));
        w.setOnClickListener(v->new AlertDialog.Builder(this).setMessage(R.string.clear_data).setPositiveButton("OK",(d,i)->{
          Store.reset(); Net.kick(); startActivity(new Intent(this,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TASK)); })
          .setNegativeButton(R.string.cancel,null).show());
        c.addView(w); col.addView(c); break; }
      case "storage": { storage(c); col.addView(c); break; }
      case "devices": { devices(c); col.addView(c); break; }
      case "sessions": { sessions(); break; }
      case "linked": { linked(); break; }
      case "notifications": {
        SwitchCompat s=sw(getString(R.string.notifications),Store.b("notif",true)); s.setOnCheckedChangeListener((v,x)->Store.pb("notif",x)); c.addView(s);
        SwitchCompat ka=sw(getString(R.string.keep_archived),Store.keepArchived()); ka.setOnCheckedChangeListener((v,x)->Store.pb("keep_arch",x)); c.addView(ka);
        c.addView(desc(getString(R.string.keep_archived_desc))); col.addView(c); break; }
      case "appearance": appearance(c); col.addView(c); break;
      case "faq": { faq(c); col.addView(c); break; }
      case "dev": { dev(c); col.addView(c); break; }
      default: {
        c.addView(UI.tv(this,getString(R.string.help_text),18,UI.TXT(),false));
        Button dv=UI.btn(this,"Developer / Official channel",false); dv.setOnClickListener(v->startActivity(new Intent(this,PageActivity.class).putExtra("p","dev"))); c.addView(dv);
        col.addView(c); }
    }
  }


  // ---------- privacy: three-way choice (Everybody / Paired contacts / Nobody) ----------
  interface Pick { void on(String v); }
  static final String[] MODES={"all","contacts","nobody"};
  String modeLabel(String m){ return getString(m.equals("all")?R.string.m_all:m.equals("nobody")?R.string.m_nobody:R.string.m_contacts); }
  void modeRow(LinearLayout c,final String title,String cur,String dAll,String dCon,String dNo,boolean div,final Pick pk){
    if(div){ View d=new View(this); d.setBackgroundColor(0xFF2C2C2C); c.addView(d,new LinearLayout.LayoutParams(-1,UI.dp(this,1))); }
    LinearLayout r=new LinearLayout(this); r.setOrientation(LinearLayout.VERTICAL); r.setPadding(0,UI.dp(this,14),0,UI.dp(this,14));
    r.addView(UI.tv(this,title,18,UI.TXT(),false));
    r.addView(UI.tv(this,modeLabel(cur),15,UI.ACC,false));
    TextView ds=UI.tv(this,cur.equals("all")?dAll:cur.equals("nobody")?dNo:dCon,13,UI.GRAY,false); ds.setPadding(0,UI.dp(this,4),0,0); r.addView(ds);
    r.setOnClickListener(v->{
      final String[] lab={modeLabel("all"),modeLabel("contacts"),modeLabel("nobody")}; int ci=1; for(int i=0;i<MODES.length;i++) if(MODES[i].equals(cur)) ci=i;
      new AlertDialog.Builder(this).setTitle(title).setSingleChoiceItems(lab,ci,(d,i)->{ d.dismiss(); pk.on(MODES[i]); }).setNegativeButton(R.string.cancel,null).show(); });
    c.addView(r); }

  // ---------- account: change e-mail / password ----------
  EditText emailField(String hint){
    EditText e=new IncogEdit(this); e.setHint(hint); e.setSingleLine(true);
    e.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS); e.setTextColor(UI.TXT()); return e; }
  boolean emailOk(String s){ return s!=null&&s.matches("[^@\\s,;<>\"]+@[^@\\s,;<>\"]+\\.[^@\\s,;<>\"]{2,}"); }
  // ---------- recovery phrase management (QR view / create / rec_del) ----------
  void recoveryRow(){
    if(!Store.b("rec_done",false)){
      new AlertDialog.Builder(this).setTitle(Tx.s(this,"Фраза відновлення","Recovery phrase"))
        .setMessage(Tx.s(this,"Створити фразу зараз? Вона замінить пароль для входу.","Create the phrase now? It will replace the password for signing in."))
        .setPositiveButton(Tx.s(this,"Створити","Create"),(d,w)->startActivity(new Intent(this,LoginActivity.class).putExtra("rec","create")))
        .setNegativeButton(R.string.cancel,null).show();
      return;
    }
    String[] o={Tx.s(this,"Показати QR-код фрази","Show phrase QR code"),Tx.s(this,"Видалити фразу відновлення","Delete recovery phrase")};
    new AlertDialog.Builder(this).setTitle(Tx.s(this,"Фраза відновлення","Recovery phrase")).setItems(o,(d,i)->{ if(i==0) askPhraseForQr(); else askPhraseForDelete(); })
      .setNegativeButton(R.string.cancel,null).show();
  }

  EditText phraseInput(){
    EditText e=new IncogEdit(this); e.setSingleLine(false); e.setMinLines(3); e.setGravity(Gravity.TOP);
    e.setHint(Tx.s(this,"12 або 24 слова через пробіл","12 or 24 words separated by spaces"));
    e.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE|android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
    return e;
  }

  void askPhraseForQr(){
    LinearLayout box=dlgBox();
    box.addView(UI.tv(this,Tx.s(this,"Введіть фразу, щоб показати її QR-код. Він безстроковий і дає повний доступ до акаунта.","Enter the phrase to show its QR code. It never expires and gives full access to the account."),14,UI.GRAY,false));
    final EditText e=phraseInput(); box.addView(e);
    new AlertDialog.Builder(this).setTitle(Tx.s(this,"QR-код фрази","Phrase QR code")).setView(box)
      .setPositiveButton("OK",(d,w)->{
        String p=Recovery.normalize(e.getText().toString());
        if(Recovery.check(p)!=Recovery.OK){ Toast.makeText(this,Tx.s(this,"Неправильна фраза.","Invalid phrase."),Toast.LENGTH_LONG).show(); return; }
        showRecoveryQr(p);
      }).setNegativeButton(R.string.cancel,null).show();
  }

  void showRecoveryQr(final String phrase){
    try{
      LinearLayout box=new LinearLayout(this); box.setOrientation(LinearLayout.VERTICAL); int p=UI.dp(this,16); box.setPadding(p,p,p,p);
      ImageView iv=new ImageView(this); iv.setImageBitmap(Qr.bmp(phrase,700)); iv.setBackgroundColor(Color.WHITE); iv.setPadding(p/2,p/2,p/2,p/2);
      box.addView(iv,new LinearLayout.LayoutParams(-1,UI.dp(this,300)));
      box.addView(UI.tv(this,Tx.s(this,"Нікому не показуйте цей QR-код. Його можна зберегти як скріншот.","Never show this QR code to anyone. You can save it as a screenshot."),14,0xFFFF6B6B,true));
      new AlertDialog.Builder(this).setTitle(Tx.s(this,"Фраза відновлення","Recovery phrase")).setView(box).setPositiveButton("OK",null).show();
    }catch(Exception e){ Toast.makeText(this,R.string.nx_net,Toast.LENGTH_LONG).show(); }
  }

  void askPhraseForDelete(){
    LinearLayout box=dlgBox();
    box.addView(UI.tv(this,Tx.s(this,"Видалення фрази вимикає вхід без пароля для цього акаунта. Щоб підтвердити, введіть фразу, а потім код з пошти або backup-код.","Deleting the phrase disables passwordless sign-in for this account. To confirm, enter the phrase, then an e-mail code or a backup code."),14,UI.GRAY,false));
    final EditText e=phraseInput(); box.addView(e);
    new AlertDialog.Builder(this).setTitle(Tx.s(this,"Видалити фразу","Delete phrase")).setView(box)
      .setPositiveButton(Tx.s(this,"Далі","Next"),(d,w)->{
        String p=Recovery.normalize(e.getText().toString());
        if(Recovery.check(p)!=Recovery.OK){ Toast.makeText(this,Tx.s(this,"Неправильна фраза.","Invalid phrase."),Toast.LENGTH_LONG).show(); return; }
        beginDeleteRecovery(p);
      }).setNegativeButton(R.string.cancel,null).show();
  }

  void beginDeleteRecovery(final String phrase){
    Toast.makeText(this,"…",Toast.LENGTH_SHORT).show();
    new Thread(() -> { try{
      Recovery.Keys k=Recovery.derive(phrase);
      JSONObject r=null;
      try{ r=Conn.rpc(new JSONObject(Recovery.beginRequest(k,"del"))); }catch(Exception ex){}
      if(r==null||!r.optBoolean("ok")){ k.wipe(); final String er=r==null?"":r.optString("err",""); runOnUiThread(()->Toast.makeText(this,"rate".equals(er)?Tx.s(this,"Занадто багато спроб.","Too many attempts."):getString(R.string.nx_net),Toast.LENGTH_LONG).show()); return; }
      long ver=r.optLong("version",0); String b64=r.optString("blob","");
      if(ver<=0||b64.isEmpty()){ k.wipe(); runOnUiThread(()->{ Store.pb("rec_done",false); Store.p.edit().putBoolean("rv_on",false).apply(); Toast.makeText(this,Tx.s(this,"Фраза не налаштована.","The phrase is not set up."),Toast.LENGTH_LONG).show(); build(); }); return; }
      final String flow=r.getString("flow"), nonce=r.optString("nonce",""); final Recovery.ExportAccount acc;
      try{ acc=Recovery.accountFromBlob(Recovery.unBlobB64(b64),k); }catch(Exception ex){ k.wipe(); runOnUiThread(()->Toast.makeText(this,Tx.s(this,"Не вдалося перевірити фразу.","Could not verify the phrase."),Toast.LENGTH_LONG).show()); return; }
      k.wipe();
      if(!r.optBoolean("twofa",true)){
        new Thread(() -> { JSONObject d=null; try{ d=Conn.rpc(new JSONObject(Recovery.delRequest(acc.key,acc.id,flow,nonce,""))); }catch(Exception ex){}
          final boolean ok=d!=null&&d.optBoolean("ok");
          runOnUiThread(()->{ if(ok){ Store.pb("rec_done",false); Store.p.edit().putBoolean("rv_on",false).putBoolean("rv_had",true).putLong("tfa_off",0).apply(); Toast.makeText(this,Tx.s(this,"Фразу відновлення видалено.","The recovery phrase was deleted."),Toast.LENGTH_LONG).show(); build(); }
            else Toast.makeText(this,R.string.nx_net,Toast.LENGTH_LONG).show(); }); }).start();
        return;
      }
      runOnUiThread(()->askDeleteCode(acc,flow,nonce));
    }catch(Exception ex){ runOnUiThread(()->Toast.makeText(this,R.string.nx_net,Toast.LENGTH_LONG).show()); } }).start();
  }

  void askDeleteCode(final Recovery.ExportAccount acc,final String flow,final String nonce){
    LinearLayout box=dlgBox();
    box.addView(UI.tv(this,Tx.s(this,"Введіть 6-значний код з пошти або 10-символьний backup-код.","Enter the 6-digit e-mail code or the 10-character backup code."),14,UI.GRAY,false));
    final EditText code=new IncogEdit(this); code.setSingleLine(true); code.setHint(Tx.s(this,"Код","Code")); box.addView(code);
    new AlertDialog.Builder(this).setTitle(Tx.s(this,"Підтвердження","Confirmation")).setView(box)
      .setPositiveButton("OK",(d,w)->{
        final String c=Recovery.cleanCode(code.getText().toString());
        if(!c.matches("[0-9]{6}")&&!c.matches("[0-9a-fA-F]{10}")){ Toast.makeText(this,Tx.s(this,"Неправильний код.","Invalid code."),Toast.LENGTH_LONG).show(); return; }
        new Thread(() -> { JSONObject r=null; try{ r=Conn.rpc(new JSONObject(Recovery.delRequest(acc.key,acc.id,flow,nonce,c))); }catch(Exception ex){}
          final boolean ok=r!=null&&r.optBoolean("ok"); final String er=r==null?"":r.optString("err","");
          runOnUiThread(()->{ if(ok){ Store.pb("rec_done",false); Store.p.edit().putBoolean("rv_on",false).putBoolean("rv_had",true).putLong("tfa_off",0).apply(); Toast.makeText(this,Tx.s(this,"Фразу відновлення видалено.","The recovery phrase was deleted."),Toast.LENGTH_LONG).show(); build(); }
            else Toast.makeText(this,"code".equals(er)||"expired".equals(er)||"tries".equals(er)?Tx.s(this,"Код не підійшов.","The code did not match."):getString(R.string.nx_net),Toast.LENGTH_LONG).show(); }); }).start();
      }).setNegativeButton(R.string.cancel,null).show();
  }

  // ---------- delayed 2FA disable (7 days, cancel from a trusted device) ----------
  void twofaRow(LinearLayout c){
    boolean on=Store.b("twofa",true); long off=Store.p.getLong("tfa_off",0), now=System.currentTimeMillis()/1000L;
    LinearLayout r=new LinearLayout(this); r.setOrientation(LinearLayout.VERTICAL); r.setPadding(0,UI.dp(this,14),0,UI.dp(this,14));
    r.addView(UI.tv(this,"⏱  "+Tx.s(this,"Двоетапний вхід","Two-step sign-in"),18,UI.TXT(),false));
    if(!on){
      r.addView(UI.tv(this,Tx.s(this,"2FA вимкнено · вхід лише за фразою","2FA is off · phrase-only sign-in"),15,UI.GRAY,false));
      r.setOnClickListener(v->Toast.makeText(this,Tx.s(this,"2FA вимкнено. Щоб увімкнути знову, видаліть і створіть фразу заново.","2FA is off. To enable it again, delete and recreate the phrase."),Toast.LENGTH_LONG).show());
    } else if(off>now){
      long days=Math.max(1,(off-now+86399)/86400);
      r.addView(UI.tv(this,Tx.s(this,"Вимкнеться через ","Turns off in ")+days+Tx.s(this," дн. · торкніться, щоб скасувати"," d · tap to cancel"),15,0xFFFFB74D,false));
      r.setOnClickListener(v->new AlertDialog.Builder(this).setTitle(Tx.s(this,"Скасувати вимкнення 2FA?","Cancel 2FA disable?"))
        .setPositiveButton(Tx.s(this,"Скасувати вимкнення","Cancel disable"),(d,w)->twofaOffCancel()).setNegativeButton(R.string.cancel,null).show());
    } else {
      r.addView(UI.tv(this,Tx.s(this,"Вимкнути через 7 днів…","Turn off in 7 days…"),15,UI.ACC,false));
      r.setOnClickListener(v->new AlertDialog.Builder(this).setTitle(Tx.s(this,"Вимкнути 2FA?","Turn off 2FA?"))
        .setMessage(Tx.s(this,"2FA вимкнеться через 7 днів. Ми надішлемо лист із кодом; таймер можна скасувати на будь-якому довіреному пристрої.","2FA will turn off in 7 days. We will e-mail a code; the timer can be cancelled on any trusted device."))
        .setPositiveButton(Tx.s(this,"Продовжити","Continue"),(d,w)->twofaOffRequest()).setNegativeButton(R.string.cancel,null).show());
    }
    c.addView(r);
  }
  void twofaOffRequest(){
    Toast.makeText(this,"…",Toast.LENGTH_SHORT).show();
    new Thread(() -> { JSONObject r=null; try{ r=Conn.call(new JSONObject().put("op","twofa_off_req"),20000); }catch(Exception ex){}
      final JSONObject rr=r;
      runOnUiThread(() -> {
        if(rr==null||!rr.optBoolean("ok")){
          String er=rr==null?"":rr.optString("err","");
          String msg="off".equals(er)?Tx.s(this,"2FA вже вимкнено.","2FA is already off."):"no".equals(er)?Tx.s(this,"Спочатку налаштуйте фразу.","Set up the phrase first."):"rate".equals(er)?Tx.s(this,"Занадто багато спроб.","Too many attempts."):getString(R.string.nx_net);
          Toast.makeText(this,msg,Toast.LENGTH_LONG).show();
          if("off".equals(er)){ Store.pb("twofa",false); Store.p.edit().putLong("tfa_off",0).apply(); build(); }
          return; }
        twofaOffCode(rr.optString("flow","")); });
    }).start();
  }
  void twofaOffCode(final String flow){
    LinearLayout box=dlgBox();
    box.addView(UI.tv(this,Tx.s(this,"Введіть 6-значний код з листа або 10-символьний backup-код.","Enter the 6-digit e-mail code or the 10-character backup code."),14,UI.GRAY,false));
    final EditText code=new IncogEdit(this); code.setSingleLine(true); code.setHint(Tx.s(this,"Код","Code")); box.addView(code);
    new AlertDialog.Builder(this).setTitle(Tx.s(this,"Підтвердження","Confirmation")).setView(box)
      .setPositiveButton("OK",(d,w)->{
        final String c=Recovery.cleanCode(code.getText().toString());
        if(!c.matches("[0-9]{6}")&&!c.matches("[0-9a-fA-F]{10}")){ Toast.makeText(this,Tx.s(this,"Неправильний код.","Invalid code."),Toast.LENGTH_LONG).show(); return; }
        new Thread(() -> { JSONObject r=null; try{ r=Conn.call(new JSONObject().put("op","twofa_off_confirm").put("flow",flow).put("code",c),20000); }catch(Exception ex){}
          final JSONObject rr=r;
          runOnUiThread(() -> { if(rr!=null&&rr.optBoolean("ok")){ long dl=rr.optLong("deadline",0); Store.p.edit().putLong("tfa_off",dl).apply(); Toast.makeText(this,Tx.s(this,"2FA вимкнеться через 7 днів.","2FA will turn off in 7 days."),Toast.LENGTH_LONG).show(); build(); }
            else { String er=rr==null?"":rr.optString("err",""); Toast.makeText(this,"code".equals(er)||"expired".equals(er)||"tries".equals(er)?Tx.s(this,"Код не підійшов.","The code did not match."):"rate".equals(er)?Tx.s(this,"Занадто багато спроб.","Too many attempts."):getString(R.string.nx_net),Toast.LENGTH_LONG).show(); } }); }).start();
      }).setNegativeButton(R.string.cancel,null).show();
  }
  void twofaOffCancel(){
    new Thread(() -> { JSONObject r=null; try{ r=Conn.call(new JSONObject().put("op","twofa_off_cancel"),20000); }catch(Exception ex){}
      final boolean ok=r!=null&&r.optBoolean("ok");
      runOnUiThread(() -> { if(ok){ Store.p.edit().putLong("tfa_off",0).apply(); Toast.makeText(this,Tx.s(this,"Вимкнення 2FA скасовано.","2FA disable cancelled."),Toast.LENGTH_LONG).show(); build(); }
        else Toast.makeText(this,R.string.nx_net,Toast.LENGTH_LONG).show(); }); }).start();
  }

  void changeEmailDialog(){
    if(Store.isLinked()){ Toast.makeText(this,R.string.email_busy,Toast.LENGTH_SHORT).show(); return; }
    LinearLayout box=dlgBox();
    final EditText oe=emailField(getString(R.string.email_current)); oe.setText(Store.s("email","")); box.addView(oe);
    final EditText op=pwField(getString(R.string.nx_password)); box.addView(op);
    final EditText ne=emailField(getString(R.string.email_new)); box.addView(ne);
    final EditText np=pwField(getString(R.string.nx_password_new)); box.addView(np);
    box.addView(UI.tv(this,getString(R.string.change_email_desc),14,UI.GRAY,false));
    final AlertDialog dlg=new AlertDialog.Builder(this).setTitle(R.string.change_email).setView(box).setPositiveButton("OK",null).setNegativeButton(R.string.cancel,null).create();
    dlg.show();
    dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
      final String oldE=oe.getText().toString().trim().toLowerCase(java.util.Locale.ROOT), oldP=op.getText().toString();
      final String newE=ne.getText().toString().trim().toLowerCase(java.util.Locale.ROOT), newP=np.getText().toString();
      if(!emailOk(oldE)||!emailOk(newE)){ Toast.makeText(this,R.string.nx_email_bad,Toast.LENGTH_SHORT).show(); return; }
      if(oldP.length()<8||newP.length()<8){ Toast.makeText(this,R.string.nx_pw_short,Toast.LENGTH_SHORT).show(); return; }
      dlg.dismiss();
      if(newE.equals(oldE)){ changePassword(oldE,oldP,newP); return; }
      new AlertDialog.Builder(this).setTitle(R.string.change_email).setMessage(R.string.email_change_warn)
        .setPositiveButton(R.string.change_email,(d,w)->changeEmail(oldE,oldP,newE,newP))
        .setNegativeButton(R.string.cancel,null).show();
    });
  }
  void changePassword(final String email,final String oldPw,final String newPw){
    Toast.makeText(this,"…",Toast.LENGTH_SHORT).show();
    new Thread(() -> {
      org.json.JSONObject r=null;
      try{ r=Conn.call(new org.json.JSONObject().put("op","change_pw").put("pwk",Auth.pwk(email,oldPw)).put("npwk",Auth.pwk(email,newPw)),20000); }catch(Exception e){}
      final boolean ok=r!=null&&r.optBoolean("ok"); final String err=r==null?"":r.optString("err","");
      runOnUiThread(() -> {
        if(ok){ try{ DriveBackup.setKey(newPw); }catch(Exception e){}
          Toast.makeText(this,R.string.email_changed,Toast.LENGTH_LONG).show(); }
        else Toast.makeText(this,err.equals("pw")?R.string.email_wrong:R.string.nx_net,Toast.LENGTH_LONG).show();
      });
    }).start();
  }
  void emailRecovery(){ Auth.changingEmail=false; try{ Auth.setToken(""); }catch(Exception e){} Net.resume(); Auth.openLogin(); }
  void changeEmail(final String oldE,final String oldPw,final String newE,final String newPw){
    Toast.makeText(this,"…",Toast.LENGTH_SHORT).show();
    Auth.changingEmail=true;
    new Thread(() -> {
      boolean deleted=false;
      try{
        long ts=System.currentTimeMillis();
        String sig=Crypto.b64(Crypto.sign(Store.signPriv(),Crypto.u8("nx-reg|"+Store.id()+"|"+ts)));
        org.json.JSONObject probe=Conn.rpc(new org.json.JSONObject().put("op","reg1").put("email",newE).put("pwk",Auth.pwk(newE,newPw))
          .put("id",Store.id()).put("sp",Store.sp()).put("dh",Crypto.b64(Store.dhPub())).put("dt",Store.dhTs())
          .put("name",Store.name()).put("device",DevSec.devName()).put("ts",ts).put("sig",sig));
        String pe=probe.optString("err","");
        if(!probe.optBoolean("ok")&&!pe.equals("idtaken")){
          Auth.changingEmail=false;
          runOnUiThread(() -> Toast.makeText(this,pe.equals("exists")?R.string.email_exists:pe.equals("rate")?R.string.email_busy:R.string.nx_net,Toast.LENGTH_LONG).show());
          return;
        }
        Net.pause();
        try{ stopService(new Intent(this,NetService.class)); }catch(Exception e){}
        try{ Thread.sleep(350); }catch(Exception e){}
        org.json.JSONObject del=null;
        try{ del=Conn.rpcAs(Auth.token(),new org.json.JSONObject().put("op","delete_account").put("pwk",Auth.pwk(oldE,oldPw))); }catch(Exception e){}
        if(del!=null&&!del.optBoolean("ok")){
          Auth.changingEmail=false;
          final String de=del.optString("err","");
          runOnUiThread(() -> Toast.makeText(this,de.equals("pw")?R.string.email_wrong:R.string.nx_net,Toast.LENGTH_LONG).show());
          Net.resume(); try{ startForegroundService(new Intent(this,NetService.class)); }catch(Exception e){}
          return;
        }
        deleted=true;
        long ts2=System.currentTimeMillis();
        String sig2=Crypto.b64(Crypto.sign(Store.signPriv(),Crypto.u8("nx-reg|"+Store.id()+"|"+ts2)));
        org.json.JSONObject reg=Conn.rpc(new org.json.JSONObject().put("op","reg1").put("email",newE).put("pwk",Auth.pwk(newE,newPw))
          .put("id",Store.id()).put("sp",Store.sp()).put("dh",Crypto.b64(Store.dhPub())).put("dt",Store.dhTs())
          .put("name",Store.name()).put("device",DevSec.devName()).put("ts",ts2).put("sig",sig2));
        if(reg==null||!reg.optBoolean("ok")){
          Auth.changingEmail=false;
          final String re=reg==null?"":reg.optString("err","");
          runOnUiThread(() -> {
            Toast.makeText(this,re.equals("exists")?R.string.email_exists:R.string.nx_net,Toast.LENGTH_LONG).show();
            emailRecovery();
          });
          return;
        }
        final String flow=reg.getString("flow");
        runOnUiThread(() -> askEmailCode(flow,newE,newPw));
      }catch(Exception e){
        Auth.changingEmail=false;
        final boolean wasDeleted=deleted;
        runOnUiThread(() -> { Toast.makeText(this,R.string.nx_net,Toast.LENGTH_LONG).show();
          if(wasDeleted) emailRecovery(); else { Net.resume(); try{ startForegroundService(new Intent(this,NetService.class)); }catch(Exception x){} } });
      }
    }).start();
  }
  void askEmailCode(final String flow,final String newEmail,final String newPw){
    LinearLayout box=dlgBox(); box.addView(UI.tv(this,getString(R.string.email_code_sent),14,UI.GRAY,false));
    final EditText code=new IncogEdit(this); code.setHint(getString(R.string.email_code)); code.setSingleLine(true);
    code.setInputType(android.text.InputType.TYPE_CLASS_NUMBER); code.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(6)}); box.addView(code);
    final AlertDialog dlg=new AlertDialog.Builder(this).setTitle(R.string.email_code).setView(box).setPositiveButton("OK",null)
      .setNegativeButton(R.string.cancel,(d,w)->{ d.dismiss(); emailRecovery(); }).create();
    dlg.setCancelable(false);
    dlg.show();
    dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
      final String c=code.getText().toString().trim(); if(c.length()!=6){ Toast.makeText(this,R.string.nx_code_bad,Toast.LENGTH_SHORT).show(); return; }
      new Thread(() -> {
        org.json.JSONObject r=null;
        try{ r=Conn.rpc(new org.json.JSONObject().put("op","reg2").put("flow",flow).put("code",c).put("device",DevSec.devName())); }catch(Exception e){}
        if(r!=null&&r.optBoolean("ok")){
          String tok=r.optString("token",""); if(!tok.isEmpty()) Auth.setToken(tok);
          Store.ps("email",newEmail);
          try{ DriveBackup.setKey(newPw); }catch(Exception e){}
          Auth.changingEmail=false; Net.resume();
          runOnUiThread(() -> { dlg.dismiss(); Toast.makeText(this,R.string.email_changed,Toast.LENGTH_LONG).show();
            startActivity(new Intent(this,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TASK)); finish(); });
        } else {
          final String e=r==null?"":r.optString("err","");
          if(e.equals("expired")||e.equals("tries")){ runOnUiThread(() -> { dlg.dismiss(); emailRecovery(); }); }
          else runOnUiThread(() -> Toast.makeText(this,R.string.nx_code_bad,Toast.LENGTH_SHORT).show());
        }
      }).start();
    });
  }

  // ---------- passcode ----------
  String autoLabel(){
    int[] a=Lock.AUTO; int[] res={R.string.lock_a0,R.string.lock_a1,R.string.lock_a2,R.string.lock_a3,R.string.lock_a4};
    for(int i=0;i<a.length;i++) if(a[i]==Lock.autoSec()) return getString(R.string.lock_auto)+": "+getString(res[i]);
    return getString(R.string.lock_auto)+": "+Lock.autoSec()+" s"; }
  EditText pinField(String hint){
    EditText e=new IncogEdit(this); e.setHint(hint); e.setSingleLine(true);
    e.setInputType(android.text.InputType.TYPE_CLASS_NUMBER|android.text.InputType.TYPE_NUMBER_VARIATION_PASSWORD);
    e.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(Lock.MAX)}); return e; }
  LinearLayout dlgBox(){ LinearLayout box=new LinearLayout(this); box.setOrientation(LinearLayout.VERTICAL); int p=UI.dp(this,20); box.setPadding(p,p,p,p); return box; }
  void pinMenu(){
    if(!Lock.enabled()){ setPinDialog(false); return; }
    String[] o={getString(R.string.lock_change),autoLabel(),getString(R.string.lock_turn_off)};
    new AlertDialog.Builder(this).setTitle(R.string.lock_title).setItems(o,(d,i)->{
      if(i==0) askPin(()->setPinDialog(true));
      else if(i==1) autoDialog();
      else askPin(()->{ Lock.clear(); Toast.makeText(this,"✓",Toast.LENGTH_SHORT).show(); build(); });
    }).show(); }
  void askPin(final Runnable ok){
    final EditText e=pinField(getString(R.string.lock_current)); LinearLayout box=dlgBox(); box.addView(e);
    new AlertDialog.Builder(this).setTitle(R.string.lock_current).setView(box)
      .setPositiveButton("OK",(d,w)->{ if(Lock.check(e.getText().toString().trim())) ok.run(); else Toast.makeText(this,R.string.lock_wrong,Toast.LENGTH_SHORT).show(); })
      .setNegativeButton(R.string.cancel,null).show(); }
  void setPinDialog(final boolean change){
    LinearLayout box=dlgBox();
    final EditText n1=pinField(getString(R.string.lock_new)), n2=pinField(getString(R.string.lock_repeat)); box.addView(n1); box.addView(n2);
    TextView w=UI.tv(this,getString(R.string.lock_warn),14,UI.GRAY,false); w.setPadding(0,UI.dp(this,12),0,0); box.addView(w);
    final AlertDialog dlg=new AlertDialog.Builder(this).setTitle(change?R.string.lock_change:R.string.lock_title).setView(box)
      .setPositiveButton("OK",null).setNegativeButton(R.string.cancel,null).create();
    dlg.show();
    dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
      String a=n1.getText().toString().trim(), b=n2.getText().toString().trim();
      if(!Lock.validFormat(a)){ Toast.makeText(this,R.string.lock_short,Toast.LENGTH_SHORT).show(); return; }
      if(!a.equals(b)){ Toast.makeText(this,R.string.lock_mismatch,Toast.LENGTH_SHORT).show(); return; }
      try{ Lock.set(a); }catch(Exception ex){ Toast.makeText(this,"✗",Toast.LENGTH_SHORT).show(); return; }
      getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE);
      dlg.dismiss(); Toast.makeText(this,"✓",Toast.LENGTH_SHORT).show(); build(); }); }
  void autoDialog(){
    int[] res={R.string.lock_a0,R.string.lock_a1,R.string.lock_a2,R.string.lock_a3,R.string.lock_a4}; String[] lab=new String[res.length]; int cur=1;
    for(int i=0;i<res.length;i++){ lab[i]=getString(res[i]); if(Lock.AUTO[i]==Lock.autoSec()) cur=i; }
    new AlertDialog.Builder(this).setTitle(R.string.lock_auto).setSingleChoiceItems(lab,cur,(d,i)->{ Store.pi("pin_auto",Lock.AUTO[i]); d.dismiss(); build(); })
      .setNegativeButton(R.string.cancel,null).show(); }

  void page(String pg){ startActivity(new Intent(this,PageActivity.class).putExtra("p",pg)); }

  // ---------- storage: cache like Telegram / Signal ----------
  long dirSize(File f){
    if(f==null||!f.exists()) return 0;
    if(f.isFile()) return f.length();
    long n=0; File[] fs=f.listFiles(); if(fs!=null) for(File x:fs) n+=dirSize(x);
    return n; }
  void clearDir(File f){
    if(f==null) return; File[] fs=f.listFiles(); if(fs==null) return;
    for(File x:fs){ if(x.isDirectory()) clearDir(x); x.delete(); } }
  String size(long b){ return android.text.format.Formatter.formatShortFileSize(this,b); }
  void storage(LinearLayout c){
    final long cache=dirSize(getCacheDir());
    final long media=dirSize(new File(getFilesDir(),"media"));
    c.addView(UI.tv(this,"🗂  "+getString(R.string.cache),20,UI.TXT(),true));
    c.addView(UI.tv(this,size(cache),26,UI.ACC,true));
    Button clear=UI.btn(this,getString(R.string.clear_cache),true);
    clear.setOnClickListener(v->{ clearDir(getCacheDir()); UI.AVC.evictAll(); Toast.makeText(this,R.string.cache_cleared,Toast.LENGTH_SHORT).show(); build(); });
    c.addView(clear); c.addView(desc(getString(R.string.clear_cache_desc)));
    View dv=new View(this); dv.setBackgroundColor(0xFF2C2C2C); c.addView(dv,new LinearLayout.LayoutParams(-1,UI.dp(this,1)));
    c.addView(UI.tv(this,"📥  "+Tx.s(this,"Медіа","Media"),18,UI.TXT(),false));
    c.addView(UI.tv(this,size(media),15,UI.GRAY,false));
    c.addView(desc(Tx.s(this,"Отримані медіафайли зберігаються окремо й не видаляються під час очищення кешу.","Received media is stored separately and is not deleted by cache cleanup."))); }

  // ---------- devices: the account lives on ONE phone; moving it = encrypted file + erase the old phone ----------
  void devices(LinearLayout c){
    c.addView(UI.tv(this,"📱  "+android.os.Build.MANUFACTURER+" "+android.os.Build.MODEL,20,UI.TXT(),true));
    c.addView(UI.tv(this,"● "+getString(R.string.dev_this),15,UI.ACC,false));
    c.addView(desc(getString(R.string.dev_explain)));
    Button ex=UI.btn(this,"📤  "+getString(R.string.dev_move),true); ex.setOnClickListener(v->{ if(Lock.enabled()) askPin(this::exportDialog); else exportDialog(); });
    Button im=UI.btn(this,"📥  "+getString(R.string.dev_import),false); im.setOnClickListener(v->pickImp.launch("*/*"));
    Button er=UI.btn(this,getString(R.string.dev_signout),false); er.setTextColor(0xFFFF6B6B); er.setBackground(UI.ring(this,0xFFFF6B6B,30,2));
    er.setOnClickListener(v->new AlertDialog.Builder(this).setTitle(R.string.dev_signout).setMessage(R.string.dev_signout_warn)
      .setPositiveButton(R.string.lock_erase,(d,i)->{ Store.reset(); Net.kick(); startActivity(new Intent(this,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TASK)); })
      .setNegativeButton(R.string.cancel,null).show());
    c.addView(ex); c.addView(im); c.addView(er);
    if(!Store.isLinked()){
      final boolean recOn=Store.b("rec_done",false)||Store.p.getBoolean("rv_on",false);
      Button rc=UI.btn(this,"🔑  "+(recOn?Tx.s(this,"Керувати фразою відновлення","Manage recovery phrase"):Tx.s(this,"Створити фразу відновлення","Create recovery phrase")),false);
      rc.setOnClickListener(v->{ if(Lock.enabled()) askPin(this::recoveryRow); else recoveryRow(); });
      c.addView(rc);
      c.addView(desc(recOn
        ?Tx.s(this,"Фраза відновлення увімкнена. Тут можна показати QR-код або видалити фразу.","Recovery phrase is on. Show its QR code or delete the phrase here.")
        :Tx.s(this,"Фраза з 12 слів відновлює акаунт на новому телефоні без пароля. Сервер зберігає лише зашифровану копію.","A 12-word phrase restores the account on a new phone without the password. The server keeps only an encrypted copy.")));
    } }
  /** Privacy -> Active sessions (Telegram style): this device, "end all other sessions", new logins waiting for a decision, approved devices. */
  void sessions(){
    final java.text.DateFormat df=java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM,java.text.DateFormat.SHORT);
    // --- this device ---
    col.addView(secTitle(getString(R.string.ds_this_dev)));
    LinearLayout me=UI.card(this); me.addView(sessionRow("📱",android.os.Build.MANUFACTURER+" "+android.os.Build.MODEL,"● "+getString(R.string.ds_online),UI.ACC)); col.addView(me);
    if("new".equals(Store.s("ds_me",""))){ LinearLayout w=UI.card(this); w.addView(desc("⏳  "+getString(R.string.ds_wait))); col.addView(w); }
    // --- server connected sessions with GeoIP ---
    col.addView(secTitle(getString(R.string.sess_server_list)));
    final LinearLayout srvBox=new LinearLayout(this); srvBox.setOrientation(LinearLayout.VERTICAL); col.addView(srvBox);
    srvBox.addView(desc("…"));
    new Thread(() -> {
      org.json.JSONObject resp=null;
      try{ resp=Conn.call(new org.json.JSONObject().put("op","sess_list"),8000); }catch(Exception e){}
      final org.json.JSONArray arr=(resp!=null&&resp.optBoolean("ok"))?resp.optJSONArray("sessions"):null;
      runOnUiThread(() -> {
        srvBox.removeAllViews();
        if(arr==null){ srvBox.addView(desc(getString(R.string.nx_net))); return; }
        LinearLayout sc=UI.card(this);
        if(arr.length()==0) sc.addView(desc(getString(R.string.ds_none)));
        for(int i=0;i<arr.length();i++){
          final org.json.JSONObject s=arr.optJSONObject(i); if(s==null) continue;
          if(i>0){ View dv=new View(this); dv.setBackgroundColor(0xFF2C2C2C); sc.addView(dv,new LinearLayout.LayoutParams(-1,UI.dp(this,1))); }
          final String sid=s.optString("id",""), dev=s.optString("device","Device"), kind=s.optString("kind","app");
          String city=s.optString("city",""), country=s.optString("country",""), ipm=s.optString("ip","");
          boolean cur=s.optBoolean("current",false);
          long cr=s.optLong("created",0);
          String loc=(!city.isEmpty()&&!country.isEmpty())?(city+", "+country):(!city.isEmpty()?city:!country.isEmpty()?country:getString(R.string.sess_unknown_loc));
          if(!ipm.isEmpty()) loc+=" · "+ipm;
          String when=cr>0?df.format(new java.util.Date(cr)):"";
          String sub=(cur?(getString(R.string.sess_this_badge)+" · "):"")+loc+(when.isEmpty()?"":" · "+when);
          View row=sessionRow(kind.equals("dev")?"💻":"📱",dev.isEmpty()?"Device":dev,sub,cur?UI.ACC:UI.GRAY);
          if(!sid.isEmpty()) row.setOnClickListener(v->sessionMenu(row,dev,sid,cur));
          sc.addView(row);
        }
        srvBox.addView(sc);
      });
    }).start();
    // --- collect others ---
    org.json.JSONObject l=DevSec.list(); java.util.Iterator<String> it=l.keys();
    final java.util.List<String> pend=new java.util.ArrayList<>(), act=new java.util.ArrayList<>();
    while(it.hasNext()){ String d=it.next(); org.json.JSONObject o=l.optJSONObject(d); if(o==null) continue; String s=o.optString("s");
      if(s.equals("p")) pend.add(d); else if(s.equals("ok")) act.add(d); }
    java.util.Comparator<String> byTime=(x,y)->Long.compare(l.optJSONObject(y).optLong("t"),l.optJSONObject(x).optLong("t"));
    java.util.Collections.sort(pend,byTime); java.util.Collections.sort(act,byTime);
    // --- end all other sessions ---
    if(!pend.isEmpty()||!act.isEmpty()){
      Button all=UI.btn(this,"⛔  "+getString(R.string.ds_end_all),false); all.setTextColor(0xFFFF6B6B); all.setBackground(UI.ring(this,0xFFFF6B6B,30,2));
      all.setOnClickListener(v->new AlertDialog.Builder(this).setTitle(R.string.ds_end_all).setMessage(R.string.ds_end_all_q)
        .setPositiveButton(R.string.ds_end,(d,i)->{
          DevSec.endAll();
          new Thread(() -> { try{ Conn.call(new org.json.JSONObject().put("op","sess_end_others"),8000); Conn.ackAlert("all"); }catch(Exception e){} runOnUiThread(this::build); }).start();
        }).setNegativeButton(R.string.cancel,null).show());
      LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2); lp.topMargin=UI.dp(this,12); col.addView(all,lp);
      TextView ad=desc(getString(R.string.ds_end_all_d)); col.addView(ad); }
    // --- new logins waiting for a decision ---
    if(!pend.isEmpty()){
      col.addView(secTitle(getString(R.string.ds_new_logins)));
      LinearLayout pc=UI.card(this);
      for(int i=0;i<pend.size();i++){ final String d=pend.get(i); org.json.JSONObject o=l.optJSONObject(d);
        if(i>0){ View dv=new View(this); dv.setBackgroundColor(0xFF2C2C2C); pc.addView(dv,new LinearLayout.LayoutParams(-1,UI.dp(this,1))); }
        pc.addView(sessionRow("⚠️",o.optString("n"),"⏳ "+getString(R.string.ds_st_p)+" · "+df.format(new java.util.Date(o.optLong("t"))),0xFFFFB74D));
        Button ap=UI.btn(this,getString(R.string.ds_ok),true); ap.setOnClickListener(v->{ DevSec.decide(d,true); build(); }); pc.addView(ap);
        Button no=UI.btn(this,getString(R.string.ds_no),false); no.setTextColor(0xFFFF6B6B); no.setBackground(UI.ring(this,0xFFFF6B6B,30,2));
        no.setOnClickListener(v->{ DevSec.decide(d,false); build(); }); pc.addView(no); }
      col.addView(pc); }
    // --- approved (active) devices ---
    col.addView(secTitle(getString(R.string.ds_sessions)));
    LinearLayout ac=UI.card(this);
    if(act.isEmpty()) ac.addView(desc(getString(R.string.ds_none)));
    for(int i=0;i<act.size();i++){ final String d=act.get(i); final org.json.JSONObject o=l.optJSONObject(d);
      if(i>0){ View dv=new View(this); dv.setBackgroundColor(0xFF2C2C2C); ac.addView(dv,new LinearLayout.LayoutParams(-1,UI.dp(this,1))); }
      View r=sessionRow("📱",o.optString("n"),getString(R.string.ds_login)+" "+df.format(new java.util.Date(o.optLong("t"))),UI.GRAY);
      r.setOnClickListener(v->{
        PopupMenu pm=new PopupMenu(this,r);
        pm.getMenu().add(getString(R.string.session_delete));
        pm.setOnMenuItemClickListener(mi->{ DevSec.decide(d,false); build(); return true; });
        pm.show(); });
      ac.addView(r); }
    col.addView(ac);
    if(!act.isEmpty()) col.addView(desc(getString(R.string.ds_tap_hint)));
    col.addView(desc(getString(R.string.ds_limit))); }
  /** Small Telegram-style menu on a session row. */
  void sessionMenu(View anchor,final String name,final String sid,final boolean current){
    PopupMenu pm=new PopupMenu(this,anchor);
    pm.getMenu().add(getString(R.string.session_delete));
    pm.setOnMenuItemClickListener(it->{
      if(current) new AlertDialog.Builder(this).setTitle(name).setMessage(R.string.session_delete_q)
        .setPositiveButton(R.string.session_delete,(d,w)->deleteSession(sid,true))
        .setNegativeButton(R.string.cancel,null).show();
      else deleteSession(sid,false);
      return true; });
    pm.show(); }
  void deleteSession(final String sid,final boolean current){
    new Thread(() -> {
      org.json.JSONObject kr=null;
      try{ kr=Conn.call(new org.json.JSONObject().put("op","sess_del").put("id",sid),8000); }catch(Exception e){}
      final boolean ok=kr!=null&&kr.optBoolean("ok");
      runOnUiThread(() -> {
        Toast.makeText(this,ok?R.string.session_deleted:R.string.nx_net,Toast.LENGTH_SHORT).show();
        if(ok&&current) Auth.sessionLost(); else build(); });
    }).start(); }
  /** Privacy -> Linked devices: desktop apps / other phones that use this account at the same time. A new device shows up here as a request; approving it signs a certificate with my account key. */
  void linked(){
    col.addView(desc(getString(R.string.dev_desc)));
    final LinearLayout box=new LinearLayout(this); box.setOrientation(LinearLayout.VERTICAL); col.addView(box);
    box.addView(desc("…"));
    new Thread(() -> {
      final org.json.JSONArray pend=Devices.pending(), mine=Devices.mine();
      runOnUiThread(() -> {
        box.removeAllViews();
        if(pend==null||mine==null){ box.addView(desc(getString(R.string.nx_net))); return; }
        if(pend.length()>0){
          box.addView(secTitle(getString(R.string.dev_requests)));
          LinearLayout pc=UI.card(this);
          for(int i=0;i<pend.length();i++){ final org.json.JSONObject p=pend.optJSONObject(i); if(p==null) continue;
            pc.addView(sessionRow("🖥",p.optString("name","?"),"⏳ "+getString(R.string.dev_wait),0xFFFFB74D));
            Button ap=UI.btn(this,getString(R.string.ds_ok),true);
            ap.setOnClickListener(v->new Thread(() -> { final boolean ok=Devices.approve(p);
              runOnUiThread(() -> { Toast.makeText(this,ok?"✓":getString(R.string.nx_net),Toast.LENGTH_SHORT).show(); build(); }); }).start());
            pc.addView(ap); }
          box.addView(pc); box.addView(desc(getString(R.string.dev_expire))); }
        box.addView(secTitle(getString(R.string.dev_linked)));
        LinearLayout lc=UI.card(this);
        if(mine.length()==0) lc.addView(desc(getString(R.string.dev_none)));
        for(int i=0;i<mine.length();i++){ final org.json.JSONObject d=mine.optJSONObject(i); if(d==null) continue;
          if(i>0){ View dv=new View(this); dv.setBackgroundColor(0xFF2C2C2C); lc.addView(dv,new LinearLayout.LayoutParams(-1,UI.dp(this,1))); }
          View r=sessionRow("💻",d.optString("n","?"),"● "+getString(R.string.dev_linked_ok),UI.ACC);
          r.setOnClickListener(v->{
            PopupMenu pm=new PopupMenu(this,r);
            pm.getMenu().add(getString(R.string.session_delete));
            pm.setOnMenuItemClickListener(it->{ new Thread(() -> { Devices.remove(d.optString("id")); runOnUiThread(this::build); }).start(); return true; });
            pm.show(); });
          lc.addView(r); }
        box.addView(lc); }); }).start(); }
  TextView secTitle(String t){ TextView v=UI.tv(this,t,16,UI.ACC,true); v.setPadding(UI.dp(this,4),UI.dp(this,22),0,UI.dp(this,6)); return v; }
  /** One session line: round icon, device name, grey status line. */
  LinearLayout sessionRow(String icon,String name,String status,int statusColor){
    LinearLayout r=new LinearLayout(this); r.setOrientation(LinearLayout.HORIZONTAL); r.setGravity(Gravity.CENTER_VERTICAL); r.setPadding(0,UI.dp(this,12),0,UI.dp(this,12));
    TextView ic=UI.tv(this,icon,22,UI.TXT(),false); ic.setGravity(Gravity.CENTER);
    GradientDrawable g=new GradientDrawable(); g.setShape(GradientDrawable.OVAL); g.setColor(0xFF2A2A2A); ic.setBackground(g);
    LinearLayout.LayoutParams il=new LinearLayout.LayoutParams(UI.dp(this,46),UI.dp(this,46)); il.rightMargin=UI.dp(this,14); r.addView(ic,il);
    LinearLayout t=new LinearLayout(this); t.setOrientation(LinearLayout.VERTICAL);
    t.addView(UI.tv(this,name,18,UI.TXT(),true)); t.addView(UI.tv(this,status,14,statusColor,false));
    r.addView(t,new LinearLayout.LayoutParams(0,-2,1f)); return r; }
  EditText pwField(String hint){
    EditText e=new IncogEdit(this); e.setHint(hint); e.setSingleLine(true);
    e.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD); return e; }
  void exportDialog(){
    LinearLayout box=dlgBox(); box.addView(UI.tv(this,getString(R.string.dev_pw_info),14,UI.GRAY,false));
    final EditText a=pwField(getString(R.string.dev_pw)), b=pwField(getString(R.string.dev_pw2)); box.addView(a); box.addView(b);
    final AlertDialog dlg=new AlertDialog.Builder(this).setTitle(R.string.dev_move).setView(box).setPositiveButton("OK",null).setNegativeButton(R.string.cancel,null).create();
    dlg.show();
    dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
      final String p1=a.getText().toString(), p2=b.getText().toString();
      if(p1.length()<Transfer.MIN_PW){ Toast.makeText(this,R.string.dev_pw_short,Toast.LENGTH_SHORT).show(); return; }
      if(!p1.equals(p2)){ Toast.makeText(this,R.string.lock_mismatch,Toast.LENGTH_SHORT).show(); return; }
      dlg.dismiss(); Toast.makeText(this,"…",Toast.LENGTH_SHORT).show();
      new Thread(() -> { try{ final byte[] f=Transfer.export(p1);
        runOnUiThread(() -> { pendingExport=f;
          Intent it=new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/octet-stream").putExtra(Intent.EXTRA_TITLE,"lockq-account.lqx");
          startActivityForResult(it,REQ_EXPORT); });
      }catch(Exception ex){ runOnUiThread(() -> Toast.makeText(this,"✗",Toast.LENGTH_SHORT).show()); } }).start(); }); }
  @Override protected void onActivityResult(int rq,int rs,Intent data){
    super.onActivityResult(rq,rs,data);
    if(rq!=REQ_EXPORT) return;
    byte[] f=pendingExport; pendingExport=null;
    if(rs!=RESULT_OK||data==null||data.getData()==null||f==null) return;
    try{ java.io.OutputStream o=getContentResolver().openOutputStream(data.getData()); o.write(f); o.close();
      new AlertDialog.Builder(this).setTitle("✓").setMessage(R.string.dev_saved).setPositiveButton("OK",null).show();
    }catch(Exception ex){ Toast.makeText(this,"✗",Toast.LENGTH_SHORT).show(); } }
  void impPicked(Uri u){
    if(u==null) return;
    final byte[] data;
    try{ java.io.InputStream in=getContentResolver().openInputStream(u); java.io.ByteArrayOutputStream o=new java.io.ByteArrayOutputStream(); byte[] bf=new byte[8192]; int n;
      while((n=in.read(bf))>0){ o.write(bf,0,n); if(o.size()>60000000) throw new Exception("big"); } in.close(); data=o.toByteArray();
    }catch(Exception ex){ Toast.makeText(this,"✗",Toast.LENGTH_SHORT).show(); return; }
    LinearLayout box=dlgBox(); box.addView(UI.tv(this,getString(R.string.dev_import_warn),14,UI.GRAY,false));
    final EditText e=pwField(getString(R.string.dev_pw)); box.addView(e);
    new AlertDialog.Builder(this).setTitle(R.string.dev_import).setView(box).setPositiveButton("OK",(d,w)->{
      final String pw=e.getText().toString(); Toast.makeText(this,"…",Toast.LENGTH_SHORT).show();
      new Thread(() -> { try{ Transfer.imp(data,pw);
        runOnUiThread(() -> { Net.kick(); DevSec.announceLogin(); Toast.makeText(this,"✓",Toast.LENGTH_SHORT).show();
          startActivity(new Intent(this,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TASK)); });
      }catch(SecurityException ex){ runOnUiThread(() -> Toast.makeText(this,R.string.dev_pw_wrong,Toast.LENGTH_LONG).show());
      }catch(Exception ex){ runOnUiThread(() -> Toast.makeText(this,R.string.dev_bad_file,Toast.LENGTH_LONG).show()); } }).start(); })
      .setNegativeButton(R.string.cancel,null).show(); }

  /** FAQ: tap a question to show / hide its answer. */
  void faq(LinearLayout c){
    final int[] q={R.string.faq_q1,R.string.faq_q2,R.string.faq_q3,R.string.faq_q4,R.string.faq_q5,R.string.faq_q6,R.string.faq_q7,R.string.faq_q8,R.string.faq_q9,R.string.faq_q10,R.string.faq_q11,R.string.faq_q12};
    final int[] a={R.string.faq_a1,R.string.faq_a2,R.string.faq_a3,R.string.faq_a4,R.string.faq_a5,R.string.faq_a6,R.string.faq_a7,R.string.faq_a8,R.string.faq_a9,R.string.faq_a10,R.string.faq_a11,R.string.faq_a12};
    for(int i=0;i<q.length;i++){
      if(i>0){ View d=new View(this); d.setBackgroundColor(0xFF2C2C2C); c.addView(d,new LinearLayout.LayoutParams(-1,UI.dp(this,1))); }
      final String qt=getString(q[i]);
      final TextView qv=UI.tv(this,"▸  "+qt,19,UI.TXT(),true); qv.setPadding(0,UI.dp(this,18),0,UI.dp(this,18));
      final TextView av=UI.tv(this,getString(a[i]),17,UI.GRAY,false); av.setPadding(UI.dp(this,4),0,0,UI.dp(this,18)); av.setVisibility(View.GONE);
      qv.setOnClickListener(v->{ boolean open=av.getVisibility()==View.GONE; av.setVisibility(open?View.VISIBLE:View.GONE); qv.setText((open?"▾  ":"▸  ")+qt); });
      c.addView(qv); c.addView(av); } }

  void copy(String t){ ((ClipboardManager)getSystemService(Context.CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("Nortix Talk",t)); Toast.makeText(this,"✓",Toast.LENGTH_SHORT).show(); }
  /** Official channel owner tools: create / back up / restore the key that signs posts in the verified "Lockq" channel. */
  void dev(LinearLayout c){
    String osp=Store.s("osp","");
    String st=(Official.enabled()?"Official channel: ON":"Official channel: OFF (no key yet)")+"\n"+(Official.isOwner()?"Owner mode: ON – open the Nortix Talk chat and post.":"Owner mode: OFF")
      +"\n"+(Official.SP.isEmpty()?"Official.SP in the code is EMPTY: only this phone sees the channel.":"Official.SP is set: every install shows the channel.");
    c.addView(UI.tv(this,st,16,UI.TXT(),false));
    if(osp.isEmpty()){
      Button g=UI.btn(this,"Generate official key",true);
      g.setOnClickListener(v->{ try{ KeyPair k=Crypto.genEc(); Store.ps("osk",Crypto.b64(Crypto.rawPriv(k.getPrivate()))); Store.ps("osp",Crypto.b64(Crypto.rawPub(k.getPublic()))); build(); }catch(Exception e){} });
      c.addView(g);
    } else {
      TextView key=UI.tv(this,"Public key:\n"+osp,13,UI.GRAY,false); key.setTextIsSelectable(true); key.setPadding(0,UI.dp(this,12),0,0); c.addView(key);
      Button cp=UI.btn(this,"Copy public key (Official.SP)",true); cp.setOnClickListener(v->copy(osp)); c.addView(cp);
      Button bk=UI.btn(this,"Copy backup (SECRET!)",false); bk.setOnClickListener(v->copy(Store.s("osk","")+":"+osp)); c.addView(bk);
    }
    Button im=UI.btn(this,"Import backup",false); im.setOnClickListener(v->importKey()); c.addView(im);
    TextView how=UI.tv(this,"1. Generate the key.\n2. Copy the public key and paste it into Official.java (SP).\n3. Rebuild and update the app (same signature, data is kept).\n4. Keep the backup safe: it is the only way to post from another phone.",14,UI.GRAY,false);
    how.setPadding(0,UI.dp(this,14),0,0); c.addView(how); }
  void importKey(){
    final EditText e=new IncogEdit(this); e.setHint("private:public");
    new AlertDialog.Builder(this).setTitle("Import backup").setView(e).setPositiveButton("OK",(d,w)->{
      try{
        String[] p=e.getText().toString().trim().split(":"); if(p.length!=2) throw new Exception();
        PrivateKey pk=Crypto.privFrom(Crypto.unb64(p[0])); PublicKey pu=Crypto.pubFrom(Crypto.unb64(p[1]));
        byte[] t=Crypto.rnd(16); if(!Crypto.verify(pu,t,Crypto.sign(pk,t))) throw new Exception();
        Store.ps("osk",p[0]); Store.ps("osp",p[1]); build();
      }catch(Exception x){ Toast.makeText(this,"✗",Toast.LENGTH_SHORT).show(); } }).setNegativeButton(R.string.cancel,null).show(); }

  void updRoute(){
    if(routeTv==null) return;
    boolean net=Net.connected; int mp=Mesh.conns.size();
    String s=getString(R.string.internet)+": "+getString(net?R.string.connected:R.string.offline)+"\n"+getString(R.string.peers)+": "+mp+"\n"+getString(R.string.pending)+": "+Store.outbox().length();
    if(!net&&mp==0) s+="\n\n"+getString(R.string.no_route);
    routeTv.setText(s); }

  void partners(){
    BluetoothAdapter a=BluetoothAdapter.getDefaultAdapter(); final List<BluetoothDevice> ds=new ArrayList<>();
    try{ if(a!=null) ds.addAll(a.getBondedDevices()); }catch(Exception e){}
    if(ds.isEmpty()){ startActivity(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS)); return; }
    final Set<String> cur=new HashSet<>(Store.p.getStringSet("partners",new HashSet<String>()));
    String[] names=new String[ds.size()]; final boolean[] on=new boolean[ds.size()];
    for(int i=0;i<names.length;i++){ String n; try{ n=ds.get(i).getName(); }catch(Exception e){ n=null; } names[i]=(n==null?"?":n)+"  "+ds.get(i).getAddress(); on[i]=cur.contains(ds.get(i).getAddress()); }
    new AlertDialog.Builder(this).setTitle(R.string.mesh_partners).setMultiChoiceItems(names,on,(d,i,x)->{ on[i]=x; })
      .setPositiveButton("OK",(d,w)->{ Set<String> n=new HashSet<>(); for(int i=0;i<on.length;i++) if(on[i]) n.add(ds.get(i).getAddress()); Store.p.edit().putStringSet("partners",n).apply(); })
      .setNegativeButton(R.string.cancel,null).show(); }

  void titleStyleDialog(){
    final String[] nm={getString(R.string.ts_0),getString(R.string.ts_1),getString(R.string.ts_2),getString(R.string.ts_3),getString(R.string.ts_4),getString(R.string.ts_5),getString(R.string.ts_6),getString(R.string.ts_7)};
    final String app=getString(R.string.app_name); final int[] cur={Store.i("tstyle",0)};
    ArrayAdapter<String> ad=new ArrayAdapter<String>(this,android.R.layout.simple_list_item_single_choice,nm){
      @Override public View getView(int pos,View cv,android.view.ViewGroup par){
        TextView t=(TextView)super.getView(pos,cv,par); t.setText(app); UI.titleStyle(t,pos); t.setTextSize(22); return t; } };
    new AlertDialog.Builder(this).setTitle(R.string.title_style).setSingleChoiceItems(ad,cur[0],(d,i)->{
      Store.pi("tstyle",i); UI.rev++; d.dismiss(); recreate(); }).setNegativeButton(R.string.cancel,null).show(); }

  void setAccent(int col){
    Store.pi("acc",col|0xFF000000); UI.applyTheme(); ChatsWidget.updateAll(getApplicationContext()); recreate(); }
  void accentDialog(){
    final int[] v={Color.red(UI.ACC),Color.green(UI.ACC),Color.blue(UI.ACC)};
    LinearLayout box=new LinearLayout(this); box.setOrientation(LinearLayout.VERTICAL); int p=UI.dp(this,20); box.setPadding(p,p,p,p);
    final TextView prev=UI.tv(this,"●  Nortix Talk",30,UI.ACC,true); prev.setGravity(Gravity.CENTER); box.addView(prev);
    for(int k=0;k<3;k++){
      final int kk=k; SeekBar s=new SeekBar(this); s.setMax(255); s.setProgress(v[k]);
      s.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
        public void onProgressChanged(SeekBar x,int pr,boolean u){ v[kk]=pr; prev.setTextColor(Color.rgb(v[0],v[1],v[2])); }
        public void onStartTrackingTouch(SeekBar x){}
        public void onStopTrackingTouch(SeekBar x){} });
      box.addView(s); }
    new AlertDialog.Builder(this).setTitle(R.string.app_color).setView(box)
      .setPositiveButton("OK",(d,w)->setAccent(Color.rgb(v[0],v[1],v[2])))
      .setNegativeButton(R.string.cancel,null).show(); }

  /** Four full colour themes shown at the very top of Appearance: {bg, card, in, accent, bar}. */
  static final int[][] THEMES={
    {0xFF000000,0xFF1B1B1B,0xFF1E1E1E,0xFF30F196,0xFF000000},
    {0xFFF9F9F9,0xFFFFFFFF,0xFFF0F0F0,0xFF30F196,0xFFFFFFFF},
    {0xFF1A1C28,0xFF252734,0xFF3D4A5D,0xFF57C9FB,0xFF252734},
    {0xFFECFAFB,0xFFFBFFFF,0xFFB3EDF1,0xFF57C9FB,0xFFFBFFFF}};
  void applyThemePreset(int idx){
    int[] t=THEMES[idx];
    Look.resetAll(this);
    Store.pi("acc",t[3]|0xFF000000);
    Store.pi("c_bg",t[0]);
    Store.pi("c_card",t[1]);
    Store.pi("c_in",t[2]);
    Store.pi("c_bar",t[4]);
    UI.applyTheme();
    ChatsWidget.updateAll(getApplicationContext());
    recreate(); }
  void themePresets(final LinearLayout c){
    section(c,R.string.theme_title);
    final int[] names={R.string.theme_classic_dark,R.string.theme_classic_light,R.string.theme_ocean_dark,R.string.theme_ocean_light};
    for(int i=0;i<THEMES.length;i++){
      final int ix=i; final int[] t=THEMES[i];
      boolean sel=Store.i("acc",0)==(t[3]|0xFF000000)&&Store.i("c_bg",0)==t[0]&&Store.i("c_card",0)==t[1];
      LinearLayout row=new LinearLayout(this); row.setOrientation(LinearLayout.HORIZONTAL); row.setGravity(Gravity.CENTER_VERTICAL);
      row.setPadding(UI.dp(this,4),UI.dp(this,7),UI.dp(this,4),UI.dp(this,7));
      FrameLayout th=new FrameLayout(this); GradientDrawable tg=UI.rr(this,t[0],16); tg.setStroke(UI.dp(this,sel?3:1),sel?UI.ACC:0x33FFFFFF); th.setBackground(tg); th.setClipToOutline(true);
      View top=new View(this); top.setBackgroundColor(t[4]); FrameLayout.LayoutParams tlp=new FrameLayout.LayoutParams(-1,UI.dp(this,12),Gravity.TOP); th.addView(top,tlp);
      View in=new View(this); in.setBackground(UI.rr(this,t[2],9)); FrameLayout.LayoutParams ilp=new FrameLayout.LayoutParams(UI.dp(this,48),UI.dp(this,18),Gravity.BOTTOM|Gravity.START); ilp.setMargins(UI.dp(this,8),0,0,UI.dp(this,8)); th.addView(in,ilp);
      View out=new View(this); out.setBackground(UI.rr(this,t[3],9)); FrameLayout.LayoutParams olp=new FrameLayout.LayoutParams(UI.dp(this,34),UI.dp(this,16),Gravity.BOTTOM|Gravity.END); olp.setMargins(0,0,UI.dp(this,8),UI.dp(this,8)); th.addView(out,olp);
      LinearLayout.LayoutParams thlp=new LinearLayout.LayoutParams(UI.dp(this,104),UI.dp(this,62)); thlp.rightMargin=UI.dp(this,14); row.addView(th,thlp);
      TextView nm=UI.tv(this,getString(names[i]),18,UI.TXT(),true); row.addView(nm,new LinearLayout.LayoutParams(0,-2,1));
      if(sel){ TextView ck=UI.tv(this,"✓",18,UI.ACC,true); row.addView(ck); }
      row.setOnClickListener(v->applyThemePreset(ix));
      c.addView(row);
    }
  }

  Runnable pvRefresh;
  /** Settings → Appearance: live preview, text size 5–35, bubble size/shape, every colour, wallpaper. */
  void appearance(final LinearLayout c){
    final int dp8=UI.dp(this,8);
    themePresets(c);
    // ----- live preview -----
    final FrameLayout pvw=new FrameLayout(this); pvw.setClipChildren(true);
    LinearLayout.LayoutParams pl=new LinearLayout.LayoutParams(-1,UI.dp(this,190)); pl.topMargin=dp8; pl.bottomMargin=dp8; c.addView(pvw,pl);
    pvRefresh=()->{
      pvw.removeAllViews(); pvw.addView(Look.wall(this),new FrameLayout.LayoutParams(-1,-1));
      LinearLayout col=new LinearLayout(this); col.setOrientation(LinearLayout.VERTICAL); col.setGravity(Gravity.BOTTOM); col.setPadding(dp8,dp8,dp8,dp8);
      final int fs=Look.fs(), sm=Math.max(8,Math.round(fs*0.8f));
      for(int k=0;k<2;k++){ boolean out=k==1;
        LinearLayout row=new LinearLayout(this); row.setGravity(out?Gravity.END:Gravity.START); row.setPadding(0,UI.dp(this,2),0,UI.dp(this,2));
        LinearLayout b=new LinearLayout(this); b.setOrientation(LinearLayout.VERTICAL); b.setBackground(UI.rr(this,out?Look.out():Look.in(),Look.radius())); b.setPadding(Look.padH(this),Look.padV(this),Look.padH(this),Look.padV(this));
        int tc=out?Look.tOut():Look.tIn(); b.addView(UI.tv(this,getString(out?R.string.look_preview_out:R.string.look_preview_in),fs,tc,false));
        TextView mt=UI.tv(this,"12:05"+(out?"  ✓✓":""),Math.max(8,sm-1),tc,false); mt.setAlpha(0.7f); mt.setGravity(Gravity.END); b.addView(mt);
        LinearLayout.LayoutParams bl=new LinearLayout.LayoutParams(-2,-2); bl.setMargins(0,0,0,0); row.addView(b,bl); col.addView(row); }
      pvw.addView(col,new FrameLayout.LayoutParams(-1,-1)); };
    pvRefresh.run();
    // ----- accent colour -----
    TextView al=UI.tv(this,getString(R.string.app_color),16,UI.TXT(),true); al.setPadding(0,UI.dp(this,10),0,UI.dp(this,6)); c.addView(al);
    HorizontalScrollView hs=new HorizontalScrollView(this); hs.setHorizontalScrollBarEnabled(false); LinearLayout sw=new LinearLayout(this);
    for(final int col:UI.PRESETS){
      TextView d=new TextView(this); GradientDrawable g=new GradientDrawable(); g.setShape(GradientDrawable.OVAL); g.setColor(col);
      if(col==UI.ACC) g.setStroke(UI.dp(this,3),UI.WHITE);
      d.setBackground(g); d.setOnClickListener(v->setAccent(col));
      LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(UI.dp(this,38),UI.dp(this,38)); lp.rightMargin=UI.dp(this,10); sw.addView(d,lp); }
    hs.addView(sw); c.addView(hs);
    Button cu=UI.btn(this,getString(R.string.custom_color),false); cu.setOnClickListener(v->accentDialog()); c.addView(cu);
    Button ts=UI.btn(this,getString(R.string.title_style),false); ts.setOnClickListener(v->titleStyleDialog()); c.addView(ts);
    // ----- text and bubbles -----
    section(c,R.string.look_text_title);
    slider(c,getString(R.string.font_size),Look.FS_MIN,Look.FS_MAX,Look.fs(),"fs2");
    slider(c,getString(R.string.look_bubble_pad)+" %",Look.PAD_MIN,Look.PAD_MAX,Look.padPct(),"b_pad");
    slider(c,getString(R.string.look_radius)+" dp",Look.RAD_MIN,Look.RAD_MAX,Look.radius(),"b_rad");
    section(c,R.string.look_buttons);
    slider(c,getString(R.string.look_btn_size)+" %",Look.BTN_MIN,Look.BTN_MAX,Look.btnPct(),"btn_sz");
    LinearLayout br=new LinearLayout(this);
    Button minus=UI.btn(this,"−  "+getString(R.string.look_btn_smaller),false); minus.setLayoutParams(new LinearLayout.LayoutParams(0,UI.dp(this,52),1));
    Button plus=UI.btn(this,"+  "+getString(R.string.look_btn_bigger),true);
    LinearLayout.LayoutParams plp=new LinearLayout.LayoutParams(0,UI.dp(this,52),1); plp.leftMargin=UI.dp(this,10); plus.setLayoutParams(plp);
    minus.setOnClickListener(v->{ Store.pi("btn_sz",Look.clamp(Look.btnPct()-10,Look.BTN_MIN,Look.BTN_MAX)); recreate(); });
    plus.setOnClickListener(v->{ Store.pi("btn_sz",Look.clamp(Look.btnPct()+10,Look.BTN_MIN,Look.BTN_MAX)); recreate(); });
    br.addView(minus); br.addView(plus); c.addView(br);
    colorRow(c,getString(R.string.look_btn_color),"c_btn",0xFF333333);
    section(c,R.string.look_island);
    slider(c,getString(R.string.look_island_size)+" %",Look.BUB_MIN,Look.BUB_MAX,Look.bubPct(),"bub_sz");
    colorRow(c,getString(R.string.look_island_color),"c_bub",0xFF1E1E1E);
    // ----- colours -----
    section(c,R.string.look_colors);
    colorRow(c,getString(R.string.look_c_out),"c_out",UI.ACC); colorRow(c,getString(R.string.look_c_in),"c_in",UI.DIN);
    colorRow(c,getString(R.string.look_t_out),"c_tout",Look.tOut()); colorRow(c,getString(R.string.look_t_in),"c_tin",Look.tIn());
    colorRow(c,getString(R.string.look_c_bg),"c_bg",UI.DBG); colorRow(c,getString(R.string.look_c_card),"c_card",UI.DCARD); colorRow(c,getString(R.string.look_c_bar),"c_bar",0xE6000000);
    colorRow(c,getString(R.string.look_c_online),"c_online",Look.ONLINE_DEF);
    // ----- wallpaper -----
    section(c,R.string.look_wall_title);
    HorizontalScrollView wh=new HorizontalScrollView(this); wh.setHorizontalScrollBarEnabled(false); LinearLayout wl=new LinearLayout(this);
    for(int i=0;i<Look.WALLS.length;i++){ final int ix=i; int[] w=Look.WALLS[i];
      View d=new View(this); GradientDrawable g=new GradientDrawable(GradientDrawable.Orientation.TL_BR,new int[]{w[0],w[1]}); g.setShape(GradientDrawable.OVAL); g.setStroke(UI.dp(this,1),0xFF555555); d.setBackground(g);
      d.setOnClickListener(v->{ Look.setWallPreset(ix); pvRefresh.run(); });
      LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(UI.dp(this,44),UI.dp(this,44)); lp.rightMargin=UI.dp(this,10); wl.addView(d,lp); }
    wh.addView(wl); c.addView(wh);
    colorRow(c,getString(R.string.look_wall_c1),"wc1",Look.col("wc1",UI.BG),()->{ if(Store.i("wm",0)!=2){ Store.pi("wm",2); } if(Store.i("wc2",0)==0) Store.pi("wc2",Look.col("wc1",UI.BG)); });
    colorRow(c,getString(R.string.look_wall_c2),"wc2",Look.col("wc2",UI.BG),()->{ if(Store.i("wm",0)!=2){ Store.pi("wm",2); } if(Store.i("wc1",0)==0) Store.pi("wc1",Look.col("wc2",UI.BG)); });
    Button w=UI.btn(this,getString(R.string.wallpaper),true); w.setOnClickListener(v->pickWall.launch("image/*")); c.addView(w);
    slider(c,getString(R.string.look_wall_dim)+" %",0,85,Look.clamp(Store.i("wd",0),0,85),"wd");
    Button r=UI.btn(this,getString(R.string.reset)+" — "+getString(R.string.wallpaper),false);
    r.setOnClickListener(v->{ new File(getFilesDir(),"wall.jpg").delete(); Store.pi("wm",0); Store.pi("wd",0); pvRefresh.run(); Toast.makeText(this,"✓",Toast.LENGTH_SHORT).show(); }); c.addView(r);
    Button ra=UI.btn(this,getString(R.string.look_reset_all),false);
    ra.setOnClickListener(v->{ Look.resetAll(this); setAccent(UI.PRESETS[0]); }); c.addView(ra); }

  void section(LinearLayout c,int res){ TextView t=UI.tv(this,getString(res),16,UI.TXT(),true); t.setPadding(0,UI.dp(this,22),0,UI.dp(this,4)); c.addView(t); }
  /** Seek bar with a "label: value" caption; saves into `key` at once. */
  void slider(LinearLayout c,String label,final int min,final int max,int cur,final String key){
    final TextView lab=UI.tv(this,label+": "+cur,15,UI.TXT(),false); lab.setPadding(0,UI.dp(this,10),0,0); c.addView(lab);
    SeekBar sb=new SeekBar(this); sb.setMax(max-min); sb.setProgress(cur-min); c.addView(sb);
    final String base=label;
    sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
      public void onProgressChanged(SeekBar s,int p,boolean u){ int v=p+min; lab.setText(base+": "+v); if(u){ Store.pi(key,v); if(pvRefresh!=null) pvRefresh.run(); } }
      public void onStartTrackingTouch(SeekBar s){}
      public void onStopTrackingTouch(SeekBar s){} }); }
  void colorRow(LinearLayout c,String label,String key,int def){ colorRow(c,label,key,def,null); }
  void colorRow(final LinearLayout c,final String label,final String key,final int def,final Runnable before){
    LinearLayout row=new LinearLayout(this); row.setGravity(Gravity.CENTER_VERTICAL); row.setPadding(0,UI.dp(this,8),0,UI.dp(this,8));
    TextView t=UI.tv(this,label,16,UI.TXT(),false); row.addView(t,new LinearLayout.LayoutParams(0,-2,1));
    View d=new View(this); GradientDrawable g=new GradientDrawable(); g.setShape(GradientDrawable.OVAL); g.setColor(Look.col(key,def)|0xFF000000); g.setStroke(UI.dp(this,1.5f),0xFF777777); d.setBackground(g);
    row.addView(d,new LinearLayout.LayoutParams(UI.dp(this,30),UI.dp(this,30)));
    row.setOnClickListener(v->pickColor(label,key,Look.col(key,def),def,before)); c.addView(row); }
  void pickColor(String title,final String key,int cur,final int def,final Runnable before){
    final int[] v={Color.red(cur),Color.green(cur),Color.blue(cur)};
    LinearLayout box=new LinearLayout(this); box.setOrientation(LinearLayout.VERTICAL); int p=UI.dp(this,20); box.setPadding(p,p,p,p);
    final TextView prev=UI.tv(this,"Aa  Nortix Talk",28,cur|0xFF000000,true); prev.setGravity(Gravity.CENTER); box.addView(prev);
    String[] names={"R","G","B"};
    for(int k=0;k<3;k++){ final int kk=k; TextView n=UI.tv(this,names[k],13,UI.GRAY,false); box.addView(n);
      SeekBar s=new SeekBar(this); s.setMax(255); s.setProgress(v[k]);
      s.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
        public void onProgressChanged(SeekBar x,int pr,boolean u){ v[kk]=pr; prev.setTextColor(Color.rgb(v[0],v[1],v[2])); }
        public void onStartTrackingTouch(SeekBar x){}
        public void onStopTrackingTouch(SeekBar x){} });
      box.addView(s); }
    new AlertDialog.Builder(this).setTitle(title).setView(box)
      .setPositiveButton("OK",(d,w)->{ if(before!=null) before.run(); Store.pi(key,Color.rgb(v[0],v[1],v[2])); applied(key); })
      .setNeutralButton(R.string.reset,(d,w)->{ Store.pi(key,0); applied(key); })
      .setNegativeButton(R.string.cancel,null).show(); }
  /** After a colour changed: refresh the preview; colours used by every screen need the page rebuilt. */
  void applied(String key){ UI.applyTheme(); ChatsWidget.updateAll(getApplicationContext()); if(key.equals("c_bg")||key.equals("c_card")||key.equals("c_in")) recreate(); else if(pvRefresh!=null) { pvRefresh.run(); recreate(); } }

  void colorDialog(final TextView pv){
    int cur=Store.i("tc",0); if(cur==0) cur=UI.WHITE;
    final int[] v={Color.red(cur),Color.green(cur),Color.blue(cur)};
    LinearLayout box=new LinearLayout(this); box.setOrientation(LinearLayout.VERTICAL); int p=UI.dp(this,20); box.setPadding(p,p,p,p);
    final TextView prev=UI.tv(this,"Aa 😊 mNm",30,cur,true); prev.setGravity(Gravity.CENTER); box.addView(prev);
    for(int k=0;k<3;k++){
      final int kk=k; SeekBar s=new SeekBar(this); s.setMax(255); s.setProgress(v[k]);
      s.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
        public void onProgressChanged(SeekBar x,int pr,boolean u){ v[kk]=pr; prev.setTextColor(Color.rgb(v[0],v[1],v[2])); }
        public void onStartTrackingTouch(SeekBar x){}
        public void onStopTrackingTouch(SeekBar x){} });
      box.addView(s); }
    new AlertDialog.Builder(this).setTitle(R.string.text_color).setView(box)
      .setPositiveButton("OK",(d,w)->{ int col=Color.rgb(v[0],v[1],v[2]); Store.pi("tc",col); pv.setTextColor(col); })
      .setNeutralButton(R.string.reset,(d,w)->{ Store.pi("tc",0); pv.setTextColor(UI.WHITE); })
      .setNegativeButton(R.string.cancel,null).show(); }

  void saveWall(Uri u){
    if(u==null) return;
    try{
      BitmapFactory.Options o=new BitmapFactory.Options(); o.inJustDecodeBounds=true;
      BitmapFactory.decodeStream(getContentResolver().openInputStream(u),null,o);
      int ss=1; while(o.outWidth/ss>1400) ss*=2;
      BitmapFactory.Options o2=new BitmapFactory.Options(); o2.inSampleSize=ss;
      Bitmap b=BitmapFactory.decodeStream(getContentResolver().openInputStream(u),null,o2);
      FileOutputStream f=new FileOutputStream(new File(getFilesDir(),"wall.jpg")); b.compress(Bitmap.CompressFormat.JPEG,85,f); f.close(); Store.pi("wm",1);
      if(pvRefresh!=null) pvRefresh.run(); Toast.makeText(this,"✓",Toast.LENGTH_SHORT).show();
    }catch(Exception e){} }

  void blockedDialog(){
    final java.util.List<String> bl=Store.blockedList();
    if(bl.isEmpty()){ Toast.makeText(this,R.string.blocked_none,Toast.LENGTH_SHORT).show(); return; }
    String[] names=new String[bl.size()];
    for(int i=0;i<bl.size();i++) names[i]="🚫  "+Store.display(this,bl.get(i))+"  ("+getString(R.string.unblock_user)+")";
    new AlertDialog.Builder(this).setTitle(R.string.blocked_users).setItems(Icons.items(this,names),(d,w)->{
      Store.setBlocked(bl.get(w),false);
      Toast.makeText(this,R.string.unblock_user,Toast.LENGTH_SHORT).show();
      build();
    }).setNegativeButton(R.string.cancel,null).show(); }
}
