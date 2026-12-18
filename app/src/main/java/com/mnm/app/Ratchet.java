package com.mnm.app;
import java.io.*;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.function.LongSupplier;

/**
 * Signal-style Double Ratchet (see signal.org/docs/specifications/doubleratchet), with an X3DH-like first handshake.
 * Primitives: P-256 ECDH, HKDF-SHA256, HMAC-SHA256 chain KDF, AES-256-GCM. Pure Java (no Android classes) so it can be tested on a PC.
 *
 * Handshake (no prekey server exists, so the receiver's rotating "dh" key plays the role of Signal's signed prekey):
 *   SK = HKDF( DH(EK_a, SPK_b) || DH(DH_a, SPK_b) )      EK_a = fresh ephemeral, DH_a = sender's current dh key, SPK_b = receiver's dh key
 * The sender is authenticated by the Ed-style signature inside the message (Net.pack), the receiver by being the only one who can derive SK.
 * Then the normal Double Ratchet runs: every reply starts a new DH ratchet step, every message uses its own key and the old keys are deleted,
 * so a stolen phone or key does NOT reveal past messages (forward secrecy) and the session heals after a compromise (post-compromise security).
 *
 * Wire: VER(1) | flags(1) | [flags&1: EK(65) TAG(4) DH_a(65)] | ratchetPub(65) | PN(4) | N(4) | IV(12) | AES-GCM(ct+tag)
 * The whole header plus the recipient id is authenticated as GCM associated data.
 */
public class Ratchet {
  static final int MAX_SKIP=1000, MAX_KEEP=2000;
  static final byte VER=3;
  static final byte[] Z32=new byte[32];
  static final long SKIPPED_MAX_AGE_MS=7L*24L*3600L*1000L;
  static volatile LongSupplier CLOCK=System::currentTimeMillis;
  static void setClock(LongSupplier c){ CLOCK=c==null?System::currentTimeMillis:c; }
  static long now(){ return CLOCK.getAsLong(); }
  static void wipe(byte[] a){ if(a!=null) Arrays.fill(a,(byte)0); }

  static class Sk { byte[] pub; int n; byte[] mk; long at; }
  static class Hdr { boolean init; byte[] ek,tag,dh,rpub; int pn,n,len; }

  byte[] dhsPub,dhsPriv,dhr,rk,cks,ckr;
  int ns,nr,pn;
  final ArrayList<Sk> skipped=new ArrayList<>();
  byte[] iEk,iTag,iDh;          // initiator only: handshake header, sent with every message until the first reply arrives
  byte[] hid;                   // 8-byte id of the handshake this session came from
  long made=System.currentTimeMillis(), used=made;

  // ---------- KDFs ----------
  static byte[][] kdfRk(byte[] rk,byte[] dhOut) throws Exception {
    byte[] o=Crypto.hkdf(dhOut,rk,Crypto.u8("lockq3-rk"),64);
    return new byte[][]{Arrays.copyOfRange(o,0,32),Arrays.copyOfRange(o,32,64)}; }
  static byte[][] kdfCk(byte[] ck) throws Exception {
    return new byte[][]{Crypto.hmac(ck,new byte[]{2}),Crypto.hmac(ck,new byte[]{1})}; }       // {next chain key, message key}
  static byte[] msgKey(byte[] mk) throws Exception { return Crypto.hkdf(mk,Z32,Crypto.u8("lockq3-mk"),32); }
  static byte[] dh(byte[] priv,byte[] pub) throws Exception { return Crypto.ecdh(Crypto.privFrom(priv),Crypto.pubFrom(pub)); }
  static byte[] i32(int v){ return new byte[]{(byte)(v>>>24),(byte)(v>>>16),(byte)(v>>>8),(byte)v}; }
  static int r32(byte[] b,int o){ return ((b[o]&255)<<24)|((b[o+1]&255)<<16)|((b[o+2]&255)<<8)|(b[o+3]&255); }
  static byte[] hid(byte[] ek) throws Exception { return Arrays.copyOf(Crypto.sha256(ek),8); }
  static byte[] sk(byte[] dh1,byte[] dh2,byte[] ek,byte[] senderDh,byte[] tag) throws Exception {
    return Crypto.hkdf(Crypto.cat(dh1,dh2),Z32,Crypto.cat(Crypto.u8("lockq3-x3dh|"),ek,senderDh,tag),32); }

  // ---------- session start ----------
  /** Sender side. myDh = my current dh key pair (semi-static), peerSpk = the receiver's current dh public key. */
  static Ratchet initiate(byte[] myDhPub,byte[] myDhPriv,byte[] peerSpk) throws Exception {
    KeyPair ek=Crypto.genEc(); byte[] ekPub=Crypto.rawPub(ek.getPublic());
    byte[] sk=sk(Crypto.ecdh(ek.getPrivate(),Crypto.pubFrom(peerSpk)),dh(myDhPriv,peerSpk),ekPub,myDhPub,Crypto.tagOf(peerSpk));
    Ratchet r=new Ratchet();
    KeyPair k=Crypto.genEc(); r.dhsPub=Crypto.rawPub(k.getPublic()); r.dhsPriv=Crypto.rawPriv(k.getPrivate()); r.dhr=peerSpk.clone();
    byte[][] x=kdfRk(sk,dh(r.dhsPriv,r.dhr)); r.rk=x[0]; r.cks=x[1];
    r.iEk=ekPub; r.iTag=Crypto.tagOf(peerSpk); r.iDh=myDhPub.clone(); r.hid=hid(ekPub);
    return r; }
  /** Receiver side, from the handshake header of the first message. */
  static Ratchet accept(byte[] spkPub,byte[] spkPriv,byte[] ek,byte[] senderDh) throws Exception {
    byte[] sk=sk(dh(spkPriv,ek),dh(spkPriv,senderDh),ek,senderDh,Crypto.tagOf(spkPub));
    Ratchet r=new Ratchet(); r.dhsPub=spkPub.clone(); r.dhsPriv=spkPriv.clone(); r.rk=sk; r.hid=hid(ek);
    return r; }

  // ---------- encrypt / decrypt ----------
  boolean canSend(){ return cks!=null; }
  byte[] encrypt(byte[] rcpt,byte[] plain) throws Exception {
    if(cks==null) throw new IllegalStateException("nosend");
    byte[][] x=kdfCk(cks); cks=x[0];
    ByteArrayOutputStream h=new ByteArrayOutputStream();
    h.write(VER); h.write(iEk!=null?1:0);
    if(iEk!=null){ h.write(iEk); h.write(iTag); h.write(iDh); }
    h.write(dhsPub); h.write(i32(pn)); h.write(i32(ns)); ns++;
    byte[] hd=h.toByteArray();
    used=System.currentTimeMillis();
    return Crypto.cat(hd,Crypto.gcmEnc(msgKey(x[1]),plain,Crypto.cat(hd,rcpt))); }

  static Hdr parse(byte[] w){
    if(w.length<2+65+8+12+16||w[0]!=VER||(w[1]!=0&&w[1]!=1)) throw new IllegalArgumentException("fmt");
    Hdr h=new Hdr(); h.init=w[1]==1; int o=2;
    if(h.init){
      if(w.length<2+65+4+65+65+8+12+16) throw new IllegalArgumentException("fmt");
      h.ek=Arrays.copyOfRange(w,o,o+65); o+=65; h.tag=Arrays.copyOfRange(w,o,o+4); o+=4; h.dh=Arrays.copyOfRange(w,o,o+65); o+=65; }
    h.rpub=Arrays.copyOfRange(w,o,o+65); o+=65; h.pn=r32(w,o); o+=4; h.n=r32(w,o); o+=4; h.len=o;
    if(h.pn<0||h.n<0) throw new IllegalArgumentException("fmt");
    return h; }

  /** Decrypts one message. Mutates this object even when it fails, so callers MUST call it on a copy() and keep the copy only on success. */
  byte[] decrypt(Hdr h,byte[] w,byte[] rcpt) throws Exception {
    byte[] aad=Crypto.cat(Arrays.copyOf(w,h.len),rcpt), body=Arrays.copyOfRange(w,h.len,w.length);
    for(int i=0;i<skipped.size();i++){
      Sk s=skipped.get(i);
      if(s.n==h.n&&Arrays.equals(s.pub,h.rpub)){ byte[] p=Crypto.gcmDec(msgKey(s.mk),body,aad); skipped.remove(i); return p; } }
    if(dhr==null||!Arrays.equals(dhr,h.rpub)){ skip(h.pn); dhStep(h.rpub); }
    else if(h.n<nr) throw new GeneralSecurityException("dup");
    skip(h.n);
    byte[][] x=kdfCk(ckr); ckr=x[0]; nr++;
    byte[] p=Crypto.gcmDec(msgKey(x[1]),body,aad);
    iEk=null; iTag=null; iDh=null;                       // the other side answered: the handshake is finished
    return p; }

  void skip(int until) throws Exception {
    if(ckr==null) return;
    if(until-nr>MAX_SKIP) throw new GeneralSecurityException("skip");
    while(nr<until){
      byte[][] x=kdfCk(ckr); ckr=x[0];
      Sk s=new Sk(); s.pub=dhr; s.n=nr; s.mk=x[1]; s.at=now(); skipped.add(s); pruneSkipped();
      nr++; } }
  void pruneSkipped(){
    long t=now();
    for(int i=skipped.size()-1;i>=0;i--){ Sk s=skipped.get(i); if(s.at>0 && t-s.at>SKIPPED_MAX_AGE_MS){ wipe(s.mk); skipped.remove(i); } }
    while(skipped.size()>MAX_KEEP){ Sk s=skipped.remove(0); wipe(s.mk); } }
  void dhStep(byte[] pub) throws Exception {
    pn=ns; ns=0; nr=0; dhr=pub;
    byte[] dhOld=dh(dhsPriv,dhr);
    byte[][] a=kdfRk(rk,dhOld); wipe(dhOld);
    KeyPair k=Crypto.genEc(); byte[] npub=Crypto.rawPub(k.getPublic()); byte[] npriv=Crypto.rawPriv(k.getPrivate());
    byte[] dhNew=dh(npriv,dhr);
    byte[][] b=kdfRk(a[0],dhNew); wipe(dhNew);
    // best-effort zeroization of the material this step replaced (Java cannot guarantee it)
    wipe(dhsPriv); wipe(cks); wipe(ckr); wipe(rk); wipe(a[0]);
    dhsPub=npub; dhsPriv=npriv; rk=b[0]; cks=b[1]; ckr=a[1]; }

  // ---------- (de)serialisation: stored encrypted by SecurePrefs ----------
  static void wb(DataOutputStream o,byte[] b) throws IOException { if(b==null){ o.writeInt(-1); return; } o.writeInt(b.length); o.write(b); }
  static byte[] rb(DataInputStream i) throws IOException { int n=i.readInt(); if(n<0) return null; if(n>200) throw new IOException("len"); byte[] b=new byte[n]; i.readFully(b); return b; }
  byte[] write() throws IOException {
    ByteArrayOutputStream bo=new ByteArrayOutputStream(); DataOutputStream o=new DataOutputStream(bo);
    o.writeByte(1); wb(o,dhsPub); wb(o,dhsPriv); wb(o,dhr); wb(o,rk); wb(o,cks); wb(o,ckr); o.writeInt(ns); o.writeInt(nr); o.writeInt(pn);
    wb(o,iEk); wb(o,iTag); wb(o,iDh); wb(o,hid); o.writeLong(made); o.writeLong(used);
    o.writeInt(skipped.size()); for(Sk s:skipped){ wb(o,s.pub); o.writeInt(s.n); wb(o,s.mk); }
    return bo.toByteArray(); }
  static Ratchet read(byte[] b) throws IOException {
    DataInputStream i=new DataInputStream(new ByteArrayInputStream(b)); if(i.readByte()!=1) throw new IOException("ver");
    Ratchet r=new Ratchet(); r.dhsPub=rb(i); r.dhsPriv=rb(i); r.dhr=rb(i); r.rk=rb(i); r.cks=rb(i); r.ckr=rb(i); r.ns=i.readInt(); r.nr=i.readInt(); r.pn=i.readInt();
    r.iEk=rb(i); r.iTag=rb(i); r.iDh=rb(i); r.hid=rb(i); r.made=i.readLong(); r.used=i.readLong();
    int n=i.readInt(); if(n<0||n>MAX_KEEP) throw new IOException("n");
    long t=now(); for(int k=0;k<n;k++){ Sk s=new Sk(); s.pub=rb(i); s.n=i.readInt(); s.mk=rb(i); s.at=t; r.skipped.add(s); }
    return r; }
  Ratchet copy() throws IOException { return read(write()); }
}
