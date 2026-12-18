package com.mnm.app;
import android.util.Base64;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.security.interfaces.ECPrivateKey;
import java.security.interfaces.ECPublicKey;
import java.security.spec.*;
import java.util.Arrays;
import java.util.List;
import javax.crypto.Cipher;
import javax.crypto.KeyAgreement;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/** mNm v2 crypto: P-256 ECDH (ECIES, ephemeral sender key) + ECDSA sender signatures + AES-256-GCM + HKDF-SHA256. */
public class Crypto {
  static final SecureRandom RNG=new SecureRandom();
  static ECParameterSpec spec;
  static synchronized ECParameterSpec spec() throws Exception {
    if(spec==null){ AlgorithmParameters ap=AlgorithmParameters.getInstance("EC"); ap.init(new ECGenParameterSpec("secp256r1")); spec=ap.getParameterSpec(ECParameterSpec.class); }
    return spec; }
  static byte[] u8(String s){ return s.getBytes(StandardCharsets.UTF_8); }
  static String b64(byte[] b){ return Base64.encodeToString(b,Base64.URL_SAFE|Base64.NO_WRAP|Base64.NO_PADDING); }
  static byte[] unb64(String s){ return Base64.decode(s,Base64.URL_SAFE|Base64.NO_WRAP|Base64.NO_PADDING); }
  static byte[] rnd(int n){ byte[] b=new byte[n]; RNG.nextBytes(b); return b; }
  static byte[] cat(byte[]... p){ int n=0; for(byte[] b:p) n+=b.length; byte[] o=new byte[n]; int i=0; for(byte[] b:p){ System.arraycopy(b,0,o,i,b.length); i+=b.length; } return o; }
  static byte[] sha256(byte[] d) throws Exception { return MessageDigest.getInstance("SHA-256").digest(d); }
  static String hex(byte[] b,int n){ StringBuilder s=new StringBuilder(); for(int i=0;i<n;i++) s.append(String.format("%02x",b[i])); return s.toString(); }
  static String idOf(byte[] signPub) throws Exception { return hex(sha256(signPub),12); }

  /** Safety number: 60 digits that are IDENTICAL on both phones when both really hold each other's identity keys (like Signal). Any key swap changes it. */
  public static String safety(byte[] signPubA,byte[] signPubB) throws Exception {
    byte[] lo=signPubA, hi=signPubB;
    for(int i=0;i<lo.length&&i<hi.length;i++){ int c=(lo[i]&255)-(hi[i]&255); if(c>0){ lo=signPubB; hi=signPubA; break; } if(c<0) break; }
    byte[] h=cat(u8("lockq-safety-v1|"),lo,hi);
    for(int i=0;i<5200;i++) h=sha256(cat(h,lo,hi));                         // slows down guessing a look-alike key
    byte[] d=hkdf(h,new byte[32],u8("lockq-safety-digits"),60); StringBuilder s=new StringBuilder();
    for(int g=0;g<12;g++){ long v=0; for(int k=0;k<5;k++) v=(v<<8)|(d[g*5+k]&255); s.append(String.format("%05d",v%100000)); if(g<11) s.append(g%4==3?"\n":"  "); }
    return s.toString(); }

  static KeyPair genEc() throws Exception { KeyPairGenerator g=KeyPairGenerator.getInstance("EC"); g.initialize(new ECGenParameterSpec("secp256r1")); return g.generateKeyPair(); }
  static byte[] fix32(BigInteger v){ byte[] r=v.toByteArray(); byte[] o=new byte[32]; if(r.length>=32) System.arraycopy(r,r.length-32,o,0,32); else System.arraycopy(r,0,o,32-r.length,r.length); return o; }
  static byte[] rawPub(PublicKey k){ ECPoint w=((ECPublicKey)k).getW(); byte[] o=new byte[65]; o[0]=4; System.arraycopy(fix32(w.getAffineX()),0,o,1,32); System.arraycopy(fix32(w.getAffineY()),0,o,33,32); return o; }
  static PublicKey pubFrom(byte[] raw) throws Exception {
    if(raw.length!=65||raw[0]!=4) throw new IllegalArgumentException("pub");
    BigInteger x=new BigInteger(1,Arrays.copyOfRange(raw,1,33)), y=new BigInteger(1,Arrays.copyOfRange(raw,33,65));
    ECParameterSpec sp=spec(); BigInteger p=((ECFieldFp)sp.getCurve().getField()).getP();
    if(x.signum()<0||y.signum()<0||x.compareTo(p)>=0||y.compareTo(p)>=0) throw new IllegalArgumentException("range");
    BigInteger lhs=y.multiply(y).mod(p), rhs=x.multiply(x).multiply(x).add(sp.getCurve().getA().multiply(x)).add(sp.getCurve().getB()).mod(p);
    if(!lhs.equals(rhs)) throw new IllegalArgumentException("not on curve");
    return KeyFactory.getInstance("EC").generatePublic(new ECPublicKeySpec(new ECPoint(x,y),sp)); }
  static byte[] rawPriv(PrivateKey k){ return fix32(((ECPrivateKey)k).getS()); }
  static PrivateKey privFrom(byte[] raw) throws Exception { return KeyFactory.getInstance("EC").generatePrivate(new ECPrivateKeySpec(new BigInteger(1,raw),spec())); }
  static byte[] ecdh(PrivateKey priv,PublicKey pub) throws Exception { KeyAgreement ka=KeyAgreement.getInstance("ECDH"); ka.init(priv); ka.doPhase(pub,true); return ka.generateSecret(); }

  static byte[] hmac(byte[] key,byte[] data) throws Exception {
    Mac m=Mac.getInstance("HmacSHA256"); m.init(new SecretKeySpec(key.length==0?new byte[32]:key,"HmacSHA256")); return m.doFinal(data); }
  static byte[] hkdf(byte[] ikm,byte[] salt,byte[] info,int len) throws Exception {
    byte[] prk=hmac(salt,ikm); byte[] out=new byte[len]; byte[] t=new byte[0]; int pos=0; int c=1;
    while(pos<len){ t=hmac(prk,cat(t,info,new byte[]{(byte)c})); int n=Math.min(t.length,len-pos); System.arraycopy(t,0,out,pos,n); pos+=n; c++; }
    return out; }

  static byte[] sign(PrivateKey k,byte[] d) throws Exception { Signature s=Signature.getInstance("SHA256withECDSA"); s.initSign(k); s.update(d); return s.sign(); }
  static boolean verify(PublicKey k,byte[] d,byte[] sig){
    try{ Signature s=Signature.getInstance("SHA256withECDSA"); s.initVerify(k); s.update(d); return s.verify(sig); }catch(Exception e){ return false; } }

  static byte[] gcmEnc(byte[] key,byte[] data,byte[] aad) throws Exception {
    byte[] iv=rnd(12); Cipher c=Cipher.getInstance("AES/GCM/NoPadding");
    c.init(Cipher.ENCRYPT_MODE,new SecretKeySpec(key,"AES"),new GCMParameterSpec(128,iv)); if(aad!=null) c.updateAAD(aad);
    return cat(iv,c.doFinal(data)); }
  static byte[] gcmDec(byte[] key,byte[] in,byte[] aad) throws Exception {
    Cipher c=Cipher.getInstance("AES/GCM/NoPadding");
    c.init(Cipher.DECRYPT_MODE,new SecretKeySpec(key,"AES"),new GCMParameterSpec(128,in,0,12)); if(aad!=null) c.updateAAD(aad);
    return c.doFinal(in,12,in.length-12); }

  /** AES-256-GCM with an explicit 12-byte nonce. */
  static byte[] gcmEncN(byte[] key,byte[] iv,byte[] data,byte[] aad) throws Exception {
    if(key==null||key.length!=32) throw new IllegalArgumentException("key");
    if(iv==null||iv.length!=12) throw new IllegalArgumentException("iv");
    Cipher c=Cipher.getInstance("AES/GCM/NoPadding");
    c.init(Cipher.ENCRYPT_MODE,new SecretKeySpec(key,"AES"),new GCMParameterSpec(128,iv)); if(aad!=null) c.updateAAD(aad);
    return c.doFinal(data); }
  static byte[] gcmDecN(byte[] key,byte[] iv,byte[] in,byte[] aad) throws Exception {
    if(key==null||key.length!=32) throw new IllegalArgumentException("key");
    if(iv==null||iv.length!=12) throw new IllegalArgumentException("iv");
    Cipher c=Cipher.getInstance("AES/GCM/NoPadding");
    c.init(Cipher.DECRYPT_MODE,new SecretKeySpec(key,"AES"),new GCMParameterSpec(128,iv)); if(aad!=null) c.updateAAD(aad);
    return c.doFinal(in); }

  // media (random per-file key, sent inside the encrypted message)
  static String newKey(){ return b64(rnd(32)); }
  static byte[] encB(String key,byte[] d) throws Exception { return gcmEnc(unb64(key),d,null); }
  static byte[] decB(String key,byte[] o) throws Exception { return gcmDec(unb64(key),o,null); }

  // wire format: 0x02 | tag(4) | ephPub(65) | iv(12) | ciphertext+tag (same as before; Base64 only at the string edges)
  static byte[] tagOf(byte[] dhPub) throws Exception { return Arrays.copyOf(sha256(dhPub),4); }
  static byte[] kdf(byte[] sh,byte[] ep,String rid) throws Exception { return hkdf(sh,ep,cat(u8("mnm2-ecies|"),u8(rid)),32); }
  static byte[] sealBytes(String rid,byte[] rdhPub,byte[] plain) throws Exception {
    KeyPair e=genEc(); byte[] ep=rawPub(e.getPublic());
    byte[] key=kdf(ecdh(e.getPrivate(),pubFrom(rdhPub)),ep,rid);
    byte[] tag=tagOf(rdhPub);
    byte[] ct=gcmEnc(key,plain,cat(tag,ep,u8(rid)));
    return cat(new byte[]{2},tag,ep,ct); }
  /** keys: list of {pub, priv} raw byte arrays (current + retained). */
  static byte[] openBytes(String rid,byte[] w,List<byte[][]> keys) throws Exception {
    if(w==null||w.length<1+4+65+12+16||w[0]!=2) throw new IllegalArgumentException("fmt");
    byte[] tag=Arrays.copyOfRange(w,1,5), ep=Arrays.copyOfRange(w,5,70), ct=Arrays.copyOfRange(w,70,w.length);
    for(byte[][] k:keys){
      if(!Arrays.equals(tagOf(k[0]),tag)) continue;
      byte[] key=kdf(ecdh(privFrom(k[1]),pubFrom(ep)),ep,rid);
      return gcmDec(key,ct,cat(tag,ep,u8(rid))); }
    throw new IllegalStateException("nokey"); }
  static String seal(String rid,byte[] rdhPub,byte[] plain) throws Exception {
    return Base64.encodeToString(sealBytes(rid,rdhPub,plain),Base64.NO_WRAP); }
  static byte[] open(String rid,String wire,List<byte[][]> keys) throws Exception {
    return openBytes(rid,Base64.decode(wire,Base64.NO_WRAP),keys); }
}
