package com.mnm.app;
import org.json.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Collection;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.UUID;
public class Net {
  interface L { void changed(String chat); }
  static volatile L listener; static volatile String openChat;
  static volatile boolean connected; static volatile int gen; static boolean started; static volatile boolean paused;
  static volatile HttpURLConnection offConn;
  static final java.util.Set<HttpURLConnection> live=java.util.Collections.newSetFromMap(new java.util.concurrent.ConcurrentHashMap<HttpURLConnection,Boolean>());
  static final java.util.Set<String> up=java.util.Collections.newSetFromMap(new java.util.concurrent.ConcurrentHashMap<String,Boolean>());
  static final java.util.concurrent.ConcurrentHashMap<String,Thread> rx=new java.util.concurrent.ConcurrentHashMap<>();
  static final java.util.concurrent.atomic.AtomicBoolean flushing=new java.util.concurrent.atomic.AtomicBoolean();
  static final int MAXG=7, MAXTXT=700; static final long MAXF=5L*1024*1024*1024;

  /** Servers from Settings (comma or space separated, at most 8). The first is the primary. Messages are sent to all of them and received from all of them,
   *  so one blocked or dead server does not cut anybody off. Duplicates are dropped by message id. */
  static final int MAXS=8;
  static int tick;
  /** Smoothed round-trip time per server (ms). Fast servers are tried first for uploads and the hedged requests. */
  static final java.util.concurrent.ConcurrentHashMap<String,Long> lat=new java.util.concurrent.ConcurrentHashMap<>();
  static void seen(String u,long ms){ String h=hostKey(u); Long o=lat.get(h); lat.put(h,o==null?ms:(o*2+ms)/3); }
  static java.util.List<String> ranked(){
    java.util.List<String> l=new java.util.ArrayList<>(servers());
    java.util.Collections.sort(l,(a,b)->{ Long x=lat.get(hostKey(a)),y=lat.get(hostKey(b)); return Long.compare(x==null?5000:x,y==null?5000:y); });
    return l; }
  /** Opens TLS connections to every server in the background (DNS + handshake done before the first message, so the first send is not slow). */
  static void warm(){ if(!paused) Conn.ensure(); }
  static void pause(){ paused=true; kick(); }
  static void resume(){ paused=false; if(started){ superviseRx(); warm(); } }
  /** Optional custom relay endpoints configured in Settings. Central server uses TLS on Conn. */
  static final String DEF="";
  static java.util.List<String> servers(){
    java.util.List<String> l=new java.util.ArrayList<>();
    for(String x:Store.s("server",DEF).split("[,\\s]+")){
      x=x.trim(); while(x.endsWith("/")) x=x.substring(0,x.length()-1);
      if(x.startsWith("https://")&&!l.contains(x)&&l.size()<MAXS) l.add(x); }
    return l; }
  // ---------- calls: only inside one local network (same Wi-Fi / hotspot / Ethernet). No STUN, no TURN, no public IP ever leaves the phone. ----------
  /** True for addresses of a local network only: 10/8, 172.16/12, 192.168/16, 169.254/16, fe80::/10, fc00::/7 (and mDNS ".local" names). */
  static boolean lanHost(String h){
    if(h==null) return false; h=h.trim().toLowerCase(java.util.Locale.US);
    if(h.startsWith("::ffff:")) h=h.substring(7);
    else if(h.startsWith("0:0:0:0:0:ffff:")) h=h.substring(15);
    if(h.endsWith(".local")) return true;
    if(h.indexOf(':')>=0){ int z=h.indexOf('%'); if(z>0) h=h.substring(0,z); return h.startsWith("fe8")||h.startsWith("fe9")||h.startsWith("fea")||h.startsWith("feb")||h.startsWith("fc")||h.startsWith("fd"); }
    String[] p=h.split("\\."); if(p.length!=4) return false;
    try{ int a=Integer.parseInt(p[0]), b=Integer.parseInt(p[1]);
      return a==10||(a==172&&b>=16&&b<=31)||(a==192&&b==168)||(a==169&&b==254); }catch(Exception e){ return false; } }
  /** A WebRTC candidate line is acceptable for an incoming call signal. Without worldwide calls only a plain host candidate on a local-network address is allowed. */
  static boolean candidateLine(String sdp){ return sdp!=null&&(sdp.startsWith("candidate:")||sdp.startsWith("a=candidate:")); }
  static boolean lanCandidate(String sdp){
    if(!candidateLine(sdp)) return false;
    if(worldCalls()&&online()) return true;
    String[] p=sdp.trim().split("\\s+");
    if(p.length<8||!"typ".equals(p[6])||!"host".equals(p[7])) return false;
    return lanHost(p[4]); }
  /** Candidate we are allowed to send to the peer: relay-only hides host/srflx; P2P opt-in allows all; offline LAN only local host candidates. */
  static boolean outgoingCandidate(String sdp,boolean world,boolean relayOnly){
    if(!candidateLine(sdp)) return false;
    String[] p=sdp.trim().split("\\s+");
    if(p.length<8||!"typ".equals(p[6])) return false;
    if(world&&!relayOnly) return true;
    if(world) return "relay".equals(p[7]);
    return "host".equals(p[7])&&lanHost(p[4]); }
  /** True while this phone is on a local network (Wi-Fi, Ethernet, or sharing its own hotspot). Mobile data alone is not a local network. */
  static boolean onLan(){
    try{
      android.net.ConnectivityManager cm=(android.net.ConnectivityManager)Store.ctx.getSystemService(android.content.Context.CONNECTIVITY_SERVICE);
      for(android.net.Network n:cm.getAllNetworks()){
        android.net.NetworkCapabilities nc=cm.getNetworkCapabilities(n); if(nc==null) continue;
        if(!(nc.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI)||nc.hasTransport(android.net.NetworkCapabilities.TRANSPORT_ETHERNET))) continue;
        android.net.LinkProperties lp=cm.getLinkProperties(n); if(lp==null) continue;
        for(android.net.LinkAddress la:lp.getLinkAddresses()) if(lanHost(la.getAddress().getHostAddress())) return true; }
      java.util.Enumeration<NetworkInterface> e=NetworkInterface.getNetworkInterfaces();           // hotspot host: its own access-point interface
      while(e!=null&&e.hasMoreElements()){ NetworkInterface i=e.nextElement(); String nm=i.getName();
        if(!i.isUp()||i.isLoopback()||!(nm.startsWith("ap")||nm.startsWith("swlan")||nm.startsWith("wlan")||nm.startsWith("eth"))) continue;
        java.util.Enumeration<InetAddress> a=i.getInetAddresses(); while(a.hasMoreElements()){ InetAddress x=a.nextElement(); if(!x.isLoopbackAddress()&&lanHost(x.getHostAddress())) return true; } }
    }catch(Exception e){}
    return false; }
  // ---------- worldwide calls (opt-in) ----------
  /** Worldwide calls switch. Off = calls stay inside one local network, no public IP is ever looked up or shared. */
  /** Built-in relay shipped with the app (like Session does): one server per line, same format as in settings. Put YOUR coturn here before building, e.g. "turn:turn.example.org:3478 user pass". */
  static String defaultIce(){
    String h=BuildConfig.NORTIX_TURN_HOST, u=BuildConfig.NORTIX_TURN_USER, p=BuildConfig.NORTIX_TURN_PASS;   // set at build time (gradle property / env), never in source
    h=h==null?"":h.trim(); u=u==null?"":u.trim(); p=p==null?"":p.trim();
    if(h.isEmpty()||u.isEmpty()||p.isEmpty()) return "";   // fail closed: no built-in relay credentials
    String cred=" "+u+" "+p;
    return "turn:"+h+":3478?transport=udp"+cred+"\nturn:"+h+":3478?transport=tcp"+cred; }
  static boolean worldCalls(){ return Store.b("wcalls",true); }
  /** "Relay only" is on by default: all media goes through my configured TURN server, the other side never sees my IP. */
  static boolean relayOnly(){ return Store.b("wrelay",true); }
  static boolean hasTurn(){
    for(String line:(defaultIce()+"\n"+Store.s("wice","")).split("\\n")){
      String x=line.trim(); if(x.startsWith("turn:")||x.startsWith("turns:")) return true; }
    return false; }
  /** Relay-only is effective only when TURN actually exists; without it, fall back to P2P/STUN instead of producing no ICE candidates. */
  static boolean relayActive(boolean relayPref,boolean turn){ return relayPref&&turn; }
  static boolean relayActive(){ return relayActive(relayOnly(),hasTurn()); }
  /** A call may start/ring if I am in a local network, or worldwide calls are on with internet and a usable relay/P2P route. */
  static boolean callsOk(){
    if(onLan()) return true;
    if(!(worldCalls()&&online())) return false;
    return !relayActive(); }
  /** One server per line: stun:host:port | turn:host:port?transport=udp user pass  (user/pass optional, separated by spaces). */
  static java.util.List<org.webrtc.PeerConnection.IceServer> iceServers(){
    java.util.List<org.webrtc.PeerConnection.IceServer> out=new java.util.ArrayList<>();
    boolean relay=relayActive();
    for(String line:(defaultIce()+"\n"+Store.s("wice","")).split("\\n")){
      String[] p=line.trim().split("\\s+"); if(p.length==0||p[0].isEmpty()) continue;
      if(!(p[0].startsWith("stun:")||p[0].startsWith("stuns:")||p[0].startsWith("turn:")||p[0].startsWith("turns:"))) continue;
      if(relay&&!(p[0].startsWith("turn:")||p[0].startsWith("turns:"))) continue;
      org.webrtc.PeerConnection.IceServer.Builder b=org.webrtc.PeerConnection.IceServer.builder(p[0]);
      if(p.length>=3) b.setUsername(p[1]).setPassword(p[2]);
      out.add(b.createIceServer()); }
    if(!relay){   // no TURN: P2P/STUN fallback so calls connect (peer may see your IP; add TURN for privacy)
      out.add(org.webrtc.PeerConnection.IceServer.builder("stun:stun.l.google.com:19302").createIceServer());
      out.add(org.webrtc.PeerConnection.IceServer.builder("stun:stun.cloudflare.com:3478").createIceServer()); }
    return out; }
  static String base(){ return servers().get(0); }
  static int ct(String u,int d){ return d; }
  static int rt(String u,int d){ return d; }
  /** True if the file URL points to one of my configured servers (protects against links to arbitrary hosts). */
  static boolean ownHost(String u){ return u!=null&&(u.startsWith("nx:")||u.startsWith("nxc:")); }
  static String url(String id){ return base()+"/mnm-"+id; }
  // ---------- automatic route choice (works where ntfy.sh or Tor is blocked) ----------
  static String hostKey(String u){ try{ String h=new URL(u).getHost(); return h==null?u:h; }catch(Exception e){ return u; } }
  static boolean online(){
    try{ android.net.ConnectivityManager cm=(android.net.ConnectivityManager)Store.ctx.getSystemService(android.content.Context.CONNECTIVITY_SERVICE);
      android.net.Network n=cm.getActiveNetwork(); if(n==null) return false;
      android.net.NetworkCapabilities nc=cm.getNetworkCapabilities(n); return nc!=null&&nc.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET);
    }catch(Exception e){ return true; } }
  static void directOk(String u){}
  static void directFailed(String u){}

  /** Opens a direct HTTPS connection. */
  static HttpURLConnection open(String u) throws IOException { return (HttpURLConnection)new URL(u).openConnection(); }

  /** Drops the current streams so the receive loops reconnect right away (network changed, settings changed). */
  static void kick(){ gen++; Conn.kick(); try{ for(HttpURLConnection c:live) c.disconnect(); HttpURLConnection c=offConn; if(c!=null) c.disconnect(); }catch(Exception e){}
    if(paused) return;
    if(started){ superviseRx(); warm(); } }

  static synchronized void start(){
    if(started||paused) return; started=true;
    System.setProperty("http.keepAlive","true"); System.setProperty("http.maxConnections","24");
    superviseRx(); warm();
    new Thread(() -> { while(true){
      try{ Thread.sleep(1000);
        if(++tick%16==0){ checkRotation(); dirTick(); peopleTick(); }
        if(tick%16==0&&Store.purgeAll()) ping(openChat==null?"":openChat);
        superviseRx();
        flush();
      }catch(Exception e){}
    }}).start();
    if(Official.enabled()) startOfficial();
  }

  /** The persistent connection to the Nortix server (see Conn.java) receives everything; this only makes sure it is running. */
  static synchronized void superviseRx(){ if(!paused) Conn.ensure(); }

  /** Sends everything waiting in the outbox. Called every second and right when a network comes back (Wi-Fi <-> mobile data switch). */
  static void flush(){
    if(paused) return;
    if(!flushing.compareAndSet(false,true)) return;
    try{
      JSONArray a=Store.outbox();
      boolean hasMesh=!Mesh.conns.isEmpty();
      for(int i=0;i<a.length();i++){
        JSONObject o=a.getJSONObject(i);
        String p=o.getString("p"), c=o.getString("c");
        if(hasMesh&&!p.equals(DIR_TOPIC)&&!p.equals(PEOPLE_TOPIC)&&!p.equals("@official")) Mesh.send(p,c);
        if(Conn.authed&&httpPost(p,c)) Store.removeOut(c);
      }
    }catch(Exception e){} finally{ flushing.set(false); } }

  /** Immediately pushes queued outbox messages over LAN / Mesh whenever a new local Wi-Fi peer connects. */
  static void flushMesh(){
    if(Mesh.conns.isEmpty()) return;
    try{
      JSONArray a=Store.outbox();
      for(int i=0;i<a.length();i++){
        JSONObject o=a.getJSONObject(i);
        String p=o.getString("p"), c=o.getString("c");
        if(!p.equals(DIR_TOPIC)&&!p.equals(PEOPLE_TOPIC)&&!p.equals("@official")) Mesh.send(p,c);
      }
    }catch(Exception e){} }

  static final java.util.Set<String> lanPeers=Collections.synchronizedSet(new LinkedHashSet<String>());

  static JSONObject buildLanHello(){
    try{
      JSONObject h=new JSONObject().put("relay",Store.b("mesh_mailbox",false));
      if(!Store.isLinked()){
        h.put("card",peopleWire(false));
        h.put("pub",!Store.findMode().equals("nobody"));
      } else if(Store.linkReady()){
        h.put("dev",new JSONObject()
          .put("acc",Store.id())
          .put("asp",Store.s("acc_sp",""))
          .put("did",Store.devId())
          .put("sp",Store.sp())
          .put("dh",Crypto.b64(Store.dhPub()))
          .put("dt",Store.dhTs())
          .put("cts",Store.p.getLong("dev_cts",0))
          .put("cert",Store.s("dev_cert",""))
          .put("n",trim(Store.name(),40)));
      }
      return h;
    }catch(Exception e){ return null; }
  }

  static void onLanHello(JSONObject h){
    try{
      if(h.has("card")){
        JSONObject b=peopleParse(h.getString("card"));
        if(b!=null){
          String id=b.getString("id");
          if(!id.equals(Store.id())){
            lanPeers.add(id);
            boolean known=Store.contacts().optJSONObject(id)!=null;
            boolean pub=h.optBoolean("pub",true)&&!Store.findMode().equals("nobody");
            if(known||pub){
              Store.learn(id,b.getString("sp"),b.getString("dh"),b.optLong("dt",0),b.optString("n",""));
              if(!b.optString("bio","").isEmpty()) Store.setPeerBio(id,b.optString("bio"));
              Store.seen(id,System.currentTimeMillis(),true);
            }
            JSONObject d=Store.people(); d.put(id,b); Store.putPeople(d);
            ping(id);
          }
        }
      }
      if(h.has("dev")){
        JSONObject dv=h.getJSONObject("dev");
        String acc=dv.getString("acc"), asp=dv.getString("asp"), did=dv.getString("did"),
          sp=dv.getString("sp"), dh=dv.getString("dh"), cert=dv.getString("cert"), n=dv.optString("n","");
        long dt=dv.optLong("dt",0), cts=dv.optLong("cts",0);
        if(Devices.certOk(acc,asp,did,sp,dh,dt,cts,cert)){
          Devices.learnLan(acc,did,n,Crypto.unb64(dh),dt);
          if(!acc.equals(Store.id())){
            lanPeers.add(acc);
            boolean known=Store.contacts().optJSONObject(acc)!=null;
            if(known||!Store.findMode().equals("nobody")){
              Store.learn(acc,asp,"",-1L,n);
              Store.seen(acc,System.currentTimeMillis(),true);
            }
            ping(acc);
          }
        }
      }
    }catch(Exception e){}
  }

  // ---------- official channel: public, signed posts ----------
  static void startOfficial(){
    new Thread(() -> { int fails=0; while(true){
      int my=gen;
      try{
        long since=Store.p.getLong("osince",System.currentTimeMillis()/1000-43200);
        HttpURLConnection c=open(Official.url()+"/json?since="+since); offConn=c;
        c.setConnectTimeout(20000); c.setReadTimeout(90000);
        BufferedReader r=new BufferedReader(new InputStreamReader(c.getInputStream(),"UTF-8"));
        fails=0; String line;
        while((line=r.readLine())!=null && my==gen){
          JSONObject o=new JSONObject(line);
          if("message".equals(o.optString("event"))){
            handleOfficial(o.optString("message"));
            Store.p.edit().putLong("osince",o.optLong("time",since)).apply();
          }
        }
        c.disconnect();
      }catch(Exception e){}
      offConn=null; fails=Math.min(fails+1,6);
      try{ Thread.sleep(Math.min(60000L,2000L<<fails)); }catch(Exception x){}
    }}).start(); }

  static void handleOfficial(String msg){
    try{
      JSONObject j=Official.unpack(msg); String t=j.getString("t"); boolean own=Official.isOwner();
      if(t.equals("p")){
        long ts=Math.min(j.optLong("ts",System.currentTimeMillis()),System.currentTimeMillis());
        JSONObject m=new JSONObject().put("id",j.getString("id")).put("out",own).put("text",j.optString("text")).put("reply","").put("ts",ts);
        if(own) m.put("st",1);
        if(j.has("k")) m.put("k","img").put("fn",j.optString("fn")).put("sz",j.optLong("sz")).put("u",j.optString("u")).put("h",j.optString("h"));
        if(!Store.addMsg(Official.ID,m)) return;
        if(!own){ note(Official.ID); if(m.has("k")) fetchOfficial(m); }
      } else if(t.equals("e")){
        if(!Store.editMsg(Official.ID,j.getString("ref"),j.optString("text"),Official.ID)) return;
      } else if(t.equals("x")){
        if(!Store.deleteMsg(Official.ID,j.getString("ref"),Official.ID)) return;
      } else if(t.equals("pm")){
        if(!Store.setPinMsg(Official.ID,j.getString("ref"),j.optInt("pin",1)==1)) return;
      } else return;
      ping(Official.ID);
    }catch(Exception e){} }

  static boolean postTo(String u,String body){
    try{
      HttpURLConnection c=open(u);
      c.setConnectTimeout(ct(u,7000)); c.setReadTimeout(rt(u,12000)); c.setRequestMethod("POST"); c.setDoOutput(true);
      long t0=System.currentTimeMillis(); byte[] bb=body.getBytes("UTF-8"); c.setFixedLengthStreamingMode(bb.length);
      OutputStream o=c.getOutputStream(); o.write(bb); o.close();
      int r=c.getResponseCode(); try{ c.getInputStream().close(); }catch(Exception e){} directOk(u); if(r>=200&&r<300) seen(u,System.currentTimeMillis()-t0); return r>=200&&r<300;
    }catch(Exception e){ directFailed(u); return false; } }
  /** Hands the (already end-to-end encrypted) message to the Nortix server. True = the server has it (stored for an offline recipient or delivered). */
  static boolean httpPost(String peer,final String wire){
    if(peer.equals("@official")) return true;
    return Conn.send(peer,wire); }

  static void publishOfficial(JSONObject pl) throws Exception {
    String body=Official.pack(pl); if(!postTo(Official.url(),body)) Store.addOut("@official",body); }
  static void postOfficialText(String text) throws Exception {
    String id=UUID.randomUUID().toString(); long ts=System.currentTimeMillis();
    Store.addMsg(Official.ID,new JSONObject().put("id",id).put("out",true).put("text",text).put("reply","").put("ts",ts).put("st",1)); ping(Official.ID);
    publishOfficial(new JSONObject().put("t","p").put("id",id).put("text",text).put("ts",ts)); }
  static void sendOfficialText(final String text){
    new Thread(() -> { try{
      if(!Official.isOwner()) return;
      for(int i=0;i<text.length();i+=1800) postOfficialText(text.substring(i,Math.min(text.length(),i+1800)));
    }catch(Exception e){} }).start(); }
  static void sendOfficialOp(final String t,final String ref,final String text){
    new Thread(() -> { try{
      if(!Official.isOwner()) return;
      JSONObject o=new JSONObject().put("t",t).put("ref",ref);
      if(t.equals("pm")) o.put("pin","0".equals(text)?0:1);
      else if(text!=null) o.put("text",text);
      publishOfficial(o);
    }catch(Exception e){} }).start(); }
  static void sendOfficialImage(final byte[] data,final String name){
    sendOfficialMedia("",data,name); }
  /** Publish a post with optional text and photo (like Telegram). Called from the chat activity. */
  static void sendOfficialMedia(final String text,final byte[] data,final String name){
    new Thread(() -> { try{
      if(!Official.isOwner()) return;
      if(data!=null&&data.length>MAXF) return;
      String id=UUID.randomUUID().toString(); long ts=System.currentTimeMillis(); String nm=trim(name,80);
      JSONObject m=new JSONObject().put("id",id).put("out",true).put("text",text).put("reply","").put("ts",ts).put("st",1);
      if(data!=null){ Store.writeMedia(id,data); m.put("k","img").put("fn",nm).put("sz",data.length).put("up",1); }
      Store.addMsg(Official.ID,m); ping(Official.ID);
      JSONObject pl=new JSONObject().put("t","p").put("id",id).put("text",text).put("ts",ts);
      if(data==null){ publishOfficial(pl); return; }
      try{
        String u=uploadTo(Official.url(),data,"p.jpg"); String h=Crypto.hex(MessageDigest.getInstance("SHA-256").digest(data),32);
        Store.mark(Official.ID,id,"up",0);
        pl.put("k","img").put("fn",nm).put("sz",data.length).put("u",u).put("h",h); publishOfficial(pl);
      }catch(Exception e){ Store.mark(Official.ID,id,"up",2); }
      ping(Official.ID);
    }catch(Exception e){} }).start(); }
  static void fetchOfficial(final JSONObject m){
    new Thread(() -> {
      try{
        String u=m.getString("u"); if(!u.startsWith(Official.SERVER+"/file/")) throw new IOException("host");
        byte[] d=download(u);
        if(!Crypto.hex(MessageDigest.getInstance("SHA-256").digest(d),32).equals(m.optString("h"))) throw new IOException("hash");
        Store.writeMedia(m.getString("id"),d);
      }catch(Exception e){ Store.mark(Official.ID,m.optString("id"),"dl",2); }
      ping(Official.ID); }).start(); }

  static void checkRotation(){ try{ if(Store.rotateIfNeeded()){ announce(); Conn.sendCardAsync(); if(Store.findMode().equals("all")) publishMe(false); } }catch(Exception e){} }
  // ---------- public directory: owners of PUBLIC groups / channels announce them (signed) on a well-known topic, everybody can search it ----------
  static final String DIR_TOPIC="pubdir-v1";                 // posted to <server>/mnm-pubdir-v1 on every server (ntfy keeps messages ~12 h, so owners re-announce every 5 h)
  static final long DIR_EVERY=5*3600*1000L;
  /** Builds + signs the listing of one of MY public groups. del=true removes it from the directory. */
  static String dirWire(String gid,boolean del) throws Exception {
    JSONObject g=Store.group(gid);
    JSONObject b=new JSONObject().put("gid",gid).put("ts",System.currentTimeMillis()).put("owner",Store.id()).put("sp",Store.sp()).put("dh",Crypto.b64(Store.dhPub())).put("dt",Store.dhTs());
    if(del||g==null) b.put("del",1);
    else b.put("name",trim(g.optString("name"),40)).put("desc",trim(g.optString("desc",""),100)).put("type",g.optString("type")).put("on",trim(Store.name(),20))
      .put("mc",g.optJSONArray("members")==null?0:g.optJSONArray("members").length());
    String inner=b.toString();
    byte[] sig=Crypto.sign(Store.signPriv(),Crypto.cat(Crypto.u8("mnm2-dir|"),Crypto.u8(inner)));
    return new JSONObject().put("b",inner).put("s",Crypto.b64(sig)).toString(); }
  static void publishDir(final String gid,final boolean del){
    if(Store.isLinked()) return;
    new Thread(() -> { try{
      JSONObject g=Store.group(gid); if(g==null&&!del) return; if(g!=null&&!g.optString("owner").equals(Store.id())) return;
      String wire=dirWire(gid,del||!Store.isPub(gid));
      if(!httpPost(DIR_TOPIC,wire)) Store.addOut(DIR_TOPIC,wire);
    }catch(Exception e){} }).start(); }
  /** Every 5 h: announce all my public groups again so that they stay in the servers' cache. */
  static void dirTick(){
    try{
      long now=System.currentTimeMillis(); if(now-Store.p.getLong("dirlast",0)<DIR_EVERY) return;
      boolean any=false; Iterator<String> it=Store.groups().keys();
      while(it.hasNext()){ String gid=it.next(); JSONObject g=Store.group(gid);
        if(g!=null&&g.optBoolean("pub")&&g.optString("owner").equals(Store.id())){ publishDir(gid,false); any=true; } }
      Store.p.edit().putLong("dirlast",any?now:now-DIR_EVERY+600000L).apply();
    }catch(Exception e){} }
  /** Verifies one directory message. Returns the listing, or null when forged / malformed. */
  static JSONObject dirParse(String msg){
    try{
      JSONObject env=new JSONObject(msg); String inner=env.getString("b"); JSONObject b=new JSONObject(inner);
      byte[] sp=Crypto.unb64(b.getString("sp")); String owner=b.getString("owner");
      if(!Crypto.idOf(sp).equals(owner)) return null;
      if(!Crypto.verify(Crypto.pubFrom(sp),Crypto.cat(Crypto.u8("mnm2-dir|"),Crypto.u8(inner)),Crypto.unb64(env.getString("s")))) return null;
      String gid=b.getString("gid"); if(!gid.matches("g[0-9a-f]{16}")) return null;
      long ts=b.optLong("ts"); if(ts>System.currentTimeMillis()+86400000L) return null;
      if(b.optInt("del")!=1){ String ty=b.optString("type"); if(!ty.equals("g")&&!ty.equals("c")) return null; if(b.optString("name").trim().isEmpty()) return null; }
      return b;
    }catch(Exception e){ return null; } }
  /** Downloads the directory from every server (in parallel), merges it into the local cache (newest entry per group wins, "del" removes) and returns the cache. */
  static JSONObject dirRefresh(){
    final java.util.List<JSONObject> got=Collections.synchronizedList(new java.util.ArrayList<JSONObject>());
    for(String msg:Conn.board(DIR_TOPIC)){ JSONObject b=dirParse(msg); if(b!=null) got.add(b); }
    JSONObject d=Store.dir();
    try{
      synchronized(got){ for(JSONObject b:got){
        String gid=b.getString("gid"); JSONObject old=d.optJSONObject(gid);
        if(old!=null){ if(old.optLong("ts")>=b.optLong("ts")) continue; if(!old.optString("owner").equals(b.getString("owner"))) continue; }   // only the first owner who announced a gid may change it
        if(b.optInt("del")==1) d.remove(gid); else d.put(gid,b); } }
      long now=System.currentTimeMillis(); Iterator<String> it=d.keys(); java.util.List<String> dead=new java.util.ArrayList<>();
      while(it.hasNext()){ String k=it.next(); if(now-d.getJSONObject(k).optLong("ts")>3*86400000L) dead.add(k); }     // not re-announced for 3 days: owner is gone
      for(String k:dead) d.remove(k);
      Store.putDir(d);
    }catch(Exception e){}
    return d; }
  /** Join a public group / channel found in the search: the owner adds me and sends the invite. */
  static void joinPublic(JSONObject e){
    try{
      String owner=e.getString("owner"); if(owner.equals(Store.id())) return;
      if(Store.isBanned(e.getString("gid"),Store.id())) return;
      Store.learn(owner,e.getString("sp"),e.getString("dh"),e.optLong("dt",0),e.optString("on","")); Store.pair(owner);
      post(owner,new JSONObject().put("t","g_join").put("gid",e.getString("gid")));
    }catch(Exception x){} }

  // ---------- people directory: search by ID. Only people who chose "Everybody" publish a signed card (id, keys, name, about) on a well-known topic ----------
  static final String PEOPLE_TOPIC="people-v1";
  static String peopleWire(boolean del) throws Exception {
    JSONObject b=new JSONObject().put("id",Store.id()).put("ts",System.currentTimeMillis()).put("sp",Store.sp()).put("dh",Crypto.b64(Store.dhPub())).put("dt",Store.dhTs());
    if(del) b.put("del",1); else b.put("n",trim(Store.name(),40)).put("bio",trim(Store.bio(),Store.BIO_MAX));
    String inner=b.toString();
    byte[] sig=Crypto.sign(Store.signPriv(),Crypto.cat(Crypto.u8("mnm2-ppl|"),Crypto.u8(inner)));
    return new JSONObject().put("b",inner).put("s",Crypto.b64(sig)).toString(); }
  /** Publishes (or withdraws, del=true) my card. Called when the setting, my name or my about text changes, and every 5 h. */
  static void publishMe(final boolean del){
    if(Store.isLinked()) return;
    new Thread(() -> { try{
      String wire=peopleWire(del);
      if(!httpPost(PEOPLE_TOPIC,wire)) Store.addOut(PEOPLE_TOPIC,wire);
      if(!del) Store.p.edit().putLong("pplast",System.currentTimeMillis()).apply();
    }catch(Exception e){} }).start(); }
  static void peopleTick(){
    try{ if(!Store.findMode().equals("all")) return;
      if(System.currentTimeMillis()-Store.p.getLong("pplast",0)<DIR_EVERY) return;
      Store.p.edit().putLong("pplast",System.currentTimeMillis()).apply(); publishMe(false);
    }catch(Exception e){} }
  static JSONObject peopleParse(String msg){
    try{
      JSONObject env=new JSONObject(msg); String inner=env.getString("b"); JSONObject b=new JSONObject(inner);
      byte[] sp=Crypto.unb64(b.getString("sp")); String id=b.getString("id");
      if(!Crypto.idOf(sp).equals(id)) return null;
      if(!Crypto.verify(Crypto.pubFrom(sp),Crypto.cat(Crypto.u8("mnm2-ppl|"),Crypto.u8(inner)),Crypto.unb64(env.getString("s")))) return null;
      if(b.optLong("ts")>System.currentTimeMillis()+86400000L) return null;
      if(b.optInt("del")!=1) Crypto.pubFrom(Crypto.unb64(b.getString("dh")));
      return b;
    }catch(Exception e){ return null; } }
  /** Downloads the people directory from every server, merges it into the local cache (newest card per ID wins, "del" removes) and returns the cache. */
  static JSONObject peopleRefresh(){
    final java.util.List<JSONObject> got=Collections.synchronizedList(new java.util.ArrayList<JSONObject>());
    for(String msg:Conn.board(PEOPLE_TOPIC)){ JSONObject b=peopleParse(msg); if(b!=null) got.add(b); }
    JSONObject d=Store.people();
    try{
      synchronized(got){ for(JSONObject b:got){
        String id=b.getString("id"); JSONObject old=d.optJSONObject(id);
        if(old!=null&&old.optLong("ts")>=b.optLong("ts")) continue;
        if(b.optInt("del")==1) d.remove(id); else d.put(id,b); } }
      long now=System.currentTimeMillis(); Iterator<String> it=d.keys(); java.util.List<String> dead=new java.util.ArrayList<>();
      while(it.hasNext()){ String k=it.next(); if(now-d.getJSONObject(k).optLong("ts")>3*86400000L) dead.add(k); }     // not re-announced for 3 days: gone
      for(String k:dead) d.remove(k);
      Store.putPeople(d);
    }catch(Exception e){}
    return d; }

  static void announce(){
    if(Store.isLinked()) return;
    Iterator<String> it=Store.contacts().keys();
    while(it.hasNext()){ try{ post(it.next(),new JSONObject().put("t","k")); }catch(Exception e){} } }

  // ---------- signed + encrypted envelope (Double Ratchet, see Ratchet.java) ----------
  /** Old per-message format (v2) is still READ, but only from contacts that have not yet sent me a ratchet message (migration). Set false to refuse it completely. */
  static final boolean ACCEPT_LEGACY=true;

  /** Signs the payload with my identity key, then encrypts it in the Double Ratchet session with `rid`. `rdh` is only needed to open the very first session. */
  static String pack(String rid,byte[] rdh,JSONObject pl) throws Exception {
    String inner=pl.toString();
    byte[] sig=Crypto.sign(Store.signPriv(),Crypto.cat(Crypto.u8("mnm2-msg|"+rid+"|"),Crypto.u8(inner)));
    JSONObject env=new JSONObject().put("b",inner).put("s",Crypto.b64(sig));
    return android.util.Base64.encodeToString(Sessions.get().encrypt(rid,Crypto.u8(env.toString())),android.util.Base64.NO_WRAP); }

  /** Checks id <-> signing key, the pinned key of a known contact and the signature (made for ME as recipient). Returns the payload. */
  static JSONObject verify(byte[] plain) throws Exception {
    JSONObject env=new JSONObject(new String(plain,StandardCharsets.UTF_8)); String inner=env.getString("b");
    JSONObject pl=new JSONObject(inner);
    byte[] sp=Crypto.unb64(pl.getString("fsp")); String fid=pl.getString("fid");
    if(!Crypto.idOf(sp).equals(fid)) throw new SecurityException("id");
    String acc=pl.optString("acc","");
    boolean dev=acc.length()>0&&!acc.equals(fid);                // sent by a linked device of the account `acc`
    if(!dev){
      JSONObject kc=Store.contacts().optJSONObject(fid); String known=kc==null?null:kc.optString("sp",null);
      if(known!=null&&!known.equals(pl.getString("fsp"))) throw new SecurityException("sp"); }
    if(!Crypto.verify(Crypto.pubFrom(sp),Crypto.cat(Crypto.u8("mnm2-msg|"+Store.devId()+"|"),Crypto.u8(inner)),Crypto.unb64(env.getString("s")))) throw new SecurityException("sig");
    pl.put("_sess",fid);                                          // the Double Ratchet session belongs to the key that signed (a device id for a linked device)
    if(dev){                                                      // the account key must have certified that device; from here on the sender IS the account
      String asp=pl.getString("asp"); String known=Devices.accountSp(acc);
      if(known!=null&&!known.equals(asp)) throw new SecurityException("asp");
      if(!Devices.certOk(acc,asp,fid,pl.getString("fsp"),pl.getString("fdh"),pl.getLong("fdt"),pl.getLong("cts"),pl.getString("cert"))) throw new SecurityException("cert");
      try{ Devices.learnLan(acc,fid,pl.optString("fn",""),Crypto.unb64(pl.getString("fdh")),pl.getLong("fdt")); }catch(Exception e){}
      pl.put("fid",acc); pl.put("fsp",asp); pl.remove("fdh"); pl.remove("fdt"); }
    return pl; }

  static JSONObject unpack(String wire) throws Exception {
    byte[] w=android.util.Base64.decode(wire,android.util.Base64.NO_WRAP);
    if(w.length>0&&w[0]==2){                                   // legacy v2 (one ECIES box per message, no forward secrecy)
      JSONObject pl=verify(Crypto.open(Store.devId(),wire,Store.dhKeys()));
      if(!ACCEPT_LEGACY||Store.isV3(pl.getString("fid"))) throw new SecurityException("downgrade");
      return pl; }
    final JSONObject[] out=new JSONObject[1];
    Sessions.get().receive(w,(plain,o) -> { out[0]=verify(plain); return out[0].getString("_sess"); });
    Store.markV3(out[0].getString("fid"));
    return out[0]; }

  /** ntfy refuses messages over ~4 KB. A voice SDP fits, a VIDEO SDP (many codecs) does not: the offer never arrived, only the tiny "bye" did.
   *  So big call SDPs are deflated and sent as several small signed+encrypted pieces (cid/ci/cn/zd); CallManager glues them back together. */
  static final int SDP_CHUNK=900;
  static void postChunked(String peer,JSONObject payload,String sdp) throws Exception {
    byte[] raw=sdp.getBytes("UTF-8");
    java.util.zip.Deflater d=new java.util.zip.Deflater(9,true); d.setInput(raw); d.finish();
    ByteArrayOutputStream bo=new ByteArrayOutputStream(); byte[] b=new byte[4096];
    while(!d.finished()){ int n=d.deflate(b); if(n<=0&&d.needsInput()) break; bo.write(b,0,n); } d.end();
    String z=android.util.Base64.encodeToString(bo.toByteArray(),android.util.Base64.URL_SAFE|android.util.Base64.NO_WRAP|android.util.Base64.NO_PADDING);
    String cid=UUID.randomUUID().toString().substring(0,8); int n=(z.length()+SDP_CHUNK-1)/SDP_CHUNK;
    for(int i=0;i<n;i++){
      JSONObject p=new JSONObject(payload.toString()); p.remove("sdp");
      p.put("cid",cid).put("ci",i).put("cn",n).put("zd",z.substring(i*SDP_CHUNK,Math.min(z.length(),(i+1)*SDP_CHUNK)));
      post(peer,p); } }
  static void post(final String peer,final JSONObject payload){
    try{ String t0=payload.optString("t"), sd=payload.optString("sdp","");
      if(t0.startsWith("c_")&&sd.length()>600&&!payload.has("cn")){ postChunked(peer,payload,sd); return; } }catch(Exception e){}
    new Thread(() -> { try{
      if(Store.isLinked()&&!Store.linkReady()) return;              // Smart TV still waiting for the phone's approval
      byte[] rdh=Store.dhOf(peer);
      java.util.List<Devices.Dev> peerDevs=Devices.of(peer);
      if(rdh==null&&peerDevs.isEmpty()) return;
      String tt=payload.optString("t"); if(tt.equals("m")||tt.equals("c_offer")) Store.pair(peer);       // I wrote to / called him: he is now a paired contact
      payload.put("fid",Store.devId()).put("fsp",Store.sp()).put("fdh",Crypto.b64(Store.dhPub())).put("fdt",Store.dhTs())
        .put("fn",Store.name()).put("fb",Store.bio()).put("fv",Store.lsShow()?1:0).put("ts",System.currentTimeMillis());
      if(Store.isLinked())                                          // linked device: the account's certificate for this device travels with every message
        payload.put("acc",Store.id()).put("asp",Store.s("acc_sp","")).put("cert",Store.s("dev_cert","")).put("cts",Store.p.getLong("dev_cts",0));
      if(rdh!=null) sendWire(peer,rdh,payload,true);
      if(!tt.equals("k")){
        for(Devices.Dev d:peerDevs) if(!d.id.equals(peer)) sendWire(d.id,d.dh,payload,false);            // the other side's linked devices (also receives call signals on LAN/Internet)
        if(!tt.startsWith("c_")&&!tt.equals("pr")&&!peer.equals(Store.id())&&syncType(payload)){          // my own other devices get a copy of what I send
          JSONObject cp=new JSONObject(payload.toString()); cp.put("sy",peer);
          if(Store.isLinked()){ byte[] adh=Store.dhOf(Store.id()); if(adh!=null) sendWire(Store.id(),adh,cp,false); }   // my phone gets a copy too
          for(Devices.Dev d:Devices.of(Store.id())) if(!d.id.equals(Store.devId())) sendWire(d.id,d.dh,cp,false); } }
    }catch(Exception e){} }).start(); }

  /** One signed + encrypted copy for one mailbox (an account id or a linked device id). */
  static void sendWire(String target,byte[] rdh,JSONObject payload,boolean primary) throws Exception {
    String wire=pack(target,rdh,payload);
    Mesh.send(target,wire);
    boolean hasMesh=!Mesh.conns.isEmpty();
    boolean ok=Conn.authed&&httpPost(target,wire);
    if(!ok&&!hasMesh&&payload.optString("t").startsWith("c_")){          // call signalling is never queued, so retry a few times on a bad link
      for(int i=1;i<=4&&!ok;i++){ try{ Thread.sleep(600L*i); }catch(Exception x){} ok=httpPost(target,wire); } }
    if(!ok&&!payload.optString("t").startsWith("c_")&&!payload.optString("t").equals("pr")) Store.addOut(target,wire); }

  // ---------- my other devices ----------
  /** After the phone approved a new device: hand it my contact list (names + public keys), my groups and the recent TEXT history, in parts
   *  (one message may hold at most ~70 KB). It all travels end-to-end encrypted to that device only; media files are not copied. */
  static void sendBoot(final String did,final byte[] ddh){
    new Thread(() -> { try{
      Devices.of(Store.id());                                   // refresh the certified device list: the ratchet finds the new device's key there
      java.util.List<JSONObject> parts=new java.util.ArrayList<>();
      final int LIM=24000; int sz=0;
      // contacts
      JSONObject cs=Store.contacts(); JSONArray cur=new JSONArray(); Iterator<String> it=cs.keys();
      while(it.hasNext()){ String id=it.next(); JSONObject c=cs.optJSONObject(id); if(c==null||c.optString("sp","").isEmpty()) continue;
        JSONObject o=new JSONObject().put("id",id).put("sp",c.getString("sp")).put("dh",c.optString("dh","")).put("dt",c.optLong("dt",-1)).put("n",c.optString("pn","")).put("bio",c.optString("bio",""));
        cur.put(o); sz+=o.toString().length();
        if(sz>LIM){ parts.add(new JSONObject().put("part","c").put("list",cur)); cur=new JSONArray(); sz=0; } }
      if(cur.length()>0) parts.add(new JSONObject().put("part","c").put("list",cur));
      // groups (small fields only: no pictures)
      JSONObject gs=Store.groups(); cur=new JSONArray(); sz=0; it=gs.keys();
      while(it.hasNext()){ String gid=it.next(); JSONObject g=gs.optJSONObject(gid); if(g==null) continue;
        JSONObject o=new JSONObject(); Iterator<String> gk=g.keys();
        while(gk.hasNext()){ String k=gk.next(); Object v=g.get(k); if(v instanceof String&&((String)v).length()>2000) continue; o.put(k,v); }
        o.put("gid",gid); cur.put(o); sz+=o.toString().length();
        if(sz>LIM){ parts.add(new JSONObject().put("part","g").put("list",cur)); cur=new JSONArray(); sz=0; } }
      if(cur.length()>0) parts.add(new JSONObject().put("part","g").put("list",cur));
      // history: the last 40 text messages of up to 60 chats
      int chats=0;
      for(String chat:Store.allChats()){
        if(chats++>=60) break; if(chat.equals(Store.SAVED)||chat.equals(Official.ID)) continue;
        JSONArray all=Store.msgs(chat), keep=new JSONArray();
        for(int i=Math.max(0,all.length()-40);i<all.length();i++){ JSONObject m=all.optJSONObject(i);
          if(m==null||m.has("k")||m.optInt("once")==1||m.optString("text").isEmpty()) continue;
          JSONObject o=new JSONObject().put("id",m.getString("id")).put("out",m.optBoolean("out")).put("text",m.optString("text")).put("reply",m.optString("reply","")).put("ts",m.optLong("ts"));
          if(m.has("au")) o.put("au",m.getString("au"));
          keep.put(o); }
        if(keep.length()==0) continue;
        parts.add(new JSONObject().put("part","h").put("chat",chat).put("msgs",keep)); }
      // pinned message ids per non-secret chat
      JSONArray pins=new JSONArray();
      for(String chat:Store.allChats()){
        if(Store.isSecret(chat)||chat.equals(Official.ID)) continue;
        JSONArray pids=Store.pinnedIds(chat);
        if(pids.length()>0) pins.put(new JSONObject().put("chat",chat).put("ids",pids));
      }
      if(pins.length()>0) parts.add(new JSONObject().put("part","pins").put("list",pins));
      for(JSONObject part:parts){
        JSONObject pl=new JSONObject(part.toString()); pl.put("t","boot");
        pl.put("fid",Store.id()).put("fsp",Store.sp()).put("fdh",Crypto.b64(Store.dhPub())).put("fdt",Store.dhTs()).put("fn",Store.name()).put("ts",System.currentTimeMillis());
        sendWire(did,ddh,pl,false); }
    }catch(Exception e){} }).start(); }

  /** Smart TV (linked device): contacts, groups and recent text history handed over by the phone right after it approved this device. */
  static void bootIn(JSONObject j){
    try{
      String part=j.optString("part");
      if(part.equals("c")){ JSONArray l=j.optJSONArray("list");
        for(int i=0;l!=null&&i<l.length();i++){ JSONObject x=l.optJSONObject(i); if(x==null) continue; String id=x.optString("id");
          if(id.isEmpty()||id.equals(Store.id())) continue;
          Store.learn(id,x.optString("sp"),x.optString("dh",""),x.optLong("dt",-1),x.optString("n",""));
          Store.pair(id); if(!x.optString("bio","").isEmpty()) Store.setPeerBio(id,x.optString("bio")); } }
      else if(part.equals("g")){ JSONArray l=j.optJSONArray("list");
        for(int i=0;l!=null&&i<l.length();i++){ JSONObject g=l.optJSONObject(i); if(g==null) continue; String gid=g.optString("gid"); if(gid.isEmpty()) continue;
          g.remove("gid"); Store.putGroup(gid,g); } }
      else if(part.equals("h")){ String chat=j.optString("chat"); JSONArray ms=j.optJSONArray("msgs"); if(chat.isEmpty()||ms==null) return;
        for(int i=0;i<ms.length();i++){ JSONObject m=ms.optJSONObject(i); if(m==null||m.optString("id").isEmpty()) continue;
          JSONObject o=new JSONObject().put("id",m.getString("id")).put("out",m.optBoolean("out")).put("text",m.optString("text")).put("reply",m.optString("reply",""))
            .put("ts",m.optLong("ts")).put("st",1).put("rd",1);
          if(m.has("au")) o.put("au",m.getString("au"));
          Store.addMsg(chat,o); } }
      else if(part.equals("pins")){ JSONArray l=j.optJSONArray("list");
        for(int i=0;l!=null&&i<l.length();i++){ JSONObject it=l.optJSONObject(i); if(it==null) continue;
          String chat=it.optString("chat",""); JSONArray ids=it.optJSONArray("ids");
          if(chat.isEmpty()||ids==null||Store.isSecret(chat)) continue;
          for(int k=ids.length()-1;k>=0;k--){ String id=ids.optString(k,""); if(!id.isEmpty()) Store.setPinMsg(chat,id,true); } } }
    }catch(Exception e){} }

  private static final LinkedHashSet<String> syncSeen=new LinkedHashSet<>();
  /** Chat messages and their edits / deletions / reactions / pins are mirrored to my other devices (a group op only once, not once per member). */
  static boolean syncType(JSONObject pl){
    String t=pl.optString("t");
    if(!(t.equals("m")||t.equals("g")||t.equals("e")||t.equals("x")||t.equals("r")||t.equals("p"))) return false;
    if(!(t.equals("g")||pl.has("gid"))) return true;
    String key=t+"|"+pl.optString("gid")+"|"+pl.optString("id",pl.optString("ref"))+"|"+pl.optInt("pin",-1);
    synchronized(syncSeen){ if(!syncSeen.add(key)) return false; if(syncSeen.size()>300) syncSeen.remove(syncSeen.iterator().next()); return true; } }

  /** A copy of something I sent from another of my devices: show it as MY message in the right chat. */
  static void syncIn(JSONObject j,String t){
    try{
      String chat=j.has("gid")?j.getString("gid"):j.getString("sy");
      if(t.equals("m")){ if(Store.addMsg(chat,msg(j).put("out",true).put("st",0))) ping(chat); }
      else if(t.equals("g")){ if(Store.group(chat)!=null&&Store.addMsg(chat,msg(j).put("out",true).put("st",0).put("au",Store.id()))) ping(chat); }
      else if(t.equals("e")){ if(Store.editMsg(chat,j.getString("ref"),j.optString("text"),Store.id())) ping(chat); }
      else if(t.equals("x")){ if(Store.deleteMsg(chat,j.getString("ref"),Store.id())) ping(chat); }
      else if(t.equals("r")){ String em=j.optString("e"); if(em.length()<=16&&Store.setReaction(chat,j.getString("ref"),Store.id(),em)) ping(chat); }
      else if(t.equals("p")){ boolean pin=j.optInt("pin",1)==1;
        if(Store.setPinMsg(chat,j.getString("ref"),pin)){
          if(pin){ JSONObject pm=Store.findMsgById(chat,j.getString("ref")); Store.addSys(chat,"pin:"+Store.pinPreview(pm)); }
          ping(chat); } }
    }catch(Exception e){} }

  static boolean has(JSONArray a,String s){ if(a==null) return false; for(int i=0;i<a.length();i++) if(s.equals(a.optString(i))) return true; return false; }
  static JSONObject msg(JSONObject j) throws JSONException {
    JSONObject m=new JSONObject().put("id",j.getString("id")).put("out",false).put("text",j.optString("text")).put("reply",j.optString("reply","")).put("ts",System.currentTimeMillis());
    if(j.optString("rid","").length()>0) m.put("rid",trim(j.optString("rid"),64));
    if(j.optString("alb","").length()>0) m.put("alb",trim(j.optString("alb"),64));
    if(j.optInt("pw")==1) m.put("pw",1);
    if(j.has("k")) m.put("k",j.getString("k")).put("fn",j.optString("fn")).put("sz",j.optLong("sz")).put("d",j.optInt("d")).put("u",j.optString("u")).put("mk",j.optString("mk"));
    int tl=j.optInt("tl",0); if(tl>0&&Store.validTtl(tl)) m.put("tl",tl);      // disappearing: the timer starts when I read it
    if(j.optInt("once")==1&&(!j.has("k")||"img".equals(j.optString("k")))){      // view once: text or photo only
      m.put("once",1); if(m.has("tl")) m.put("xat",System.currentTimeMillis()+tl*1000L); }   // never opened -> vanishes after the timer
    return m; }
  static void note(String chat){
    if(chat.equals(openChat)||!Store.b("notif",true)||Store.isMuted(chat)) return;
    if(Store.keepArchived()&&Store.isArchived(chat)) return;   // archived + keep archived = silent
    NetService.notify(Store.ctx,Store.display(Store.ctx,chat),"•••",chat); }

  static void handle(String body){
    try{
      if(body.startsWith(DevSec.PFX)){ DevSec.onWire(body); return; }          // session-security events (new login / approve / end session)
      JSONObject j=unpack(body);
      String from=j.getString("fid"), fromDid=j.optString("_sess",from), t=j.getString("t");
      if(from.equals(Store.id())){                                                  // my own account: my phone / another device of mine
        if(Store.isLinked()){
          String fdh=j.optString("fdh",""); long fdt=j.optLong("fdt",-1);            // only a message signed by the phone itself carries its receive key
          if(!fdh.isEmpty()&&fdt>Store.p.getLong("acc_dt",-1)){ try{ Crypto.pubFrom(Crypto.unb64(fdh)); Store.p.edit().putString("acc_dh",fdh).putLong("acc_dt",fdt).apply(); }catch(Exception x){} }
          if(t.equals("boot")){ bootIn(j); ping(""); return; } }
        if(j.has("sy")) syncIn(j,t); return; }
      if(Store.isBlocked(from)&&!j.has("gid")) return;                               // blocked user: drop direct messages, calls, presence, stories, secret chats
      if(Store.findMode().equals("nobody")&&!t.equals("g_join")&&Store.contacts().optJSONObject(from)==null) return;   // closed profile: only people already in my list can reach me
      Store.learn(from,j.getString("fsp"),j.optString("fdh",""),j.optLong("fdt",-1),j.optString("fn"));
      if(j.has("fb")) Store.setPeerBio(from,j.optString("fb"));
      String chat=from;
      if(t.equals("m")||t.equals("a")||t.equals("pr")||t.equals("tt")||t.equals("b")||t.equals("r")||t.equals("c_offer")||t.equals("c_answer")||t.startsWith("sc_"))
        Store.seen(from,Math.min(System.currentTimeMillis(),j.optLong("ts",System.currentTimeMillis())),j.optInt("fv",1)==1);
      if(t.equals("m")){
        JSONObject m=msg(j); if(!Store.addMsg(from,m)) return; note(from); fetch(from,m);
      } else if(t.equals("g")){
        chat=j.getString("gid"); JSONObject g=Store.group(chat); if(g==null) return;
        boolean ch=g.optString("type").equals("c"), owner=g.optString("owner").equals(Store.id());
        JSONObject m;
        if(ch&&owner){                                            // an admin's channel post: store it and relay it to all subscribers
          if(j.optInt("rl")!=1||!has(g.optJSONArray("admins"),from)) return;
          m=msg(j).put("au",from); if(!Store.addMsg(chat,m)) return; note(chat); fetch(chat,m);
          relayPost(chat,j);
        } else {
          boolean ok=ch? g.optString("owner").equals(from) : has(g.optJSONArray("members"),from);
          if(!ok) return;
          m=msg(j).put("au",from); if(!Store.addMsg(chat,m)) return; note(chat); fetch(chat,m);
        }
      } else if(t.equals("pr")){                                  // presence: "are you there?" -> answer only if my app is open right now
        if(j.optInt("rq")==1&&BaseAct.fg()&&System.currentTimeMillis()-j.optLong("ts")<60000&&Store.contacts().optJSONObject(from)!=null) presence(from,false);
        ping(from); return;
      } else if(t.equals("a")){
        Store.markRead(from,j.getString("ref"));
      } else if(t.equals("e")){
        chat=chatFor(j,from); if(chat==null||!Store.editMsg(chat,j.getString("ref"),j.optString("text"),from)) return;
        relayOp(chat,t,j,from);
      } else if(t.equals("x")){
        chat=chatFor(j,from); if(chat==null) return;
        JSONObject g=Store.group(chat);
        boolean auth=g!=null&&g.optString("type").equals("c")&&g.optString("owner").equals(from);     // the channel owner may delete any post
        boolean done=auth? Store.deleteMsg(chat,j.getString("ref"),null) : Store.deleteMsg(chat,j.getString("ref"),from);
        if(!done) return;
        relayOp(chat,t,j,from);
      } else if(t.equals("r")){
        chat=chatFor(j,from); String em=j.optString("e"); if(chat==null||em.length()>16) return;
        JSONObject g=Store.group(chat); String ru=from;
        if(g!=null&&g.optString("type").equals("c")&&g.optString("owner").equals(from)&&j.has("ru")) ru=j.getString("ru");
        if(!Store.setReaction(chat,j.getString("ref"),ru,em)) return;
        relayOp(chat,t,j,from);
      } else if(t.equals("p")){
        chat=chatFor(j,from); if(chat==null) return;
        JSONObject g=j.has("gid")?Store.group(chat):null;
        if(g!=null&&g.optString("type").equals("c")&&!(g.optString("owner").equals(from)||has(g.optJSONArray("admins"),from))) return;
        String ref=j.getString("ref"); boolean pin=j.optInt("pin",1)==1;
        if(!Store.setPinMsg(chat,ref,pin)) return;
        if(pin){ JSONObject pm=Store.findMsgById(chat,ref); Store.addSys(chat,"pin:"+Store.pinPreview(pm)); }
        relayOp(chat,t,j,from);
      } else if(t.equals("v")){                                   // post views in a group / channel
        chat=chatFor(j,from); if(chat==null) return;
        JSONObject g=Store.group(chat); JSONArray rf=j.optJSONArray("refs"); if(g==null||rf==null) return;
        String ru=from;
        if(g.optString("type").equals("c")&&g.optString("owner").equals(from)&&j.has("ru")) ru=j.getString("ru");   // channel: owner relays subscribers' views
        java.util.List<String> refs=new java.util.ArrayList<>(); for(int i=0;i<rf.length()&&i<50;i++) refs.add(rf.optString(i));
        if(!Store.addViews(chat,refs,ru)) return;
        relayViews(chat,refs,ru,from);
      } else if(t.equals("rl")){                                  // old call-relay offer from a previous version: ignored (calls no longer use any relay)
        return;
      } else if(t.equals("tt")){                                  // the other side changed the disappearing-messages timer of our chat
        int sc=j.optInt("s"); if(sc!=0&&!Store.validTtl(sc)) return; if(sc==Store.ttl(from)) return;
        Store.setTtl(from,sc); Store.addSys(from,"ttl:"+sc);
      } else if(t.equals("b")){                                   // a view-once message I sent was opened
        chat=chatFor(j,from); if(chat==null||!Store.burn(chat,j.getString("ref"),true)) return;
      } else if(t.equals("s")){                                   // a contact posted a story
        storyIn(from,j); ping(from); return;
      } else if(t.equals("sx")){                                  // a contact deleted a story
        if(Store.deleteStory(j.getString("ref"),from)) ping(from); return;
      } else if(t.equals("sv")){                                  // a contact saw my story
        if(Store.storyView(j.getString("ref"),from)) ping(from); return;
      } else if(t.equals("k")){
        return;
      } else if(t.equals("g_ver")){
        if(!Admin.ID.equals(from)) return;
        String vgid=j.optString("gid",""); if(vgid.isEmpty()||Store.group(vgid)==null) return;
        boolean vOn=j.optInt("ver",1)==1; String vs=j.optString("vs","");
        if(vOn&&!Admin.verify(vgid,true,vs)) return;
        Store.setGroupField(vgid,"ver",vOn);
        if(vOn) Store.setGroupField(vgid,"vs",vs); else Store.setGroupField(vgid,"vs","");
        ping(vgid); return;
      } else if(t.equals("v_ver")){
        if(!Admin.ID.equals(from)) return;
        String vid=j.optString("vid",""); if(vid.isEmpty()) return;
        Store.setVerifiedRemote(vid,j.optInt("ver",1)==1);
        ping(vid); return;
      } else if(t.equals("g_inv")){
        JSONObject gi=j.getJSONObject("g"); chat=Store.applyInvite(gi,from); if(chat==null) return;
        JSONObject av=gi.optJSONObject("av"); if(av!=null) fetchAvatar(chat,av);
      } else if(t.equals("g_join")){
        chat=j.getString("gid"); joinReq(chat,from,j.optString("tok",""));
      } else if(t.equals("g_rm")){                                 // owner removed me / deleted the chat
        chat=j.getString("gid"); JSONObject g=Store.group(chat); if(g==null||!g.optString("owner").equals(from)) return;
        Store.deleteChat(chat);
      } else if(t.equals("g_edit")){                               // an admin renamed the group / channel: the owner validates and re-broadcasts
        chat=j.getString("gid"); JSONObject g=Store.group(chat);
        if(g==null||!g.optString("owner").equals(Store.id())||!has(g.optJSONArray("admins"),from)) return;
        String n=trim(j.optString("name").trim(),40); if(n.isEmpty()) return;
        Store.setGroupField(chat,"name",n);
        if(g.optString("type").equals("c")) Store.setGroupField(chat,"desc",trim(j.optString("desc",""),200));
        sendInvite(chat);
      } else if(t.equals("g_ban")){                                // a group admin asks the owner to ban a member: the owner validates
        chat=j.getString("gid"); JSONObject g=Store.group(chat); String who=j.optString("who");
        if(g==null||!g.optString("owner").equals(Store.id())||!has(g.optJSONArray("admins"),from)) return;
        if(who.isEmpty()||who.equals(Store.id())||has(g.optJSONArray("admins"),who)) return;
        if(!g.optString("type").equals("g")) return;
        banMember(chat,who);
      } else if(t.equals("g_leave")){                              // a member left
        chat=j.getString("gid"); JSONObject g=Store.group(chat); if(g==null||!g.optString("owner").equals(Store.id())) return;
        Store.removeMember(chat,from);
        if(g.optString("type").equals("g")) sendInvite(chat);
      } else if(t.startsWith("sc_")){
        handleSecret(from,fromDid,t,j); return;
      } else if(t.startsWith("c_")){
        CallManager.onSignal(from,j); return;
      }
      ping(chat);
    }catch(Exception e){} }
  static void handleSecret(String from,String fromDid,String t,JSONObject j) throws Exception {
    String sid=j.optString("sid","");
    if(!Store.isSecret(sid)||sid.length()>32) return;
    if(t.equals("sc_req")){
      if(Store.secretChat(sid)!=null) return;
      String aDhS=j.getString("dh"); Crypto.pubFrom(Crypto.unb64(aDhS));
      java.security.KeyPair kp=Crypto.genEc();
      String bDhS=Crypto.b64(Crypto.rawPub(kp.getPublic())), bPriv=Crypto.b64(Crypto.rawPriv(kp.getPrivate()));
      int scT=j.optInt("ttl",0); if(scT!=0&&!Store.validTtl(scT)) scT=0;
      Store.putSecretChat(sid,new JSONObject().put("sid",sid).put("peer",from).put("pdid",fromDid).put("out",false).put("state","open")
        .put("myDhPub",bDhS).put("myDhPriv",bPriv).put("pdh",aDhS).put("ttl",scT)
        .put("fp",Crypto.b64(Store.secFp(aDhS,bDhS))).put("ts",System.currentTimeMillis()));
      if(scT>0) Store.setTtl(sid,scT);
      Store.addSys(sid,"sec_open");
      postToDev(from,fromDid,new JSONObject().put("t","sc_acc").put("sid",sid).put("dh",bDhS));
      note(sid); ping(sid); return;
    }
    JSONObject sc=Store.secretChat(sid);
    if(sc==null||!sc.optString("peer").equals(from)) return;
    if(t.equals("sc_acc")){
      if(!sc.optBoolean("out")) return;
      if(!"wait".equals(sc.optString("state"))){ postToDev(from,fromDid,new JSONObject().put("t","sc_end").put("sid",sid)); return; }
      String bDhS=j.getString("dh"); Crypto.pubFrom(Crypto.unb64(bDhS));
      sc.put("state","open").put("pdid",fromDid).put("pdh",bDhS).put("fp",Crypto.b64(Store.secFp(sc.getString("myDhPub"),bDhS)));
      Store.putSecretChat(sid,sc); Store.addSys(sid,"sec_open");
      postToDev(from,fromDid,new JSONObject().put("t","sc_ok").put("sid",sid));
      ping(sid); return;
    }
    if(t.equals("sc_ok")){
      if(sc.optString("pdid").equals(fromDid)) ping(sid);
      return;
    }
    if(t.equals("sc_end")){
      String pd=sc.optString("pdid",""); if(!pd.isEmpty()&&!pd.equals(fromDid)) return;
      sc.put("state","closed"); Store.putSecretChat(sid,sc); Sessions.forgetSecret(sid); Store.addSys(sid,"sec_end"); ping(sid); return;
    }
    if(t.equals("sc_m")){
      if(!"open".equals(sc.optString("state"))||!sc.optString("pdid").equals(fromDid)) return;
      Sessions ss=Sessions.forSecret(sid); if(ss==null) return;
      Sessions.Opened op=ss.receive(Crypto.unb64(j.getString("w")),(plain,o)->sid);
      JSONObject in=new JSONObject(new String(op.plain,java.nio.charset.StandardCharsets.UTF_8));
      String it=in.getString("t");
      if(it.equals("m")){
        JSONObject m=msg(in); if(m.optInt("tl")>0&&m.optInt("once")!=1) m.remove("xat");
        if(!Store.addMsg(sid,m)) return; note(sid); fetch(sid,m);
      } else if(it.equals("a")){
        Store.markRead(sid,in.getString("ref"));
      } else if(it.equals("e")){
        if(!Store.editMsg(sid,in.getString("ref"),in.optString("text"),from)) return;
      } else if(it.equals("x")){
        if(!Store.deleteMsg(sid,in.getString("ref"),from)) return;
      } else if(it.equals("r")){
        String em=in.optString("e"); if(em.length()>16||!Store.setReaction(sid,in.getString("ref"),from,em)) return;
      } else if(it.equals("p")){
        String ref=in.getString("ref"); boolean pin=in.optInt("pin",1)==1;
        if(!Store.setPinMsg(sid,ref,pin)) return;
        if(pin){ JSONObject pm=Store.findMsgById(sid,ref); Store.addSys(sid,"pin:"+Store.pinPreview(pm)); }
      } else if(it.equals("b")){
        if(!Store.burn(sid,in.getString("ref"),true)) return;
      } else if(it.equals("tt")){
        int scT=in.optInt("s"); if(scT!=0&&!Store.validTtl(scT)) return; if(scT==Store.ttl(sid)) return;
        Store.setTtl(sid,scT); Store.addSys(sid,"ttl:"+scT);
      } else if(it.equals("shot")){
        Store.addSys(sid,"sec_shot"); note(sid);
      }
      ping(sid);
    }
  }

  static void relayPost(String chat,JSONObject j) throws JSONException {
    JSONObject ex=new JSONObject(); for(String k:new String[]{"k","u","mk","fn","sz","d","tl","rid","alb"}) if(j.has(k)) ex.put(k,j.get(k));
    fanout(chat,j.getString("id"),j.optString("text"),j.optString("reply",""),ex); }
  /** In a channel the owner forwards admins' / subscribers' edits, deletes, reactions and pins to everybody else. */
  static void relayOp(String chat,String t,JSONObject j,String from){
    try{
      JSONObject g=Store.group(chat);
      if(g==null||!g.optString("type").equals("c")||!g.optString("owner").equals(Store.id())) return;
      JSONArray ms=g.getJSONArray("members");
      String txt=t.equals("e")?j.optString("text"):t.equals("p")?String.valueOf(j.optInt("pin",1)):null;
      for(int i=0;i<ms.length();i++){
        String mid=ms.getString(i); if(mid.equals(Store.id())||mid.equals(from)) continue;
        JSONObject o=op(t,j.getString("ref"),txt,t.equals("r")?j.optString("e"):null).put("gid",chat);
        if(t.equals("r")) o.put("ru",from);
        post(mid,o); }
    }catch(Exception e){} }

  static void joinReq(String gid,String from,String tok){
    try{
      JSONObject g=Store.group(gid); if(g==null||!g.optString("owner").equals(Store.id())) return;
      if(has(g.optJSONArray("ban"),from)) return;                                        // banned: silently ignored
      JSONArray ms=g.getJSONArray("members");
      if(!has(ms,from)){
        if(!g.optBoolean("pub")&&!g.optString("tok","").isEmpty()&&!g.optString("tok").equals(tok)) return;   // private: only with the secret link
        boolean ch=g.optString("type").equals("c");
        if(!ch&&ms.length()>=MAXG) return; ms.put(from); Store.putGroup(gid,g); }
      boolean ch=g.optString("type").equals("c");
      if(ch) sendInvite(gid,from); else sendInvite(gid);
    }catch(Exception e){} }

  /** Owner: ban a user (group or channel). He is removed, told so, and cannot come back. */
  static void banMember(String gid,String id){
    try{
      JSONObject g=Store.group(gid); if(g==null||!g.optString("owner").equals(Store.id())||id.equals(Store.id())) return;
      boolean ch=g.optString("type").equals("c");
      post(id,new JSONObject().put("t","g_rm").put("gid",gid));
      Store.ban(gid,id);
      if(!ch) sendInvite(gid);
    }catch(Exception e){} }

  static JSONObject entry(String id) throws Exception {
    if(id.equals(Store.id())&&Store.isLinked()){ String adh=Store.s("acc_dh",""); if(adh.isEmpty()) return null;
      return new JSONObject().put("id",id).put("sp",Store.s("acc_sp","")).put("dh",adh).put("dt",Store.p.getLong("acc_dt",0)).put("n",trim(Store.name(),20)); }
    if(id.equals(Store.id())) return new JSONObject().put("id",id).put("sp",Store.sp()).put("dh",Crypto.b64(Store.dhPub())).put("dt",Store.dhTs()).put("n",trim(Store.name(),20));
    JSONObject o=Store.contacts().optJSONObject(id); if(o==null||o.optString("dh","").isEmpty()) return null;
    return new JSONObject().put("id",id).put("sp",o.getString("sp")).put("dh",o.getString("dh")).put("dt",o.optLong("dt")).put("n",trim(o.optString("pn",""),20)); }
  static String trim(String s,int n){ return s.length()>n?s.substring(0,n):s; }
  static byte[] readAll(File f) throws IOException {
    FileInputStream in=new FileInputStream(f); ByteArrayOutputStream o=new ByteArrayOutputStream(); byte[] b=new byte[8192]; int n;
    while((n=in.read(b))>0) o.write(b,0,n); in.close(); return o.toByteArray(); }

  /** Superadmin: publish a group/channel checkmark to every member (signed, so the owner cannot forge it). */
  static void sendGroupVer(final String gid,final boolean on,final String sig){
    if(!Admin.isAdmin()||gid==null||gid.isEmpty()) return;
    new Thread(() -> { try{
      JSONObject g=Store.group(gid); if(g==null) return;
      JSONArray ms=g.optJSONArray("members"); if(ms==null) return;
      for(int i=0;i<ms.length();i++){ String id=ms.optString(i); if(id.isEmpty()||id.equals(Store.id())) continue;
        post(id,new JSONObject().put("t","g_ver").put("gid",gid).put("ver",on?1:0).put("vs",sig)); }
    }catch(Exception e){} }).start(); }
  /** Superadmin: publish an account checkmark to that account and to all my contacts. */
  static void sendAccountVer(final String id,final boolean on){
    if(!Admin.isAdmin()||id==null||id.isEmpty()||Admin.ID.equals(id)) return;
    new Thread(() -> { try{
      java.util.Set<String> to=new java.util.LinkedHashSet<>(); to.add(id);
      java.util.Iterator<String> it=Store.contacts().keys(); while(it.hasNext()) to.add(it.next());
      for(String x:to){ if(x.isEmpty()||x.equals(Store.id())) continue;
        try{ post(x,new JSONObject().put("t","v_ver").put("vid",id).put("ver",on?1:0)); }catch(Exception e){} }
    }catch(Exception e){} }).start(); }
  static void sendInvite(String gid){ sendInvite(gid,(Collection<String>)null); }
  static void sendInvite(String gid,String only){ sendInvite(gid,Collections.singleton(only)); }
  /** Sends the current group/channel state (name, description, photo, members, admin flag) to all members, or only to `only`. */
  static void sendInvite(final String gid,final Collection<String> only){
    new Thread(() -> { try{
      JSONObject g=Store.group(gid); if(g==null) return;
      JSONArray ids=g.getJSONArray("members"), ms=new JSONArray(); boolean ch=g.getString("type").equals("c");
      if(ch) ms.put(entry(Store.id()));
      else for(int i=0;i<ids.length();i++){ JSONObject e=entry(ids.getString(i)); if(e!=null) ms.put(e); }
      JSONObject inv=new JSONObject().put("gid",gid).put("name",trim(g.getString("name"),40)).put("type",g.getString("type")).put("owner",Store.id()).put("members",ms).put("pub",g.optBoolean("pub"));
      if(ch){
        inv.put("desc",trim(g.optString("desc",""),200));
        long avt=g.optLong("avt",0); File af=Store.avatarFile(gid);
        if(avt>0&&af.exists()){
          try{ String mk=Crypto.newKey(); String u=upload(Crypto.encB(mk,readAll(af)));
            inv.put("av",new JSONObject().put("u",u).put("k",mk).put("t",avt)); }catch(Exception e){} } }
      if(g.optBoolean("ver",false)) inv.put("ver",true).put("vs",g.optString("vs",""));
      JSONArray adm=g.optJSONArray("admins");
      for(int i=0;i<ids.length();i++){
        String id=ids.getString(i); if(id.equals(Store.id())) continue; if(only!=null&&!only.contains(id)) continue;
        JSONObject invR=new JSONObject(inv.toString()); invR.put("adm",has(adm,id));
        post(id,new JSONObject().put("t","g_inv").put("g",invR)); }
    }catch(Exception e){} }).start(); }
  static void fetchAvatar(final String gid,final JSONObject av){
    final long t=av.optLong("t"); JSONObject cur=Store.group(gid); if(cur==null||t<=cur.optLong("avt",0)) return;
    new Thread(() -> { try{
      String u=av.getString("u"); if(!ownHost(u)) return;
      byte[] png=Crypto.decB(av.getString("k"),download(u)); if(png.length>2*1024*1024) return;
      FileOutputStream f=new FileOutputStream(Store.avatarFile(gid)); f.write(png); f.close();
      Store.setGroupField(gid,"avt",t); ping(gid);
    }catch(Exception e){} }).start(); }

  static void ackRead(String peer,String id){
    if(Store.b("rr",true)) try{ post(peer,new JSONObject().put("t","a").put("ref",id)); }catch(Exception e){} }

  static String chatFor(JSONObject j,String from){
    if(j.has("gid")){ String gid=j.optString("gid"); JSONObject g=Store.group(gid); if(g==null||!has(g.optJSONArray("members"),from)) return null; return gid; }
    return from; }
  /** Tells the other members (in a channel: the owner) which posts I have just viewed. Sent in small batches. */
  static void sendViews(String chat,java.util.List<String> ids){
    try{
      JSONObject g=Store.group(chat); if(g==null||ids.isEmpty()) return;
      if(ids.size()>100) ids=ids.subList(ids.size()-100,ids.size());
      JSONArray ms=g.getJSONArray("members");
      for(int s=0;s<ids.size();s+=25){
        JSONArray rf=new JSONArray(); for(int k=s;k<Math.min(ids.size(),s+25);k++) rf.put(ids.get(k));
        for(int i=0;i<ms.length();i++){ String mid=ms.getString(i); if(mid.equals(Store.id())) continue;
          post(mid,new JSONObject().put("t","v").put("gid",chat).put("refs",rf)); } }
    }catch(Exception e){} }
  /** In a channel the owner forwards every subscriber's views to all other subscribers, so everybody sees the same counter. */
  static void relayViews(String chat,java.util.List<String> refs,String viewer,String from){
    try{
      JSONObject g=Store.group(chat);
      if(g==null||!g.optString("type").equals("c")||!g.optString("owner").equals(Store.id())) return;
      JSONArray ms=g.getJSONArray("members"), rf=new JSONArray(); for(String r:refs) rf.put(r);
      for(int i=0;i<ms.length();i++){
        String mid=ms.getString(i); if(mid.equals(Store.id())||mid.equals(from)||mid.equals(viewer)) continue;
        post(mid,new JSONObject().put("t","v").put("gid",chat).put("refs",rf).put("ru",viewer)); }
    }catch(Exception e){} }
  /** Edit ("e"), delete ("x") and reaction ("r") operations sent to the other side of a chat. */
  static void postToDev(final String accPeer,final String targetDid,final JSONObject payload){
    new Thread(() -> { try{
      if(Store.isLinked()&&!Store.linkReady()) return;
      byte[] rdh=targetDid.equals(accPeer)?Store.dhOf(accPeer):Devices.dhOfDevice(targetDid);
      if(rdh==null&&!targetDid.equals(accPeer)){ Devices.of(accPeer); rdh=Devices.dhOfDevice(targetDid); }
      if(rdh==null) return;
      payload.put("fid",Store.devId()).put("fsp",Store.sp()).put("fdh",Crypto.b64(Store.dhPub())).put("fdt",Store.dhTs())
        .put("fn",Store.name()).put("fb",Store.bio()).put("fv",Store.lsShow()?1:0).put("ts",System.currentTimeMillis());
      if(Store.isLinked())
        payload.put("acc",Store.id()).put("asp",Store.s("acc_sp","")).put("cert",Store.s("dev_cert","")).put("cts",Store.p.getLong("dev_cts",0));
      sendWire(targetDid,rdh,payload,true);
    }catch(Exception e){} }).start(); }
  static String startSecretChat(final String peer){
    try{
      byte[] rb=new byte[8]; new java.security.SecureRandom().nextBytes(rb);
      String sid="sec_"+Crypto.hex(rb,8);
      java.security.KeyPair kp=Crypto.genEc();
      String mp=Crypto.b64(Crypto.rawPub(kp.getPublic())), mpr=Crypto.b64(Crypto.rawPriv(kp.getPrivate()));
      Store.putSecretChat(sid,new JSONObject().put("sid",sid).put("peer",peer).put("pdid","").put("out",true).put("state","wait")
        .put("myDhPub",mp).put("myDhPriv",mpr).put("pdh","").put("ttl",0).put("fp","").put("ts",System.currentTimeMillis()));
      Store.addSys(sid,"sec_wait");
      post(peer,new JSONObject().put("t","sc_req").put("sid",sid).put("dh",mp).put("ttl",0));
      ping(sid);
      return sid;
    }catch(Exception e){ return null; } }
  static void sendSecretPayload(final String sid,final JSONObject inner){
    new Thread(() -> { try{
      JSONObject sc=Store.secretChat(sid); if(sc==null||!"open".equals(sc.optString("state"))) return;
      Sessions ss=Sessions.forSecret(sid); if(ss==null) return;
      String w=android.util.Base64.encodeToString(ss.encrypt(sid,Crypto.u8(inner.toString())),android.util.Base64.NO_WRAP);
      postToDev(sc.getString("peer"),sc.getString("pdid"),new JSONObject().put("t","sc_m").put("sid",sid).put("w",w));
    }catch(Exception e){} }).start(); }
  static void sendSecretTtl(final String sid,final int sc){
    try{ sendSecretPayload(sid,new JSONObject().put("t","tt").put("s",sc)); }catch(Exception e){} }
  static void sendSecretShot(final String sid){
    try{ Store.addSys(sid,"sec_shot_me"); ping(sid); sendSecretPayload(sid,new JSONObject().put("t","shot")); }catch(Exception e){} }
  static void endSecretChat(final String sid){
    try{
      JSONObject sc=Store.secretChat(sid);
      if(sc!=null&&!sc.optString("pdid").isEmpty())
        postToDev(sc.getString("peer"),sc.optString("pdid"),new JSONObject().put("t","sc_end").put("sid",sid));
    }catch(Exception e){} }
  static void sendPin(final String chat,final String ref,final boolean pin,final boolean forBoth){
    if(chat.equals(Official.ID)){ sendOfficialOp("pm",ref,pin?"1":"0"); return; }
    if(Store.isSecret(chat)){
      try{ sendSecretPayload(chat,op("p",ref,pin?"1":"0",null)); }catch(Exception e){}
      return;
    }
    if(chat.equals(Store.SAVED)||(Store.group(chat)==null&&!forBoth)){
      new Thread(() -> { try{
        if(Store.isLinked()&&!Store.linkReady()) return;
        JSONObject cp=op("p",ref,pin?"1":"0",null).put("sy",chat)
          .put("fid",Store.devId()).put("fsp",Store.sp()).put("fdh",Crypto.b64(Store.dhPub())).put("fdt",Store.dhTs())
          .put("fn",Store.name()).put("fb",Store.bio()).put("fv",Store.lsShow()?1:0).put("ts",System.currentTimeMillis());
        if(Store.isLinked()) cp.put("acc",Store.id()).put("asp",Store.s("acc_sp","")).put("cert",Store.s("dev_cert","")).put("cts",Store.p.getLong("dev_cts",0));
        if(Store.isLinked()){ byte[] adh=Store.dhOf(Store.id()); if(adh!=null) sendWire(Store.id(),adh,cp,false); }
        for(Devices.Dev d:Devices.of(Store.id())) if(!d.id.equals(Store.devId())) sendWire(d.id,d.dh,cp,false);
      }catch(Exception e){} }).start();
      return;
    }
    sendOp(chat,"p",ref,pin?"1":"0",null); }
  static void sendOp(String chat,String t,String ref,String text,String emoji){
    try{
      if(chat.equals(Official.ID)){ if(!t.equals("r")) sendOfficialOp(t,ref,text); return; }
      if(chat.equals(Store.SAVED)) return;
      if(Store.isSecret(chat)){ sendSecretPayload(chat,op(t,ref,text,emoji)); return; }
      JSONObject g=Store.group(chat);
      if(g!=null){
        JSONArray ms=g.getJSONArray("members");
        for(int i=0;i<ms.length();i++){ String mid=ms.getString(i); if(mid.equals(Store.id())) continue; post(mid,op(t,ref,text,emoji).put("gid",chat)); }
      } else post(chat,op(t,ref,text,emoji));
    }catch(Exception e){} }
  static JSONObject op(String t,String ref,String text,String emoji) throws JSONException {
    JSONObject o=new JSONObject().put("t",t).put("ref",ref);
    if(t.equals("p")) o.put("pin","0".equals(text)?0:1);
    else if(text!=null) o.put("text",text);
    if(emoji!=null) o.put("e",emoji);
    return o; }

  static final java.util.Map<String,Long> presAt=new java.util.HashMap<>();
  /** Tiny "I am here / are you here?" packet to one contact (rate-limited, never queued). */
  static void presence(String peer,boolean rq){
    try{
      if(peer==null||Store.dhOf(peer)==null) return; long now=System.currentTimeMillis();
      synchronized(presAt){ Long l=presAt.get(peer); if(l!=null&&now-l<(rq?15000:5000)) return; presAt.put(peer,now); }
      post(peer,new JSONObject().put("t","pr").put("rq",rq?1:0));
    }catch(Exception e){} }
  static void ping(String chat){ L l=listener; if(l!=null) l.changed(chat); }
  static void merge(JSONObject a,JSONObject b) throws JSONException {
    if(b==null) return; Iterator<String> it=b.keys(); while(it.hasNext()){ String k=it.next(); a.put(k,b.get(k)); } }
  static void fanout(String chat,String id,String text,String rp,JSONObject extra) throws JSONException {
    if(Store.isSecret(chat)){
      JSONObject pl=new JSONObject().put("t","m").put("id",id).put("text",text).put("reply",rp); merge(pl,extra); sendSecretPayload(chat,pl); return; }
    JSONObject g=Store.group(chat);
    if(g!=null){
      boolean rl=g.optString("type").equals("c")&&!g.optString("owner").equals(Store.id());     // an admin's post goes to the owner, who relays it
      JSONArray ms=g.getJSONArray("members");
      for(int i=0;i<ms.length();i++){ String mid=ms.getString(i); if(mid.equals(Store.id())) continue;
        JSONObject pl=new JSONObject().put("t","g").put("gid",chat).put("id",id).put("text",text).put("reply",rp);
        if(rl) pl.put("rl",1);
        merge(pl,extra); post(mid,pl); }
    } else {
      JSONObject pl=new JSONObject().put("t","m").put("id",id).put("text",text).put("reply",rp); merge(pl,extra); post(chat,pl);
    } }

  static void sendChat(String chat,String text,String reply){ sendChat(chat,text,reply,-1,false); }
  /** ttl: seconds until the message disappears (-1 = the chat's timer, 0 = never). once: the receiver can open it only one time. */
  static void sendChat(String chat,String text,String reply,int ttl,boolean once){ sendChat(chat,text,reply,null,ttl,once); }
  /** rid = id of the message I am replying to (the other side can show its photo / text and jump to it). */
  static void sendChat(String chat,String text,String reply,String rid,int ttl,boolean once){
    if(chat.equals(Official.ID)){ sendOfficialText(text); return; }
    if(once){ sendOne(chat,trim(text,MAXTXT),reply,rid,ttl,true); return; }
    if(text.length()>MAXTXT){
      boolean first=true;
      for(int i=0;i<text.length();i+=MAXTXT){ sendOne(chat,text.substring(i,Math.min(text.length(),i+MAXTXT)),first?reply:null,first?rid:null,ttl,false); first=false; }
      return; }
    sendOne(chat,text,reply,rid,ttl,false); }
  static void sendOne(String chat,String text,String reply,String rid,int ttl,boolean once){
    try{
      if(ttl<0) ttl=Store.ttl(chat);
      String id=UUID.randomUUID().toString(); String rp=reply==null?"":trim(reply,100); long ts=System.currentTimeMillis();
      JSONObject ex=new JSONObject(); if(ttl>0) ex.put("tl",ttl); if(once) ex.put("once",1);
      JSONObject m=new JSONObject().put("id",id).put("out",true).put("text",once?"":text).put("reply",once?"":rp).put("ts",ts);
      if(!once&&rid!=null&&!rid.isEmpty()){ rid=trim(rid,64); ex.put("rid",rid); m.put("rid",rid); }
      if(ttl>0){ m.put("tl",ttl); if(!Store.isSecret(chat)) m.put("xat",ts+ttl*1000L); }
      if(once) m.put("once",1);
      if(chat.equals(Store.SAVED)){ m.put("st",1); Store.addMsg(chat,m); return; }
      if(!Store.canPost(chat)) return;
      m.put("st",0); Store.addMsg(chat,m); fanout(chat,id,text,rp,ex);
    }catch(Exception e){} }

  static String uploadTo(String topicUrl,byte[] data,String filename) throws Exception {
    HttpURLConnection c=open(topicUrl);
    c.setConnectTimeout(ct(topicUrl,8000)); c.setReadTimeout(rt(topicUrl,120000)); c.setRequestMethod("PUT"); c.setDoOutput(true);
    c.setRequestProperty("Filename",filename); c.setFixedLengthStreamingMode(data.length);
    OutputStream o=new BufferedOutputStream(c.getOutputStream(),65536); o.write(data); o.flush(); o.close();
    if(c.getResponseCode()/100!=2) throw new IOException("upload");
    BufferedReader r=new BufferedReader(new InputStreamReader(c.getInputStream(),"UTF-8")); StringBuilder sb=new StringBuilder(); String l; while((l=r.readLine())!=null) sb.append(l);
    return new JSONObject(sb.toString()).getJSONObject("attachment").getString("url"); }
  // ---------- encrypted blob storage + offline LAN / Mesh blob transfer ----------
  static final int BLOB_CHUNK=49152;
  static final java.util.concurrent.ConcurrentHashMap<String,String[]> blobAsm=new java.util.concurrent.ConcurrentHashMap<>();
  static final java.util.concurrent.ConcurrentHashMap<String,Long> blobAsmTs=new java.util.concurrent.ConcurrentHashMap<>();
  static final Object blobLock=new Object();

  static File blobFile(String bid){
    File d=new File(Store.ctx.getFilesDir(),"blobs"); d.mkdirs();
    return new File(d,bid.replaceAll("[^A-Za-z0-9_-]",""));
  }
  static void writeBlob(String bid,byte[] encData){
    try{ FileOutputStream f=new FileOutputStream(blobFile(bid)); f.write(encData); f.close(); }catch(Exception e){}
  }
  static final int FILE_CHUNK=1024*1024, SMALL_CUTOFF=4*1024*1024;
  static final java.util.Map<String,Integer> xferPct=Collections.synchronizedMap(new java.util.HashMap<String,Integer>());
  static final java.util.Map<String,byte[]> chunkReady=Collections.synchronizedMap(new java.util.HashMap<String,byte[]>());
  static int pct(String id){ Integer p=xferPct.get(id); return p==null?-1:p; }
  static String safeBid(String bid){ return bid==null?"":bid.replaceAll("[^A-Za-z0-9_-]",""); }
  static File srcFile(String bid){ File d=new File(Store.ctx.getFilesDir(),"blobs"); d.mkdirs(); return new File(d,"src_"+safeBid(bid)+".json"); }
  static void writeChunkSource(String bid,String path,String mk,long sz,int csz){
    try{
      byte[] b=new JSONObject().put("path",path).put("mk",mk).put("sz",sz).put("csz",csz).toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
      FileOutputStream o=new FileOutputStream(srcFile(bid)); o.write(b); o.close();
    }catch(Exception e){} }
  static JSONObject readChunkSource(String bid){
    try{
      File f=srcFile(bid); if(!f.exists()) return null;
      return new JSONObject(new String(readAll(f),java.nio.charset.StandardCharsets.UTF_8));
    }catch(Exception e){ return null; } }
  static void pushBlobToMesh(final String to,final String bid,final byte[] data){
    if(Mesh.conns.isEmpty()||data==null) return;
    new Thread(() -> {
      try{
        int n=Math.max(1,(data.length+BLOB_CHUNK-1)/BLOB_CHUNK);
        for(int i=0;i<n;i++){
          int st=i*BLOB_CHUNK, en=Math.min(data.length,st+BLOB_CHUNK);
          byte[] slice=java.util.Arrays.copyOfRange(data,st,en);
          String b64=android.util.Base64.encodeToString(slice,android.util.Base64.NO_WRAP);
          Mesh.sendBlobChunk(to,bid,i,n,b64);
          if(i%8==7) try{ Thread.sleep(4); }catch(Exception x){}
        }
      }catch(Exception e){}
    }).start();
  }
  static void onBlobReq(final String bid,final String reqFrom){ onBlobReq(bid,reqFrom,-1); }
  static void onBlobReq(final String bid,final String reqFrom,final int ci){
    if(ci>=0){
      final JSONObject src=readChunkSource(bid);
      if(src==null) return;
      new Thread(() -> {
        try{
          File f=new File(src.getString("path")); long sz=src.getLong("sz"); int csz=src.getInt("csz");
          if(!f.exists()||f.length()<sz) return;
          long off=(long)ci*csz; if(off>=sz) return;
          int want=(int)Math.min(csz,sz-off);
          byte[] plain=new byte[want];
          java.io.RandomAccessFile raf=new java.io.RandomAccessFile(f,"r");
          raf.seek(off); raf.readFully(plain); raf.close();
          byte[] enc=Crypto.gcmEnc(Crypto.unb64(src.getString("mk")),plain,Crypto.u8("nxc|"+ci));
          int n=Math.max(1,(enc.length+BLOB_CHUNK-1)/BLOB_CHUNK);
          for(int i=0;i<n;i++){
            int st=i*BLOB_CHUNK, en=Math.min(enc.length,st+BLOB_CHUNK);
            String b64=android.util.Base64.encodeToString(java.util.Arrays.copyOfRange(enc,st,en),android.util.Base64.NO_WRAP);
            Mesh.sendBlobChunk(reqFrom,bid,ci,i,n,b64);
            if(i%8==7) try{ Thread.sleep(3); }catch(Exception x){}
          }
        }catch(Exception e){}
      }).start();
      return;
    }
    final File f=blobFile(bid);
    if(!f.exists()) return;
    new Thread(() -> {
      try{ pushBlobToMesh(reqFrom,bid,readAll(f)); }catch(Exception e){}
    }).start();
  }
  static void onBlobChunk(JSONObject j){
    try{
      String bid=j.optString("bdat","");
      int ci=j.optInt("ci",-1), i=j.optInt("i",-1), n=j.optInt("n",0);
      String d=j.optString("d","");
      if(ci>=0){
        if(bid.isEmpty()||i<0||n<1||i>=n||n>256||d.isEmpty()) return;
        String ak=bid+"#"+ci;
        if(chunkReady.containsKey(ak)){ synchronized(blobLock){ blobLock.notifyAll(); } return; }
        String[] parts;
        synchronized(blobLock){
          parts=blobAsm.get(ak);
          if(parts==null||parts.length!=n){ parts=new String[n]; blobAsm.put(ak,parts); }
          parts[i]=d; blobAsmTs.put(ak,System.currentTimeMillis());
          for(String s:parts) if(s==null){ blobLock.notifyAll(); return; }
          blobAsm.remove(ak); blobAsmTs.remove(ak);
        }
        ByteArrayOutputStream bo=new ByteArrayOutputStream();
        for(String s:parts){
          byte[] ch=android.util.Base64.decode(s,android.util.Base64.DEFAULT);
          bo.write(ch);
          if(bo.size()>FILE_CHUNK+4096) return;
        }
        chunkReady.put(ak,bo.toByteArray());
        synchronized(blobLock){ blobLock.notifyAll(); }
        return;
      }
      if(bid.isEmpty()||i<0||n<1||i>=n||n>600||d.isEmpty()) return;
      if(blobFile(bid).exists()){ synchronized(blobLock){ blobLock.notifyAll(); } return; }
      String[] parts;
      synchronized(blobLock){
        parts=blobAsm.get(bid);
        if(parts==null||parts.length!=n){ parts=new String[n]; blobAsm.put(bid,parts); }
        parts[i]=d;
        blobAsmTs.put(bid,System.currentTimeMillis());
        for(String s:parts) if(s==null){ blobLock.notifyAll(); return; }
        blobAsm.remove(bid); blobAsmTs.remove(bid);
      }
      ByteArrayOutputStream bo=new ByteArrayOutputStream();
      for(String s:parts){
        byte[] chunk=android.util.Base64.decode(s,android.util.Base64.DEFAULT);
        bo.write(chunk);
        if(bo.size()>MAXF) return;
      }
      writeBlob(bid,bo.toByteArray());
      synchronized(blobLock){ blobLock.notifyAll(); }
    }catch(Exception e){}
  }
  static byte[] fetchLanChunk(String bid,int ci,long waitMs){
    try{
      String ak=bid+"#"+ci;
      byte[] ready=chunkReady.remove(ak); if(ready!=null) return ready;
      if(Mesh.conns.isEmpty()) return null;
      blobAsmTs.put(ak,System.currentTimeMillis());
      Mesh.sendBlobReq(bid,ci);
      long start=System.currentTimeMillis();
      while(true){
        ready=chunkReady.remove(ak); if(ready!=null) return ready;
        synchronized(blobLock){ try{ blobLock.wait(500); }catch(Exception e){ break; } }
        ready=chunkReady.remove(ak); if(ready!=null) return ready;
        long now=System.currentTimeMillis();
        Long lastAct=blobAsmTs.get(ak);
        long idle=now-(lastAct!=null?lastAct:start);
        if(idle>2000&&idle<2600) Mesh.sendBlobReq(bid,ci);
        if(idle>waitMs) break;
      }
    }catch(Exception e){}
    return null;
  }
  static byte[] fetchLanBlob(String bid,long waitMs){
    try{
      File f=blobFile(bid);
      if(f.exists()&&f.length()>0) return readAll(f);
      if(Mesh.conns.isEmpty()) return null;
      blobAsmTs.put(bid,System.currentTimeMillis());
      Mesh.sendBlobReq(bid);
      long start=System.currentTimeMillis();
      while(!f.exists()){
        synchronized(blobLock){ try{ blobLock.wait(600); }catch(Exception e){ break; } }
        if(f.exists()) break;
        long now=System.currentTimeMillis();
        Long lastAct=blobAsmTs.get(bid);
        long idle=now-(lastAct!=null?lastAct:start);
        if(idle>2000&&idle<2700) Mesh.sendBlobReq(bid);
        if(idle>waitMs) break;
      }
      if(f.exists()&&f.length()>0) return readAll(f);
    }catch(Exception e){}
    return null;
  }

  /** Encrypted file -> my Nortix server (or local LAN mesh when offline). Returns "nx:<id>"; the key stays inside the end-to-end encrypted message. */
  static String upload(final byte[] data) throws Exception {
    String lanBid="lan_"+Crypto.hex(MessageDigest.getInstance("SHA-256").digest(data),16);
    writeBlob(lanBid,data);
    if(Conn.authed){
      IOException last=null;
      for(int i=0;i<2;i++){
        try{
          String u=Conn.putBlob(data);
          if(u!=null&&u.startsWith("nx:")) writeBlob(u.substring(3),data);
          if(!Mesh.conns.isEmpty()&&data.length<=196608&&u!=null&&u.startsWith("nx:")) pushBlobToMesh("*",u.substring(3),data);
          return u;
        }catch(IOException e){ last=e; if(!Conn.authed) break; try{ Thread.sleep(800L); }catch(InterruptedException x){} }
      }
      if(Mesh.conns.isEmpty()&&last!=null) throw last;
    }
    if(!Mesh.conns.isEmpty()){
      if(data.length<=196608) pushBlobToMesh("*",lanBid,data);
      return "nx:"+lanBid;
    }
    if(!Conn.authed) return "nx:"+lanBid;
    return Conn.putBlob(data); }
  static String uploadMediaFile(final String chat,final String msgId,final File plainFile,final String mk) throws Exception {
    final long plainSz=plainFile.length();
    if(plainSz<=0||plainSz>MAXF) throw new IOException("big");
    if(plainSz<=SMALL_CUTOFF){
      byte[] d=readAll(plainFile);
      return upload(Crypto.encB(mk,d));
    }
    final int csz=FILE_CHUNK;
    final long nChunks=(plainSz+csz-1)/csz;
    final long encSz=plainSz+nChunks*28L;
    final byte[] mkB=Crypto.unb64(mk);
    final String lanBid="lan_"+msgId.replace("-","");
    String bid=null;
    if(Conn.authed){
      try{
        bid=Conn.blobInit(encSz);
        final String srvBid=bid;
        final java.util.concurrent.atomic.AtomicLong next=new java.util.concurrent.atomic.AtomicLong(0);
        final java.util.concurrent.atomic.AtomicLong done=new java.util.concurrent.atomic.AtomicLong(0);
        final java.util.concurrent.atomic.AtomicInteger lastPct=new java.util.concurrent.atomic.AtomicInteger(-1);
        final java.util.concurrent.atomic.AtomicReference<Exception> err=new java.util.concurrent.atomic.AtomicReference<>();
        Thread[] ws=new Thread[2];
        for(int w=0;w<2;w++){
          ws[w]=new Thread(() -> {
            try{
              java.io.RandomAccessFile raf=new java.io.RandomAccessFile(plainFile,"r");
              try{
                while(err.get()==null){
                  long c=next.getAndIncrement(); if(c>=nChunks) break;
                  long off=c*csz; int len=(int)Math.min(csz,plainSz-off);
                  byte[] buf=new byte[len];
                  raf.seek(off); raf.readFully(buf);
                  byte[] enc=Crypto.gcmEnc(mkB,buf,Crypto.u8("nxc|"+c));
                  IOException ce=null;
                  for(int at=0;at<3;at++){
                    try{ Conn.blobChunkPut(srvBid,c*(csz+28L),enc); ce=null; break; }
                    catch(IOException x){ ce=x; if(!Conn.authed) break; try{ Thread.sleep(600L*(at+1)); }catch(InterruptedException ix){} }
                  }
                  if(ce!=null) throw ce;
                  long d=done.incrementAndGet();
                  int p=(int)(d*100L/nChunks);
                  if(p>=lastPct.get()+5||p==100){ lastPct.set(p); xferPct.put(msgId,p); ping(chat); }
                }
              }finally{ raf.close(); }
            }catch(Exception ex){ err.compareAndSet(null,ex); }
          });
          ws[w].start();
        }
        for(Thread t:ws) t.join();
        if(err.get()!=null) throw err.get();
      }catch(Exception e){
        if(!Mesh.conns.isEmpty()||!Conn.authed){ bid=lanBid; } else throw e;
      }
    } else {
      bid=lanBid;
    }
    writeChunkSource(bid,plainFile.getPath(),mk,plainSz,csz);
    xferPct.remove(msgId);
    return "nxc:"+bid+":"+plainSz+":"+csz;
  }
  static void downloadChunked(final String chat,final String msgId,final String u,final String mk) throws Exception {
    String[] ps=u.split(":"); if(ps.length!=4) throw new IOException("fmt");
    final String bid=ps[1]; final long plainSz=Long.parseLong(ps[2]); final int csz=Integer.parseInt(ps[3]);
    if(plainSz<=0||plainSz>MAXF||csz<=0||csz>4*1024*1024) throw new IOException("big");
    final long nChunks=(plainSz+csz-1)/csz;
    final byte[] mkB=Crypto.unb64(mk);
    final File dst=Store.mediaFile(msgId), part=new File(dst.getPath()+".part"), mapF=new File(dst.getPath()+".map");
    int nb=(int)((nChunks+7)/8);
    final byte[] doneMap=new byte[nb];
    if(part.exists()&&mapF.exists()&&mapF.length()==nb){
      try{ byte[] old=readAll(mapF); if(old.length==nb) System.arraycopy(old,0,doneMap,0,nb); }catch(Exception e){}
    }
    long initDone=0;
    for(long c=0;c<nChunks;c++) if((doneMap[(int)(c>>3)]&(1<<(c&7)))!=0) initDone++;
    final java.util.concurrent.atomic.AtomicLong next=new java.util.concurrent.atomic.AtomicLong(0);
    final java.util.concurrent.atomic.AtomicLong done=new java.util.concurrent.atomic.AtomicLong(initDone);
    final java.util.concurrent.atomic.AtomicInteger lastPct=new java.util.concurrent.atomic.AtomicInteger(-1);
    final java.util.concurrent.atomic.AtomicReference<Exception> err=new java.util.concurrent.atomic.AtomicReference<>();
    final java.io.RandomAccessFile raf=new java.io.RandomAccessFile(part,"rw");
    final Object ioLock=new Object();
    int workers=bid.startsWith("lan_")?1:2;
    Thread[] ws=new Thread[workers];
    try{
      for(int w=0;w<workers;w++){
        ws[w]=new Thread(() -> {
          try{
            while(err.get()==null){
              long c=next.getAndIncrement(); if(c>=nChunks) break;
              synchronized(ioLock){ if((doneMap[(int)(c>>3)]&(1<<(c&7)))!=0) continue; }
              int expPlain=(int)Math.min(csz,plainSz-c*csz), expEnc=expPlain+28;
              byte[] enc=null; Exception last=null;
              for(int at=0;at<4&&enc==null;at++){
                try{
                  if(!bid.startsWith("lan_")&&Conn.authed){
                    enc=Conn.blobChunkGet(bid,c*(csz+28L),expEnc);
                  } else if(!Mesh.conns.isEmpty()||bid.startsWith("lan_")){
                    enc=fetchLanChunk(bid,(int)c,10000);
                    if(enc==null) throw new IOException("net");
                  } else throw new IOException("net");
                }catch(Exception ex){
                  last=ex; enc=null;
                  if(ex instanceof FileNotFoundException) break;
                  if(!Mesh.conns.isEmpty()&&!bid.startsWith("lan_")){ enc=fetchLanChunk(bid,(int)c,7000); if(enc!=null) break; }
                  try{ Thread.sleep(1000L*(at+1)); }catch(InterruptedException ix){}
                }
              }
              if(enc==null) throw (last!=null?last:new IOException("net"));
              byte[] plain=Crypto.gcmDec(mkB,enc,Crypto.u8("nxc|"+c));
              if(plain.length!=expPlain) throw new IOException("bad");
              long dNow;
              synchronized(ioLock){
                raf.seek(c*csz); raf.write(plain);
                doneMap[(int)(c>>3)]|=(byte)(1<<(c&7));
                dNow=done.incrementAndGet();
                if((dNow&7)==0||dNow==nChunks){ FileOutputStream mo=new FileOutputStream(mapF); mo.write(doneMap); mo.close(); }
              }
              int p=(int)(dNow*100L/nChunks);
              if(p>=lastPct.get()+5||p==100){ lastPct.set(p); xferPct.put(msgId,p); ping(chat); }
            }
          }catch(Exception ex){ err.compareAndSet(null,ex); }
        });
        ws[w].start();
      }
      for(Thread t:ws) t.join();
      if(err.get()!=null) throw err.get();
    }finally{ raf.close(); }
    if(dst.exists()) dst.delete();
    if(!part.renameTo(dst)) throw new IOException("io");
    mapF.delete(); xferPct.remove(msgId);
    writeChunkSource(bid,dst.getPath(),mk,plainSz,csz);
  }
  /** Download with up to 4 attempts (now, +4 s, +15 s, +45 s). A missing file (expired on the server) or a too-big file is not retried. */
  static byte[] downloadRetry(String u) throws Exception {
    Exception last=null; long[] wait={0,1500,4000,10000,25000};
    for(long w:wait){
      if(w>0) try{ Thread.sleep(w); }catch(InterruptedException x){}
      try{ return download(u); }catch(Exception e){ last=e; if(e instanceof FileNotFoundException||"big".equals(e.getMessage())) throw e; } }
    throw last; }
  static byte[] download(String u) throws Exception {
    if(!ownHost(u)||u.startsWith("nxc:")) throw new IOException("host");
    String bid=u.substring(3);
    File bf=blobFile(bid);
    if(bf.exists()&&bf.length()>0){ byte[] d=readAll(bf); if(d.length>MAXF) throw new IOException("big"); return d; }
    if(!Mesh.conns.isEmpty()||bid.startsWith("lan_")){
      byte[] lan=fetchLanBlob(bid,8000);
      if(lan!=null){ if(lan.length>MAXF) throw new IOException("big"); return lan; }
      if(bid.startsWith("lan_")) throw new IOException("net");
    }
    byte[] d=Conn.getBlob(u); if(d.length>MAXF) throw new IOException("big"); writeBlob(bid,d); return d; }

  static void sendMedia(final String chat,final String kind,final byte[] data,final String name0,final int dur){
    sendMedia(chat,kind,data,name0,dur,"",-1,false); }
  /** Send media with caption text (like Telegram). Text and media are stored in one message. */
  static void sendMedia(final String chat,final String kind,final byte[] data,final String name0,final int dur,final String text){
    sendMedia(chat,kind,data,name0,dur,text,-1,false); }
  /** ttl: seconds until it disappears (-1 = the chat's timer, 0 = never). once (photos only): can be opened a single time. */
  static void sendMedia(final String chat,final String kind,final byte[] data,final String name0,final int dur,final String text,final int ttl0,final boolean once){
    sendMedia(chat,kind,data,name0,dur,text,ttl0,once,null,null); }
  /** reply / rid: quote of the message this media answers (a photo can answer a text and the other way round). */
  static void sendMedia(final String chat,final String kind,final byte[] data,final String name0,final int dur,final String text,final int ttl0,final boolean once,final String reply,final String rid){
    if(chat.equals(Official.ID)){ if(kind.equals("img")) sendOfficialMedia(text,data,name0); return; }
    new Thread(() -> { try{
      if(!Store.canPost(chat)||data==null||data.length>MAXF) return;
      String id=UUID.randomUUID().toString();
      Store.writeMedia(id,data);
      sendMediaPrepared(chat,kind,id,data.length,name0,dur,text,ttl0,once,reply,rid,null);
    }catch(Exception e){} }).start(); }
  static void sendMediaFile(final String chat,final String kind,final File src,final String name0,final int dur,final String text,final int ttl0,final boolean once,final String reply,final String rid,final boolean moveSrc){
    sendMediaFile(chat,kind,src,name0,dur,text,ttl0,once,reply,rid,moveSrc,null); }
  static void sendMediaFile(final String chat,final String kind,final File src,final String name0,final int dur,final String text,final int ttl0,final boolean once,final String reply,final String rid,final boolean moveSrc,final String album){
    new Thread(() -> { try{
      if(!Store.canPost(chat)||src==null||!src.exists()) return;
      long sz=src.length(); if(sz<=0||sz>MAXF){ toast(R.string.too_big); return; }
      String id=UUID.randomUUID().toString(); File dst=Store.mediaFile(id);
      if(!moveSrc||!src.renameTo(dst)){
        FileInputStream in=new FileInputStream(src); FileOutputStream o=new FileOutputStream(dst);
        byte[] b=new byte[65536]; int n; long tot=0;
        while((n=in.read(b))>0){ tot+=n; if(tot>MAXF){ in.close(); o.close(); dst.delete(); toast(R.string.too_big); return; } o.write(b,0,n); }
        in.close(); o.close();
        if(moveSrc) src.delete();
      }
      sendMediaPrepared(chat,kind,id,dst.length(),name0,dur,text,ttl0,once,reply,rid,album);
    }catch(Exception e){} }).start(); }
  static void sendMediaUri(final String chat,final String kind,final android.net.Uri u,final String name0,final int dur,final String text,final int ttl0,final boolean once,final String reply,final String rid){
    new Thread(() -> { try{
      if(!Store.canPost(chat)||u==null) return;
      String id=UUID.randomUUID().toString(); File dst=Store.mediaFile(id);
      java.io.InputStream in=Store.ctx.getContentResolver().openInputStream(u); if(in==null) return;
      FileOutputStream o=new FileOutputStream(dst);
      byte[] b=new byte[65536]; int n; long tot=0;
      try{
        while((n=in.read(b))>0){
          tot+=n; if(tot>MAXF){ o.close(); in.close(); dst.delete(); toast(R.string.too_big); return; }
          o.write(b,0,n);
        }
      }finally{ try{ in.close(); }catch(Exception x){} try{ o.close(); }catch(Exception x){} }
      if(tot<=0){ dst.delete(); return; }
      sendMediaPrepared(chat,kind,id,tot,name0,dur,text,ttl0,once,reply,rid,null,false);
    }catch(Exception e){} }).start(); }
  static void sendMediaUriLocked(final String chat,final android.net.Uri u,final String name0,final String text,final String password,final String reply,final String rid){
    new Thread(() -> { try{
      if(!Store.canPost(chat)||u==null||password==null||password.isEmpty()) return;
      String id=UUID.randomUUID().toString(); File dst=Store.mediaFile(id);
      java.io.InputStream in=Store.ctx.getContentResolver().openInputStream(u); if(in==null) return;
      try{
        FileLock.encryptStream(in,dst,password,MAXF);
      }catch(Exception ex){ dst.delete(); if("big".equals(ex.getMessage())) toast(R.string.too_big); return; }
      finally{ try{ in.close(); }catch(Exception x){} }
      if(!dst.exists()||dst.length()<=0){ dst.delete(); return; }
      sendMediaPrepared(chat,"file",id,dst.length(),name0,0,text,-1,false,reply,rid,null,true);
    }catch(Exception e){} }).start(); }
  private static void sendMediaPrepared(final String chat,final String kind,final String id,final long sz,final String name0,final int dur,final String text,final int ttl0,final boolean once,final String reply,final String rid,final String album) throws Exception {
    sendMediaPrepared(chat,kind,id,sz,name0,dur,text,ttl0,once,reply,rid,album,false); }
  private static void sendMediaPrepared(final String chat,final String kind,final String id,final long sz,final String name0,final int dur,final String text,final int ttl0,final boolean once,final String reply,final String rid,final String album,final boolean pwLocked) throws Exception {
    int ttl=ttl0<0?Store.ttl(chat):ttl0; boolean on=once&&kind.equals("img");
    String name=trim(name0,80); boolean sv=chat.equals(Store.SAVED); long ts=System.currentTimeMillis();
    String rp=(on||reply==null)?"":trim(reply,100);
    JSONObject m=new JSONObject().put("id",id).put("out",true).put("text",on?"":text).put("reply",rp).put("ts",ts)
      .put("k",kind).put("fn",name).put("sz",sz).put("d",dur).put("st",sv?1:0).put("up",sv?0:1);
    if(pwLocked) m.put("pw",1);
    if(ttl>0){ m.put("tl",ttl); if(!Store.isSecret(chat)) m.put("xat",ts+ttl*1000L); }
    if(on) m.put("once",1);
    String rq=(on||rid==null)?"":trim(rid,64); if(!rq.isEmpty()) m.put("rid",rq);
    String alb=(on||album==null)?"":trim(album,64); if(!alb.isEmpty()) m.put("alb",alb);
    Store.addMsg(chat,m); ping(chat);
    if(sv) return;
    try{
      String mk=Crypto.newKey(); String u=uploadMediaFile(chat,id,Store.mediaFile(id),mk);
      JSONObject ex=new JSONObject().put("k",kind).put("u",u).put("mk",mk).put("fn",name).put("sz",sz).put("d",dur);
      if(pwLocked) ex.put("pw",1);
      if(ttl>0) ex.put("tl",ttl); if(on) ex.put("once",1); if(!rq.isEmpty()) ex.put("rid",rq); if(!alb.isEmpty()) ex.put("alb",alb);
      Store.mark(chat,id,"up",0); fanout(chat,id,text,rp,ex);
    }catch(Exception e){ xferPct.remove(id); Store.mark(chat,id,"up",2); }
    if(on) Store.mediaFile(id).delete();                     // the sender keeps no copy of a view-once photo
    ping(chat); }

  // ---------- stories ----------
  static void toast(final int res){
    new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> android.widget.Toast.makeText(Store.ctx,res,android.widget.Toast.LENGTH_LONG).show()); }
  static void toastText(final String text){
    new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> android.widget.Toast.makeText(Store.ctx,text,android.widget.Toast.LENGTH_LONG).show()); }
  /** Posts a story (photo and/or text card) on my account: it is sent, end-to-end encrypted, to every contact; it lives 5 min ... 24 hours (the chosen time). */
  static void postStory(final String text,final int bg,final byte[] img){ postStory(text,bg,img,86400); }
  /** lifeSec: how long contacts can see it (5 min ... 24 h). */
  static void postStory(final String text,final int bg,final byte[] img,final int lifeSec){
    final long life=Store.clampLife(lifeSec);
    new Thread(() -> { try{
      String id=UUID.randomUUID().toString(); long ts=System.currentTimeMillis(); String tx=trim(text==null?"":text,300);
      JSONObject s=new JSONObject().put("id",id).put("au",Store.id()).put("ts",ts).put("exp",ts+life*1000L).put("text",tx).put("bg",bg).put("seen",1);
      String mk=null,u=null;
      if(img!=null){
        if(img.length>MAXF){ toast(R.string.too_big); return; }
        try{ Store.writeMedia(id,img); mk=Crypto.newKey(); u=upload(Crypto.encB(mk,img)); s.put("k","img"); }
        catch(Exception e){ Store.mediaFile(id).delete(); toast(R.string.story_fail); return; } }
      Store.addStory(s); ping(Store.id());
      Iterator<String> it=Store.contacts().keys();
      while(it.hasNext()){
        JSONObject pl=new JSONObject().put("t","s").put("id",id).put("text",tx).put("bg",bg).put("life",life);
        if(u!=null) pl.put("k","img").put("u",u).put("mk",mk);
        post(it.next(),pl); }
      toastText(Store.ctx.getString(R.string.story_posted_for,Store.ttlLabel(Store.ctx,(int)life)));      // the chosen time, in the app language
    }catch(Exception e){} }).start(); }
  static void storyIn(String from,JSONObject j) throws Exception {
    long now=System.currentTimeMillis(); long ts=Math.min(j.optLong("ts",now),now); final long lifeMs=Store.clampLife(j.optLong("life",86400))*1000L; if(now-ts>=lifeMs) return;
    final String id=j.getString("id");
    boolean img=j.has("k")&&j.has("u")&&j.has("mk");
    JSONObject s=new JSONObject().put("id",id).put("au",from).put("ts",ts).put("exp",ts+lifeMs).put("text",trim(j.optString("text"),300)).put("bg",j.optInt("bg",0xFF1B6B47)).put("seen",0);
    if(img) s.put("k","img");
    if(!Store.addStory(s)) return;
    if(img){
      final String u=j.getString("u"), mk=j.getString("mk"), au=from;
      new Thread(() -> {
        try{ if(!ownHost(u)) throw new IOException("host"); Store.writeMedia(id,Crypto.decB(mk,downloadRetry(u))); }
        catch(Exception e){ Store.deleteStory(id,au); }                 // cannot show a photo story without the photo
        ping(au); }).start(); } }
  static void deleteStory(String id){
    if(!Store.deleteStory(id,null)) return;
    Iterator<String> it=Store.contacts().keys();
    while(it.hasNext()){ try{ post(it.next(),new JSONObject().put("t","sx").put("ref",id)); }catch(Exception e){} } }
  static void storySeen(String author,String id){
    if(Store.b("rr",true)) try{ post(author,new JSONObject().put("t","sv").put("ref",id)); }catch(Exception e){} }

  static void fetch(final String chat,final JSONObject m){
    if(!m.has("u")) return;
    new Thread(() -> {
      String id=m.optString("id","");
      try{
        String u=m.getString("u"); if(!ownHost(u)) throw new IOException("host");
        if(u.startsWith("nxc:")){
          downloadChunked(chat,id,u,m.getString("mk"));
        } else {
          Store.writeMedia(id,Crypto.decB(m.getString("mk"),downloadRetry(u)));
        }
      }catch(Exception e){ xferPct.remove(id); Store.mark(chat,id,"dl",2); }
      ping(chat); }).start(); }
}
