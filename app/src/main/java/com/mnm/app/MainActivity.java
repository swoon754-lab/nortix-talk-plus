package com.mnm.app;
import android.Manifest;
import android.bluetooth.BluetoothAdapter;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.*;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.core.content.ContextCompat;
import com.google.zxing.BinaryBitmap;
import com.google.zxing.MultiFormatReader;
import com.google.zxing.RGBLuminanceSource;
import com.google.zxing.Result;
import com.google.zxing.common.HybridBinarizer;
import org.json.*;
import java.io.File;
import java.security.SecureRandom;
import java.text.SimpleDateFormat;
import java.util.*;

public class MainActivity extends BaseAct {
  final MainActivity me=this;
  static final String ARCH="@archive";
  boolean showArch;
  ListView lv; EditText search; TextView nameTv; UI.Badge selfBadge; FrameLayout stripHolder, loginBanner;
  final List<String> ids=new ArrayList<>(), titles=new ArrayList<>(), prevs=new ArrayList<>(), times=new ArrayList<>();
  final List<Integer> unreads=new ArrayList<>();
  final List<String> receipts=new ArrayList<>();
  final java.util.Map<String,JSONObject> globals=new java.util.HashMap<>(); long lastGlobal;
  ActivityResultLauncher<Intent> scan=registerForActivityResult(new ActivityResultContracts.StartActivityForResult(),r->{ if(r.getResultCode()==RESULT_OK&&r.getData()!=null){ String q=r.getData().getStringExtra("qr"); if(q!=null) handleLink(q); } });
  ActivityResultLauncher<String> pick=registerForActivityResult(new ActivityResultContracts.GetContent(),this::decodeUri);

  // stories: pick a photo -> crop / add text in the photo editor -> post to all contacts
  ActivityResultLauncher<String> pickStory=registerForActivityResult(new ActivityResultContracts.GetContent(),this::onStoryPhoto);
  ActivityResultLauncher<Intent> storyEdit=registerForActivityResult(new ActivityResultContracts.StartActivityForResult(),r->{
    if(r.getResultCode()!=RESULT_OK||r.getData()==null) return; final String out=r.getData().getStringExtra("out"); if(out==null) return;
    new Thread(() -> { try{ final byte[] b=Net.readAll(new File(out)); new File(out).delete(); runOnUiThread(() -> Stories.photoPost(this,b)); }catch(Exception e){} }).start(); });
  void onStoryPhoto(final Uri u){
    if(u==null) return;
    new Thread(() -> { final String in=UI.prepPhoto(this,u,"story_in.jpg",1600); if(in==null) return;
      runOnUiThread(() -> storyEdit.launch(new Intent(this,PhotoEditActivity.class).putExtra("in",in).putExtra("out",new File(getCacheDir(),"story_out.jpg").getPath()))); }).start(); }

  final Set<String> shown=new HashSet<>();
  BaseAdapter ad=new BaseAdapter(){
    public int getCount(){ return ids.size(); }
    public Object getItem(int i){ return null; }
    public long getItemId(int i){ return i; }
    public View getView(int i,View v,ViewGroup g){
      String id=ids.get(i); boolean sv=id.equals(Store.SAVED);
      if(id.equals(ARCH)) return archRow(i);
      if(id.startsWith("\u0001g:")||id.startsWith("\u0002p:")) return globalRow(i);
      LinearLayout r=new LinearLayout(me); r.setGravity(Gravity.CENTER_VERTICAL); r.setPadding(UI.dp(me,6),UI.dp(me,8),UI.dp(me,6),UI.dp(me,8)); r.setBackground(UI.ripple(me,null,18));
      if(shown.add(id)) UI.enter(r,i);
      boolean sec=Store.isSecret(id); String vId=sec?Store.secretPeer(id):id;
      boolean showOn=!sv&&!id.equals(Official.ID)&&Store.group(id)==null&&!Store.isBlocked(vId)&&Store.isOnline(me,vId);
      r.addView(UI.chatAvatarOnline(me,id,titles.get(i),56,showOn),new LinearLayout.LayoutParams(UI.dp(me,56),UI.dp(me,56)));
      LinearLayout c=new LinearLayout(me); c.setOrientation(LinearLayout.VERTICAL);
      LinearLayout tr=UI.titleRow(me,titles.get(i),19,sv||id.equals(Official.ID)||Store.isVerified(vId));
      if(sec) ((TextView)tr.getChildAt(0)).setTextColor(UI.ACC);
      c.addView(tr);
      TextView pv=UI.tvPlain(me,prevs.get(i),15,UI.GRAY,false); pv.setSingleLine(true); pv.setEllipsize(TextUtils.TruncateAt.END); c.addView(pv);
      LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-2,1); lp.leftMargin=UI.dp(me,14); r.addView(c,lp);
      LinearLayout right=new LinearLayout(me); right.setOrientation(LinearLayout.VERTICAL); right.setGravity(Gravity.END); right.setMinimumWidth(UI.dp(me,56));
      right.addView(UI.tv(me,times.get(i),13,UI.GRAY,false));
      int un=unreads.get(i);
      if(un>0){
        TextView bd=UI.tv(me,un>99?"99+":String.valueOf(un),13,UI.DARKTXT,true); bd.setGravity(Gravity.CENTER); bd.setMinWidth(UI.dp(me,22));
        bd.setBackground(UI.rr(me,UI.ACC,12)); bd.setPadding(UI.dp(me,7),UI.dp(me,1),UI.dp(me,7),UI.dp(me,1));
        LinearLayout.LayoutParams bl=new LinearLayout.LayoutParams(-2,-2); bl.topMargin=UI.dp(me,6); right.addView(bd,bl); }
      else {
        String rc=receipts.get(i);
        if(rc!=null&&!rc.isEmpty()){
          TextView rt=UI.tv(me,rc,14,rc.length()>1?UI.ACC:UI.GRAY,false); rt.setGravity(Gravity.END);
          LinearLayout.LayoutParams rl2=new LinearLayout.LayoutParams(-2,-2); rl2.topMargin=UI.dp(me,2); right.addView(rt,rl2); } }
      LinearLayout.LayoutParams rl=new LinearLayout.LayoutParams(-2,-2); rl.leftMargin=UI.dp(me,8); r.addView(right,rl);
      return r; }
  };

  /** "Archived chats (N)" row on top of the list; inside the archive it turns into a "back" row. */
  View archRow(int i){
    LinearLayout r=new LinearLayout(me); r.setGravity(Gravity.CENTER_VERTICAL); r.setPadding(0,UI.dp(me,8),0,UI.dp(me,8)); r.setBackground(UI.ripple(me,null,18));
    FrameLayout ic=new FrameLayout(me); ic.setBackground(UI.rr(me,UI.ACCD,28)); int ip=UI.dp(me,15); ic.setPadding(ip,ip,ip,ip);
    ic.addView(new Icons(me,showArch?Icons.BACK:Icons.FOLDER,UI.ACC),new FrameLayout.LayoutParams(-1,-1,Gravity.CENTER));
    r.addView(ic,new LinearLayout.LayoutParams(UI.dp(me,56),UI.dp(me,56)));
    LinearLayout c=new LinearLayout(me); c.setOrientation(LinearLayout.VERTICAL);
    c.addView(UI.tv(me,getString(showArch?R.string.chats:R.string.archived_chats),19,UI.TXT(),true));
    if(!showArch) c.addView(UI.tvPlain(me,prevs.get(i),15,UI.GRAY,false));
    LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-2,1); lp.leftMargin=UI.dp(me,14); r.addView(c,lp);
    int un=unreads.get(i);
    if(un>0&&!showArch){
      TextView bd=UI.tv(me,un>99?"99+":String.valueOf(un),13,UI.DARKTXT,true); bd.setGravity(Gravity.CENTER); bd.setMinWidth(UI.dp(me,22));
      bd.setBackground(UI.rr(me,UI.GRAY,12)); bd.setPadding(UI.dp(me,7),UI.dp(me,1),UI.dp(me,7),UI.dp(me,1)); r.addView(bd); }   // gray badge = archived (Telegram)
    return r; }

  /** Row for a public group/channel (🌐) or talk-alias (👤) found by the global search. */
  View globalRow(int i){
    String id=ids.get(i); boolean grp=id.startsWith("\u0001g:");
    LinearLayout r=new LinearLayout(me); r.setGravity(Gravity.CENTER_VERTICAL); r.setPadding(UI.dp(me,6),UI.dp(me,8),UI.dp(me,6),UI.dp(me,8)); r.setBackground(UI.ripple(me,null,18));
    FrameLayout ic=new FrameLayout(me); ic.setBackground(UI.rr(me,grp?UI.ACCD:UI.CARD,28)); int ip=UI.dp(me,15); ic.setPadding(ip,ip,ip,ip);
    ic.addView(UI.tv(me,grp?"🌐":"👤",22,UI.ACC,true),new FrameLayout.LayoutParams(-2,-2,Gravity.CENTER));
    r.addView(ic,new LinearLayout.LayoutParams(UI.dp(me,56),UI.dp(me,56)));
    LinearLayout c=new LinearLayout(me); c.setOrientation(LinearLayout.VERTICAL);
    c.addView(UI.tv(me,titles.get(i),19,UI.TXT(),true));
    c.addView(UI.tvPlain(me,prevs.get(i),15,UI.GRAY,false));
    LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-2,1); lp.leftMargin=UI.dp(me,14); r.addView(c,lp);
    r.addView(UI.tv(me,grp?getString(R.string.join):"→",14,UI.ACC,true),new LinearLayout.LayoutParams(-2,-2));
    return r; }

  float pullY; boolean pullArmed;
  /** Long press on the archive row: hide it from the list (open it later by pulling the list down) or show it again. */
  void archMenu(){
    final boolean hid=Store.archHidden();
    String[] o={hid?"🗄  "+getString(R.string.arch_show):"👁  "+getString(R.string.arch_hide)};
    new AlertDialog.Builder(this).setTitle(R.string.archived_chats).setItems(Icons.items(this,o),(d,w)->{
      Store.pb("arch_hide",!hid);
      if(!hid){ showArch=false; Toast.makeText(this,R.string.arch_pull_hint,Toast.LENGTH_LONG).show(); }
      refresh(); }).show(); }

  @Override public void onBackPressed(){ if(showArch){ showArch=false; refresh(); } else super.onBackPressed(); }

  @Override protected void onCreate(Bundle b){
    super.onCreate(b); Store.init(this); Mesh.enabled=Store.b("mesh",false);
    if(!Auth.loggedIn()||LoginActivity.hasPending()){ startActivity(new Intent(this,LoginActivity.class)); finish(); return; }          // sign in / finish an unfinished recovery setup first
    DriveBackup.resume();
    ContextCompat.startForegroundService(this,new Intent(this,NetService.class));
    perms();
    FrameLayout root=new FrameLayout(this); root.setBackgroundColor(UI.BG);
    LinearLayout col=new LinearLayout(this); col.setOrientation(LinearLayout.VERTICAL); int pd=UI.dp(this,16); col.setPadding(pd,pd,pd,0);

    FrameLayout head=new FrameLayout(this); head.setPadding(0,UI.dp(this,8),0,UI.dp(this,8));
    LinearLayout tc=new LinearLayout(this); tc.setOrientation(LinearLayout.VERTICAL); tc.setGravity(Gravity.CENTER_HORIZONTAL);
    TextView ttl=UI.tv(this,getString(R.string.app_name),28,UI.ACC,true); UI.titleStyle(ttl); ttl.setSingleLine(true); ttl.setGravity(Gravity.CENTER); tc.addView(ttl);
    nameTv=UI.tv(this,"",15,UI.GRAY,false); nameTv.setGravity(Gravity.CENTER); nameTv.setSingleLine(true);
    LinearLayout nameRow=new LinearLayout(this); nameRow.setGravity(Gravity.CENTER); nameRow.addView(nameTv);
    selfBadge=new UI.Badge(this); selfBadge.setVisibility(View.GONE);
    LinearLayout.LayoutParams sbl=new LinearLayout.LayoutParams(-2,-2); sbl.leftMargin=UI.dp(this,6); nameRow.addView(selfBadge,sbl);
    tc.addView(nameRow);
    head.addView(tc,new FrameLayout.LayoutParams(-2,-2,Gravity.CENTER));
    LinearLayout hBtns=new LinearLayout(this); hBtns.setGravity(Gravity.CENTER_VERTICAL);
    View searchBtn=Icons.bare(this,Icons.SEARCH,44,UI.ACC,9);
    searchBtn.setContentDescription(getString(R.string.search_all));
    searchBtn.setOnClickListener(v->{ search.requestFocus(); search.setSelection(search.getText().length());
      try{ android.view.inputmethod.InputMethodManager im=(android.view.inputmethod.InputMethodManager)getSystemService(INPUT_METHOD_SERVICE); im.showSoftInput(search,0); }catch(Exception e){} });
    hBtns.addView(searchBtn);
    head.addView(hBtns,new FrameLayout.LayoutParams(-2,-2,Gravity.END|Gravity.CENTER_VERTICAL));
    tc.setOnClickListener(v->startActivity(new Intent(this,SettingsActivity.class)));
    col.addView(head);
    loginBanner=new FrameLayout(this); loginBanner.setVisibility(View.GONE); col.addView(loginBanner,new LinearLayout.LayoutParams(-1,-2));
    stripHolder=new FrameLayout(this); col.addView(stripHolder,new LinearLayout.LayoutParams(-1,-2));   // link waiting banner only

    search=new IncogEdit(this); search.setHint(R.string.search_all); search.setSingleLine(true); search.setTextSize(18); search.setTextColor(UI.TXT());
    search.setBackground(UI.rr(this,UI.CARD,28)); search.setPadding(UI.dp(this,20),UI.dp(this,14),UI.dp(this,20),UI.dp(this,14));
    LinearLayout.LayoutParams sl=new LinearLayout.LayoutParams(-1,-2); sl.topMargin=UI.dp(this,12); sl.bottomMargin=UI.dp(this,6); col.addView(search,sl);
    search.addTextChangedListener(new TextWatcher(){
      public void beforeTextChanged(CharSequence s,int a,int b,int c){}
      public void onTextChanged(CharSequence s,int a,int b,int c){ refresh(); maybeGlobal(); }
      public void afterTextChanged(Editable s){} });

    lv=new ListView(this); lv.setDivider(null); lv.setDividerHeight(0); lv.setAdapter(ad); lv.setPadding(0,0,0,UI.dp(this,88)); lv.setClipToPadding(false);
    lv.setSelector(android.R.color.transparent);
    lv.setOnItemClickListener((a,v,i,l)->{ String id=ids.get(i);
      if(id.startsWith("\u0001g:")){ JSONObject e=globals.get(id); if(e!=null){ Net.joinPublic(e); Toast.makeText(this,R.string.join_sent,Toast.LENGTH_SHORT).show(); } return; }
      if(id.startsWith("\u0002p:")){ JSONObject e=globals.get(id); if(e!=null){ String pid=e.optString("id"); Store.learn(pid,e.optString("sp"),e.optString("dh"),e.optLong("dt",0),e.optString("n","")); Store.pair(pid); refresh(); openChat(pid); } return; }
      if(id.equals(ARCH)){ showArch=!showArch; refresh(); } else openChat(id); });
    lv.setOnItemLongClickListener((a,v,i,l)->{ if(ids.get(i).equals(ARCH)){ archMenu(); return true; } chatMenu(i); return true; });
    // hidden archive: drag the list down (while already at the top) to open it
    lv.setOnTouchListener((v,e)->{
      switch(e.getActionMasked()){
        case MotionEvent.ACTION_DOWN: pullY=e.getY(); pullArmed=!lv.canScrollVertically(-1); break;
        case MotionEvent.ACTION_MOVE:
          if(pullArmed&&!showArch&&Store.archHidden()&&Store.archivedCount()>0&&search.getText().length()==0&&e.getY()-pullY>UI.dp(me,90)){
            pullArmed=false; showArch=true; lv.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS); refresh(); lv.setSelection(0); }
          break;
        case MotionEvent.ACTION_UP: case MotionEvent.ACTION_CANCEL: pullArmed=false; break;
      }
      return false; });
    col.addView(lv,new LinearLayout.LayoutParams(-1,0,1));
    col.addView(NavBar.build(this,0),new LinearLayout.LayoutParams(-1,NavBar.height(this)));
    root.addView(col,new FrameLayout.LayoutParams(-1,-1));

    int fs=Math.round(64f*Look.btnPct()/100f);
    View fab=Icons.button(this,Icons.PLUS,fs,true,Look.btnColor(),UI.lum(Look.btnColor())>0.55?0xFF111111:UI.WHITE); fab.setElevation(UI.dp(this,8));
    FrameLayout.LayoutParams fl=new FrameLayout.LayoutParams(UI.dp(this,fs),UI.dp(this,fs),Gravity.BOTTOM|Gravity.END); fl.rightMargin=UI.dp(this,24); fl.bottomMargin=UI.dp(this,28)+NavBar.height(this);
    fab.setOnClickListener(v->menu());
    root.addView(fab,fl);
    setContentView(root);
  }

  boolean has(String p){ return checkSelfPermission(p)==PackageManager.PERMISSION_GRANTED; }
  /** Android 13+ has NEARBY_WIFI_DEVICES (neverForLocation): precise location is only needed up to API 32. */
  static boolean needLoc(){ return Build.VERSION.SDK_INT<33; }
  void perms(){
    List<String> l=new ArrayList<>();
    if(needLoc()&&!has(Manifest.permission.ACCESS_FINE_LOCATION)) l.add(Manifest.permission.ACCESS_FINE_LOCATION);
    if(Build.VERSION.SDK_INT>=31) for(String p:new String[]{"android.permission.BLUETOOTH_CONNECT","android.permission.BLUETOOTH_SCAN","android.permission.BLUETOOTH_ADVERTISE"}) if(!has(p)) l.add(p);
    if(Build.VERSION.SDK_INT>=33) for(String p:new String[]{"android.permission.NEARBY_WIFI_DEVICES","android.permission.POST_NOTIFICATIONS"}) if(!has(p)) l.add(p);
    if(l.isEmpty()||Store.b("asked",false)) return;          // ask once, never nag
    Store.pb("asked",true); requestPermissions(l.toArray(new String[0]),1); }
  void meshGo(){
    if(Mesh.enabled) LanMesh.start(getApplicationContext());                    // same-Wi-Fi link needs no permission
    if(!Mesh.enabled||(needLoc()&&!has(Manifest.permission.ACCESS_FINE_LOCATION))) return;
    if(Build.VERSION.SDK_INT>=31&&!has("android.permission.BLUETOOTH_CONNECT")) return;
    Mesh.start(getApplicationContext()); }
  @Override public void onRequestPermissionsResult(int rc,String[] p,int[] r){ super.onRequestPermissionsResult(rc,p,r); meshGo(); }

  @Override protected void onResume(){
    super.onResume(); new Thread(Net::checkRotation).start(); meshGo();
    Net.listener=c->runOnUiThread(this::refresh); refresh(); }
  @Override protected void onPause(){ super.onPause(); Net.listener=null; }

  void refresh(){
    Store.purgeAll();                                        // expired disappearing messages and stories
    if(showArch&&Store.archivedCount()==0) showArch=false;   // last chat left the archive
    nameTv.setText(Store.name());
    if(selfBadge!=null) selfBadge.setVisibility(Store.isVerified(Store.id())?View.VISIBLE:View.GONE);
    renderLoginBanner();
    globals.clear();
    String q=search.getText().toString().toLowerCase().trim();
    stripHolder.removeAllViews();
    if(Store.isLinked()&&!Store.linkReady()){
      stripHolder.setVisibility(View.VISIBLE);
      TextView wb=UI.tv(this,Tx.s(this,"📺 Очікування підтвердження на телефоні:\nВідкрийте Nortix Talk+ на телефоні → Налаштування → Пристрої та натисніть «Підтвердити».","📺 Waiting for approval on your phone:\nOpen Nortix Talk+ on your phone → Settings → Devices and tap Approve."),15,UI.TXT(),true);
      wb.setBackground(UI.rr(this,UI.ACCD,20)); int wp=UI.dp(this,14); wb.setPadding(wp,wp,wp,wp);
      FrameLayout.LayoutParams wlp=new FrameLayout.LayoutParams(-1,-2); wlp.topMargin=UI.dp(this,10);
      stripHolder.addView(wb,wlp);
    } else { stripHolder.setVisibility(View.GONE); }
    final List<long[]> keys=new ArrayList<>(); final List<String> cid=new ArrayList<>(), ct=new ArrayList<>(), cp=new ArrayList<>(), cm=new ArrayList<>(), cr=new ArrayList<>(); final List<Integer> cu=new ArrayList<>();
    SimpleDateFormat tf=new SimpleDateFormat("HH:mm",Locale.getDefault()), df=new SimpleDateFormat("dd.MM",Locale.getDefault());
    long now=System.currentTimeMillis();
    java.util.Set<String> arch=Store.archived();
    for(String id:Store.allChats()){
      if(Store.isHidden(id)) continue;   // chat was deleted, the contact itself stays in "Contacts"
      String t=Store.display(this,id); String tl=t.toLowerCase(Locale.ROOT);
      boolean hit=q.isEmpty()?true:(tl.contains(q)||id.toLowerCase(Locale.ROOT).contains(q));
      JSONArray a=Store.msgs(id); long ts=0; String pv="",matchPv=null; JSONObject last=null;
      if(a.length()>0){ last=a.optJSONObject(a.length()-1); if(last!=null){ ts=last.optLong("ts"); pv=Store.label(last); } }
      if(!q.isEmpty()&&!hit){                          // search inside messages too
        for(int mi=a.length()-1;mi>=Math.max(0,a.length()-300);mi--){ JSONObject mm=a.optJSONObject(mi); if(mm==null) continue;
          if(mm.optString("text","").startsWith(ChatActivity.VOTE_MARK)||mm.optString("text","").startsWith(ChatActivity.POLLEND_MARK)) continue;
          String hay=(mm.optString("text","")+" "+mm.optString("fn","")+" "+Store.label(mm)).toLowerCase(Locale.ROOT);
          if(hay.contains(q)){ hit=true; matchPv=Store.label(mm); break; } }
      }
      if(q.isEmpty()){ if(arch.contains(id)!=showArch) continue; }
      else if(!hit) continue;
      JSONObject g=Store.group(id);
      String rc="";
      if(last!=null&&last.optBoolean("out")&&!last.optBoolean("sys")){
        if(id.equals(Store.SAVED)||id.equals(Official.ID)||g!=null) rc="✓";
        else if(last.optInt("up")==1) rc="⏳";
        else if(last.optInt("up")==2) rc="✗";
        else rc=last.optInt("st")==1?"✓✓":"✓"; }
      String pre=id.equals(Official.ID)?"📢 ":g==null?"":(g.optString("type").equals("c")?"📢 ":"👥 ");
      cid.add(id); ct.add(t); cp.add((Store.isPinned(id)?"📌 ":"")+(Store.isMuted(id)?"🔕 ":"")+pre+(matchPv!=null?"🔎 "+matchPv:pv)); cu.add(Store.unread(id)); cr.add(rc);
      cm.add(ts==0?"":(ChatActivity.sameDay(ts,now)?tf.format(new Date(ts)):df.format(new Date(ts))));
      keys.add(new long[]{id.equals(Store.SAVED)?Long.MAX_VALUE:id.equals(Official.ID)?Long.MAX_VALUE-1:Store.isPinned(id)?(1L<<60)+ts:ts,cid.size()-1});
    }
    Collections.sort(keys,(x,y)->Long.compare(y[0],x[0]));
    ids.clear(); titles.clear(); prevs.clear(); times.clear(); unreads.clear(); receipts.clear();
    for(long[] k:keys){ int i=(int)k[1]; ids.add(cid.get(i)); titles.add(ct.get(i)); prevs.add(cp.get(i)); times.add(cm.get(i)); unreads.add(cu.get(i)); receipts.add(cr.get(i)); }
    if(q.isEmpty()&&(showArch||(Store.archivedCount()>0&&!Store.archHidden()))){
      int n=Store.archivedCount();
      ids.add(0,ARCH); titles.add(0,""); prevs.add(0,String.valueOf(n)); times.add(0,""); unreads.add(0,Store.archivedUnread()); receipts.add(0,""); }
    if(!q.isEmpty()) addGlobal(q);                 // groups, channels and talk-aliases from the shared directories
    ad.notifyDataSetChanged();
  }

  void openChat(String id){ startActivity(new Intent(this,ChatActivity.class).putExtra("id",id)); }

  /** Throttled background refresh of the shared group/channel and people directories while the user types. */
  void maybeGlobal(){
    final String q=search.getText().toString().trim(); if(q.isEmpty()) return;
    long now=System.currentTimeMillis(); if(now-lastGlobal<15000) return; lastGlobal=now;
    new Thread(() -> { Net.dirRefresh(); Net.peopleRefresh(); runOnUiThread(me::refresh); }).start(); }

  /** Appends matching PUBLIC groups/channels and talk-aliases (people) to the search results. */
  void addGlobal(String q){
    int n=0;
    JSONObject dir=Store.dir(); Iterator<String> it=dir.keys();
    while(it.hasNext()){
      JSONObject e=dir.optJSONObject(it.next()); if(e==null) continue;
      String gid=e.optString("gid"), nm=e.optString("name","").toLowerCase(Locale.ROOT);
      if(Store.isBanned(gid,Store.id())) continue;
      if(!nm.contains(q)&&!gid.toLowerCase(Locale.ROOT).contains(q)) continue;
      String mk="\u0001g:"+gid; globals.put(mk,e);
      ids.add(mk); titles.add((e.optString("type").equals("c")?"📢 ":"👥 ")+e.optString("name"));
      prevs.add("ID: "+gid+"  ·  "+e.optInt("mc")+" "+(e.optString("type").equals("c")?"📢":"👥"));
      times.add(""); unreads.add(0); receipts.add("");
      if(++n>=20) break;
    }
    int m=0; JSONObject ppl=Store.people(); Iterator<String> ip=ppl.keys();
    while(ip.hasNext()){
      JSONObject e=ppl.optJSONObject(ip.next()); if(e==null) continue;
      String pid=e.optString("id"), nm=e.optString("n","").toLowerCase(Locale.ROOT);
      if(pid.equals(Store.id())) continue;
      if(!nm.contains(q)&&!pid.toLowerCase(Locale.ROOT).contains(q)) continue;
      String mk="\u0002p:"+pid; globals.put(mk,e);
      String pn=e.optString("n",""); if(pn.isEmpty()) pn=pid.substring(0,Math.min(8,pid.length()));
      titles.add("👤  "+pn);
      String bio=e.optString("bio",""); prevs.add("ID: "+pid+(bio.isEmpty()?"":"  ·  "+bio));
      times.add(""); unreads.add(0); receipts.add("");
      if(++m>=20) break;
    }
  }

  /** Telegram-style "mark all as read": clears every unread badge and tells peers in 1:1 chats / groups. */
  void markAllRead(){
    int n=0;
    for(String id:Store.allChats()){
      if(Store.isHidden(id)) continue;
      if(Store.unread(id)>0) n++;
      List<String> rd=Store.markAllRd(id); if(rd.isEmpty()) continue;
      if(Store.group(id)!=null){
        Store.addViews(id,rd,Store.id());
        if(Store.b("rr",true)) Net.sendViews(id,rd);
      } else if(!id.equals(Store.SAVED)&&!id.equals(Official.ID)){
        for(String ref:rd) Net.ackRead(id,ref);
      }
    }
    refresh();
    Toast.makeText(this,n>0?R.string.marked_all_read:R.string.no_unread,Toast.LENGTH_SHORT).show();
  }

  void renderLoginBanner(){
    if(loginBanner==null) return;
    final List<JSONObject> all=Conn.getAlerts();
    loginBanner.removeAllViews();
    if(all.isEmpty()){ loginBanner.setVisibility(View.GONE); return; }
    final JSONObject al=all.get(0);
    final String aid=al.optString("id","");
    final String dev0=al.optString("device","").trim();
    final String dev=dev0.isEmpty()?"Device":dev0;
    final String city=al.optString("city","").trim();
    final String country=al.optString("country","").trim();
    final String ipm=al.optString("ip","").trim();
    final long ts=al.optLong("ts",0);
    final boolean other=Conn.isOtherAlertSession(al);
    String loc="";
    if(!city.isEmpty()&&!country.isEmpty()) loc=city+", "+country;
    else if(!city.isEmpty()) loc=city;
    else if(!country.isEmpty()) loc=country;
    else if(!ipm.isEmpty()) loc="IP "+ipm;
    String when=ts>0?new SimpleDateFormat("dd.MM HH:mm",Locale.getDefault()).format(new Date(ts)):"";

    loginBanner.setVisibility(View.VISIBLE);
    LinearLayout card=new LinearLayout(this); card.setOrientation(LinearLayout.VERTICAL);
    card.setBackground(UI.rr(this,other?0xFF2B2017:0xFF14241E,18));
    int p=UI.dp(this,12); card.setPadding(p,p,p,p);
    FrameLayout.LayoutParams clp=new FrameLayout.LayoutParams(-1,-2); clp.topMargin=UI.dp(this,10);

    LinearLayout top=new LinearLayout(this); top.setGravity(Gravity.CENTER_VERTICAL);
    String tStr=(other?"⚠ ":"🛡 ")+getString(R.string.login_banner_title)+(all.size()>1?" (+"+(all.size()-1)+")":"")+(when.isEmpty()?"":" · "+when);
    TextView tvTitle=UI.tv(this,tStr,13,other?0xFFFFB74D:UI.ACC,true);
    top.addView(tvTitle,new LinearLayout.LayoutParams(0,-2,1f));
    View x=Icons.bare(this,Icons.CLOSE,28,UI.GRAY,6);
    x.setOnClickListener(v->Conn.ackAlert(aid));
    top.addView(x);
    card.addView(top);

    String msg=!loc.isEmpty()?getString(R.string.login_banner_body,dev,loc):getString(R.string.login_banner_dev_only,dev);
    TextView tvBody=UI.tv(this,msg,14,UI.TXT(),false); tvBody.setPadding(0,UI.dp(this,4),0,UI.dp(this,8));
    tvBody.setOnClickListener(v->startActivity(new Intent(this,PageActivity.class).putExtra("p","sessions")));
    card.addView(tvBody);

    LinearLayout btns=new LinearLayout(this); btns.setGravity(Gravity.CENTER_VERTICAL);
    TextView bYes=UI.tv(this,"✓  "+getString(R.string.login_banner_yes),13,UI.DARKTXT,true);
    bYes.setBackground(UI.rr(this,UI.ACC,14)); bYes.setPadding(UI.dp(this,12),UI.dp(this,6),UI.dp(this,12),UI.dp(this,6));
    bYes.setOnClickListener(v->Conn.ackAlert(aid));
    btns.addView(bYes,new LinearLayout.LayoutParams(-2,-2));

    TextView bEnd=UI.tv(this,(other?"⛔  "+getString(R.string.login_banner_end):"🖥  "+getString(R.string.ds_sessions)),13,other?0xFFFF7A7A:UI.TXT(),true);
    bEnd.setBackground(UI.rr(this,other?0xFF3A1D1D:0xFF25302B,14));
    bEnd.setPadding(UI.dp(this,12),UI.dp(this,6),UI.dp(this,12),UI.dp(this,6));
    LinearLayout.LayoutParams blp=new LinearLayout.LayoutParams(-2,-2); blp.leftMargin=UI.dp(this,8);
    bEnd.setOnClickListener(v->{
      if(other){
        bEnd.setEnabled(false);
        new Thread(() -> {
          final boolean ok=Conn.terminateAlertSession(al);
          runOnUiThread(() -> { Toast.makeText(me,ok?getString(R.string.login_banner_killed):getString(R.string.nx_net),Toast.LENGTH_SHORT).show(); refresh(); });
        }).start();
      } else {
        Conn.ackAlert(aid);
        startActivity(new Intent(this,PageActivity.class).putExtra("p","sessions"));
      }
    });
    btns.addView(bEnd,blp);
    card.addView(btns);
    loginBanner.addView(card,clp); }

  void wifiDialog(){
    LanMesh.kickScan();
    Mesh.sendHello(null);
    if(!Net.onLan()){
      try{ startActivity(new Intent(Settings.ACTION_WIFI_SETTINGS)); }catch(Exception e){}
      return;
    }
    final List<String> pIds=new ArrayList<>(Net.lanPeers);
    final List<String> labels=new ArrayList<>();
    for(String pid:pIds) labels.add("🟢  "+Store.display(this,pid)+"  ·  "+pid.substring(0,Math.min(8,pid.length())));
    AlertDialog.Builder b=new AlertDialog.Builder(this).setTitle(Tx.s(this,"Локальна мережа Wi-Fi ("+Mesh.conns.size()+")","Local Wi-Fi LAN ("+Mesh.conns.size()+")"));
    if(pIds.isEmpty()){
      b.setMessage(Tx.s(this,"Пошук пристроїв Nortix Talk+ у вашій мережі Wi-Fi…\nПереконайтеся, що обидва пристрої підключені до одного роутера.","Scanning for Nortix Talk+ devices on your Wi-Fi router…\nMake sure both devices are connected to the same router."));
    } else {
      b.setItems(labels.toArray(new String[0]),(d,w)->{
        String pid=pIds.get(w);
        Store.pair(pid);
        refresh();
        openChat(pid);
      });
    }
    b.setNeutralButton(Tx.s(this,"Налаштування Wi-Fi","Wi-Fi Settings"),(d,w)->{
      try{ startActivity(new Intent(Settings.ACTION_WIFI_SETTINGS)); }catch(Exception e){}
    });
    b.setNegativeButton(R.string.cancel,null);
    b.show();
  }

  void chatMenu(final int i){
    final String id=ids.get(i); final boolean ar=Store.isArchived(id), pn=Store.isPinned(id), mu=Store.isMuted(id);
    String[] o={(pn?"📌  "+getString(R.string.unpin):"📌  "+getString(R.string.pin)),(mu?"🔔  "+getString(R.string.unmute):"🔕  "+getString(R.string.mute)),
      (ar?"📤  "+getString(R.string.unarchive):"🗄  "+getString(R.string.archive)),"🗑  "+getString(R.string.delete)};
    new AlertDialog.Builder(this).setTitle(Icons.rich(this,titles.get(i))).setItems(Icons.items(this,o),(d,w)->{
      if(w==0){ Store.toggleSet("pin",id); refresh(); }
      else if(w==1){ Store.toggleSet("mute",id); refresh(); }
      else if(w==2){ Store.setArchived(id,!ar); Toast.makeText(this,ar?R.string.unarchived_toast:R.string.archived_toast,Toast.LENGTH_SHORT).show(); refresh(); }
      else confirmDelete(i); }).show(); }

  void confirmDelete(int i){
    final String id=ids.get(i); boolean sec=Store.isSecret(id);
    String msg=sec?getString(R.string.sec_del_msg):Tx.s(this,"Листування буде очищено. Контакт залишиться в «Контакти», і ви зможете писати знову.","The history will be cleared. The contact stays in Contacts so you can write again.");
    new AlertDialog.Builder(this).setTitle(Icons.rich(this,titles.get(i))).setMessage(Icons.rich(this,"🗑  "+getString(R.string.delete)+"\n\n"+msg))
      .setPositiveButton("OK",(d,w)->{ if(sec) Net.endSecretChat(id); Store.deleteChat(id); refresh(); }).setNegativeButton(R.string.cancel,null).show(); }

  void menu(){
    String[] o={"🔒  "+getString(R.string.sec_new),"↪  "+getString(R.string.my_qr),"📷  "+getString(R.string.scan),"🖼  "+getString(R.string.gallery),"👥  "+getString(R.string.new_chat),"📎  "+getString(R.string.add_link),"🔎  "+getString(R.string.public_search),"🆔  "+getString(R.string.find_by_id),"🗑  "+getString(R.string.delete)};
    new AlertDialog.Builder(this).setItems(Icons.items(this,o),(d,i)->{
      switch(i){
        case 0: newSecretChat(); break;
        case 1: Qr.show(this,Store.name(),Store.myLink("mnm2")); break;
        case 2: scan.launch(new Intent(this,QrScanActivity.class)); break;
        case 3: pick.launch("image/*"); break;
        case 4: newChat(); break;
        case 5: addLink(); break;
        case 6: startActivity(new Intent(this,PublicActivity.class)); break;
        case 7: startActivity(new Intent(this,FindActivity.class)); break;
        case 8: confirmDelete(0); break;
      }
    }).show();
  }
  void newSecretChat(){
    final List<String> cs=new ArrayList<>(); Iterator<String> it=Store.contacts().keys(); while(it.hasNext()) cs.add(it.next());
    if(cs.isEmpty()){ Toast.makeText(this,R.string.no_contacts,Toast.LENGTH_SHORT).show(); return; }
    List<String> ns=new ArrayList<>(); for(String id:cs) ns.add(Store.display(this,id));
    new AlertDialog.Builder(this).setTitle(Icons.rich(this,"🔒  "+getString(R.string.sec_new))).setItems(Icons.items(this,ns),(d,w)->{
      String sid=Net.startSecretChat(cs.get(w));
      if(sid!=null){ refresh(); openChat(sid); }
    }).show();
  }

  void addLink(){
    final EditText e=new IncogEdit(this); e.setHint("mnm2:… / mnmg2:…"); e.setInputType(InputType.TYPE_CLASS_TEXT);
    new AlertDialog.Builder(this).setTitle(R.string.add_link).setView(e)
      .setPositiveButton("OK",(d,w)->handleLink(e.getText().toString())).setNegativeButton(R.string.cancel,null).show();
  }

  void decodeUri(Uri u){
    if(u==null) return;
    try{
      Bitmap bmp=BitmapFactory.decodeStream(getContentResolver().openInputStream(u));
      int[] px=new int[bmp.getWidth()*bmp.getHeight()]; bmp.getPixels(px,0,bmp.getWidth(),0,0,bmp.getWidth(),bmp.getHeight());
      Result r=new MultiFormatReader().decode(new BinaryBitmap(new HybridBinarizer(new RGBLuminanceSource(bmp.getWidth(),bmp.getHeight(),px))));
      handleLink(r.getText());
    }catch(Exception e){ Toast.makeText(this,"QR?",Toast.LENGTH_SHORT).show(); }
  }

  void handleLink(String t){
    String[] p=t.trim().split(":");
    try{
      if(p.length==4&&p[0].equals("mnmm")){                 // mesh mailbox / hub: learn + trust it; the link is made over LAN/Wi-Fi Direct/Bluetooth discovery
        String id=Crypto.idOf(Crypto.unb64(p[1]));
        if(id.equals(Store.id())) return;
        Store.learn(id,p[1],p[2],Long.parseLong(p[3]),null); Store.pair(id);
        refresh();
        Mesh.scan();                                       // start Bluetooth + LAN discovery right away to reach the hub
        Toast.makeText(this,Tx.s(this,"Меш-хаб збережено. Переконайтесь, що він поруч і ввімкніть Mesh.","Mesh hub saved. Keep it nearby and enable Mesh."),Toast.LENGTH_LONG).show();
        return; }
      if(p.length>=4&&(p[0].equals("mnm2")||p[0].equals("mnmg2"))){
        String id=Crypto.idOf(Crypto.unb64(p[1]));
        if(id.equals(Store.id())) return;
        Store.learn(id,p[1],p[2],Long.parseLong(p[3]),null);
        Store.pair(id);
        if(p[0].equals("mnm2")){ refresh(); openChat(id); }
        else if(p.length==5||p.length==6){ JSONObject jr=new JSONObject().put("t","g_join").put("gid",p[4]); if(p.length==6) jr.put("tok",p[5]); Net.post(id,jr); Toast.makeText(this,"…",Toast.LENGTH_SHORT).show(); }
      } else Toast.makeText(this,"QR?",Toast.LENGTH_SHORT).show();
    }catch(Exception e){ Toast.makeText(this,"QR?",Toast.LENGTH_SHORT).show(); }
  }

  /** One screen for both: name, a "Channel" checkbox, and tick-boxes for the members. */
  void newChat(){
    final List<String> cs=new ArrayList<>(); Iterator<String> it=Store.contacts().keys(); while(it.hasNext()) cs.add(it.next());
    ScrollView sv=new ScrollView(this);
    LinearLayout box=new LinearLayout(this); box.setOrientation(LinearLayout.VERTICAL); int pd=UI.dp(this,20); box.setPadding(pd,pd,pd,pd); sv.addView(box);
    final EditText e=new IncogEdit(this); e.setHint(R.string.group_name); e.setSingleLine(true); box.addView(e);
    final CheckBox chb=new CheckBox(this); chb.setText("📢  "+getString(R.string.as_channel)); chb.setTextColor(UI.TXT()); chb.setTextSize(17); chb.setPadding(0,UI.dp(this,12),0,UI.dp(this,12));
    chb.setOnCheckedChangeListener((v,on)->e.setHint(on?R.string.channel_name:R.string.group_name)); box.addView(chb);
    final CheckBox pubb=new CheckBox(this); pubb.setText("🌐  "+getString(R.string.as_public)); pubb.setTextColor(UI.TXT()); pubb.setTextSize(17); pubb.setPadding(0,UI.dp(this,4),0,UI.dp(this,12)); box.addView(pubb);
    box.addView(UI.tv(this,getString(R.string.members),15,UI.GRAY,true));
    final List<CheckBox> boxes=new ArrayList<>();
    for(String id:cs){ CheckBox cb=new CheckBox(this); cb.setText(Store.display(this,id)); cb.setTextColor(UI.TXT()); cb.setTextSize(17); box.addView(cb); boxes.add(cb); }
    final AlertDialog dlg=new AlertDialog.Builder(this).setTitle(R.string.new_chat).setView(sv)
      .setPositiveButton(R.string.create,null).setNegativeButton(R.string.cancel,null).create();
    dlg.show();
    dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
      String n=e.getText().toString().trim(); if(n.isEmpty()){ e.requestFocus(); return; }
      boolean ch=chb.isChecked(); List<String> sel=new ArrayList<>();
      for(int i=0;i<boxes.size();i++) if(boxes.get(i).isChecked()) sel.add(cs.get(i));
      if(!ch&&sel.size()>Net.MAXG-1){ Toast.makeText(this,R.string.group_limit,Toast.LENGTH_SHORT).show(); return; }
      dlg.dismiss(); create(n,ch?"c":"g",sel,pubb.isChecked()); });
  }
  void create(String n,String type,List<String> mem,boolean pub){
    try{
      byte[] b=new byte[8]; new SecureRandom().nextBytes(b); StringBuilder s=new StringBuilder("g"); for(byte x:b) s.append(String.format("%02x",x));
      String gid=s.toString(); JSONArray ms=new JSONArray(); ms.put(Store.id()); for(String m:mem) ms.put(m);
      Store.putGroup(gid,new JSONObject().put("name",n).put("type",type).put("owner",Store.id()).put("members",ms).put("pub",pub));
      if(!pub) Store.tok(gid);                                  // private: only the secret link (or an invite from me) gets people in
      Net.sendInvite(gid); if(pub) Net.publishDir(gid,false); openChat(gid);
    }catch(Exception e){}
  }
}
