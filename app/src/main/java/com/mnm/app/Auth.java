package com.mnm.app;
import android.content.Context;
import android.content.Intent;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/** Account / session state: e-mail + password + code sent to that e-mail -> a session token kept in the encrypted prefs. */
final class Auth {
  private Auth(){}
  static boolean changingEmail=false;                 // suppress "session lost" while the account is re-created
  static String token(){ return Store.p==null?"":Store.s("nx_tok",""); }
  static boolean loggedIn(){ return !token().isEmpty(); }
  static void setToken(String t){ Store.p.edit().putString("nx_tok",t).commit(); }

  /** The password never leaves the phone as typed: the server gets PBKDF2(password, "nx-auth|e-mail"). */
  static String pwk(String email,String pw) throws Exception {
    return Crypto.b64(Kdf.pbkdf2(pw,("nx-auth|"+email.trim().toLowerCase(java.util.Locale.ROOT)).getBytes(StandardCharsets.UTF_8),100000,32)); }

  /** Same value the server computes (nortix_util:email_hash): people are found by the hash of an e-mail address. */
  static String emailHash(String email) throws Exception {
    return Crypto.hex(MessageDigest.getInstance("SHA-256").digest(("nx-email|"+email.trim().toLowerCase(java.util.Locale.ROOT)).getBytes(StandardCharsets.UTF_8)),32); }

  static void openLogin(){
    try{ Context c=Store.ctx; c.startActivity(new Intent(c,LoginActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TASK)); }catch(Exception e){} }

  /** The server says this session does not exist (any more): erase local state and ask for a new login. */
  static void sessionLost(){ if(changingEmail) return; try{ Store.reset(); Net.kick(); }catch(Exception e){} openLogin(); }
  /** The account was opened on another phone. Keys / ratchets live on ONE phone, so this one signs out. */
  static void kicked(){ sessionLost(); }

  /** Manual logout from Settings. */
  static void logout(){
    new Thread(() -> { try{ Conn.call(new org.json.JSONObject().put("op","logout"),8000); }catch(Exception e){}
      try{ Store.reset(); Net.kick(); }catch(Exception e){} openLogin(); }).start(); }
}
