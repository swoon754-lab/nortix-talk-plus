package com.mnm.app;
import android.content.Intent;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;

/** Find a person by ID. Only people whose privacy setting is "Everybody" are listed (signed cards from the shared people topic). */
public class FindActivity extends BaseAct {
  EditText q; LinearLayout list; TextView status; volatile boolean loading;

  @Override protected void onCreate(Bundle b){
    super.onCreate(b);
    ScrollView sv=new ScrollView(this); sv.setBackgroundColor(UI.BG);
    LinearLayout col=new LinearLayout(this); col.setOrientation(LinearLayout.VERTICAL); int p=UI.dp(this,16); col.setPadding(p,p,p,p);
    col.addView(UI.header(this,getString(R.string.find_by_id)));
    q=new IncogEdit(this); q.setHint(R.string.find_hint); q.setSingleLine(true); q.setTextSize(18); q.setTextColor(UI.TXT());
    q.setBackground(UI.rr(this,UI.CARD,28)); q.setPadding(UI.dp(this,20),UI.dp(this,14),UI.dp(this,20),UI.dp(this,14));
    LinearLayout.LayoutParams ql=new LinearLayout.LayoutParams(-1,-2); ql.topMargin=UI.dp(this,12); ql.bottomMargin=UI.dp(this,8); col.addView(q,ql);
    status=UI.tv(this,"",14,UI.GRAY,false); status.setPadding(UI.dp(this,6),UI.dp(this,8),0,UI.dp(this,8)); col.addView(status);
    list=new LinearLayout(this); list.setOrientation(LinearLayout.VERTICAL); col.addView(list);
    TextView note=UI.tv(this,getString(R.string.find_note),13,UI.GRAY,false); note.setPadding(UI.dp(this,6),UI.dp(this,16),UI.dp(this,6),0); col.addView(note);
    sv.addView(col); setContentView(sv);
    q.addTextChangedListener(new TextWatcher(){
      public void beforeTextChanged(CharSequence s,int a,int b,int c){}
      public void onTextChanged(CharSequence s,int a,int b,int c){}
      public void afterTextChanged(Editable e){ show(); } });
    show(); reload(); }

  void reload(){
    if(loading) return; loading=true; status.setText("⏳  "+getString(R.string.searching));
    new Thread(() -> { Net.peopleRefresh(); loading=false; runOnUiThread(this::show); }).start(); }

  void show(){
    String s=q.getText().toString().trim().toLowerCase(Locale.ROOT).replace(" ","");
    list.removeAllViews();
    if(s.length()<6){ status.setText(loading?"⏳  "+getString(R.string.searching):getString(R.string.find_short)); return; }     // an ID (or at least its first 6 characters) is needed: no browsing of everybody
    JSONObject d=Store.people(); final List<JSONObject> res=new ArrayList<>(); Iterator<String> it=d.keys();
    while(it.hasNext()){
      JSONObject e=d.optJSONObject(it.next()); if(e==null) continue;
      String id=e.optString("id"); if(id.equals(Store.id())||!id.toLowerCase(Locale.ROOT).startsWith(s)) continue;
      res.add(e); }
    int n=0; for(JSONObject e:res){ if(n++>=20) break; list.addView(item(e)); }
    if(!loading) status.setText(res.isEmpty()?getString(R.string.find_none):""); }

  View item(final JSONObject e){
    final String id=e.optString("id"), name=e.optString("n","?");
    LinearLayout c=UI.card(this); c.setOrientation(LinearLayout.HORIZONTAL); c.setGravity(Gravity.CENTER_VERTICAL);
    int pd=UI.dp(this,14); c.setPadding(pd,pd,pd,pd);
    LinearLayout.LayoutParams cl=new LinearLayout.LayoutParams(-1,-2); cl.bottomMargin=UI.dp(this,10); c.setLayoutParams(cl);
    LinearLayout.LayoutParams al=new LinearLayout.LayoutParams(UI.dp(this,52),UI.dp(this,52)); al.rightMargin=UI.dp(this,12);
    c.addView(UI.avatar(this,name,52,false,false),al);
    LinearLayout tx=new LinearLayout(this); tx.setOrientation(LinearLayout.VERTICAL);
    tx.addView(UI.tv(this,name,18,UI.TXT(),true));
    final String bio=e.optString("bio",""); if(!bio.isEmpty()) tx.addView(UI.tv(this,bio,14,UI.GRAY,false));
    tx.addView(UI.tv(this,"ID: "+id,12,UI.ACC,false));
    c.addView(tx,new LinearLayout.LayoutParams(0,-2,1f));
    Button w=UI.btn(this,getString(R.string.write),true); w.setTextSize(15);
    w.setOnClickListener(v->{
      Store.learn(id,e.optString("sp"),e.optString("dh"),e.optLong("dt",0),name);
      if(Store.contacts().optJSONObject(id)==null) return;
      Store.setPeerBio(id,bio); Store.pair(id);
      startActivity(new Intent(this,ChatActivity.class).putExtra("id",id)); finish(); });
    c.addView(w);
    return c; }
}
