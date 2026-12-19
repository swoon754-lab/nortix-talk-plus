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

  static boolean keepFile(String n){ return n.equals("avatar.png")||n.equals("wall.jpg")||(n.startsWith("av_")&&n.endsWith(".png")); }

  static byte[] export(String pw) throws Exception { return export(pw,false); }
  /** noSessions: leave out the Double Ratchet sessions (ssn_*): a server backup is older than the peers' ratchets, so the new phone starts fresh sessions. */
  static byte[] export(String pw,boolean noSessions) throws Exception {
    byte[] salt=new byte[16]; new SecureRandom().nextBytes(salt);
    return exportKey(key(pw,salt),salt,noSessions); }

  /** Same file format, but with an already derived key (the password is not kept: the app stores PBKDF2(password, salt) in its encrypted prefs for the automatic Google Drive backup). */
  static byte[] exportKey(byte[] key,byte[] salt,boolean noSessions) throws Exception {
    JSONObject prefs=new JSONObject();
    for(Map.Entry<String,?> e:Store.p.getAll().entrySet()){
      String k=e.getKey(); Object v=e.getValue(); if(v==null||k.startsWith("pin_")||k.equals("did")||k.startsWith("ds_")||k.startsWith("nx_")||k.startsWith("sec_")||k.startsWith("secs_")||k.startsWith("m_sec_")||k.startsWith("ttl_sec_")||(noSessions&&k.startsWith("ssn_"))) continue;      // passcode, device id, secret chats and session state belong to THIS phone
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
    if(fs!=null) for(File f:fs){ if(!f.isFile()||!keepFile(f.getName())||f.length()>3000000) continue; files.put(f.getName(),Base64.encodeToString(read(f),Base64.NO_WRAP)); }
    byte[] plain=new JSONObject().put("prefs",prefs).put("files",files).toString().getBytes(StandardCharsets.UTF_8);
    byte[] iv=new byte[12]; new SecureRandom().nextBytes(iv);
    Cipher c=Cipher.getInstance("AES/GCM/NoPadding"); c.init(Cipher.ENCRYPT_MODE,new SecretKeySpec(key,"AES"),new GCMParameterSpec(128,iv)); c.updateAAD(MAGIC);
    byte[] ct=c.doFinal(plain);
    ByteArrayOutputStream o=new ByteArrayOutputStream(); o.write(MAGIC); o.write(salt); o.write(iv); o.write(ct); return o.toByteArray(); }

  /** Replaces THIS phone's account with the one in the file. Throws SecurityException("pw") for a wrong password, IllegalArgumentException for a broken file. */
  static void imp(byte[] f,String pw) throws Exception {
    if(f==null||f.length<4+16+12+16) throw new IllegalArgumentException("format");
    for(int i=0;i<4;i++) if(f[i]!=MAGIC[i]) throw new IllegalArgumentException("format");
    byte[] salt=Arrays.copyOfRange(f,4,20), iv=Arrays.copyOfRange(f,20,32), plain;
    try{
      Cipher c=Cipher.getInstance("AES/GCM/NoPadding"); c.init(Cipher.DECRYPT_MODE,new SecretKeySpec(key(pw,salt),"AES"),new GCMParameterSpec(128,iv)); c.updateAAD(MAGIC);
      plain=c.doFinal(f,32,f.length-32);
    }catch(javax.crypto.AEADBadTagException x){ throw new SecurityException("pw"); }
    JSONObject root=new JSONObject(new String(plain,StandardCharsets.UTF_8));
    JSONObject prefs=root.getJSONObject("prefs"), files=root.optJSONObject("files");
    if(!prefs.has("sk")||!prefs.has("sp")||!prefs.has("id")) throw new IllegalArgumentException("format");
    // keep this phone's own passcode settings
    String ps=Store.s("pin_s",""), ph=Store.s("pin_h",""); int pn=Store.i("pin_n",4), pa=Store.i("pin_auto",60);
    SharedPreferences.Editor ed=Store.p.edit(); ed.clear();
    Iterator<String> it=prefs.keys();
    while(it.hasNext()){
      String k=it.next(); if(k.startsWith("pin_")||k.equals("did")||k.startsWith("ds_")||k.startsWith("nx_")) continue;      // passcode / device id / backup key stay local
      JSONArray t=prefs.getJSONArray(k); String ty=t.getString(0);
      switch(ty){
        case "s": ed.putString(k,t.getString(1)); break;
        case "b": ed.putBoolean(k,t.getBoolean(1)); break;
        case "i": ed.putInt(k,t.getInt(1)); break;
        case "l": ed.putLong(k,t.getLong(1)); break;
        case "f": ed.putFloat(k,(float)t.getDouble(1)); break;
        case "S": { JSONArray a=t.getJSONArray(1); java.util.HashSet<String> hs=new java.util.HashSet<>(); for(int i=0;i<a.length();i++) hs.add(a.getString(i)); ed.putStringSet(k,hs); break; }
        default: break; } }
    if(!ph.isEmpty()) ed.putString("pin_s",ps).putString("pin_h",ph).putInt("pin_n",pn).putInt("pin_auto",pa);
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
