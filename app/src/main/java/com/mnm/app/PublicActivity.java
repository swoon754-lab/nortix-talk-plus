package com.mnm.app;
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
import android.widget.Toast;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;

/** Search of PUBLIC groups and channels by name or by ID (listings are signed by their owners and come from the shared directory topic). */
public class PublicActivity extends BaseAct {
  EditText q; LinearLayout list; TextView status; volatile boolean loading;

  @Override protected void onCreate(Bundle b){
    super.onCreate(b);
    ScrollView sv=new ScrollView(this); sv.setBackgroundColor(UI.BG);
    LinearLayout col=new LinearLayout(this); col.setOrientation(LinearLayout.VERTICAL); int p=UI.dp(this,16); col.setPadding(p,p,p,p);
    col.addView(UI.header(this,getString(R.string.public_search)));
    q=new IncogEdit(this); q.setHint(R.string.search_pub_hint); q.setSingleLine(true); q.setTextSize(18); q.setTextColor(UI.TXT());
    q.setBackground(UI.rr(this,UI.CARD,28)); q.setPadding(UI.dp(this,20),UI.dp(this,14),UI.dp(this,20),UI.dp(this,14));
    LinearLayout.LayoutParams ql=new LinearLayout.LayoutParams(-1,-2); ql.topMargin=UI.dp(this,12); ql.bottomMargin=UI.dp(this,8); col.addView(q,ql);
    status=UI.tv(this,"",14,UI.GRAY,false); status.setPadding(UI.dp(this,6),0,0,UI.dp(this,8)); col.addView(status);
    list=new LinearLayout(this); list.setOrientation(LinearLayout.VERTICAL); col.addView(list);
    sv.addView(col); setContentView(sv);
    q.addTextChangedListener(new TextWatcher(){
      public void beforeTextChanged(CharSequence s,int a,int b,int c){}
      public void onTextChanged(CharSequence s,int a,int b,int c){}
      public void afterTextChanged(Editable e){ show(); } });
    show(); reload(); }

  void reload(){
    if(loading) return; loading=true; status.setText("⏳  "+getString(R.string.searching));
    new Thread(() -> { Net.dirRefresh(); loading=false; runOnUiThread(() -> { show(); }); }).start(); }

  void show(){
    String s=q.getText().toString().trim().toLowerCase(Locale.ROOT); if(s.startsWith("@")) s=s.substring(1);
    JSONObject d=Store.dir(); final List<JSONObject> res=new ArrayList<>();
    Iterator<String> it=d.keys();
    while(it.hasNext()){
      JSONObject e=d.optJSONObject(it.next()); if(e==null) continue;
      String gid=e.optString("gid"), nm=e.optString("name").toLowerCase(Locale.ROOT);
      if(Store.isBanned(gid,Store.id())) continue;
      if(!s.isEmpty()&&!nm.contains(s)&&!gid.toLowerCase(Locale.ROOT).contains(s)) continue;     // by name or by ID
      res.add(e); }
    Collections.sort(res,(a,b)->Integer.compare(b.optInt("mc"),a.optInt("mc")));
    list.removeAllViews();
    int n=0;
    for(JSONObject e:res){ if(n++>=60) break; list.addView(item(e)); }
    if(!loading) status.setText(res.isEmpty()?getString(R.string.no_results):res.size()+" · "+getString(R.string.pub_hint)); }

  View item(final JSONObject e){
    final String gid=e.optString("gid"); boolean ch=e.optString("type").equals("c");
    LinearLayout c=UI.card(this); c.setOrientation(LinearLayout.HORIZONTAL); c.setGravity(Gravity.CENTER_VERTICAL);
    int pd=UI.dp(this,14); c.setPadding(pd,pd,pd,pd);
    LinearLayout.LayoutParams cl=new LinearLayout.LayoutParams(-1,-2); cl.bottomMargin=UI.dp(this,10); c.setLayoutParams(cl);
    LinearLayout.LayoutParams al=new LinearLayout.LayoutParams(UI.dp(this,52),UI.dp(this,52)); al.rightMargin=UI.dp(this,12);
    c.addView(UI.avatar(this,e.optString("name"),52,false,false),al);
    LinearLayout tx=new LinearLayout(this); tx.setOrientation(LinearLayout.VERTICAL);
    tx.addView(UI.tv(this,(ch?"📢 ":"👥 ")+e.optString("name"),18,UI.TXT(),true));
    String ds=e.optString("desc",""); if(!ds.isEmpty()) tx.addView(UI.tv(this,ds,14,UI.GRAY,false));
    tx.addView(UI.tv(this,"ID: "+gid+"  ·  "+e.optInt("mc")+" "+(ch?"📢":"👥"),12,UI.ACC,false));
    c.addView(tx,new LinearLayout.LayoutParams(0,-2,1f));
    boolean mine=e.optString("owner").equals(Store.id()), joined=Store.group(gid)!=null;
    final Button j=UI.btn(this,mine?"✓":joined?"✓":getString(R.string.join),!(mine||joined)); j.setTextSize(15); j.setEnabled(!(mine||joined));
    j.setOnClickListener(v->{ Net.joinPublic(e); j.setText("…"); j.setEnabled(false); Toast.makeText(this,R.string.join_sent,Toast.LENGTH_SHORT).show(); });
    c.addView(j);
    return c; }

  @Override protected void onResume(){ super.onResume(); Net.listener=ch->runOnUiThread(this::show); }
  @Override protected void onPause(){ super.onPause(); Net.listener=null; }
}
