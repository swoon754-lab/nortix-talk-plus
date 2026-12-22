package com.mnm.app;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.PublicKey;
import org.json.JSONArray;
import org.json.JSONObject;
import java.text.Normalizer;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * Recovery phrase core (stage 2: no screens, no network).
 *
 * The phrase is 12 (standard) or 24 (strong) BIP-39 English words. It does NOT contain the account identity key (that key is random
 * and stays as it is, so the ID never changes). The phrase only gives three independent 32-byte values through standard HKDF-SHA256:
 *   lookup  - sent to the server (the server stores sha256("nx-rec-lookup|" + lookup) only)
 *   enc     - encrypts the account export (Transfer envelope, AES-256-GCM); never leaves the phone
 *   drive   - key of the Google Drive backup (later stage); never leaves the phone
 * seed = PBKDF2-HMAC-SHA512(NFKD(mnemonic), "mnemonic", 2048, 64)  (BIP-39, no passphrase / no 25th word).
 *
 * Nothing here logs. Secrets live in byte[] that are wiped when no longer needed (a Java String phrase cannot be wiped).
 */
public final class Recovery {
  private Recovery(){}

  public static final int OK=0, BAD_COUNT=1, BAD_WORD=2, BAD_CHECKSUM=3;
  /** The server refuses a recovery record bigger than 1 MiB. */
  static final int MAX_BLOB=1048576;
  /** SHA-256 of the official bitcoin/bips bip-0039/english.txt (2048 words, LF). The file is rejected if it differs. */
  static final String WORDLIST_SHA256="2f5eed53a4727b4bf8880d8f3f199efc90e58503646d9ff8eff3a2ed3b24dbda";
  static final String WORDLIST_RES="/com/mnm/app/bip39_english.txt";
  static final String INFO_LOOKUP="nx-recovery-v1|lookup", INFO_ENC="nx-recovery-v1|enc", INFO_DRIVE="nx-recovery-v1|drive";

  /** Values derived from the phrase. wipe() when done. */
  public static final class Keys {
    public final String lookupHex;
    final byte[] encKey, driveKey;
    Keys(String l,byte[] e,byte[] d){ lookupHex=l; encKey=e; driveKey=d; }
    public byte[] encKey(){ return encKey.clone(); }
    public byte[] driveKey(){ return driveKey.clone(); }
    public void wipe(){ Arrays.fill(encKey,(byte)0); Arrays.fill(driveKey,(byte)0); }
  }

  // ---------------------------------------------------------------- word list
  private static String[] WORDS; private static Map<String,Integer> INDEX;

  static synchronized String[] words(){
    if(WORDS==null){
      try(InputStream in=Recovery.class.getResourceAsStream(WORDLIST_RES)){
        if(in==null) throw new IllegalStateException("wordlist");
        ByteArrayOutputStream o=new ByteArrayOutputStream(); byte[] b=new byte[8192]; int n;
        while((n=in.read(b))>0) o.write(b,0,n);
        byte[] raw=o.toByteArray();
        if(!hex(sha256(raw)).equals(WORDLIST_SHA256)) throw new IllegalStateException("wordlist");
        String[] w=new String(raw,StandardCharsets.UTF_8).split("\n");
        if(w.length!=2048) throw new IllegalStateException("wordlist");
        Map<String,Integer> ix=new HashMap<>();
        for(int i=0;i<w.length;i++) ix.put(w[i],i);
        if(ix.size()!=2048) throw new IllegalStateException("wordlist");
        INDEX=ix; WORDS=w;
      }catch(java.io.IOException e){ throw new IllegalStateException("wordlist"); }
    }
    return WORDS;
  }

  // ---------------------------------------------------------------- phrase
  /** NFKD, lower case, one space between words. Fixes full-width letters, no-break / ideographic spaces, upper case, extra blanks. */
  static String normalize(String m){
    if(m==null) return "";
    String s=Normalizer.normalize(m,Normalizer.Form.NFKD).toLowerCase(Locale.ROOT);
    return s.replaceAll("[\\s\\p{Z}]+"," ").trim(); }

  /** New phrase: 12 or 24 words from SecureRandom. */
  public static String generate(int words){
    if(words!=12&&words!=24) throw new IllegalArgumentException("words");
    byte[] ent=Crypto.rnd(words==12?16:32);
    try{ return fromEntropy(ent); } finally { Arrays.fill(ent,(byte)0); } }

  /** BIP-39: entropy (16,20,24,28 or 32 bytes) + checksum bits -> 11-bit word indexes. */
  static String fromEntropy(byte[] ent){
    int len=ent.length;
    if(len!=16&&len!=20&&len!=24&&len!=28&&len!=32) throw new IllegalArgumentException("entropy");
    String[] w=words();
    int entBits=len*8, cs=entBits/32, total=entBits+cs;
    byte[] all=new byte[(total+7)/8];
    System.arraycopy(ent,0,all,0,len);
    byte[] h=sha256(ent);
    for(int j=0;j<cs;j++) if(bit(h,j)==1) all[(entBits+j)>>3]|=(byte)(0x80>>((entBits+j)&7));
    StringBuilder sb=new StringBuilder();
    for(int i=0;i<total/11;i++){
      int v=0; for(int b=0;b<11;b++) v=(v<<1)|bit(all,i*11+b);
      if(i>0) sb.append(' '); sb.append(w[v]); }
    Arrays.fill(all,(byte)0);
    return sb.toString(); }

  /** OK, BAD_COUNT (not 12 or 24 words), BAD_WORD (not in the list), BAD_CHECKSUM. Never throws. */
  public static int check(String mnemonic){
    try{ return parse(normalize(mnemonic),true,null); }catch(RuntimeException e){ return BAD_WORD; } }

  public static boolean validate(String mnemonic){ return check(mnemonic)==OK; }

  /** any=false: only 12 / 24 words (the app's rule). any=true: every BIP-39 length (used to test against the official vectors). */
  static int parse(String n,boolean strict,byte[][] entropyOut){
    String[] w=words();
    if(n.isEmpty()) return BAD_COUNT;
    String[] p=n.split(" ");
    int c=p.length;
    boolean okCount=strict?(c==12||c==24):(c==12||c==15||c==18||c==21||c==24);
    if(!okCount) return BAD_COUNT;
    int total=c*11, cs=total/33, entBits=total-cs;
    byte[] all=new byte[(total+7)/8];
    for(int i=0;i<c;i++){
      Integer v=INDEX.get(p[i]); if(v==null){ Arrays.fill(all,(byte)0); return BAD_WORD; }
      for(int b=0;b<11;b++) if(((v>>(10-b))&1)==1) all[(i*11+b)>>3]|=(byte)(0x80>>((i*11+b)&7)); }
    byte[] ent=Arrays.copyOf(all,entBits/8);
    byte[] h=sha256(ent);
    boolean good=true;
    for(int j=0;j<cs;j++) if(bit(h,j)!=bit(all,entBits+j)) good=false;
    Arrays.fill(all,(byte)0);
    if(!good){ Arrays.fill(ent,(byte)0); return BAD_CHECKSUM; }
    if(entropyOut!=null) entropyOut[0]=ent; else Arrays.fill(ent,(byte)0);
    return OK; }

  static byte[] entropyOf(String mnemonic,boolean strict){
    byte[][] o=new byte[1][];
    if(parse(normalize(mnemonic),strict,o)!=OK) throw new IllegalArgumentException("mnemonic");
    return o[0]; }

  // ---------------------------------------------------------------- derivation
  /** BIP-39 seed. passphrase is "" everywhere in the app; the argument exists only for the official test vectors. */
  static byte[] seed(String mnemonic,String passphrase) throws Exception {
    byte[] pw=normalize(mnemonic).getBytes(StandardCharsets.UTF_8);
    byte[] salt=("mnemonic"+Normalizer.normalize(passphrase,Normalizer.Form.NFKD)).getBytes(StandardCharsets.UTF_8);
    try{ return pbkdf2Sha512(pw,salt,2048,64); } finally { Arrays.fill(pw,(byte)0); } }

  /** RFC 8018 PBKDF2 with HmacSHA512 (same composition as Kdf.manual, which does it for SHA-256). */
  static byte[] pbkdf2Sha512(byte[] pw,byte[] salt,int iter,int bytes) throws Exception {
    Mac m=Mac.getInstance("HmacSHA512"); m.init(new SecretKeySpec(pw.length==0?new byte[1]:pw,"HmacSHA512"));
    byte[] out=new byte[bytes]; int hl=m.getMacLength(), blocks=(bytes+hl-1)/hl;
    for(int b=1;b<=blocks;b++){
      m.update(salt); m.update(new byte[]{(byte)(b>>>24),(byte)(b>>>16),(byte)(b>>>8),(byte)b});
      byte[] u=m.doFinal(), t=u.clone();
      for(int i=1;i<iter;i++){ u=m.doFinal(u); for(int j=0;j<t.length;j++) t[j]^=u[j]; }
      System.arraycopy(t,0,out,(b-1)*hl,Math.min(hl,bytes-(b-1)*hl));
      Arrays.fill(u,(byte)0); Arrays.fill(t,(byte)0); }
    return out; }

  /** The three values for a valid 12 / 24 word phrase. Throws IllegalArgumentException("mnemonic") otherwise. */
  public static Keys derive(String mnemonic) throws Exception {
    String n=normalize(mnemonic);
    if(parse(n,true,null)!=OK) throw new IllegalArgumentException("mnemonic");
    byte[] seed=seed(n,"");
    try{
      String lookup=hex(Crypto.hkdf(seed,new byte[0],Crypto.u8(INFO_LOOKUP),32));
      byte[] enc=Crypto.hkdf(seed,new byte[0],Crypto.u8(INFO_ENC),32);
      byte[] drive=Crypto.hkdf(seed,new byte[0],Crypto.u8(INFO_DRIVE),32);
      return new Keys(lookup,enc,drive);
    } finally { Arrays.fill(seed,(byte)0); } }

  // ---------------------------------------------------------------- account export <-> blob
  /**
   * The encrypted account export for rec_put: the existing Transfer envelope ("LQX1", AES-256-GCM) under enc_key, random 16-byte salt
   * (not used for the key here, kept so the file format stays the same), without ratchet sessions. Avatar / wallpaper pictures are
   * dropped when the blob would be larger than the server limit.
   */
  static byte[] exportBlob(Keys k) throws Exception {
    byte[] salt=Crypto.rnd(16);
    byte[] b=Transfer.exportKey(k.encKey,salt,true,true);
    if(b.length>MAX_BLOB) b=Transfer.exportKey(k.encKey,salt,true,false);
    if(b.length>MAX_BLOB) throw new IllegalStateException("too_big");
    return b; }

  /** Replaces this phone's account with the blob. SecurityException("pw") = wrong phrase or changed blob; IllegalArgumentException("format"). */
  static void importBlob(byte[] blob,Keys k) throws Exception { Transfer.impKey(blob,k.encKey); }

  /** The account id and signing key inside a decrypted export, without touching the local account. */
  public static final class ExportAccount {
    public final String id; public final PrivateKey key;
    ExportAccount(String id,PrivateKey key){ this.id=id; this.key=key; }
  }

  /** Reads the account identity from the encrypted export before the e-mail/backup code has been confirmed. */
  public static ExportAccount accountFromBlob(byte[] blob,Keys k) throws Exception {
    JSONObject root=Transfer.readExport(blob,k.encKey);
    JSONObject prefs=root.getJSONObject("prefs");
    String id=prefString(prefs,"id"), sk=prefString(prefs,"sk");
    if(id.isEmpty()||sk.isEmpty()) throw new IllegalArgumentException("format");
    return new ExportAccount(id,Crypto.privFrom(Crypto.unb64(sk)));
  }

  private static String prefString(JSONObject prefs,String name){
    JSONArray a=prefs.optJSONArray(name);
    return a!=null&&a.length()>1&&"s".equals(a.optString(0))?a.optString(1):"";
  }

  /** Envelope only (no Android state): used by tests and by callers that already have the plain export. */
  static byte[] seal(byte[] plain,byte[] encKey) throws Exception { return Transfer.seal(plain,encKey,Crypto.rnd(16)); }
  static byte[] open(byte[] blob,byte[] encKey) throws Exception { return Transfer.open(blob,encKey); }

  // ---------------------------------------------------------------- server messages (exact strings the server verifies)
  public static String b64u(byte[] b){ return Base64.getUrlEncoder().withoutPadding().encodeToString(b); }
  /** Standard Base64 with padding, no line breaks (the "blob" field). */
  public static String blobB64(byte[] b){ return Base64.getEncoder().encodeToString(b); }
  public static byte[] unBlobB64(String s){ return Base64.getDecoder().decode(s); }

  /** "nx-rec-put|" id "|" version "|" lookup "|" sha256hex(blob bytes) "|" ts(ms) */
  public static String putMsg(String id,long version,String lookupHex,byte[] blob,long ts){
    return "nx-rec-put|"+id+"|"+version+"|"+lookupHex+"|"+hex(sha256(blob))+"|"+ts; }
  /** "nx-rec|" id "|" nonce */
  public static String finishMsg(String id,String nonce){ return "nx-rec|"+id+"|"+nonce; }
  /** "nx-rec-del|" id "|" nonce */
  public static String delMsg(String id,String nonce){ return "nx-rec-del|"+id+"|"+nonce; }

  /** ECDSA-SHA256 (DER), base64url without padding: the same encoding as every other signature of the app. */
  public static String sign(PrivateKey sk,String msg) throws Exception { return b64u(Crypto.sign(sk,Crypto.u8(msg))); }
  public static boolean verify(PublicKey pk,String msg,String sigB64u){
    try{ return Crypto.verify(pk,Crypto.u8(msg),Base64.getUrlDecoder().decode(sigB64u)); }catch(Exception e){ return false; } }

  /** rec_put request (after auth, primary session). Response: ok, or {backup_codes:[8 x 10 hex]} the FIRST time - show them once, do not store. */
  public static Map<String,Object> putRequest(PrivateKey sk,String id,Keys k,byte[] blob,long version,long ts) throws Exception {
    return putRequest(sk,id,k,blob,version,ts,false); }
  /**
   * regenCodes=true is for a retry after an unanswered / interrupted rec_put: the server then replaces the one-time backup codes and returns
   * the new set (the codes of a lost answer can never be shown again). The flag is not part of the signed text; the request itself is signed.
   */
  public static Map<String,Object> putRequest(PrivateKey sk,String id,Keys k,byte[] blob,long version,long ts,boolean regenCodes) throws Exception {
    Map<String,Object> r=new LinkedHashMap<>();
    r.put("op","rec_put"); r.put("lookup",k.lookupHex); r.put("blob",blobB64(blob)); r.put("version",version); r.put("ts",ts);
    r.put("sig",sign(sk,putMsg(id,version,k.lookupHex,blob,ts)));
    if(regenCodes) r.put("regen_codes",true);
    return r; }
  /** rec_begin request (no auth). purpose: "login" or "del". Response: flow, nonce, blob, version, hint (blob empty / version 0 = no such record). */
  public static Map<String,Object> beginRequest(Keys k,String purpose){
    if(!"login".equals(purpose)&&!"del".equals(purpose)) throw new IllegalArgumentException("purpose");
    Map<String,Object> r=new LinkedHashMap<>();
    r.put("op","rec_begin"); r.put("lookup",k.lookupHex); r.put("purpose",purpose); return r; }
  /** rec_finish request (no auth): signature over the server nonce with the account key found INSIDE the blob. code = 6-digit mail code or 10-hex backup code. */
  public static Map<String,Object> finishRequest(PrivateKey sk,String id,String flow,String nonce,String code,String device) throws Exception {
    Map<String,Object> r=new LinkedHashMap<>();
    r.put("op","rec_finish"); r.put("flow",flow); r.put("code",cleanCode(code)); r.put("device",device);
    r.put("sig",sign(sk,finishMsg(id,nonce))); return r; }
  /** rec_del request (no auth, flow from rec_begin with purpose "del"). Deletes the recovery record only, not the account. */
  public static Map<String,Object> delRequest(PrivateKey sk,String id,String flow,String nonce,String code) throws Exception {
    Map<String,Object> r=new LinkedHashMap<>();
    r.put("op","rec_del"); r.put("flow",flow); r.put("code",cleanCode(code));
    r.put("sig",sign(sk,delMsg(id,nonce))); return r; }

  /** Removes blanks and dashes people type into codes ("ab12-cd34ef" -> "ab12cd34ef"). */
  static String cleanCode(String c){ return c==null?"":c.replaceAll("[\\s-]+",""); }

  // ---------------------------------------------------------------- helpers
  static boolean isLookup(String s){ return s!=null&&s.length()==64&&s.matches("[0-9a-f]{64}"); }
  static byte[] sha256(byte[] d){ try{ return MessageDigest.getInstance("SHA-256").digest(d); }catch(java.security.NoSuchAlgorithmException e){ throw new IllegalStateException(e); } }
  static String hex(byte[] b){ char[] h="0123456789abcdef".toCharArray(); char[] o=new char[b.length*2]; for(int i=0;i<b.length;i++){ o[i*2]=h[(b[i]>>4)&15]; o[i*2+1]=h[b[i]&15]; } return new String(o); }
  private static int bit(byte[] a,int i){ return (a[i>>3]>>(7-(i&7)))&1; }
}
