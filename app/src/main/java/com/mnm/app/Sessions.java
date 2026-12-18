package com.mnm.app;
import java.io.*;
import java.util.*;

/**
 * All Double Ratchet sessions of this device. Android-free (storage and keys come in through Kv / Env) so it is unit-testable.
 * - up to MAX_PER_PEER sessions per contact (both sides may start a session at the same moment; the most recently used one is used to send)
 * - the sender of an incoming message is not visible on the wire, so incoming messages are tried against the sessions (cheap checks first)
 * - a state change is committed only after the message decrypted AND its identity signature was verified (Auth)
 * - handshakes that were already used are remembered, so a replayed first message cannot reset a session
 */
public class Sessions {
  interface Kv { String get(String k); void put(String k,String v); }
  interface Env { String myId(); List<byte[][]> spks(); byte[] dhPub(); byte[] dhPriv(); byte[] peerSpk(String peer); }
  /** Verifies the decrypted payload (identity signature) and returns the authenticated sender id. */
  interface Auth { String check(byte[] plain,Opened o) throws Exception; }
  static class Opened { byte[] plain; String peer; boolean fresh; byte[] initDh; }

  static final int MAX_PER_PEER=4, USED_MAX=512;
  final Kv kv; final Env env;
  Sessions(Kv kv,Env env){ this.kv=kv; this.env=env; }

  // ---------- storage ----------
  List<String> index(){ List<String> l=new ArrayList<>(); String s=kv.get("ssn_idx"); if(s!=null&&!s.isEmpty()) l.addAll(Arrays.asList(s.split(","))); return l; }
  void addIndex(String peer){ List<String> l=index(); if(!l.contains(peer)){ l.add(peer); kv.put("ssn_idx",join(l)); } }
  static String join(List<String> l){ StringBuilder b=new StringBuilder(); for(String x:l){ if(b.length()>0) b.append(','); b.append(x); } return b.toString(); }
  List<Ratchet> load(String peer){
    List<Ratchet> l=new ArrayList<>(); String s=kv.get("ssn_"+peer); if(s==null||s.isEmpty()) return l;
    try{
      DataInputStream i=new DataInputStream(new ByteArrayInputStream(Crypto.unb64(s))); int n=i.readUnsignedByte();
      for(int k=0;k<n;k++){ byte[] b=new byte[i.readInt()]; i.readFully(b); l.add(Ratchet.read(b)); }
    }catch(Exception e){ l.clear(); }
    return l; }
  void save(String peer,List<Ratchet> l) throws IOException {
    while(l.size()>MAX_PER_PEER) l.remove(l.size()-1);
    ByteArrayOutputStream bo=new ByteArrayOutputStream(); DataOutputStream o=new DataOutputStream(bo); o.writeByte(l.size());
    for(Ratchet r:l){ byte[] b=r.write(); o.writeInt(b.length); o.write(b); }
    kv.put("ssn_"+peer,Crypto.b64(bo.toByteArray())); addIndex(peer); }
  boolean wasUsed(byte[] id){ String s=kv.get("ssn_used"); return s!=null&&Arrays.asList(s.split(",")).contains(Crypto.hex(id,id.length)); }
  void markUsed(byte[] id){
    String s=kv.get("ssn_used"); List<String> l=new ArrayList<>(); if(s!=null&&!s.isEmpty()) l.addAll(Arrays.asList(s.split(",")));
    l.add(Crypto.hex(id,id.length)); while(l.size()>USED_MAX) l.remove(0); kv.put("ssn_used",join(l)); }
  boolean has(String peer){ for(Ratchet r:load(peer)) if(r.canSend()) return true; return false; }

  // ---------- send ----------
  synchronized byte[] encrypt(String peer,byte[] plain) throws Exception {
    List<Ratchet> l=load(peer); Ratchet r=null;
    if(!l.isEmpty()&&l.get(0).canSend()) r=l.get(0);
    else for(Ratchet x:l) if(x.canSend()){ r=x; break; }
    if(r==null){
      byte[] spk=env.peerSpk(peer); if(spk==null) throw new IllegalStateException("nokey");
      r=Ratchet.initiate(env.dhPub(),env.dhPriv(),spk); l.add(0,r); }
    byte[] w=r.encrypt(Crypto.u8(peer),plain);
    l.remove(r); l.add(0,r); save(peer,l);
    return w; }

  // ---------- receive ----------
  synchronized Opened receive(byte[] w,Auth auth) throws Exception {
    Ratchet.Hdr h=Ratchet.parse(w); byte[] me=Crypto.u8(env.myId());
    for(String peer:index()){
      List<Ratchet> l=load(peer);
      for(int i=0;i<l.size();i++){
        Ratchet c=l.get(i).copy(), orig=l.get(i); byte[] plain;
        try{ plain=c.decrypt(h,w,me); }catch(Exception e){ continue; }
        Opened o=new Opened(); o.plain=plain; o.peer=peer;
        String who=auth.check(plain,o);
        if(!peer.equals(who)) throw new SecurityException("peer");
        l.remove(orig); l.add(0,c); save(peer,l); return o; } }
    if(!h.init) throw new IllegalStateException("nosession");
    byte[] id=Ratchet.hid(h.ek);
    if(wasUsed(id)) throw new IllegalStateException("replay");
    byte[][] spk=null; byte[] tag;
    for(byte[][] k:env.spks()){ tag=Crypto.tagOf(k[0]); if(Arrays.equals(tag,h.tag)){ spk=k; break; } }
    if(spk==null) throw new IllegalStateException("nokey");
    Ratchet c=Ratchet.accept(spk[0],spk[1],h.ek,h.dh);
    byte[] plain=c.decrypt(h,w,me);
    Opened o=new Opened(); o.plain=plain; o.fresh=true; o.initDh=h.dh;
    String who=auth.check(plain,o); o.peer=who;
    List<Ratchet> l=load(who); l.add(0,c); save(who,l); markUsed(id);
    return o; }

  // ---------- Android wiring ----------
  private static Sessions inst;
  static synchronized Sessions get(){
    if(inst==null) inst=new Sessions(new Kv(){
      public String get(String k){ return Store.p.getString(k,null); }
      public void put(String k,String v){ Store.p.edit().putString(k,v).commit(); }
    },new Env(){
      public String myId(){ return Store.devId(); }
      public List<byte[][]> spks(){ return Store.dhKeys(); }
      public byte[] dhPub(){ return Store.dhPub(); }
      public byte[] dhPriv(){ return Store.dhPriv(); }
      public byte[] peerSpk(String peer){ return Store.dhOf(peer); }
    });
    return inst; }
  private static final java.util.Map<String,Sessions> secInsts=new java.util.HashMap<>();
  static synchronized Sessions forSecret(final String sid){
    Sessions s=secInsts.get(sid); if(s!=null) return s;
    org.json.JSONObject sc=Store.secretChat(sid); if(sc==null) return null;
    final byte[] mp=Crypto.unb64(sc.optString("myDhPub","")), mpr=Crypto.unb64(sc.optString("myDhPriv","")), pp=Crypto.unb64(sc.optString("pdh",""));
    if(mp.length==0||mpr.length==0||pp.length==0) return null;
    final List<byte[][]> mySpks=Collections.singletonList(new byte[][]{mp,mpr});
    s=new Sessions(new Kv(){
      public String get(String k){ return Store.p.getString("secs_"+sid+"_"+k,null); }
      public void put(String k,String v){ Store.p.edit().putString("secs_"+sid+"_"+k,v).commit(); }
    },new Env(){
      public String myId(){ return sid; }
      public List<byte[][]> spks(){ return mySpks; }
      public byte[] dhPub(){ return mp; }
      public byte[] dhPriv(){ return mpr; }
      public byte[] peerSpk(String peer){ return pp; }
    });
    secInsts.put(sid,s); return s; }
  static synchronized void forgetSecret(String sid){
    secInsts.remove(sid);
    android.content.SharedPreferences.Editor ed=Store.p.edit();
    String pfx="secs_"+sid+"_";
    for(String k:new java.util.HashSet<>(Store.p.getAll().keySet())) if(k.startsWith(pfx)) ed.remove(k);
    ed.commit(); }
  static synchronized void forgetAll(){ inst=null; secInsts.clear(); }
}
