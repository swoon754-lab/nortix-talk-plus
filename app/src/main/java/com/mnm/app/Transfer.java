package com.mnm.app;
import android.content.SharedPreferences;
import android.util.Base64;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Moves the whole account (identity, ratchet sessions, contacts, chats, settings, avatars) to another phone through ONE encrypted file.
 * The file is protected by a transfer password (PBKDF2 + AES-256-GCM). The account can be active on one phone only:
 * ratchet keys cannot be shared by two phones, so after the move the old phone must be erased.
 * Not exported: the passcode (every phone has its own), media files (photos / voice / video) and the Android Keystore key.
 */
public class Transfer {
  static final byte[] MAGIC={'L','Q','X','1'};
  static final int MIN_PW=8;

  static byte[] key(String pw,byte[] salt) throws Exception { return Kdf.pbkdf2(pw,salt,200000,32); }

  /**
   * Prefs that belong to THIS phone / this session and never travel in an export: passcode (pin_), device id (did), device-approval state (ds_),
   * session token + Drive backup key/account (nx_), recovery rollback counters (rv_), unfinished recovery registration (rp_).
   */
  static boolean isLocalOnly(String k){ return k.startsWith("pin_")||k.equals("did")||k.startsWith("ds_")||k.startsWith("nx_")||k.startsWith("rv_")||k.startsWith("rp_"); }

  /**
   * Which local-only prefs survive an import (the import wipes every other pref):
   *  - always: passcode, device id, recovery rollback counters (they describe this phone, not the account);
   *  - only when the imported file is the SAME account that is signed in here: device-approval state, session token, Drive key/account.
   *    For another account they would pair the old session token with the new keys, so they are dropped.
   */
  static Map<String,Object> keepOnImport(Map<String,?> cur,String curId,String newId){
    boolean same=curId!=null&&!curId.isEmpty()&&curId.equals(newId);
    Map<String,Object> keep=new java.util.LinkedHashMap<>();
    if(cur==null) return keep;
    for(Map.Entry<String,?> e:cur.entrySet()){
      String k=e.getKey(); Object v=e.getValue(); if(k==null||v==null) continue;
      boolean always=k.startsWith("pin_")||k.equals("did")||k.startsWith("rv_");
      boolean ofAccount=k.startsWith("ds_")||k.startsWith("nx_")||k.startsWith("rp_");
      if(always||(same&&ofAccount)) keep.put(k,v); }
    return keep; }

  @SuppressWarnings("unchecked")
  static void putAll(SharedPreferences.Editor ed,Map<String,Object> m){
    for(Map.Entry<String,Object> e:m.entrySet()){
      String k=e.getKey(); Object v=e.getValue();
      if(v instanceof String) ed.putString(k,(String)v);
      else if(v instanceof Boolean) ed.putBoolean(k,(Boolean)v);
      else if(v instanceof Integer) ed.putInt(k,(Integer)v);
      else if(v instanceof Long) ed.putLong(k,(Long)v);
      else if(v instanceof Float) ed.putFloat(k,(Float)v);
      else if(v instanceof Set) ed.putStringSet(k,new java.util.HashSet<String>((Set<String>)v)); } }

  static boolean keepFile(String n){ return n.equals("avatar.png")||n.equals("wall.jpg")||(n.startsWith("av_")&&n.endsWith(".png")); }

  static byte[] export(String pw) throws Exception { return export(pw,false); }
  /** noSessions: leave out the Double Ratchet sessions (ssn_*): a server backup is older than the peers' ratchets, so the new phone starts fresh sessions. */
  static byte[] export(String pw,boolean noSessions) throws Exception {
    byte[] salt=new byte[16]; new SecureRandom().nextBytes(salt);
    return exportKey(key(pw,salt),salt,noSessions); }

  /** Same file format, but with an already derived key (the password is not kept: the app stores PBKDF2(password, salt) in its encrypted prefs for the automatic Google Drive backup). */
  static byte[] exportKey(byte[] key,byte[] salt,boolean noSessions) throws Exception { return exportKey(key,salt,noSessions,true); }
  /** withFiles=false leaves out avatar / wallpaper pictures (they can be several MB; the recovery record on the server is limited to 1 MB). */
  static byte[] exportKey(byte[] key,byte[] salt,boolean noSessions,boolean withFiles) throws Exception {
    JSONObject prefs=new JSONObject();
    for(Map.Entry<String,?> e:Store.p.getAll().entrySet()){
      String k=e.getKey(); Object v=e.getValue(); if(v==null||isLocalOnly(k)||k.startsWith("sec_")||k.startsWith("secs_")||k.startsWith("m_sec_")||k.startsWith("ttl_sec_")||(noSessions&&k.startsWith("ssn_"))) continue;      // passcode, device id, secret chats and session state belong to THIS phone
      JSONArray t=new JSONArray();
      if(v instanceof String) t.put("s").put(v);
      else if(v instanceof Boolean) t.put("b").put(v);
      else if(v instanceof Integer) t.put("i").put(v);
      else if(v instanceof Long) t.put("l").put(v);
      else if(v instanceof Float) t.put("f").put(((Float)v).doubleValue());
      else if(v instanceof Set){ JSONArray a=new JSONArray(); for(Object o:(Set<?>)v) a.put(String.valueOf(o)); t.put("S").put(a); }
      else continue;
      prefs.put(k,t); }
    JSONObject files=new JSONObject();
    File[] fs=Store.ctx.getFilesDir().listFiles();
    if(withFiles&&fs!=null) for(File f:fs){ if(!f.isFile()||!keepFile(f.getName())||f.length()>3000000) continue; files.put(f.getName(),Base64.encodeToString(read(f),Base64.NO_WRAP)); }
    byte[] plain=new JSONObject().put("prefs",prefs).put("files",files).toString().getBytes(StandardCharsets.UTF_8);
    return seal(plain,key,salt); }

  /** The file envelope (unchanged wire format): "LQX1" | salt(16) | iv(12) | AES-256-GCM(ciphertext+tag), AAD = "LQX1". Fresh random iv on every call. */
  static byte[] seal(byte[] plain,byte[] key,byte[] salt) throws Exception {
    if(key==null||key.length!=32||salt==null||salt.length!=16) throw new IllegalArgumentException("key");
    byte[] iv=new byte[12]; new SecureRandom().nextBytes(iv);
    Cipher c=Cipher.getInstance("AES/GCM/NoPadding"); c.init(Cipher.ENCRYPT_MODE,new SecretKeySpec(key,"AES"),new GCMParameterSpec(128,iv)); c.updateAAD(MAGIC);
    byte[] ct=c.doFinal(plain);
    ByteArrayOutputStream o=new ByteArrayOutputStream(); o.write(MAGIC); o.write(salt); o.write(iv); o.write(ct); return o.toByteArray(); }

  static void checkFormat(byte[] f){
    if(f==null||f.length<4+16+12+16) throw new IllegalArgumentException("format");
    for(int i=0;i<4;i++) if(f[i]!=MAGIC[i]) throw new IllegalArgumentException("format"); }

  /** Decrypts the envelope with an already derived key. SecurityException("pw") when the key is wrong or the file was changed. */
  static byte[] open(byte[] f,byte[] key) throws Exception {
    if(key==null||key.length!=32) throw new IllegalArgumentException("key");
    checkFormat(f);
    byte[] iv=Arrays.copyOfRange(f,20,32);
    try{
      Cipher c=Cipher.getInstance("AES/GCM/NoPadding"); c.init(Cipher.DECRYPT_MODE,new SecretKeySpec(key,"AES"),new GCMParameterSpec(128,iv)); c.updateAAD(MAGIC);
      return c.doFinal(f,32,f.length-32);
    }catch(javax.crypto.AEADBadTagException x){ throw new SecurityException("pw"); } }

  /** Decrypts and parses an export without applying it to this phone's Store. */
  static JSONObject readExport(byte[] f,byte[] key) throws Exception {
    checkFormat(f);
    return new JSONObject(new String(open(f,key),StandardCharsets.UTF_8)); }

  /** Replaces THIS phone's account with the one in the file. Throws SecurityException("pw") for a wrong password, IllegalArgumentException for a broken file. */
  static void imp(byte[] f,String pw) throws Exception {
    checkFormat(f);
    apply(open(f,key(pw,Arrays.copyOfRange(f,4,20)))); }

  /** Same as imp(), but with the key derived from the recovery phrase (Recovery.Keys.encKey) instead of a password. */
  static void impKey(byte[] f,byte[] key) throws Exception { apply(open(f,key)); }

  static void apply(byte[] plain) throws Exception {
    JSONObject root=new JSONObject(new String(plain,StandardCharsets.UTF_8));
    JSONObject prefs=root.getJSONObject("prefs"), files=root.optJSONObject("files");
    if(!prefs.has("sk")||!prefs.has("sp")||!prefs.has("id")) throw new IllegalArgumentException("format");
    // local-only prefs of this phone (see keepOnImport) are read BEFORE the wipe and written back after it
    String newId=""; JSONArray ia=prefs.getJSONArray("id"); if(ia.length()>1) newId=ia.getString(1);
    Map<String,Object> keep=keepOnImport(Store.p.getAll(),Store.p.getString("id",""),newId);
    SharedPreferences.Editor ed=Store.p.edit(); ed.clear();
    Iterator<String> it=prefs.keys();
    while(it.hasNext()){
      String k=it.next(); if(isLocalOnly(k)) continue;      // a file can never plant a passcode, session token, device id or backup key
      JSONArray t=prefs.getJSONArray(k); String ty=t.getString(0);
      switch(ty){
        case "s": ed.putString(k,t.getString(1)); break;
        case "b": ed.putBoolean(k,t.getBoolean(1)); break;
        case "i": ed.putInt(k,t.getInt(1)); break;
        case "l": ed.putLong(k,t.getLong(1)); break;
        case "f": ed.putFloat(k,(float)t.getDouble(1)); break;
        case "S": { JSONArray a=t.getJSONArray(1); java.util.HashSet<String> hs=new java.util.HashSet<>(); for(int i=0;i<a.length();i++) hs.add(a.getString(i)); ed.putStringSet(k,hs); break; }
        default: break; } }
    putAll(ed,keep);
    ed.commit();
    File dir=Store.ctx.getFilesDir();
    File[] old=dir.listFiles(); if(old!=null) for(File x:old) if(x.isFile()&&keepFile(x.getName())) x.delete();
    File[] md=new File(dir,"media").listFiles(); if(md!=null) for(File x:md) x.delete();
    if(files!=null){ Iterator<String> fi=files.keys();
      while(fi.hasNext()){ String n=fi.next(); if(!keepFile(n)||n.contains("/")) continue;
        FileOutputStream o=new FileOutputStream(new File(dir,n)); o.write(Base64.decode(files.getString(n),Base64.NO_WRAP)); o.close(); } }
    Sessions.forgetAll(); UI.AVC.evictAll(); UI.applyTheme(); }

  static byte[] read(File f) throws Exception {
    FileInputStream in=new FileInputStream(f); ByteArrayOutputStream o=new ByteArrayOutputStream(); byte[] b=new byte[8192]; int n;
    while((n=in.read(b))>0) o.write(b,0,n); in.close(); return o.toByteArray(); }
}
