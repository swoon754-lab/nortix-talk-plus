package com.mnm.app;
import android.content.Context;
import android.content.SharedPreferences;
import org.json.*;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.security.KeyPair;
import java.security.PrivateKey;
import java.util.*;
public class Store {
  static SharedPreferences p; static Context ctx;
  static volatile boolean vaultBlocked; static volatile String vaultError;
  static final String SAVED="saved";
  static final long ROT=3L*86400000L, RETAIN=14L*86400000L;

  static synchronized void init(Context c){
    ctx=c.getApplicationContext(); if(p!=null) return;
    try{
      p=new SecurePrefs(ctx,ctx.getSharedPreferences("mnm",0));
      ensure(); migratePairs(); migrateSecurity(); UI.applyTheme();
    }catch(RuntimeException e){
      p=new BlockedPrefs(); vaultBlocked=true; vaultError=e.getMessage(); } }
  static boolean blocked(){ return vaultBlocked; }
  /** One-time privacy upgrade: Mesh off for every existing user, relay-only calls on for everyone until explicitly opted out with a warning. */
  static synchronized void migrateSecurity(){
    if(p.getBoolean("sec_mig_v1",false)) return;
    p.edit().putBoolean("mesh",false).putBoolean("wrelay",true).putBoolean("sec_mig_v1",true).commit(); }
  static void ensure(){
    if(p.getBoolean("v2",false)) return;
    try{
      p.edit().clear().commit();
      KeyPair s=Crypto.genEc(); byte[] sp=Crypto.rawPub(s.getPublic());
      p.edit().putBoolean("v2",true).putBoolean("pr_mig",true).putString("sk",Crypto.b64(Crypto.rawPriv(s.getPrivate()))).putString("sp",Crypto.b64(sp))
        .putString("id",Crypto.idOf(sp)).putString("name","Anon").commit();
      newDh();
    }catch(Exception e){ throw new RuntimeException(e); } }
  static void reset(){
    p.edit().clear().commit(); Sessions.forgetAll(); Conn.mySessId=""; Conn.setAlerts(null); ensure();
    new File(ctx.getFilesDir(),"avatar.png").delete(); new File(ctx.getFilesDir(),"wall.jpg").delete();
    File[] fs=new File(ctx.getFilesDir(),"media").listFiles(); if(fs!=null) for(File f:fs) f.delete();
    File[] av=ctx.getFilesDir().listFiles(); if(av!=null) for(File f:av) if(f.getName().startsWith("av_")) f.delete();
    Lock.locked=false; }

  // ---- identity & keys ----
  /** "Me" in chats / groups: the ACCOUNT id. On a linked device (Smart TV) that is the phone's account, not this device's own key. */
  static String id(){ return isLinked()?p.getString("acc_id",""):p.getString("id",""); }
  /** This install's own identity key id (used for crypto: ratchet sessions, signatures, device auth). */
  static String devId(){ return p.getString("id",""); }
  static String accountId(){ return id(); }
  /** Linked device (Smart TV): signs in to an existing account, the phone approves it (Settings -> Devices). */
  static boolean isLinked(){ return p!=null&&p.getBoolean("is_linked",false); }
  static boolean linkReady(){ return isLinked()&&!p.getString("dev_cert","").isEmpty(); }
  static String sp(){ return p.getString("sp",""); }
  static String name(){ return p.getString("name","Anon"); }
  static void setName(String n){ p.edit().putString("name",n).apply(); }

  // ---- "about me" (bio), shown to contacts and in the people search ----
  static final int BIO_MAX=70;
  static String bio(){ return p.getString("bio",""); }
  static String cleanBio(String b){ if(b==null) return ""; b=b.replace('\n',' ').trim(); return b.length()>BIO_MAX?b.substring(0,BIO_MAX):b; }
  static void setBio(String b){ p.edit().putString("bio",cleanBio(b)).apply(); }
  static String peerBio(String id){ JSONObject o=contacts().optJSONObject(id); return o==null?"":o.optString("bio",""); }
  static synchronized void setPeerBio(String id,String bio){
    try{ JSONObject c=contacts(); JSONObject o=c.optJSONObject(id); if(o==null) return;
      bio=cleanBio(bio); if(bio.equals(o.optString("bio",""))) return;
      if(bio.isEmpty()) o.remove("bio"); else o.put("bio",bio);
      c.put(id,o); p.edit().putString("c",c.toString()).apply(); }catch(Exception e){} }

  // ---- privacy: who can find me by ID / who can call me. Values: "all", "contacts" (paired), "nobody" ----
  /** Default "contacts": a new or updated install is NOT listed in the public people directory until the owner chooses "all". */
  static String findMode(){ return p.getString("find","contacts"); }
  static String callMode(){ String m=p.getString("callm",""); if(m.isEmpty()) m=p.getBoolean("calls",true)?"all":"nobody"; return m; }
  static boolean callAllowed(String id){
    if(isBlocked(id)) return false;
    String m=callMode(); if(m.equals("all")) return true; if(m.equals("nobody")) return false; return isPaired(id); }
  // ---- blocked users ----
  static synchronized Set<String> blockedSet(){ Set<String> s=new HashSet<>(); try{ JSONArray a=new JSONArray(p.getString("blk","[]")); for(int i=0;i<a.length();i++) s.add(a.optString(i)); }catch(Exception e){} return s; }
  static boolean isBlocked(String id){
    if(id==null||id.isEmpty()) return false;
    if(isSecret(id)){ String pe=secretPeer(id); if(!pe.isEmpty()) id=pe; }
    return blockedSet().contains(id); }
  static synchronized void setBlocked(String id,boolean on){
    if(id==null||id.isEmpty()) return;
    if(isSecret(id)){ String pe=secretPeer(id); if(!pe.isEmpty()) id=pe; }
    Set<String> s=blockedSet();
    if(on?!s.add(id):!s.remove(id)) return;
    p.edit().putString("blk",new JSONArray(s).toString()).apply(); }
  static synchronized List<String> blockedList(){ return new ArrayList<>(blockedSet()); }
  /** A contact is "paired" when I added him myself (QR / link / ID search) or I wrote to / called him. People who only wrote to me are not paired. */
  static boolean isPaired(String id){ JSONObject o=contacts().optJSONObject(id); return o!=null&&o.optInt("pr")==1; }
  static synchronized void pair(String id){
    try{ JSONObject c=contacts(); JSONObject o=c.optJSONObject(id); if(o==null||o.optInt("pr")==1) return; o.put("pr",1); c.put(id,o); p.edit().putString("c",c.toString()).apply(); }catch(Exception e){} }
  /** One-time upgrade: everybody already in the list counts as paired. */
  static synchronized void migratePairs(){
    if(p.getBoolean("pr_mig",false)) return;
    try{ JSONObject c=contacts(); Iterator<String> it=c.keys(); while(it.hasNext()){ JSONObject o=c.optJSONObject(it.next()); if(o!=null) o.put("pr",1); }
      p.edit().putString("c",c.toString()).putBoolean("pr_mig",true).apply(); }catch(Exception e){} }

  // ---- people directory cache (cards found by ID search) ----
  static synchronized JSONObject people(){ try{ return new JSONObject(p.getString("ppl","{}")); }catch(Exception e){ return new JSONObject(); } }
  static synchronized void putPeople(JSONObject d){ p.edit().putString("ppl",d.toString()).apply(); }
  static PrivateKey signPriv() throws Exception { return Crypto.privFrom(Crypto.unb64(p.getString("sk",""))); }
  static synchronized JSONArray dhArr(){ try{ return new JSONArray(p.getString("dhk","[]")); }catch(Exception e){ return new JSONArray(); } }
  static synchronized void newDh() throws Exception {
    KeyPair k=Crypto.genEc(); JSONArray a=dhArr();
    a.put(new JSONObject().put("pub",Crypto.b64(Crypto.rawPub(k.getPublic()))).put("priv",Crypto.b64(Crypto.rawPriv(k.getPrivate()))).put("ts",System.currentTimeMillis()));
    p.edit().putString("dhk",a.toString()).commit(); }
  static byte[] dhPub(){ JSONArray a=dhArr(); return Crypto.unb64(a.optJSONObject(a.length()-1).optString("pub")); }
  static byte[] dhPriv(){ JSONArray a=dhArr(); return Crypto.unb64(a.optJSONObject(a.length()-1).optString("priv")); }
  static long dhTs(){ JSONArray a=dhArr(); return a.optJSONObject(a.length()-1).optLong("ts"); }
  static List<byte[][]> dhKeys(){
    List<byte[][]> l=new ArrayList<>(); JSONArray a=dhArr();
    for(int i=0;i<a.length();i++){ JSONObject o=a.optJSONObject(i); l.add(new byte[][]{Crypto.unb64(o.optString("pub")),Crypto.unb64(o.optString("priv"))}); }
    return l; }
  /** Rotates the receive key every 3 days, deletes keys retired more than 14 days ago. Returns true if rotated. */
  static synchronized boolean rotateIfNeeded(){
    if(isLinked()) return false;                       // the phone's certificate covers this exact key: a linked device never rotates it
    try{
      JSONArray a=dhArr(); long now=System.currentTimeMillis(); boolean rot=false;
      if(a.length()==0||now-a.getJSONObject(a.length()-1).optLong("ts")>=ROT){ newDh(); a=dhArr(); rot=true; }
      JSONArray n=new JSONArray();
      for(int i=0;i<a.length();i++){ boolean last=i==a.length()-1; if(last||now-a.getJSONObject(i+1).optLong("ts")<RETAIN) n.put(a.get(i)); }
      if(n.length()!=a.length()) p.edit().putString("dhk",n.toString()).commit();
      return rot;
    }catch(Exception e){ return false; } }
  static String myLink(String prefix){
    if(isLinked()){ String asp=s("acc_sp",""), adh=s("acc_dh",""); if(!asp.isEmpty()&&!adh.isEmpty()) return prefix+":"+asp+":"+adh+":"+p.getLong("acc_dt",0); }
    return prefix+":"+sp()+":"+Crypto.b64(dhPub())+":"+dhTs(); }
  /** Bluetooth MACs of the mesh mailbox / hub devices this phone dials directly (scanned from their QR). */
  static synchronized java.util.Set<String> meshPeers(){ java.util.Set<String> d=new java.util.HashSet<>(); try{ java.util.Set<String> x=p.getStringSet("partners",null); if(x!=null) d.addAll(x); }catch(Exception e){} return d; }
  static synchronized void addMeshPeer(String mac){ try{ java.util.Set<String> d=meshPeers(); d.add(mac); p.edit().putStringSet("partners",d).apply(); }catch(Exception e){} }

  static String s(String k,String d){ return p.getString(k,d); }
  static int i(String k,int d){ return p.getInt(k,d); }
  static boolean b(String k,boolean d){ return p.getBoolean(k,d); }
  static void ps(String k,String v){ p.edit().putString(k,v).apply(); }
  static void pi(String k,int v){ p.edit().putInt(k,v).apply(); }
  static void pb(String k,boolean v){ p.edit().putBoolean(k,v).apply(); }
  /** Synchronous write: survives the process being killed right after (used by the Tor crash guard). */
  static void pic(String k,int v){ p.edit().putInt(k,v).commit(); }

  // ---- contacts ----
  static synchronized JSONObject contacts(){ try{ return new JSONObject(p.getString("c","{}")); }catch(Exception e){ return new JSONObject(); } }
  /** Adds or updates a contact. The identity (signing key) never changes for an id; the receive key is updated only by a newer timestamp. */
  static synchronized void learn(String id,String sp,String dh,long dt,String peerName){
    try{
      if(!Crypto.idOf(Crypto.unb64(sp)).equals(id)) return;
      JSONObject c=contacts(); JSONObject o=c.optJSONObject(id);
      if(o==null){ o=new JSONObject(); o.put("sp",sp); o.put("dt",-1L); }
      else if(!sp.equals(o.optString("sp"))) return;
      if(dh!=null&&!dh.isEmpty()&&dt>o.optLong("dt",-1)){ try{ Crypto.pubFrom(Crypto.unb64(dh)); o.put("dh",dh); o.put("dt",dt); }catch(Exception e){} }
      if(peerName!=null&&!peerName.isEmpty()) o.put("pn",peerName.length()>40?peerName.substring(0,40):peerName);
      c.put(id,o); p.edit().putString("c",c.toString()).apply();
    }catch(Exception e){} }
  /** Per-contact optional "verifiedAt" timestamp (safety number marked by the user). Absence = not verified. */
  static synchronized long contactVerifiedAt(String id){ JSONObject c=contacts(); JSONObject o=c.optJSONObject(id); return o==null?0L:o.optLong("vat",0L); }
  static synchronized void setContactVerified(String id,boolean on){
    try{ JSONObject c=contacts(); JSONObject o=c.optJSONObject(id); if(o==null){ o=new JSONObject(); c.put(id,o); }
      if(on) o.put("vat",System.currentTimeMillis()); else o.remove("vat");
      p.edit().putString("c",c.toString()).apply(); }catch(Exception e){} }
  /** A contact whose messages reached me with the ratchet protocol: from now on I never accept the old per-message format from them (no downgrade). */
  static synchronized void markV3(String id){
    try{ JSONObject c=contacts(); JSONObject o=c.optJSONObject(id); if(o==null||o.optInt("v3")==1) return; o.put("v3",1); c.put(id,o); p.edit().putString("c",c.toString()).apply(); }catch(Exception e){} }
  static boolean isV3(String id){ JSONObject o=contacts().optJSONObject(id); return o!=null&&o.optInt("v3")==1; }
  static synchronized void rename(String id,String n){
    try{ JSONObject c=contacts(); JSONObject o=c.optJSONObject(id); if(o==null) return; o.put("n",n); c.put(id,o); p.edit().putString("c",c.toString()).apply(); }catch(Exception e){} }
  static String peerName(String id){ JSONObject o=contacts().optJSONObject(id); return o==null?"":o.optString("pn",""); }
  static byte[] dhOf(String id){
    if(isLinked()&&id.equals(accountId())){ String adh=s("acc_dh",""); if(!adh.isEmpty()) return Crypto.unb64(adh); }
    JSONObject o=contacts().optJSONObject(id); if(o==null||o.optString("dh","").isEmpty()) return Devices.dhOfDevice(id); return Crypto.unb64(o.optString("dh")); }
  static boolean blockShots(){ try{ return p.getBoolean("shots_block",true); }catch(Throwable t){ return true; } }
  static void setBlockShots(boolean v){ try{ p.edit().putBoolean("shots_block",v).apply(); }catch(Throwable t){} }
  static boolean isSecret(String id){ return id!=null&&id.startsWith("sec_"); }
  static synchronized JSONObject secretChats(){ try{ return new JSONObject(s("sec_chats","{}")); }catch(Exception e){ return new JSONObject(); } }
  static synchronized JSONObject secretChat(String sid){ return secretChats().optJSONObject(sid); }
  static synchronized void putSecretChat(String sid,JSONObject sc){ try{ JSONObject a=secretChats(); a.put(sid,sc); ps("sec_chats",a.toString()); }catch(Exception e){} }
  static String secretPeer(String sid){ JSONObject sc=secretChat(sid); return sc==null?"":sc.optString("peer",""); }
  static byte[] secFp(String pubA,String pubB){
    try{ String a=pubA==null?"":pubA, b=pubB==null?"":pubB; String lo=a.compareTo(b)<=0?a:b, hi=a.compareTo(b)<=0?b:a;
      return Crypto.sha256(Crypto.u8("nx-sec-v1|"+lo+"|"+hi)); }catch(Exception e){ return new byte[32]; } }
  static String display(Context c,String id){
    if(id.equals(SAVED)) return c.getString(R.string.saved);
    if(id.equals(Official.ID)) return c.getString(R.string.app_name);
    if(isSecret(id)){
      String p=secretPeer(id);
      return "🔒 "+(p.isEmpty()?id.substring(0,Math.min(8,id.length())):display(c,p)); }
    JSONObject g=group(id); if(g!=null){ String ln=g.optString("ln",""); return ln.isEmpty()?g.optString("name"):ln; }
    JSONObject o=contacts().optJSONObject(id); if(o==null) return id;
    String n=o.optString("n",""); if(!n.isEmpty()) return n;
    n=o.optString("pn",""); return n.isEmpty()? id.substring(0,Math.min(8,id.length())): n; }

  // ---- groups ----
  static synchronized JSONObject groups(){ try{ return new JSONObject(p.getString("g","{}")); }catch(Exception e){ return new JSONObject(); } }
  static JSONObject group(String id){ return groups().optJSONObject(id); }
  static synchronized void putGroup(String id,JSONObject g){ try{ JSONObject a=groups(); a.put(id,g); p.edit().putString("g",a.toString()).apply(); }catch(Exception e){} }
  static boolean canPost(String id){
    if(id.equals(Official.ID)) return Official.isOwner();
    if(isSecret(id)){ JSONObject sc=secretChat(id); return sc!=null&&"open".equals(sc.optString("state")); }
    JSONObject g=group(id); return g==null||!g.optString("type").equals("c")||g.optString("owner").equals(id())||g.optBoolean("adm"); }
  static String applyInvite(JSONObject g,String from){
    try{
      String gid=g.getString("gid"); if(!g.getString("owner").equals(from)) return null;
      JSONObject old=group(gid); if(old!=null&&!old.optString("owner").equals(from)) return null;
      JSONArray ids=new JSONArray(), ms=g.getJSONArray("members");
      for(int i=0;i<ms.length();i++){
        JSONObject o=ms.getJSONObject(i); String mid=o.getString("id");
        if(!Crypto.idOf(Crypto.unb64(o.getString("sp"))).equals(mid)) continue;
        ids.put(mid);
        if(!mid.equals(id())) learn(mid,o.getString("sp"),o.optString("dh",""),o.optLong("dt",0),o.optString("n")); }
      JSONObject ng=new JSONObject().put("name",g.getString("name")).put("type",g.getString("type")).put("owner",from).put("members",ids);
      if(old!=null&&!old.optString("ln","").isEmpty()) ng.put("ln",old.optString("ln"));
      ng.put("desc",g.optString("desc","")).put("adm",g.optBoolean("adm")).put("pub",g.optBoolean("pub"));
      if(g.optBoolean("ver",false)){ ng.put("ver",true); ng.put("vs",g.optString("vs","")); }
      if(old!=null&&old.optLong("avt",0)>0) ng.put("avt",old.optLong("avt"));
      putGroup(gid,ng);
      return gid;
    }catch(Exception e){ return null; } }
  static JSONArray without(JSONArray a,String id) throws JSONException {
    JSONArray n=new JSONArray(); if(a!=null) for(int i=0;i<a.length();i++) if(!id.equals(a.optString(i))) n.put(a.optString(i)); return n; }
  static synchronized void delFromArr(String gid,String key,String id){
    try{ JSONObject g=group(gid); if(g==null) return; g.put(key,without(g.optJSONArray(key),id)); putGroup(gid,g); }catch(Exception e){} }
  static synchronized void addToArr(String gid,String key,String id){
    try{ JSONObject g=group(gid); if(g==null) return; JSONArray a=g.optJSONArray(key); if(a==null) a=new JSONArray();
      for(int i=0;i<a.length();i++) if(id.equals(a.optString(i))) return;
      a.put(id); g.put(key,a); putGroup(gid,g); }catch(Exception e){} }
  // ---- ban list, public flag, private invite token (owner side) ----
  static boolean isPub(String gid){ JSONObject g=group(gid); return g!=null&&g.optBoolean("pub"); }
  static boolean isBanned(String gid,String id){ JSONObject g=group(gid); return g!=null&&Net.has(g.optJSONArray("ban"),id); }
  static List<String> banned(String gid){
    List<String> l=new ArrayList<>(); JSONObject g=group(gid); JSONArray a=g==null?null:g.optJSONArray("ban");
    if(a!=null) for(int i=0;i<a.length();i++) l.add(a.optString(i)); return l; }
  /** Bans: removes the user from members / admins and puts him on the ban list (he cannot join again, by link or from the public search). */
  static void ban(String gid,String id){ removeMember(gid,id); addToArr(gid,"ban",id); }
  static void unban(String gid,String id){ delFromArr(gid,"ban",id); }
  /** Secret part of the invite link of a PRIVATE group / channel. Created on first use; "Reset link" makes a new one (old links stop working). */
  static synchronized String tok(String gid){
    JSONObject g=group(gid); if(g==null) return ""; String t=g.optString("tok","");
    if(t.isEmpty()){ t=Crypto.hex(Crypto.rnd(8),8); setGroupField(gid,"tok",t); }
    return t; }
  static void removeMember(String gid,String id){ delFromArr(gid,"members",id); delFromArr(gid,"admins",id); }
  static synchronized void setGroupField(String gid,String key,Object v){
    try{ JSONObject g=group(gid); if(g==null) return; g.put(key,v); putGroup(gid,g); }catch(Exception e){} }
  static List<String> allChats(){
    List<String> l=new ArrayList<>(); l.add(SAVED); if(Official.enabled()) l.add(Official.ID);
    Iterator<String> it=secretChats().keys(); while(it.hasNext()) l.add(it.next());
    it=groups().keys(); while(it.hasNext()) l.add(it.next());
    it=contacts().keys(); while(it.hasNext()){ String cid=it.next(); if(msgs(cid).length()>0) l.add(cid); }   // people with no conversation stay in Contacts / global search, not on the home screen
    return l; }

  // ---- public directory cache (entries found in the public search) ----
  static synchronized JSONObject dir(){ try{ return new JSONObject(p.getString("dir","{}")); }catch(Exception e){ return new JSONObject(); } }
  static synchronized void putDir(JSONObject d){ p.edit().putString("dir",d.toString()).apply(); }

  // ---- archive (Signal / Telegram style) ----
  /** Archived chats are hidden from the main list. A new incoming message brings the chat back, unless "keep archived" is on (Telegram). */
  static synchronized Set<String> archived(){
    Set<String> s=new HashSet<>();
    try{ JSONArray a=new JSONArray(p.getString("arch","[]")); for(int i=0;i<a.length();i++) s.add(a.optString(i)); }catch(Exception e){}
    return s; }
  static boolean isArchived(String id){ return archived().contains(id); }
  static synchronized void setArchived(String id,boolean on){
    Set<String> s=archived(); if(on?!s.add(id):!s.remove(id)) return;
    p.edit().putString("arch",new JSONArray(s).toString()).apply(); ChatsWidget.refresh(ctx); }
  static int archivedCount(){ int n=0; Set<String> s=archived(); for(String id:s) if(allChats().contains(id)) n++; return n; }
  static int archivedUnread(){ int n=0; for(String id:archived()) n+=unread(id); return n; }
  static boolean keepArchived(){ return b("keep_arch",false); }
  /** "Hide archive": the archive row disappears from the top of the list; pull the list down to open it. */
  static boolean archHidden(){ return b("arch_hide",false); }

  // ---- pinned / muted chats (Telegram / Signal style) ----
  static synchronized Set<String> idSet(String key){
    Set<String> s=new HashSet<>();
    try{ JSONArray a=new JSONArray(p.getString(key,"[]")); for(int i=0;i<a.length();i++) s.add(a.optString(i)); }catch(Exception e){}
    return s; }
  static synchronized boolean toggleSet(String key,String id){
    Set<String> s=idSet(key); boolean on=s.add(id); if(!on) s.remove(id);
    p.edit().putString(key,new JSONArray(s).toString()).apply(); ChatsWidget.refresh(ctx); return on; }
  static boolean isPinned(String id){ return idSet("pin").contains(id); }
  static boolean isMuted(String id){ return idSet("mute").contains(id); }

  // ---- messages & media ----
  static File mediaFile(String id){ File d=new File(ctx.getFilesDir(),"media"); d.mkdirs(); return new File(d,id.replaceAll("[^A-Za-z0-9-]","")); }
  static void writeMedia(String id,byte[] b) throws IOException { FileOutputStream f=new FileOutputStream(mediaFile(id)); f.write(b); f.close(); }
  static String label(JSONObject m){
    if(m.optBoolean("sys")){
      String tx=m.optString("text","");
      if(tx.startsWith("pin:")) return "📌 "+tx.substring(4);
      if(tx.startsWith("sec_")) return "🔒";
      if(tx.startsWith("ttl:")) return "⏱";
      return "📞"; }
    String raw=m.optString("text","");
    if(raw.startsWith(ChatActivity.VOTE_MARK)||raw.startsWith(ChatActivity.POLLEND_MARK)) return "";
    if(raw.startsWith(ChatActivity.POLL_MARK)){ int nl=raw.indexOf('\n'); return nl<0?str(R.string.poll):raw.substring(nl+1); }
    if(m.optInt("once")==1) return "🔥";
    String k=m.optString("k",""); if(k.isEmpty()) return RichText.stripMarkers(raw);
    String ic=k.equals("img")?"🖼 ":k.equals("aud")?"🎤 ":k.equals("vid")?"🎬 ":(m.optInt("pw")==1?"🔒 ":"📎 ");
    String nm=k.equals("img")?str(R.string.photo):k.equals("aud")?str(R.string.voice):m.optString("fn");
    String cap=m.optString("text","");
    return ic+(k.equals("img")&&!cap.isEmpty()?cap:nm); }
  static String str(int res){ try{ return BaseAct.loc(ctx).getString(res); }catch(Exception e){ return ""; } }

  // ---- last seen (privacy is reciprocal: if I hide mine, everybody is "recently" for me, and I am "recently" for everybody) ----
  static boolean lsShow(){ return b("lsv",true); }
  static synchronized void seen(String id,long ts,boolean vis){
    try{
      JSONObject o=new JSONObject(p.getString("lsn","{}")); JSONObject e=o.optJSONObject(id);
      long old=e==null?0:e.optLong("t"); int ov=e==null?1:e.optInt("v",1);
      if(e==null||ts-old>20000||ov!=(vis?1:0)){
        o.put(id,new JSONObject().put("t",Math.max(ts,old)).put("v",vis?1:0)); p.edit().putString("lsn",o.toString()).apply(); }
    }catch(Exception x){} }
  static boolean isOnline(Context c,String id){ return lastSeenText(c,id).equals(c.getString(R.string.ls_online)); }
  static String lastSeenText(Context c,String id){
    if(!lsShow()) return c.getString(R.string.ls_recent);
    JSONObject e; try{ e=new JSONObject(p.getString("lsn","{}")).optJSONObject(id); }catch(Exception x){ e=null; }
    if(e==null) return "";
    if(e.optInt("v",1)==0) return c.getString(R.string.ls_recent);
    long t=e.optLong("t"), now=System.currentTimeMillis();
    if(now-t<120000) return c.getString(R.string.ls_online);
    String hm=new java.text.SimpleDateFormat("HH:mm",Locale.getDefault()).format(new Date(t));
    if(ChatActivity.sameDay(t,now)) return c.getString(R.string.ls_at,hm);
    if(ChatActivity.sameDay(t,now-86400000L)) return c.getString(R.string.ls_yday,hm);
    return c.getString(R.string.ls_date,java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM).format(new Date(t))); }
  static synchronized JSONArray msgs(String id){ try{ return new JSONArray(p.getString("m_"+id,"[]")); }catch(Exception e){ return new JSONArray(); } }
  static synchronized boolean addMsg(String chat,JSONObject m){
    JSONArray a=msgs(chat);
    for(int i=0;i<a.length();i++) if(a.optJSONObject(i).optString("id").equals(m.optString("id"))) return false;
    a.put(m); noteExp(m.optLong("xat",0)); if(isHidden(chat)) setHidden(chat,false);
    if(!m.optBoolean("out")&&!m.optBoolean("sys")&&!keepArchived()&&isArchived(chat)) setArchived(chat,false);
    if(a.length()>1500){ JSONArray n=new JSONArray(); for(int i=a.length()-1300;i<a.length();i++) n.put(a.opt(i)); a=n; }
    p.edit().putString("m_"+chat,a.toString()).apply(); ChatsWidget.refresh(ctx); if(!isSecret(chat)) DriveBackup.touch(); return true; }
  static synchronized void mark(String chat,String ref,String field,int val){
    try{ JSONArray a=msgs(chat);
      for(int i=0;i<a.length();i++){ JSONObject m=a.getJSONObject(i); if(m.optString("id").equals(ref)) m.put(field,val); }
      p.edit().putString("m_"+chat,a.toString()).apply(); }catch(Exception e){} }
  static synchronized void markRead(String chat,String ref){
    try{
      JSONArray a=msgs(chat); boolean ch=false;
      for(int i=0;i<a.length();i++){
        JSONObject m=a.getJSONObject(i);
        if(m.optString("id").equals(ref)){
          m.put("st",1);
          int tl=m.optInt("tl");
          if(tl>0&&!m.has("xat")){ long x=System.currentTimeMillis()+tl*1000L; m.put("xat",x); noteExp(x); }
          ch=true;
        }
      }
      if(ch) p.edit().putString("m_"+chat,a.toString()).apply();
    }catch(Exception e){} }
  static void markRd(String chat,String ref){ mark(chat,ref,"rd",1); }

  static synchronized boolean editMsg(String chat,String ref,String text,String author){
    try{ JSONArray a=msgs(chat);
      for(int i=0;i<a.length();i++){ JSONObject m=a.getJSONObject(i); if(!m.optString("id").equals(ref)) continue;
        if(m.has("k")||m.optBoolean("sys")) return false;
        if(!isAuthor(m,chat,author)) return false;
        m.put("text",text); m.put("ed",1); p.edit().putString("m_"+chat,a.toString()).apply(); return true; }
    }catch(Exception e){}
    return false; }
  /** author==null: local action on any message; otherwise the message must have been written by that remote user. */
  static boolean isAuthor(JSONObject m,String chat,String author){
    if(author==null) return m.optBoolean("out");
    if(m.optBoolean("out")) return false;
    String au=m.optString("au",""); return au.isEmpty()? author.equals(chat) : au.equals(author); }
  static synchronized boolean deleteMsg(String chat,String ref,String author){
    try{ JSONArray a=msgs(chat), n=new JSONArray(); boolean hit=false;
      for(int i=0;i<a.length();i++){ JSONObject m=a.getJSONObject(i);
        if(m.optString("id").equals(ref)&&(author==null||isAuthor(m,chat,author))){ hit=true; if(m.has("k")) mediaFile(ref).delete(); continue; }
        n.put(m); }
      if(hit){ p.edit().putString("m_"+chat,n.toString()).apply(); setPinMsg(chat,ref,false); }
      return hit;
    }catch(Exception e){ return false; } }
  // ---- pinned messages inside a chat (works for all chat types: 1:1, secret, @saved, groups, channels) ----
  static synchronized JSONArray pinnedIds(String chat){
    try{ return new JSONArray(p.getString("pinm_"+chat,"[]")); }catch(Exception e){ return new JSONArray(); } }
  static synchronized boolean isMsgPinned(String chat,String id){
    if(id==null||id.isEmpty()) return false;
    JSONArray a=pinnedIds(chat);
    for(int i=0;i<a.length();i++) if(id.equals(a.optString(i))) return true;
    return false; }
  static synchronized boolean setPinMsg(String chat,String ref,boolean pin){
    if(ref==null||ref.isEmpty()) return false;
    JSONArray a=pinnedIds(chat);
    if(pin){
      if(a.length()>0&&ref.equals(a.optString(0))) return false;
      JSONArray n=new JSONArray(); n.put(ref);
      for(int i=0;i<a.length()&&n.length()<25;i++){ String s=a.optString(i); if(!s.isEmpty()&&!s.equals(ref)) n.put(s); }
      p.edit().putString("pinm_"+chat,n.toString()).apply(); return true;
    } else {
      JSONArray n=new JSONArray(); boolean found=false;
      for(int i=0;i<a.length();i++){ String s=a.optString(i); if(ref.equals(s)) found=true; else if(!s.isEmpty()) n.put(s); }
      if(!found) return false;
      if(n.length()==0) p.edit().remove("pinm_"+chat).apply();
      else p.edit().putString("pinm_"+chat,n.toString()).apply();
      return true;
    } }
  static synchronized JSONObject findMsgById(String chat,String id){
    if(id==null||id.isEmpty()) return null;
    JSONArray a=msgs(chat);
    for(int i=a.length()-1;i>=0;i--){ JSONObject m=a.optJSONObject(i); if(m!=null&&id.equals(m.optString("id"))) return m; }
    return null; }
  static synchronized List<JSONObject> pinnedMessages(String chat){
    List<JSONObject> out=new ArrayList<>();
    JSONArray ids=pinnedIds(chat); if(ids.length()==0) return out;
    JSONArray ms=msgs(chat); Map<String,JSONObject> byId=new HashMap<>();
    for(int i=0;i<ms.length();i++){ JSONObject m=ms.optJSONObject(i); if(m!=null) byId.put(m.optString("id"),m); }
    JSONArray clean=new JSONArray();
    for(int i=0;i<ids.length();i++){
      String id=ids.optString(i); JSONObject m=byId.get(id);
      if(m!=null&&m.optInt("once")!=1){ out.add(m); clean.put(id); }
    }
    if(clean.length()!=ids.length()){
      if(clean.length()==0) p.edit().remove("pinm_"+chat).apply();
      else p.edit().putString("pinm_"+chat,clean.toString()).apply();
    }
    return out; }
  static String pinPreview(JSONObject m){
    if(m==null) return "";
    String t=label(m).replace('\n',' ').trim();
    return t.length()>80?t.substring(0,80)+"…":t; }
  /** Checkmarks: channels for everyone (max 3 on this device), any account / group / channel for the superadmin. */
  static List<String> verifiedList(){
    List<String> l=new ArrayList<>();
    for(String x:s("vch","").split("\\|")){ if(!x.isEmpty()&&!l.contains(x)) l.add(x); }
    return l; }
  static boolean isVerified(String id){
    if(id==null||id.isEmpty()) return false;
    if(Admin.ID.equals(id)) return true;
    if(verifiedList().contains(id)) return true;
    JSONObject g=group(id);
    return g!=null&&g.optBoolean("ver",false)&&Admin.verify(id,true,g.optString("vs","")); }
  /** false = a normal user tried to verify something other than a channel, or already has 3 channels. */
  static boolean setVerified(String id,boolean on){
    if(id==null||id.isEmpty()) return false;
    boolean admin=Admin.isAdmin(); List<String> l=verifiedList();
    if(on){
      if(!l.contains(id)){
        if(!admin){
          JSONObject g=group(id);
          if(g==null||!g.optString("type").equals("c")) return false;
          if(l.size()>=3) return false;
        }
        l.add(id);
      }
    } else l.remove(id);
    ps("vch",android.text.TextUtils.join("|",l));
    if(admin&&!Admin.ID.equals(id)){
      JSONObject g=group(id);
      if(g!=null){
        String sig=on?Admin.sign(id,true):"";
        try{ g.put("ver",on); if(on) g.put("vs",sig); else g.remove("vs"); putGroup(id,g); }catch(Exception e){}
        Net.sendGroupVer(id,on,sig);
      } else Net.sendAccountVer(id,on);
    }
    return true; }
  /** A checkmark published by the superadmin (no local limit, no re-broadcast). */
  static void setVerifiedRemote(String id,boolean on){
    if(id==null||id.isEmpty()) return;
    List<String> l=verifiedList();
    if(on){ if(!l.contains(id)) l.add(id); } else l.remove(id);
    ps("vch",android.text.TextUtils.join("|",l)); }
  static synchronized boolean setReaction(String chat,String ref,String user,String emoji){
    try{ JSONArray a=msgs(chat);
      for(int i=0;i<a.length();i++){ JSONObject m=a.getJSONObject(i); if(!m.optString("id").equals(ref)) continue;
        JSONObject rx=m.optJSONObject("rx"); if(rx==null) rx=new JSONObject();
        if(emoji==null||emoji.isEmpty()) rx.remove(user); else rx.put(user,emoji);
        if(rx.length()==0) m.remove("rx"); else m.put("rx",rx);
        p.edit().putString("m_"+chat,a.toString()).apply(); return true; }
    }catch(Exception e){}
    return false; }
  /** Post views in groups / channels: message field "vw" = {viewerId:1}. Every viewer counts once. Returns true if something changed. */
  static synchronized boolean addViews(String chat,java.util.Collection<String> refs,String user){
    try{ JSONArray a=msgs(chat); boolean ch=false;
      for(int i=0;i<a.length();i++){ JSONObject m=a.getJSONObject(i);
        if(m.optBoolean("sys")||!refs.contains(m.optString("id"))) continue;
        JSONObject vw=m.optJSONObject("vw"); if(vw==null) vw=new JSONObject();
        if(vw.has(user)||vw.length()>=100000) continue;
        vw.put(user,1); m.put("vw",vw); ch=true; }
      if(ch) p.edit().putString("m_"+chat,a.toString()).apply();
      return ch;
    }catch(Exception e){ return false; } }
  static int viewCount(JSONObject m){ JSONObject vw=m.optJSONObject("vw"); return vw==null?0:vw.length(); }
  static synchronized List<String> markAllRd(String chat){
    List<String> ids=new ArrayList<>();
    try{ JSONArray a=msgs(chat); boolean ch=false;
      for(int i=0;i<a.length();i++){ JSONObject m=a.getJSONObject(i);
        if(!m.optBoolean("out")&&m.optInt("rd")!=1){ m.put("rd",1); ch=true; if(!m.optBoolean("sys")) ids.add(m.optString("id"));
          int tl=m.optInt("tl"); if(tl>0&&!m.has("xat")){ long x=System.currentTimeMillis()+tl*1000L; m.put("xat",x); noteExp(x); } } }
      if(ch){ p.edit().putString("m_"+chat,a.toString()).apply(); ChatsWidget.refresh(ctx); }
    }catch(Exception e){}
    return ids; }
  static int unread(String chat){
    int n=0; JSONArray a=msgs(chat);
    for(int i=0;i<a.length();i++){ JSONObject m=a.optJSONObject(i); if(m!=null&&!m.optBoolean("out")&&m.optInt("rd")!=1&&!m.optBoolean("sys")) n++; }
    return n; }
  /** sys codes: "missed", "noans", "call:<seconds>" – rendered in the UI language. */
  static void addSys(String chat,String code){
    try{ addMsg(chat,new JSONObject().put("id",UUID.randomUUID().toString()).put("out",false).put("sys",true).put("rd",1).put("text",code).put("ts",System.currentTimeMillis())); }catch(Exception e){} }
  static File avatarFile(String id){ return new File(ctx.getFilesDir(),"av_"+id+".png"); }
  static synchronized Set<String> hidden(){ Set<String> s=new HashSet<>(); try{ JSONArray a=new JSONArray(p.getString("hid","[]")); for(int i=0;i<a.length();i++) s.add(a.optString(i)); }catch(Exception e){} return s; }
  static boolean isHidden(String id){ return hidden().contains(id); }
  static synchronized void setHidden(String id,boolean on){ Set<String> s=hidden(); if(on?!s.add(id):!s.remove(id)) return; p.edit().putString("hid",new JSONArray(s).toString()).apply(); }
  /** Deletes the contact for real (name, keys, history). Chat deletion only clears history and keeps the contact. */
  static synchronized void deleteContact(String id){
    p.edit().remove("m_"+id).remove("ttl_"+id).remove("pinm_"+id).apply(); setArchived(id,false); setHidden(id,false);
    try{ JSONObject c=contacts(); c.remove(id); p.edit().putString("c",c.toString()).apply(); }catch(Exception e){}
    avatarFile(id).delete(); ChatsWidget.refresh(ctx); }
  static synchronized void deleteChat(String id){
    try{
      JSONArray a=msgs(id);
      for(int i=0;i<a.length();i++){ JSONObject m=a.optJSONObject(i); if(m!=null&&m.has("k")){ String mid=m.optString("id"); mediaFile(mid).delete(); new File(mediaFile(mid).getPath()+".part").delete(); } }
    }catch(Exception e){}
    p.edit().remove("m_"+id).remove("ttl_"+id).remove("pinm_"+id).apply(); setArchived(id,false);
    if(isSecret(id)){
      try{ JSONObject sc=secretChats(); sc.remove(id); ps("sec_chats",sc.toString()); }catch(Exception e){}
      Sessions.forgetSecret(id); ChatsWidget.refresh(ctx); return; }
    if(id.equals(SAVED)||id.equals(Official.ID)) return;
    try{
      JSONObject g=groups();
      if(g.has(id)){ g.remove(id); p.edit().putString("g",g.toString()).apply(); avatarFile(id).delete(); }
      else if(contacts().has(id)) setHidden(id,true);   // a contact stays: only the history is cleared, write again from "Contacts"
    }catch(Exception e){}
    ChatsWidget.refresh(ctx); }
  static synchronized void renameChat(String id,String n){
    JSONObject g=group(id);
    if(g!=null){ try{ g.put("ln",n); putGroup(id,g); }catch(Exception e){} } else rename(id,n);
    ChatsWidget.refresh(ctx); }


  // ---- disappearing messages / view-once ----
  /** Allowed timers in seconds: 2 s, 10 s, 30 s, 1, 5, 10, 20, 30, 45 min, 1 h, 12 h, 1 day. */
  static final int[] TTL={2,10,30,60,300,600,1200,1800,2700,3600,43200,86400};
  static volatile long nextExp=0;      // earliest known expiry (ms); purgeAll() only scans when it is reached
  static void noteExp(long x){ if(x>0&&x<nextExp) nextExp=x; }
  static boolean validTtl(int s){ for(int t:TTL) if(t==s) return true; return false; }
  static int ttl(String chat){ return p.getInt("ttl_"+chat,0); }
  static void setTtl(String chat,int s){ if(s!=0&&!validTtl(s)) s=0; p.edit().putInt("ttl_"+chat,s).apply(); }
  static String ttlLabel(Context c,int s){
    if(s<=0) return c.getString(R.string.t_off);
    if(s<60) return s+" "+c.getString(R.string.u_s);
    if(s<3600) return (s/60)+" "+c.getString(R.string.u_m);
    if(s<86400) return (s/3600)+" "+c.getString(R.string.u_h);
    return (s/86400)+" "+c.getString(R.string.u_d); }
  /** Compact countdown: 42s, 9m, 3h, 1d. */
  static String remFmt(long ms){ long s=(ms+999)/1000; if(s<60) return s+"s"; if(s<3600) return (s/60)+"m"; if(s<86400) return (s/3600)+"h"; return (s/86400)+"d"; }
  /** Removes expired messages (and their media files) from one chat. Returns true if something was deleted. */
  static synchronized boolean purgeChat(String chat){
    try{
      JSONArray a=msgs(chat); if(a.length()==0) return false;
      long now=System.currentTimeMillis(); JSONArray n=new JSONArray(); boolean hit=false;
      for(int i=0;i<a.length();i++){ JSONObject m=a.getJSONObject(i); long x=m.optLong("xat",0);
        if(x>0&&x<=now){ hit=true; if(m.has("k")) mediaFile(m.optString("id")).delete(); continue; }
        noteExp(x); n.put(m); }
      if(hit){ p.edit().putString("m_"+chat,n.toString()).apply(); pinnedMessages(chat); }
      return hit;
    }catch(Exception e){ return false; } }
  /** Expires messages in every chat and old stories. Cheap when nothing is due. */
  static synchronized boolean purgeAll(){
    boolean any=false;
    if(System.currentTimeMillis()>=nextExp){
      nextExp=Long.MAX_VALUE;
      for(String id:allChats()) if(purgeChat(id)) any=true; }
    if(purgeStories()) any=true;
    if(any) ChatsWidget.refresh(ctx);
    return any; }
  /** A view-once message was opened: wipe its content, keep a small "opened" marker for an hour.
   *  outgoing==false: my copy of a received message; outgoing==true: the peer opened the message I sent. */
  static synchronized boolean burn(String chat,String ref,boolean outgoing){
    try{ JSONArray a=msgs(chat);
      for(int i=0;i<a.length();i++){ JSONObject m=a.getJSONObject(i);
        if(!m.optString("id").equals(ref)||m.optInt("once")!=1||m.optBoolean("out")!=outgoing) continue;
        if(m.optInt("burned")==1) return false;
        m.put("burned",1).put("text",""); m.remove("reply");
        if(m.has("k")) mediaFile(ref).delete();
        long x=System.currentTimeMillis()+3600000L; m.put("xat",x); noteExp(x);
        p.edit().putString("m_"+chat,a.toString()).apply(); ChatsWidget.refresh(ctx); return true; }
    }catch(Exception e){}
    return false; }

  // ---- stories (24 h, visible to contacts) ----
  static final long STORY_LIFE=24L*3600000L;
  /** How long a story can stay visible: 5 min ... 24 h. */
  static final int[] STORY_STEPS={300,600,900,1800,3600,7200,10800,21600,43200,86400};
  static long clampLife(long sec){ return Math.max(300L,Math.min(86400L,sec)); }
  static int storyStep(){ int v=p.getInt("story_life",86400); for(int i=0;i<STORY_STEPS.length;i++) if(STORY_STEPS[i]==v) return i; return STORY_STEPS.length-1; }
  static synchronized JSONArray stories(){ try{ return new JSONArray(p.getString("sty","[]")); }catch(Exception e){ return new JSONArray(); } }
  static synchronized boolean addStory(JSONObject s){
    try{
      JSONArray a=stories();
      for(int i=0;i<a.length();i++) if(a.getJSONObject(i).optString("id").equals(s.optString("id"))) return false;
      a.put(s);
      while(a.length()>60){ JSONObject o=a.getJSONObject(0); if(o.has("k")) mediaFile(o.optString("id")).delete(); JSONArray n=new JSONArray(); for(int i=1;i<a.length();i++) n.put(a.get(i)); a=n; }
      p.edit().putString("sty",a.toString()).apply(); return true;
    }catch(Exception e){ return false; } }
  static synchronized boolean purgeStories(){
    try{
      JSONArray a=stories(); if(a.length()==0) return false; long now=System.currentTimeMillis(); JSONArray n=new JSONArray(); boolean hit=false;
      for(int i=0;i<a.length();i++){ JSONObject s=a.getJSONObject(i);
        if(s.optLong("exp",0)<=now){ hit=true; if(s.has("k")) mediaFile(s.optString("id")).delete(); } else n.put(s); }
      if(hit) p.edit().putString("sty",n.toString()).apply();
      return hit;
    }catch(Exception e){ return false; } }
  /** Stories of one author, oldest first. */
  static synchronized List<JSONObject> storiesOf(String au){
    List<JSONObject> l=new ArrayList<>(); JSONArray a=stories();
    for(int i=0;i<a.length();i++){ JSONObject s=a.optJSONObject(i); if(s!=null&&au.equals(s.optString("au"))) l.add(s); }
    return l; }
  static boolean hasUnseen(String au){ for(JSONObject s:storiesOf(au)) if(s.optInt("seen")!=1) return true; return false; }
  /** Other people's authors that have a story now: unseen first, then the most recent. */
  static synchronized List<String> storyAuthors(){
    final Map<String,long[]> m=new LinkedHashMap<>(); JSONArray a=stories();
    for(int i=0;i<a.length();i++){ JSONObject s=a.optJSONObject(i); if(s==null) continue; String au=s.optString("au"); if(au.equals(id())) continue;
      long[] v=m.get(au); if(v==null){ v=new long[]{0,0}; m.put(au,v); }
      v[0]=Math.max(v[0],s.optLong("ts")); if(s.optInt("seen")!=1) v[1]=1; }
    List<String> l=new ArrayList<>(m.keySet());
    Collections.sort(l,(x,y)->{ long[] a1=m.get(x), b1=m.get(y); if(a1[1]!=b1[1]) return Long.compare(b1[1],a1[1]); return Long.compare(b1[0],a1[0]); });
    return l; }
  static synchronized void storySeen(String id){
    try{ JSONArray a=stories(); boolean ch=false;
      for(int i=0;i<a.length();i++){ JSONObject s=a.getJSONObject(i); if(s.optString("id").equals(id)&&s.optInt("seen")!=1){ s.put("seen",1); ch=true; } }
      if(ch) p.edit().putString("sty",a.toString()).apply(); }catch(Exception e){} }
  /** A contact saw my story: count each viewer once. */
  static synchronized boolean storyView(String id,String user){
    try{ JSONArray a=stories();
      for(int i=0;i<a.length();i++){ JSONObject s=a.getJSONObject(i);
        if(!s.optString("id").equals(id)||!s.optString("au").equals(id())) continue;
        JSONObject vw=s.optJSONObject("vw"); if(vw==null) vw=new JSONObject();
        if(vw.has(user)||vw.length()>=1000) return false;
        vw.put(user,1); s.put("vw",vw); p.edit().putString("sty",a.toString()).apply(); return true; }
    }catch(Exception e){}
    return false; }
  /** from==null: I delete my own story; otherwise only the author may delete it. */
  static synchronized boolean deleteStory(String id,String from){
    try{ JSONArray a=stories(), n=new JSONArray(); boolean hit=false;
      for(int i=0;i<a.length();i++){ JSONObject s=a.getJSONObject(i);
        if(s.optString("id").equals(id)&&(from==null?s.optString("au").equals(id()):s.optString("au").equals(from))){ hit=true; if(s.has("k")) mediaFile(id).delete(); continue; }
        n.put(s); }
      if(hit) p.edit().putString("sty",n.toString()).apply();
      return hit;
    }catch(Exception e){ return false; } }

  // ---- outbox ----
  static synchronized void addOut(String peer,String cipher){
    try{ JSONArray a=new JSONArray(p.getString("out","[]")); a.put(new JSONObject().put("p",peer).put("c",cipher));
      if(a.length()>300){ JSONArray n=new JSONArray(); for(int i=a.length()-300;i<a.length();i++) n.put(a.get(i)); a=n; }
      p.edit().putString("out",a.toString()).apply(); }catch(Exception e){} }
  static synchronized JSONArray outbox(){ try{ return new JSONArray(p.getString("out","[]")); }catch(Exception e){ return new JSONArray(); } }
  static synchronized void removeOut(String cipher){
    try{ JSONArray a=outbox(), n=new JSONArray(); for(int i=0;i<a.length();i++) if(!a.getJSONObject(i).getString("c").equals(cipher)) n.put(a.get(i)); p.edit().putString("out",n.toString()).apply(); }catch(Exception e){} }

  /** In-memory read-only placeholder used only when the vault cannot be opened: no data is read or written, so existing ciphertext stays untouched. */
  static class BlockedPrefs implements SharedPreferences {
    @Override public Map<String,?> getAll(){ return new HashMap<>(); }
    @Override public String getString(String k,String d){ return d; }
    @Override public Set<String> getStringSet(String k,Set<String> d){ return d; }
    @Override public int getInt(String k,int d){ return d; }
    @Override public long getLong(String k,long d){ return d; }
    @Override public float getFloat(String k,float d){ return d; }
    @Override public boolean getBoolean(String k,boolean d){ return d; }
    @Override public boolean contains(String k){ return false; }
    @Override public Editor edit(){ return new Editor(){
      public Editor putString(String k,String v){ return this; }
      public Editor putStringSet(String k,Set<String> v){ return this; }
      public Editor putInt(String k,int v){ return this; }
      public Editor putLong(String k,long v){ return this; }
      public Editor putFloat(String k,float v){ return this; }
      public Editor putBoolean(String k,boolean v){ return this; }
      public Editor remove(String k){ return this; }
      public Editor clear(){ return this; }
      public boolean commit(){ return false; }
      public void apply(){} }; }
    @Override public void registerOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener l){}
    @Override public void unregisterOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener l){}
  }
}
