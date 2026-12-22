package com.mnm.app;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

/**
 * An unfinished recovery-phrase setup (new account, or an old account getting a phrase), kept in the app's encrypted prefs (rp_state) from
 * the moment the account exists on the server until the person has confirmed the one-time backup codes.
 *
 * Why it is needed: after reg2 the account exists WITHOUT a password. If the app dies before rec_put has been answered, the person could neither
 * sign in (no password) nor register again. With this record the app resumes: it repeats rec_put with the stored session, or, when that session
 * is gone, registers again with the same identity key (the server accepts that only while the account has no password and no recovery record).
 *
 * It holds the values derived from the phrase (lookup, enc, drive), NOT the phrase, and is deleted as soon as the setup is finished or cancelled.
 * Pure Java: no Android classes, unit tested.
 */
final class RecPending {
  static final String PREF="rp_state";
  static final long MAX_AGE_MS=7L*24*3600*1000;
  static final int NONE=0, RETRY_PUT=1, REREGISTER=2;
  private static final String MAGIC="NXRP1";

  final String email, name, uid, tok, lookup;
  final byte[] enc, drive;
  final long version, created;
  final int attempt;
  final boolean migrate, putDone;

  RecPending(String email,String name,String uid,String tok,String lookup,byte[] enc,byte[] drive,long version,int attempt,boolean migrate,boolean putDone,long created){
    this.email=email; this.name=name; this.uid=uid; this.tok=tok; this.lookup=lookup; this.enc=enc; this.drive=drive;
    this.version=version; this.attempt=attempt; this.migrate=migrate; this.putDone=putDone; this.created=created; }

  static RecPending create(String email,String name,String uid,String tok,Recovery.Keys k,boolean migrate,long now){
    return new RecPending(email==null?"":email,name==null?"":name,uid,tok,k.lookupHex,k.encKey(),k.driveKey(),0,0,migrate,false,now); }

  /** Fresh copies of the derived keys (the caller wipes them). */
  Recovery.Keys keys(){ return new Recovery.Keys(lookup,enc.clone(),drive.clone()); }

  /** The version the next rec_put must carry (the server accepts only a growing version; it never accepts less than the one it has). */
  long nextVersion(){ return version+1; }
  /** A put that may already have reached the server, or whose codes were never confirmed, must ask for new backup codes. */
  boolean regen(){ return attempt>0||putDone; }

  RecPending attempted(long ver){ return new RecPending(email,name,uid,tok,lookup,enc,drive,ver,attempt+1,migrate,putDone,created); }
  RecPending done(){ return new RecPending(email,name,uid,tok,lookup,enc,drive,version,attempt,migrate,true,created); }
  RecPending withToken(String t){ return new RecPending(email,name,uid,t,lookup,enc,drive,version,attempt,migrate,putDone,created); }

  boolean expired(long now){ return now-created>MAX_AGE_MS; }

  void wipe(){ java.util.Arrays.fill(enc,(byte)0); java.util.Arrays.fill(drive,(byte)0); }

  /** What to do when the app comes back with this record. sessionRejected: the server answered "session" to the stored token. */
  static int resumeAction(RecPending p,boolean sessionRejected){
    if(p==null) return NONE;
    if(!sessionRejected) return RETRY_PUT;
    return p.migrate?NONE:REREGISTER; }          // an old account has a password: it signs in normally, nothing to re-register

  // ---------------------------------------------------------------- storage format
  String encode(){
    String[] f={email,name,uid,tok,lookup,Recovery.b64u(enc),Recovery.b64u(drive),Long.toString(version),Integer.toString(attempt),migrate?"1":"0",putDone?"1":"0",Long.toString(created)};
    StringBuilder sb=new StringBuilder(MAGIC);
    for(String x:f) sb.append('.').append(Recovery.b64u(x.getBytes(StandardCharsets.UTF_8)));
    return sb.toString(); }

  /** null for anything that is not a well-formed record (never throws). */
  static RecPending decode(String s){
    try{
      if(s==null||!s.startsWith(MAGIC+".")) return null;
      String[] p=s.split("\\.",-1);
      if(p.length!=13) return null;
      String[] f=new String[12];
      for(int i=0;i<12;i++) f[i]=new String(Base64.getUrlDecoder().decode(p[i+1]),StandardCharsets.UTF_8);
      String uid=f[2], tok=f[3], lookup=f[4];
      if(!uid.matches("[0-9a-f]{24}")||tok.isEmpty()||tok.length()>200||!lookup.matches("[0-9a-f]{64}")) return null;
      byte[] enc=Base64.getUrlDecoder().decode(f[5]), drive=Base64.getUrlDecoder().decode(f[6]);
      if(enc.length!=32||drive.length!=32) return null;
      long version=Long.parseLong(f[7]); int attempt=Integer.parseInt(f[8]); long created=Long.parseLong(f[11]);
      if(version<0||version>1000000||attempt<0||attempt>1000||created<0) return null;
      if(!f[9].equals("0")&&!f[9].equals("1")) return null;
      if(!f[10].equals("0")&&!f[10].equals("1")) return null;
      return new RecPending(f[0],f[1],uid,tok,lookup,enc,drive,version,attempt,f[9].equals("1"),f[10].equals("1"),created);
    }catch(RuntimeException e){ return null; } }
}
