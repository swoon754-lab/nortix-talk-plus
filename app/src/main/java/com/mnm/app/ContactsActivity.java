package com.mnm.app;
import android.content.Intent;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.*;
import androidx.appcompat.app.AlertDialog;
import org.json.JSONObject;
import java.util.*;

/** All saved contacts. A contact survives deleting its chat, so you can always write to it from here. */
public class ContactsActivity extends BaseAct {
  final ContactsActivity me=this;
  EditText q; TextView empty; final List<String> ids=new ArrayList<>(), names=new ArrayList<>();
  BaseAdapter ad=new BaseAdapter(){
    public int getCount(){ return ids.size(); }
    public Object getItem(int i){ return null; }
    public long getItemId(int i){ return i; }
    public View getView(int i,View v,ViewGroup g){
      String id=ids.get(i);
      LinearLayout r=new LinearLayout(me); r.setGravity(Gravity.CENTER_VERTICAL); r.setPadding(UI.dp(me,6),UI.dp(me,8),UI.dp(me,6),UI.dp(me,8)); r.setBackground(UI.ripple(me,null,18));
      boolean on=!Store.isBlocked(id)&&Store.isOnline(me,id);
      View av=UI.chatAvatarOnline(me,id,names.get(i),52,on);
      av.setOnClickListener(x->UI.openAvatar(me,id,names.get(i)));
      r.addView(av,new LinearLayout.LayoutParams(UI.dp(me,52),UI.dp(me,52)));
      LinearLayout c=new LinearLayout(me); c.setOrientation(LinearLayout.VERTICAL);
      c.addView(UI.tv(me,names.get(i),18,UI.TXT(),true));
      String bio=Store.peerBio(id); TextView sub=UI.tv(me,bio.isEmpty()?"ID: "+id.substring(0,Math.min(10,id.length())):bio,14,UI.GRAY,false); sub.setSingleLine(true); sub.setEllipsize(TextUtils.TruncateAt.END); c.addView(sub);
      LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-2,1); lp.leftMargin=UI.dp(me,14); r.addView(c,lp);
      return r; }
  };
  @Override protected void onCreate(Bundle b){
    super.onCreate(b); Store.init(this);
    LinearLayout col=new LinearLayout(this); col.setOrientation(LinearLayout.VERTICAL); col.setBackgroundColor(UI.BG); int p=UI.dp(this,16); col.setPadding(p,p,p,0);
    col.addView(UI.header(this,Tx.s(this,"Контакти","Contacts")));
    q=new IncogEdit(this); q.setHint(R.string.search); q.setSingleLine(true); q.setTextSize(18); q.setTextColor(UI.TXT());
    q.setBackground(UI.rr(this,UI.CARD,28)); q.setPadding(UI.dp(this,20),UI.dp(this,14),UI.dp(this,20),UI.dp(this,14));
    LinearLayout.LayoutParams ql=new LinearLayout.LayoutParams(-1,-2); ql.topMargin=UI.dp(this,8); ql.bottomMargin=UI.dp(this,8); col.addView(q,ql);
    q.addTextChangedListener(new TextWatcher(){
      public void beforeTextChanged(CharSequence s,int a,int b,int c){}
      public void onTextChanged(CharSequence s,int a,int b,int c){ load(); }
      public void afterTextChanged(Editable s){} });
    empty=UI.tv(this,Tx.s(this,"Контактів поки немає. Додайте людину через QR або посилання.","No contacts yet. Add someone by QR or link."),15,UI.GRAY,false); empty.setPadding(UI.dp(this,6),UI.dp(this,10),0,0); col.addView(empty);
    ListView lv=new ListView(this); lv.setDivider(null); lv.setDividerHeight(0); lv.setAdapter(ad);
    lv.setSelector(android.R.color.transparent);
    lv.setOnItemClickListener((a,v,i,l)->startActivity(new Intent(this,ChatActivity.class).putExtra("id",ids.get(i))));
    lv.setOnItemLongClickListener((a,v,i,l)->{ menu(i); return true; });
    col.addView(lv,new LinearLayout.LayoutParams(-1,0,1));
    col.addView(NavBar.build(this,1),new LinearLayout.LayoutParams(-1,NavBar.height(this)));
    setContentView(col); }
  @Override protected void onResume(){ super.onResume(); load(); }
  void load(){
    String s=q.getText().toString().toLowerCase(Locale.ROOT).trim();
    final Map<String,String> m=new HashMap<>(); Iterator<String> it=Store.contacts().keys();
    while(it.hasNext()){ String id=it.next(); String n=Store.display(this,id); if(!s.isEmpty()&&!n.toLowerCase(Locale.ROOT).contains(s)&&!id.toLowerCase(Locale.ROOT).startsWith(s)) continue; m.put(id,n); }
    List<String> k=new ArrayList<>(m.keySet()); Collections.sort(k,(x,y)->m.get(x).compareToIgnoreCase(m.get(y)));
    ids.clear(); names.clear(); for(String id:k){ ids.add(id); names.add(m.get(id)); }
    empty.setVisibility(ids.isEmpty()?View.VISIBLE:View.GONE); ad.notifyDataSetChanged(); }
  void menu(final int i){
    final String id=ids.get(i); final boolean blk=Store.isBlocked(id);
    String[] o={"✎  "+getString(R.string.rename),(blk?"✅  "+getString(R.string.unblock_user):"🚫  "+getString(R.string.block_user)),"🗑  "+Tx.s(this,"Видалити контакт","Delete contact")};
    new AlertDialog.Builder(this).setTitle(Icons.rich(this,names.get(i))).setItems(Icons.items(this,o),(d,w)->{
      if(w==0){
        final EditText e=new IncogEdit(this); e.setText(names.get(i)); e.setSingleLine(true);
        new AlertDialog.Builder(this).setTitle(R.string.rename).setView(e).setPositiveButton("OK",(d2,w2)->{ String n=e.getText().toString().trim(); if(!n.isEmpty()){ Store.renameChat(id,n); load(); } }).setNegativeButton(R.string.cancel,null).show();
      } else if(w==1){
        if(blk){ Store.setBlocked(id,false); load(); }
        else new AlertDialog.Builder(this).setTitle(getString(R.string.block_user)).setMessage(R.string.block_confirm)
          .setPositiveButton("OK",(d2,w2)->{ Store.setBlocked(id,true); load(); }).setNegativeButton(R.string.cancel,null).show();
      } else new AlertDialog.Builder(this).setTitle(names.get(i)).setMessage(Tx.s(this,"Контакт і листування буде видалено. Щоб писати знову, додайте його заново.","The contact and its history will be deleted. Add it again to write to it."))
        .setPositiveButton("OK",(d2,w2)->{ Store.deleteContact(id); load(); }).setNegativeButton(R.string.cancel,null).show(); }).show(); }
}
