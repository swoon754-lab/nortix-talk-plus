package com.mnm.app;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.widget.Toast;
import org.json.JSONArray;
import org.json.JSONObject;
import java.lang.ref.WeakReference;
import java.text.DateFormat;
import java.util.Date;

/**
 * Session security, like "Active sessions" in Telegram.
 * When this account is opened on ANOTHER phone (account transfer), the new phone sends a signed and encrypted "new login" notice to the account's own
 * mailbox. Every phone that still has the account shows "Login to your account: Approve / Reject". Reject sends a signed "end session" order to that phone
 * (an honest app erases itself) and renews my receive key + ratchet keys so a copied session is cut off as soon as I send the next message.
 * Events are sealed with a key derived from the identity key and signed with it, so relay servers see only an opaque blob.
 * Limits: whoever holds the identity key can sign too, so "reject" cannot take the key back from a modified app; and the relay keeps the notice for ~12 h.
 */
public class DevSec {
  static final String PFX="DS1.";
  static final long MAX_AGE=3*86400000L;
  static WeakReference<Activity> top=new WeakReference<>(null);
  static AlertDialog shown;

  /** Random id of THIS install. Never exported, so a moved account gets a new one on the new phone. */
  static String did(){ String d=Store.s("did",""); if(d.isEmpty()){ d=Crypto.b64(Crypto.rnd(9)); Store.ps("did",d); } return d; }
  static String devName(){ String m=Build.MANUFACTURER==null?"":Build.MANUFACTURER, d=Build.MODEL==null?"":Build.MODEL;
    String s=d.toLowerCase().startsWith(m.toLowerCase())?d:(m+" "+d); s=s.trim(); return s.isEmpty()?"Android":s; }
  static byte[] key() throws Exception { return Crypto.hkdf(Crypto.unb64(Store.s("sk","")),Crypto.u8("mnm-devsec-v1"),Crypto.u8("events"),32); }

  // ---------- storage of the session list: did -> {n: name, t: first seen, s: p(ending) | ok | bad} ----------
  static synchronized JSONObject list(){ try{ return new JSONObject(Store.s("ds_list","{}")); }catch(Exception e){ return new JSONObject(); } }
  static synchronized void put(String d,String n,long t,String s){ try{ JSONObject l=list(); l.put(d,new JSONObject().put("n",n).put("t",t).put("s",s)); Store.ps("ds_list",l.toString()); }catch(Exception e){} }
  static synchronized void setState(String d,String s){ try{ JSONObject l=list(); JSONObject o=l.optJSONObject(d); if(o==null) return; o.put("s",s); Store.ps("ds_list",l.toString()); }catch(Exception e){} }
  static boolean trusted(String d){ JSONObject o=list().optJSONObject(d); return o!=null&&"ok".equals(o.optString("s")); }
  static synchronized boolean fresh(String ev){
    try{ JSONArray a=new JSONArray(Store.s("ds_seen","[]"));
      for(int i=0;i<a.length();i++) if(ev.equals(a.optString(i))) return false;
      a.put(ev); JSONArray n=new JSONArray(); for(int i=Math.max(0,a.length()-60);i<a.length();i++) n.put(a.get(i));
      Store.ps("ds_seen",n.toString()); return true;
    }catch(Exception e){ return false; } }

  // ---------- wire ----------
  static String wire(JSONObject o) throws Exception {
    o.put("did",did()).put("name",devName()).put("ts",System.currentTimeMillis()).put("ev",Crypto.b64(Crypto.rnd(9)));
    String inner=o.toString();
    byte[] sig=Crypto.sign(Store.signPriv(),Crypto.cat(Crypto.u8("mnm-ds|"),Crypto.u8(inner)));
    JSONObject env=new JSONObject().put("b",inner).put("s",Crypto.b64(sig));
    return PFX+Crypto.b64(Crypto.gcmEnc(key(),Crypto.u8(env.toString()),Crypto.u8("mnm-ds"))); }
  /** Posts an event to the account's own mailbox (every phone that has the account polls it); queued in the outbox when offline. */
  static void send(final JSONObject o){
    new Thread(() -> { try{ String w=wire(o); if(!Net.httpPost(Store.id(),w)) Store.addOut(Store.id(),w); }catch(Exception e){} }).start(); }

  /** Called on the NEW phone right after the account was imported. */
  static void announceLogin(){
    try{ Store.ps("ds_me","new"); send(new JSONObject().put("t","dl")); }catch(Exception e){} }

  // ---------- incoming ----------
  static void onWire(String body){
    try{
      byte[] raw=Crypto.gcmDec(key(),Crypto.unb64(body.substring(PFX.length())),Crypto.u8("mnm-ds"));
      JSONObject env=new JSONObject(new String(raw,"UTF-8")); String inner=env.getString("b");
      if(!Crypto.verify(Crypto.pubFrom(Crypto.unb64(Store.sp())),Crypto.cat(Crypto.u8("mnm-ds|"),Crypto.u8(inner)),Crypto.unb64(env.getString("s")))) return;
      JSONObject e=new JSONObject(inner);
      String from=e.getString("did"); if(from.equals(did())) return;
      long ts=e.optLong("ts"); if(Math.abs(System.currentTimeMillis()-ts)>MAX_AGE) return;
      if(!fresh(e.getString("ev"))) return;
      String t=e.getString("t"), to=e.optString("to"), me=Store.s("ds_me","");
      switch(t){
        case "dl": if(!me.equals("new")) onLogin(from,e.optString("name"),ts); break;
        case "da":
          if(to.equals(did())){ if(me.equals("new")){ Store.ps("ds_me","ok"); put(from,e.optString("name"),ts,"ok"); approvedNotice(e.optString("name")); } }
          else if(trusted(from)) setState(to,"ok");
          break;
        case "dk":
          if(to.equals(did())){ if(trusted(from)||me.equals("new")) onKilled(); }
          else if(trusted(from)) setState(to,"bad");
          break;
        default: break; }
    }catch(Exception e){} }

  static void onLogin(String from,String name,long ts){
    JSONObject o=list().optJSONObject(from);
    if(o!=null){ if("bad".equals(o.optString("s"))) kill(from); return; }          // already rejected: repeat the order
    put(from,name,ts,"p"); Store.ps("ds_ask",from);
    notifyLogin(); poke(); }

  static void onKilled(){
    try{ Store.reset(); Store.pb("ds_killed",true); Net.kick(); }catch(Exception e){}
    final Activity a=top.get();
    if(a!=null) a.runOnUiThread(() -> a.startActivity(new Intent(a,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TASK))); }

  static void approvedNotice(final String name){
    final Activity a=top.get();
    if(a!=null) a.runOnUiThread(() -> Toast.makeText(a,a.getString(R.string.ds_done,name),Toast.LENGTH_LONG).show()); }

  // ---------- my decisions ----------
  static void kill(String d){ try{ send(new JSONObject().put("t","dk").put("to",d)); }catch(Exception e){} }
  static void decide(String d,boolean approve){
    try{
      Store.ps("ds_ask","");
      if(approve){ setState(d,"ok"); send(new JSONObject().put("t","da").put("to",d)); }
      else endSession(d);
    }catch(Exception e){} }
  /** Reject / end: order the other phone to sign out, then renew my receive key and push a fresh ratchet step to every contact. */
  static void endSession(String d){
    setState(d,"bad"); kill(d);
    new Thread(() -> { try{ Store.newDh(); Net.announce(); }catch(Exception e){} }).start(); }

  /** Telegram-style "Terminate all other sessions": every session that is not already rejected gets the end order, keys are renewed once. */
  static void endAll(){
    try{
      Store.ps("ds_ask","");
      JSONObject l=list(); java.util.Iterator<String> it=l.keys(); java.util.List<String> ds=new java.util.ArrayList<>();
      while(it.hasNext()){ String d=it.next(); JSONObject o=l.optJSONObject(d); if(o!=null&&!"bad".equals(o.optString("s"))) ds.add(d); }
      if(ds.isEmpty()) return;
      for(String d:ds){ setState(d,"bad"); kill(d); }
      new Thread(() -> { try{ Store.newDh(); Net.announce(); }catch(Exception e){} }).start();
    }catch(Exception e){} }
  /** Number of other devices that are active or waiting for a decision. */
  static int others(){
    JSONObject l=list(); java.util.Iterator<String> it=l.keys(); int n=0;
    while(it.hasNext()){ JSONObject o=l.optJSONObject(it.next()); if(o!=null&&!"bad".equals(o.optString("s"))) n++; }
    return n; }

  // ---------- UI ----------
  static void poke(){ final Activity a=top.get(); if(a!=null) a.runOnUiThread(() -> ui(a)); }
  static void ui(final Activity a){
    try{
      if(a.isFinishing()) return;
      if(Store.b("ds_killed",false)){
        Store.pb("ds_killed",false);
        new AlertDialog.Builder(a).setTitle(R.string.ds_killed_t).setMessage(R.string.ds_killed_m).setPositiveButton("OK",null).show(); return; }
      if(shown!=null&&shown.isShowing()) return;
      final String d=Store.s("ds_ask",""); if(d.isEmpty()) return;
      if(System.currentTimeMillis()<Store.p.getLong("ds_snz",0)) return;
      JSONObject it=list().optJSONObject(d);
      if(it==null||!"p".equals(it.optString("s"))){ Store.ps("ds_ask",""); return; }
      String when=DateFormat.getDateTimeInstance(DateFormat.MEDIUM,DateFormat.SHORT).format(new Date(it.optLong("t")));
      shown=new AlertDialog.Builder(a).setTitle(R.string.ds_title).setMessage(a.getString(R.string.ds_msg,it.optString("n"),when))
        .setPositiveButton(R.string.ds_ok,(x,i)->{ decide(d,true); })
        .setNegativeButton(R.string.ds_no,(x,i)->{ decide(d,false); })
        .setNeutralButton(R.string.ds_later,(x,i)->{ Store.p.edit().putLong("ds_snz",System.currentTimeMillis()+600000L).apply(); })
        .setCancelable(false).show();
    }catch(Exception e){} }

  static void notifyLogin(){
    try{
      Context c=Store.ctx; Context lc=BaseAct.loc(c); NetService.channels(c);
      Intent in=new Intent(c,PageActivity.class).putExtra("p","sessions").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
      PendingIntent pi=PendingIntent.getActivity(c,77,in,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
      Notification n=NetService.nb(c,NetService.CM).setContentTitle(lc.getString(R.string.ds_title)).setContentText(lc.getString(R.string.ds_notif_t))
        .setSmallIcon(android.R.drawable.stat_notify_error).setContentIntent(pi).setAutoCancel(true).build();
      ((NotificationManager)c.getSystemService(Context.NOTIFICATION_SERVICE)).notify(77,n);
    }catch(Exception e){} }
}
