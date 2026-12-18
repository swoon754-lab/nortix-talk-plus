package com.mnm.app;

import org.json.JSONArray;
import org.json.JSONObject;
import java.util.*;

/** Linked devices (desktop app, 2nd phone). Protocol notes: docs/MULTIDEVICE-PROTOCOL.md.
 *  Every device has its OWN keys and its own mailbox; the account key (on the first phone) signs a certificate for it.
 *  Messages to an account are therefore encrypted once per device, and my own sent messages are copied to my other devices. */
final class Devices {
  static final class Dev {
    final String id,name; final byte[] dh; final long dt;
    Dev(String id,String name,byte[] dh,long dt){ this.id=id; this.name=name; this.dh=dh; this.dt=dt; } }

  private static final long TTL=5*60*1000L;
  private static final Map<String,Object[]> cache=new HashMap<>();      // account id -> {fetched at, List<Dev>}
  private static final Map<String,List<Dev>> lanDevs=new HashMap<>();   // account id -> verified linked devices seen over LAN / messages
  static volatile int pendingCount=0;                                       // link requests waiting for my approval (shown in Settings)

  static void learnLan(String acc,String did,String name,byte[] dh,long dt){
    if(acc==null||did==null||dh==null||acc.equals(did)) return;
    synchronized(cache){
      List<Dev> l=lanDevs.get(acc);
      if(l==null){ l=new ArrayList<>(); lanDevs.put(acc,l); }
      for(int i=0;i<l.size();i++){
        if(l.get(i).id.equals(did)){
          if(dt>=l.get(i).dt) l.set(i,new Dev(did,name,dh,dt));
          return;
        }
      }
      l.add(new Dev(did,name,dh,dt));
    }
  }

  /** The text the account key signs for a device. All numbers are plain decimals. */
  static String certMsg(String acc,String did,String sp,String dh,long dt,long ts){
    return "nx-dev|"+acc+"|"+did+"|"+sp+"|"+dh+"|"+dt+"|"+ts; }

  /** The account signing key I know for `acc` (pinned contact, or my own). null = unknown, nothing can be verified. */
  static String accountSp(String acc){
    if(Store.isLinked()&&acc.equals(Store.id())){ String asp=Store.s("acc_sp",""); return asp.isEmpty()?null:asp; }
    if(acc.equals(Store.id())) return Store.sp();
    JSONObject c=Store.contacts().optJSONObject(acc); return c==null?null:c.optString("sp",null); }

  /** Checks id <-> key and the account's signature. */
  static boolean certOk(String acc,String accSp,String did,String sp,String dh,long dt,long ts,String cert){
    try{
      if(!Crypto.idOf(Crypto.unb64(accSp)).equals(acc)) return false;
      if(!Crypto.idOf(Crypto.unb64(sp)).equals(did)) return false;
      Crypto.pubFrom(Crypto.unb64(dh));
      return Crypto.verify(Crypto.pubFrom(Crypto.unb64(accSp)),Crypto.u8(certMsg(acc,did,sp,dh,dt,ts)),Crypto.unb64(cert));
    }catch(Exception e){ return false; } }

  /** Verified devices of an account (cached for 5 minutes). Empty when there are none, the account key is unknown or the server is unreachable.
   *  Call from a background thread. */
  static List<Dev> of(String acc){
    if(!Conn.authed) return stale(acc);
    long now=System.currentTimeMillis();
    synchronized(cache){ Object[] e=cache.get(acc); if(e!=null&&now-(Long)e[0]<TTL) return stale(acc); }
    List<Dev> out=new ArrayList<>();
    try{
      String asp=accountSp(acc);
      if(asp!=null){
        JSONObject r=Conn.call(new JSONObject().put("op","dev_list").put("uid",acc),15000);
        if(r==null) return stale(acc);
        JSONArray a=r.optJSONArray("devices");
        for(int i=0;a!=null&&i<a.length();i++){
          JSONObject d=a.getJSONObject(i);
          if(certOk(acc,asp,d.getString("id"),d.getString("sp"),d.getString("dh"),d.optLong("dt"),d.optLong("ts"),d.getString("cert")))
            out.add(new Dev(d.getString("id"),d.optString("n"),Crypto.unb64(d.getString("dh")),d.optLong("dt"))); } }
    }catch(Exception e){ return stale(acc); }
    synchronized(cache){ cache.put(acc,new Object[]{now,out}); }
    return stale(acc); }

  private static List<Dev> stale(String acc){
    synchronized(cache){
      List<Dev> res=new ArrayList<>();
      Set<String> ids=new HashSet<>();
      Object[] e=cache.get(acc);
      if(e!=null){
        @SuppressWarnings("unchecked") List<Dev> l=(List<Dev>)e[1];
        for(Dev d:l){ res.add(d); ids.add(d.id); }
      }
      List<Dev> lan=lanDevs.get(acc);
      if(lan!=null){
        for(Dev d:lan) if(!ids.contains(d.id)){ res.add(d); ids.add(d.id); }
      }
      return res;
    } }

  /** The (certified) DH key of a linked device I have already looked up; null for anything else. Lets the ratchet open a session with a device id. */
  static byte[] dhOfDevice(String did){
    synchronized(cache){
      for(Object[] e:cache.values()){ @SuppressWarnings("unchecked") List<Dev> l=(List<Dev>)e[1]; for(Dev d:l) if(d.id.equals(did)) return d.dh; }
      for(List<Dev> l:lanDevs.values()) for(Dev d:l) if(d.id.equals(did)) return d.dh;
    }
    return null; }

  static void invalidate(String acc){ synchronized(cache){ cache.remove(acc); } }

  // ---------------- management (Settings -> Devices) ----------------
  /** Requests from new devices that wait for my approval. */
  static JSONArray pending(){
    try{ JSONObject r=Conn.call(new JSONObject().put("op","dev_pending"),15000);
      if(r!=null&&r.optBoolean("ok")){ JSONArray a=r.optJSONArray("pending"); pendingCount=a==null?0:a.length(); return a==null?new JSONArray():a; }
    }catch(Exception e){}
    return null; }

  /** My linked devices as the server lists them (raw, for display). */
  static JSONArray mine(){
    try{ JSONObject r=Conn.call(new JSONObject().put("op","dev_list").put("uid",Store.id()),15000);
      if(r!=null&&r.optBoolean("ok")) return r.optJSONArray("devices");
    }catch(Exception e){}
    return null; }

  /** Signs a certificate for the pending device and hands it to the server. */
  static boolean approve(JSONObject p){
    try{
      String did=p.getString("did"), sp=p.getString("sp"), dh=p.getString("dh"); long dt=p.optLong("dt"), ts=System.currentTimeMillis();
      byte[] sig=Crypto.sign(Store.signPriv(),Crypto.u8(certMsg(Store.id(),did,sp,dh,dt,ts)));
      JSONObject r=Conn.call(new JSONObject().put("op","dev_add").put("did",did).put("ts",ts).put("sig",Crypto.b64(sig)),20000);
      invalidate(Store.id());
      boolean ok=r!=null&&r.optBoolean("ok");
      if(ok) Net.sendBoot(did,Crypto.unb64(dh));                    // contacts, groups and recent history for the new device
      return ok;
    }catch(Exception e){ return false; } }

  static boolean remove(String did){
    try{ JSONObject r=Conn.call(new JSONObject().put("op","dev_del").put("did",did),15000);
      invalidate(Store.id()); return r!=null&&r.optBoolean("ok");
    }catch(Exception e){ return false; } }

  /** Server push: a new device asks to be linked / a device was added. */
  static void onPush(JSONObject m){
    String op=m.optString("op");
    if(op.equals("dev_req")){ pendingCount++; try{ NetService.notify(Store.ctx,Store.ctx.getString(R.string.dev_title),m.optString("name","?"),""); }catch(Throwable t){} }
    Net.ping(""); }
}
