package com.mnm.app;
import org.json.JSONObject;
/**
 * The official "Lockq" channel (with the verified badge), shown inside every install.
 * Posts are public, signed with the owner's key and verified with the public key below, so no join handshake
 * and no owner server are needed. Leave SP empty to keep the channel hidden.
 * The matching private key is NOT in the repository: whoever holds it can post as the administration.
 */
public class Official {
  static final String ID="official";
  static final String SERVER="";
  static final String TOPIC="lockq-official-v1";
  /** Owner's public signing key (base64url) = the signing key of the owner's Lockq identity (the "mnm2:<this>:…" link). Only the phone that holds this identity can post. */
  static final String SP="BHKIh2SN5QMrCvlYK1HLzdNNsZ5mk4acm2uWwZC6yQztkn8LS9Be5bRBeXKxPjkPB5SDVwQx8ruGi-6Em47FaBI";

  static String sp(){ return !SP.isEmpty()?SP:Store.s("osp",""); }
  static boolean enabled(){ return false; }   // the old public ntfy.sh channel is not used with the central server
  /** The owner is whoever's own identity key equals SP (no separate key import needed); the old imported-key mode still works too. */
  static boolean identityOwner(){ return enabled()&&sp().equals(Store.sp()); }
  static boolean isOwner(){ return identityOwner()||(enabled()&&sp().equals(Store.s("osp",""))&&!Store.s("osk","").isEmpty()); }
  static String url(){ return SERVER+"/"+TOPIC; }
  static byte[] ctx(String inner){ return Crypto.cat(Crypto.u8("lockq-official|"),Crypto.u8(inner)); }
  static String pack(JSONObject pl) throws Exception {
    String inner=pl.toString();
    byte[] sig=Crypto.sign(identityOwner()?Store.signPriv():Crypto.privFrom(Crypto.unb64(Store.s("osk",""))),ctx(inner));
    return new JSONObject().put("b",inner).put("s",Crypto.b64(sig)).toString(); }
  static JSONObject unpack(String msg) throws Exception {
    JSONObject env=new JSONObject(msg); String inner=env.getString("b");
    if(!Crypto.verify(Crypto.pubFrom(Crypto.unb64(sp())),ctx(inner),Crypto.unb64(env.getString("s")))) throw new SecurityException("sig");
    return new JSONObject(inner); }
}
