package com.mnm.app;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.security.SecureRandom;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Encryption at rest for everything Lockq keeps in its settings file: identity and ratchet keys, sessions, contacts, messages, outbox, relay credentials.
 * A random 256-bit data key (DEK) encrypts every string value with AES-256-GCM (the preference name is bound in as associated data, so values cannot be swapped).
 * The DEK itself is wrapped by a non-exportable key in the Android Keystore (hardware-backed / StrongBox where the phone has it) and is unwrapped once at start.
 * Values written by older versions in plain text are encrypted on first start. Non-string values (flags, counters, timestamps) are left as they are.
 */
public class SecurePrefs implements SharedPreferences {
  static final String PFX="e1:", ALIAS="lockq_kek";
  static final java.util.Set<String> PLAIN=new java.util.HashSet<>(java.util.Arrays.asList("lang"));   // read by BaseAct before Store exists
  static volatile boolean hardware;                                                                       // true = data key is wrapped by Android Keystore (StrongBox where available)
  final SharedPreferences sp; final SecretKey dek; static final SecureRandom RNG=new SecureRandom();

  SecurePrefs(Context c,SharedPreferences sp){
    this.sp=sp; this.dek=new SecretKeySpec(loadDek(c),"AES"); migrate(); }

  // ---------- data key, wrapped by the Keystore (fail closed: no plaintext fallback key) ----------
  static byte[] loadDek(Context c){
    SharedPreferences v=c.getSharedPreferences("lockq_vault",0);
    String w=v.getString("dek",null);
    String legacy=v.getString("dek_sw",null);   // old insecure fallback key: migrate it under the Keystore, never write it again
    try{
      SecretKey kek=kek();
      if(w!=null){
        byte[] b=Base64.decode(w,Base64.NO_WRAP);
        Cipher ci=Cipher.getInstance("AES/GCM/NoPadding"); ci.init(Cipher.DECRYPT_MODE,kek,new GCMParameterSpec(128,b,0,12));
        byte[] d=ci.doFinal(b,12,b.length-12);
        if(legacy!=null) v.edit().remove("dek_sw").commit();
        hardware=true; return d;
      }
      byte[] d;
      if(legacy!=null){ d=Base64.decode(legacy,Base64.NO_WRAP); if(d.length!=32) throw new IllegalStateException("bad legacy key"); }
      else { d=new byte[32]; RNG.nextBytes(d); }
      Cipher ci=Cipher.getInstance("AES/GCM/NoPadding"); ci.init(Cipher.ENCRYPT_MODE,kek); byte[] iv=ci.getIV(), ct=ci.doFinal(d);
      byte[] o=new byte[iv.length+ct.length]; System.arraycopy(iv,0,o,0,iv.length); System.arraycopy(ct,0,o,iv.length,ct.length);
      if(!v.edit().putString("dek",Base64.encodeToString(o,Base64.NO_WRAP)).remove("dek_sw").commit())
        throw new IllegalStateException("vault write failed");
      hardware=true; return d;
    }catch(IllegalStateException e){ throw e; }
    catch(Exception e){
      // Never fall back to a key stored in plain app preferences: an existing wrapped key must stay untouched.
      throw new IllegalStateException("keystore key unavailable; stored data kept untouched",e); } }
  static SecretKey kek() throws Exception {
    KeyStore ks=KeyStore.getInstance("AndroidKeyStore"); ks.load(null);
    if(ks.containsAlias(ALIAS)) return (SecretKey)ks.getKey(ALIAS,null);
    if(Build.VERSION.SDK_INT>=28){
      try{ return createKek(true); }catch(Exception e){ if(ks.containsAlias(ALIAS)) return (SecretKey)ks.getKey(ALIAS,null); }
      ks.load(null);
      if(ks.containsAlias(ALIAS)) return (SecretKey)ks.getKey(ALIAS,null);
    }
    return createKek(false); }
  static SecretKey createKek(boolean strongBox) throws Exception {
    KeyGenerator g=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore");
    KeyGenParameterSpec.Builder b=new KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT)
      .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256);
    if(strongBox) b.setIsStrongBoxBacked(true);
    g.init(b.build());
    return g.generateKey(); }

  // ---------- value encryption ----------
  String enc(String k,String v){
    if(v==null||PLAIN.contains(k)) return v;
    try{
      byte[] iv=new byte[12]; RNG.nextBytes(iv);
      Cipher c=Cipher.getInstance("AES/GCM/NoPadding"); c.init(Cipher.ENCRYPT_MODE,dek,new GCMParameterSpec(128,iv)); c.updateAAD(k.getBytes(StandardCharsets.UTF_8));
      byte[] ct=c.doFinal(v.getBytes(StandardCharsets.UTF_8)); byte[] o=new byte[12+ct.length]; System.arraycopy(iv,0,o,0,12); System.arraycopy(ct,0,o,12,ct.length);
      return PFX+Base64.encodeToString(o,Base64.NO_WRAP);
    }catch(Exception e){ throw new RuntimeException("encrypt",e); } }
  String dec(String k,String v,String def){
    if(v==null) return def;
    if(!v.startsWith(PFX)) return v;                      // plain value from an old version (migrated at start)
    try{
      byte[] b=Base64.decode(v.substring(PFX.length()),Base64.NO_WRAP);
      Cipher c=Cipher.getInstance("AES/GCM/NoPadding"); c.init(Cipher.DECRYPT_MODE,dek,new GCMParameterSpec(128,b,0,12)); c.updateAAD(k.getBytes(StandardCharsets.UTF_8));
      return new String(c.doFinal(b,12,b.length-12),StandardCharsets.UTF_8);
    }catch(Exception e){ return def; } }
  void migrate(){
    try{
      Editor e=sp.edit(); boolean any=false;
      for(Map.Entry<String,?> x:sp.getAll().entrySet()){
        Object o=x.getValue();
        if(o instanceof String&&!((String)o).startsWith(PFX)&&!PLAIN.contains(x.getKey())){ e.putString(x.getKey(),enc(x.getKey(),(String)o)); any=true; } }
      if(any&&!e.commit()) throw new IllegalStateException("vault migration failed");
    }catch(IllegalStateException e){ throw e; }
    catch(Exception ex){ throw new IllegalStateException("vault migration failed",ex); } }

  // ---------- SharedPreferences ----------
  @Override public Map<String,?> getAll(){
    Map<String,Object> m=new HashMap<>();
    for(Map.Entry<String,?> x:sp.getAll().entrySet()){ Object o=x.getValue(); m.put(x.getKey(),o instanceof String?dec(x.getKey(),(String)o,null):o); }
    return m; }
  @Override public String getString(String k,String d){ return dec(k,sp.getString(k,null),d); }
  @Override public Set<String> getStringSet(String k,Set<String> d){ return sp.getStringSet(k,d); }
  @Override public int getInt(String k,int d){ return sp.getInt(k,d); }
  @Override public long getLong(String k,long d){ return sp.getLong(k,d); }
  @Override public float getFloat(String k,float d){ return sp.getFloat(k,d); }
  @Override public boolean getBoolean(String k,boolean d){ return sp.getBoolean(k,d); }
  @Override public boolean contains(String k){ return sp.contains(k); }
  @Override public Editor edit(){ return new Ed(sp.edit()); }
  @Override public void registerOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener l){ sp.registerOnSharedPreferenceChangeListener(l); }
  @Override public void unregisterOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener l){ sp.unregisterOnSharedPreferenceChangeListener(l); }

  class Ed implements Editor {
    final Editor e; Ed(Editor e){ this.e=e; }
    @Override public Editor putString(String k,String v){ e.putString(k,enc(k,v)); return this; }
    @Override public Editor putStringSet(String k,Set<String> v){ e.putStringSet(k,v); return this; }
    @Override public Editor putInt(String k,int v){ e.putInt(k,v); return this; }
    @Override public Editor putLong(String k,long v){ e.putLong(k,v); return this; }
    @Override public Editor putFloat(String k,float v){ e.putFloat(k,v); return this; }
    @Override public Editor putBoolean(String k,boolean v){ e.putBoolean(k,v); return this; }
    @Override public Editor remove(String k){ e.remove(k); return this; }
    @Override public Editor clear(){ e.clear(); return this; }
    @Override public boolean commit(){ return e.commit(); }
    @Override public void apply(){ e.apply(); }
  }
}
