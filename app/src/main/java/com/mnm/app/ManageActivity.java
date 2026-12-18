package com.mnm.app;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/** Channel / group management: edit, members, admins, remove, delete, leave. */
public class ManageActivity extends BaseAct {
  String gid; LinearLayout col;
  ActivityResultLauncher<String> pickPhoto=registerForActivityResult(new ActivityResultContracts.GetContent(),this::savePhoto);

  @Override protected void onCreate(Bundle b){
    super.onCreate(b); gid=getIntent().getStringExtra("id"); if(gid==null){ finish(); return; }
    ScrollView sv=new ScrollView(this); sv.setBackgroundColor(UI.BG);
    col=new LinearLayout(this); col.setOrientation(LinearLayout.VERTICAL); int p=UI.dp(this,16); col.setPadding(p,p,p,p);
    sv.addView(col); setContentView(sv); }
  @Override protected void onResume(){ super.onResume(); build(); }

  void row(LinearLayout card,String t,boolean div,int color,final Runnable r){
    if(div){ View d=new View(this); d.setBackgroundColor(0xFF2C2C2C); card.addView(d,new LinearLayout.LayoutParams(-1,UI.dp(this,1))); }
    TextView v=UI.tv(this,t,19,color,true); v.setPadding(UI.dp(this,8),UI.dp(this,18),UI.dp(this,8),UI.dp(this,18)); v.setOnClickListener(x->r.run()); UI.press(v); card.addView(v); }

  void build(){
    final JSONObject g=Store.group(gid); if(g==null){ finish(); return; }
    final boolean ch=g.optString("type").equals("c"), owner=g.optString("owner").equals(Store.id()), adm=g.optBoolean("adm");
    col.removeAllViews(); col.addView(UI.header(this,getString(R.string.manage)));

    LinearLayout pc=UI.card(this); pc.setOrientation(LinearLayout.HORIZONTAL); pc.setGravity(Gravity.CENTER_VERTICAL); pc.setPadding(UI.dp(this,18),UI.dp(this,18),UI.dp(this,18),UI.dp(this,18));
    LinearLayout.LayoutParams al=new LinearLayout.LayoutParams(UI.dp(this,72),UI.dp(this,72)); al.rightMargin=UI.dp(this,16);
    pc.addView(UI.chatAvatar(this,gid,Store.display(this,gid),72),al);
    LinearLayout tx=new LinearLayout(this); tx.setOrientation(LinearLayout.VERTICAL);
    tx.addView(UI.titleRow(this,Store.display(this,gid),24,Store.isVerified(gid)));
    String desc=g.optString("desc","");
    if(!desc.isEmpty()){ TextView d=UI.tv(this,desc,15,UI.GRAY,false); d.setPadding(0,UI.dp(this,4),0,0); tx.addView(d); }
    JSONArray ms=g.optJSONArray("members");
    String info=(ch?"📢 ":"👥 ")+(ms==null?0:ms.length())+(owner?"  ·  "+getString(R.string.owner_badge):adm?"  ·  "+getString(R.string.admin_badge):"");
    TextView inf=UI.tv(this,info,14,UI.ACC,false); inf.setPadding(0,UI.dp(this,6),0,0); tx.addView(inf);
    final TextView idv=UI.tv(this,(g.optBoolean("pub")?"🌐 ":"🔒 ")+"ID: "+gid+"  ⧉",13,UI.GRAY,false); idv.setPadding(0,UI.dp(this,6),0,0);
    idv.setOnClickListener(x->{ ((android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(android.content.ClipData.newPlainText("ID",gid)); Toast.makeText(this,"✓",Toast.LENGTH_SHORT).show(); });
    tx.addView(idv);
    pc.addView(tx); col.addView(pc);

    LinearLayout c=UI.card(this);
    if(owner){
      row(c,getString(R.string.edit),false,UI.TXT(),()->edit());
      row(c,getString(R.string.add_members),true,UI.TXT(),()->addMembers());
      row(c,getString(R.string.subscribers),true,UI.TXT(),()->showMembers());
      row(c,getString(R.string.share),true,UI.TXT(),()->Qr.show(this,Store.display(this,gid),link(g)));
      row(c,getString(g.optBoolean("pub")?R.string.vis_public:R.string.vis_private),true,UI.TXT(),()->toggleVisibility());
      if(!g.optBoolean("pub")) row(c,getString(R.string.reset_link),true,UI.TXT(),()->resetLink());
      row(c,getString(R.string.banned_list)+" ("+Store.banned(gid).size()+")",true,UI.TXT(),()->showBanned());
      row(c,getString(ch?R.string.delete_channel:R.string.delete_group),true,0xFFFF6B6B,()->confirmDelete());
    } else {
      boolean first=true;
      if(adm){ row(c,getString(R.string.edit),false,UI.TXT(),()->edit()); first=false; }
      if(!ch||adm){ row(c,getString(R.string.subscribers),!first,UI.TXT(),()->showMembers()); first=false; }
      row(c,getString(R.string.leave),!first,0xFFFF6B6B,()->confirmLeave());
    }
    col.addView(c);
    if(ch||Admin.isAdmin()){                                   // checkmark: channels (max 3 for everyone), anything for the superadmin
      LinearLayout vc=UI.card(this); final boolean vOn=Store.isVerified(gid);
      row(vc,getString(vOn?R.string.verify_off:R.string.verify_on),false,UI.TXT(),()->{
        if(!Store.setVerified(gid,!vOn)) Toast.makeText(this,R.string.verify_limit,Toast.LENGTH_SHORT).show(); else build(); });
      col.addView(vc); } }

  List<String> members(){
    List<String> l=new ArrayList<>(); JSONObject g=Store.group(gid); if(g==null) return l;
    JSONArray ms=g.optJSONArray("members"); if(ms!=null) for(int i=0;i<ms.length();i++) l.add(ms.optString(i));
    return l; }

  /** Invite link: a PRIVATE group carries a secret token (only that link works); a PUBLIC one needs none (it is also found in the search). */
  String link(JSONObject g){ return Store.myLink("mnmg2")+":"+gid+(g.optBoolean("pub")?"":":"+Store.tok(gid)); }

  void toggleVisibility(){
    final JSONObject g=Store.group(gid); if(g==null) return;
    final boolean toPub=!g.optBoolean("pub");
    new AlertDialog.Builder(this).setTitle(getString(toPub?R.string.vis_public:R.string.vis_private)).setMessage(getString(toPub?R.string.vis_public_info:R.string.vis_private_info))
      .setPositiveButton("OK",(d,w)->{
        Store.setGroupField(gid,"pub",toPub);
        if(toPub) Net.publishDir(gid,false); else { Store.tok(gid); Net.publishDir(gid,true); }   // private: link token starts to count, listing is withdrawn
        Net.sendInvite(gid); build(); })
      .setNegativeButton(R.string.cancel,null).show(); }

  void resetLink(){
    new AlertDialog.Builder(this).setTitle(R.string.reset_link).setMessage(R.string.reset_link_info)
      .setPositiveButton("OK",(d,w)->{ Store.setGroupField(gid,"tok",""); Store.tok(gid); Toast.makeText(this,"✓",Toast.LENGTH_SHORT).show(); })
      .setNegativeButton(R.string.cancel,null).show(); }

  void showBanned(){
    final List<String> ids=Store.banned(gid); if(ids.isEmpty()){ Toast.makeText(this,"—",Toast.LENGTH_SHORT).show(); return; }
    String[] names=new String[ids.size()]; for(int i=0;i<names.length;i++) names[i]=Store.display(this,ids.get(i));
    new AlertDialog.Builder(this).setTitle(R.string.banned_list).setItems(names,(d,i)->{
      final String id=ids.get(i);
      new AlertDialog.Builder(this).setTitle(Store.display(this,id)).setMessage(R.string.unban)
        .setPositiveButton("OK",(x,w)->{ Store.unban(gid,id); build(); }).setNegativeButton(R.string.cancel,null).show(); }).show(); }

  // ---- members ----
  void showMembers(){
    final JSONObject g=Store.group(gid); if(g==null) return;
    final boolean owner=g.optString("owner").equals(Store.id());
    final List<String> ids=new ArrayList<>(); List<String> labels=new ArrayList<>();
    for(String id:members()){
      if(id.equals(Store.id())) continue;
      String tag=id.equals(g.optString("owner"))?"  ["+getString(R.string.owner_badge)+"]":Net.has(g.optJSONArray("admins"),id)?"  ["+getString(R.string.admin_badge)+"]":"";
      ids.add(id); labels.add(Store.display(this,id)+tag); }
    if(ids.isEmpty()){ Toast.makeText(this,"—",Toast.LENGTH_SHORT).show(); return; }
    new AlertDialog.Builder(this).setTitle(R.string.subscribers).setItems(labels.toArray(new String[0]),(d,i)->memberActions(ids.get(i))).show(); }

  void memberActions(final String id){
    final JSONObject g=Store.group(gid); if(g==null) return;
    final boolean owner=g.optString("owner").equals(Store.id()), isAdm=Net.has(g.optJSONArray("admins"),id);
    final List<String> o=new ArrayList<>(); final List<Integer> k=new ArrayList<>();
    o.add(getString(R.string.rename)); k.add(2);                                   // local nickname, everyone can set it
    final boolean amAdm=g.optBoolean("adm")&&g.optString("type").equals("g");
    if(owner){ o.add(getString(isAdm?R.string.remove_admin:R.string.make_admin)); k.add(0); o.add(getString(R.string.remove_member)); k.add(1); o.add("⛔  "+getString(R.string.ban)); k.add(3); }
    else if(amAdm&&!isAdm&&!id.equals(g.optString("owner"))){ o.add("⛔  "+getString(R.string.ban)); k.add(3); }
    new AlertDialog.Builder(this).setTitle(Store.display(this,id)).setItems(o.toArray(new String[0]),(d,i)->{
      final boolean ch=g.optString("type").equals("c");
      if(k.get(i)==2){
        final EditText e=new IncogEdit(this); e.setText(Store.display(this,id)); e.setSingleLine(true);
        new AlertDialog.Builder(this).setTitle(R.string.rename).setView(e)
          .setPositiveButton("OK",(x,w)->{ String n=e.getText().toString().trim(); if(!n.isEmpty()){ Store.rename(id,n); build(); } })
          .setNegativeButton(R.string.cancel,null).show();
        return; }
      if(k.get(i)==3){
        new AlertDialog.Builder(this).setTitle(Store.display(this,id)).setMessage(R.string.ban_confirm)
          .setPositiveButton("OK",(x,w)->{
            if(owner) Net.banMember(gid,id);
            else { try{ Net.post(g.optString("owner"),new JSONObject().put("t","g_ban").put("gid",gid).put("who",id)); }catch(Exception e){} Store.removeMember(gid,id); }
            build(); })
          .setNegativeButton(R.string.cancel,null).show();
        return; }
      if(k.get(i)==0){
        if(isAdm) Store.delFromArr(gid,"admins",id); else Store.addToArr(gid,"admins",id);
        Net.sendInvite(gid,id);                                                    // the new admin (or ex-admin) gets the updated flag
      } else {
        try{ Net.post(id,new JSONObject().put("t","g_rm").put("gid",gid)); }catch(Exception e){}
        Store.removeMember(gid,id);
        if(!ch) Net.sendInvite(gid);
      }
      build(); }).show(); }

  void addMembers(){
    final JSONObject g=Store.group(gid); if(g==null) return;
    final boolean ch=g.optString("type").equals("c"); final List<String> cur=members();
    final List<String> cs=new ArrayList<>(); Iterator<String> it=Store.contacts().keys();
    while(it.hasNext()){ String id=it.next(); if(!cur.contains(id)) cs.add(id); }
    if(cs.isEmpty()){ Toast.makeText(this,"—",Toast.LENGTH_SHORT).show(); return; }
    String[] names=new String[cs.size()]; for(int i=0;i<names.length;i++) names[i]=Store.display(this,cs.get(i));
    final boolean[] on=new boolean[cs.size()];
    new AlertDialog.Builder(this).setTitle(R.string.add_members).setMultiChoiceItems(names,on,(d,i,x)->{ on[i]=x; })
      .setPositiveButton("OK",(d,w)->{
        List<String> added=new ArrayList<>(); int n=cur.size();
        for(int i=0;i<on.length;i++) if(on[i]&&(ch||n+added.size()<Net.MAXG)) added.add(cs.get(i));
        if(added.isEmpty()) return;
        for(String id:added) Store.addToArr(gid,"members",id);
        if(ch) Net.sendInvite(gid,added); else Net.sendInvite(gid);
        build(); })
      .setNegativeButton(R.string.cancel,null).show(); }

  // ---- edit ----
  void edit(){
    final JSONObject g=Store.group(gid); if(g==null) return;
    final boolean ch=g.optString("type").equals("c");
    LinearLayout box=new LinearLayout(this); box.setOrientation(LinearLayout.VERTICAL); int p=UI.dp(this,20); box.setPadding(p,p,p,p);
    final EditText nm=new IncogEdit(this); nm.setSingleLine(true); nm.setText(g.optString("name")); nm.setHint(ch?R.string.channel_name:R.string.group_name); box.addView(nm);
    final EditText ds=new IncogEdit(this); ds.setText(g.optString("desc","")); ds.setHint(R.string.description);
    final boolean own=g.optString("owner").equals(Store.id());
    if(ch){ box.addView(ds); if(own){ Button ph=UI.btn(this,getString(R.string.change_photo),false); ph.setOnClickListener(v->pickPhoto.launch("image/*")); box.addView(ph); } }
    new AlertDialog.Builder(this).setTitle(R.string.edit).setView(box)
      .setPositiveButton("OK",(d,w)->{
        String n=nm.getText().toString().trim(); if(n.isEmpty()) return;
        Store.setGroupField(gid,"name",n); if(ch) Store.setGroupField(gid,"desc",ds.getText().toString().trim());
        if(own){ Net.sendInvite(gid); if(Store.isPub(gid)) Net.publishDir(gid,false); }
        else { try{ Net.post(g.optString("owner"),new JSONObject().put("t","g_edit").put("gid",gid).put("name",n).put("desc",ch?ds.getText().toString().trim():"")); }catch(Exception e){} }
        build(); })
      .setNegativeButton(R.string.cancel,null).show(); }

  void savePhoto(Uri u){
    if(u==null) return;
    try{
      Bitmap b=UI.squareFrom(this,u,256); FileOutputStream f=new FileOutputStream(Store.avatarFile(gid)); b.compress(Bitmap.CompressFormat.PNG,100,f); f.close();
      Store.setGroupField(gid,"avt",System.currentTimeMillis()); Net.sendInvite(gid); build();
    }catch(Exception e){} }

  // ---- delete / leave ----
  void confirmDelete(){
    final JSONObject g=Store.group(gid); if(g==null) return;
    final boolean ch=g.optString("type").equals("c");
    new AlertDialog.Builder(this).setTitle(Store.display(this,gid)).setMessage(ch?R.string.delete_channel:R.string.delete_group)
      .setPositiveButton("OK",(d,w)->{
        for(String id:members()){ if(id.equals(Store.id())) continue; try{ Net.post(id,new JSONObject().put("t","g_rm").put("gid",gid)); }catch(Exception e){} }
        if(Store.isPub(gid)) Net.publishDir(gid,true);
        Store.deleteChat(gid); Net.ping(gid); finish(); })
      .setNegativeButton(R.string.cancel,null).show(); }

  void confirmLeave(){
    final JSONObject g=Store.group(gid); if(g==null) return;
    new AlertDialog.Builder(this).setTitle(Store.display(this,gid)).setMessage(R.string.leave)
      .setPositiveButton("OK",(d,w)->{
        try{ Net.post(g.optString("owner"),new JSONObject().put("t","g_leave").put("gid",gid)); }catch(Exception e){}
        Store.deleteChat(gid); Net.ping(gid); finish(); })
      .setNegativeButton(R.string.cancel,null).show(); }
}
