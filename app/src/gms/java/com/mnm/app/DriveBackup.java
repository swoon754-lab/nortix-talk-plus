package com.mnm.app;
import android.accounts.Account;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.util.Base64;
import com.google.android.gms.auth.GoogleAuthUtil;
import com.google.android.gms.auth.api.signin.GoogleSignIn;
import com.google.android.gms.auth.api.signin.GoogleSignInAccount;
import com.google.android.gms.auth.api.signin.GoogleSignInClient;
import com.google.android.gms.auth.api.signin.GoogleSignInOptions;
import com.google.android.gms.common.api.Scope;
import com.google.android.gms.tasks.Task;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/**
 * Backup to the person's own Google Drive (hidden "appDataFolder": the app sees only its own file, the user's other files are not touched).
 * The file is the same encrypted file as a manual transfer (Transfer.exportKey: AES-256-GCM, key = PBKDF2(password, salt)).
 * Google only ever sees ciphertext. The password itself is not stored: the derived key is kept in the encrypted prefs (nx_bkkey / nx_bksalt),
 * so every new message can trigger an up-to-date backup (touch(): at most one upload per 30 s, at the latest after 5 minutes of constant writing).
 * Ratchet sessions are not part of the backup: the new phone starts fresh sessions with the contacts.
 * Not included: photos / voice / video files (only chats, contacts, keys, settings, avatars).
 */
final class DriveBackup {
  private DriveBackup(){}
  static final String SCOPE="https://www.googleapis.com/auth/drive.appdata";
  static final String NAME="nortix-backup.bin";
  static final int MAX=20*1024*1024;
  private static final ScheduledExecutorService EX=Executors.newSingleThreadScheduledExecutor();
  private static ScheduledFuture<?> pending; private static long firstTouch=0; private static final Object LOCK=new Object();

  // ---------------- state ----------------
  static boolean supported(){ return true; }
  static String account(){ return Store.p==null?"":Store.s("nx_gacc",""); }
  static boolean enabled(){ return Store.p!=null&&!account().isEmpty()&&!Store.s("nx_bkkey","").isEmpty(); }
  static long lastOk(){ return Store.p==null?0:Store.p.getLong("nx_bkts",0); }
  static void setAccount(String email){ Store.p.edit().putString("nx_gacc",email).commit(); }
  static void clear(){ Store.p.edit().remove("nx_gacc").remove("nx_bkkey").remove("nx_bksalt").remove("nx_bkts").remove("nx_bkpend").commit(); }
  static boolean pending(){ return Store.p!=null&&Store.p.getBoolean("nx_bkpend",false); }
  /** A migrated key must be uploaded once; if that upload failed before, try again when the app starts. */
  static void resume(){ if(pending()&&enabled()) nowAsync(); }

  /** The password is only known at login: derive the backup key now and keep the key (not the password). */
  static void setKey(String pw) throws Exception {
    byte[] salt=new byte[16]; new SecureRandom().nextBytes(salt);
    byte[] k=Transfer.key(pw,salt);
    Store.p.edit().putString("nx_bksalt",Base64.encodeToString(salt,Base64.NO_WRAP)).putString("nx_bkkey",Base64.encodeToString(k,Base64.NO_WRAP)).remove("nx_bkpend").commit(); }

  /** Recovery-phrase accounts: the backup key is derived from the phrase (Recovery.Keys.driveKey), not from a password. */
  static void setRawKey(byte[] k) throws Exception {
    if(k==null||k.length!=32) throw new IllegalArgumentException("key");
    byte[] salt=new byte[16]; new SecureRandom().nextBytes(salt);
    Store.p.edit().putString("nx_bksalt",Base64.encodeToString(salt,Base64.NO_WRAP)).putString("nx_bkkey",Base64.encodeToString(k,Base64.NO_WRAP)).commit();
    if(!account().isEmpty()) Store.p.edit().putBoolean("nx_bkpend",true).commit(); }

  // ---------------- choose the Google account ----------------
  static GoogleSignInClient client(Context c){
    GoogleSignInOptions o=new GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN).requestEmail().requestScopes(new Scope(SCOPE)).build();
    return GoogleSignIn.getClient(c,o); }
  /** Opens the account chooser (signs out first, so the person can pick another account than the last one). */
  static void choose(final Activity a,final androidx.activity.result.ActivityResultLauncher<Intent> l){
    final GoogleSignInClient cl=client(a);
    cl.signOut().addOnCompleteListener(t -> l.launch(cl.getSignInIntent())); }
  /** The chooser's result -> the e-mail of the chosen Google account, or null if cancelled / the Drive permission was refused. */
  static volatile String lastErr="";
  static String accountFrom(Intent data){
    lastErr="";
    try{ Task<GoogleSignInAccount> t=GoogleSignIn.getSignedInAccountFromIntent(data); GoogleSignInAccount g=t.getResult(com.google.android.gms.common.api.ApiException.class);
      if(g==null||g.getEmail()==null){ lastErr="no account"; return null; }
      if(!GoogleSignIn.hasPermissions(g,new Scope(SCOPE))){ lastErr="drive.appdata not granted"; return null; }
      return g.getEmail();
    }catch(com.google.android.gms.common.api.ApiException e){
      lastErr="code "+e.getStatusCode()+(e.getStatusCode()==10?" (DEVELOPER_ERROR: SHA-1 / package not registered)":e.getStatusCode()==12501?" (cancelled)":"");
      return null;
    }catch(Exception e){ lastErr=String.valueOf(e); return null; } }

  // ---------------- automatic upload ----------------
  /** Called after every stored message. */
  static void touch(){
    if(!enabled()) return;
    synchronized(LOCK){
      long now=System.currentTimeMillis();
      if(pending!=null&&!pending.isDone()){ if(now-firstTouch>300000) return; pending.cancel(false); } else firstTouch=now;
      pending=EX.schedule(() -> { try{ upload(); }catch(Exception e){ retry(); } },30,TimeUnit.SECONDS); } }
  private static void retry(){ synchronized(LOCK){ if(pending==null||pending.isDone()) pending=EX.schedule(() -> { try{ upload(); }catch(Exception e){} },300,TimeUnit.SECONDS); } }
  static void nowAsync(){ if(!enabled()) return; EX.execute(() -> { try{ upload(); }catch(Exception e){ retry(); } }); }

  /** Builds the encrypted file and writes it into the Drive app folder (updates the file when it exists). */
  static synchronized void upload() throws Exception {
    if(!enabled()) return;
    byte[] salt=Base64.decode(Store.s("nx_bksalt",""),Base64.NO_WRAP), key=Base64.decode(Store.s("nx_bkkey",""),Base64.NO_WRAP);
    byte[] bk=Transfer.exportKey(key,salt,true);
    if(bk.length>MAX) throw new java.io.IOException("too big");
    String tok=token(account());
    String id=findId(tok);
    if(id==null){
      String b="nxb"+Long.toHexString(System.nanoTime());
      ByteArrayOutputStream o=new ByteArrayOutputStream();
      o.write(("--"+b+"\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n"+new JSONObject().put("name",NAME).put("parents",new JSONArray().put("appDataFolder")).toString()+"\r\n--"+b+"\r\nContent-Type: application/octet-stream\r\n\r\n").getBytes(StandardCharsets.UTF_8));
      o.write(bk); o.write(("\r\n--"+b+"--").getBytes(StandardCharsets.UTF_8));
      http("POST","https://www.googleapis.com/upload/drive/v3/files?uploadType=multipart",tok,"multipart/related; boundary="+b,o.toByteArray(),null);
    } else {
      // HttpURLConnection has no PATCH: Google accepts the override header on POST
      http("POST","https://www.googleapis.com/upload/drive/v3/files/"+id+"?uploadType=media",tok,"application/octet-stream",bk,"PATCH"); }
    Store.p.edit().putLong("nx_bkts",System.currentTimeMillis()).remove("nx_bkpend").apply(); }

  /** The backup file of this Google account, or null when there is none. Blocking: call from a background thread. */
  static byte[] download(String email) throws Exception {
    String tok=token(email); String id=findId(tok); if(id==null) return null;
    return http("GET","https://www.googleapis.com/drive/v3/files/"+id+"?alt=media",tok,null,null,null); }

  // ---------------- Drive REST (no libraries) ----------------
  static String token(String email) throws Exception {
    Context c=Store.ctx;
    return GoogleAuthUtil.getToken(c,new Account(email,"com.google"),"oauth2:"+SCOPE); }

  static String findId(String tok) throws Exception {
    String q=URLEncoder.encode("name='"+NAME+"'","UTF-8");
    byte[] r=http("GET","https://www.googleapis.com/drive/v3/files?spaces=appDataFolder&fields=files(id)&pageSize=1&q="+q,tok,null,null,null);
    JSONArray f=new JSONObject(new String(r,StandardCharsets.UTF_8)).optJSONArray("files");
    return f==null||f.length()==0?null:f.getJSONObject(0).getString("id"); }

  static byte[] http(String method,String url,String tok,String ctype,byte[] body,String override) throws Exception {
    HttpURLConnection h=(HttpURLConnection)new URL(url).openConnection();
    h.setRequestMethod(method); h.setConnectTimeout(20000); h.setReadTimeout(120000);
    h.setRequestProperty("Authorization","Bearer "+tok);
    if(override!=null) h.setRequestProperty("X-HTTP-Method-Override",override);
    if(body!=null){ h.setDoOutput(true); h.setRequestProperty("Content-Type",ctype); h.setFixedLengthStreamingMode(body.length); OutputStream o=h.getOutputStream(); o.write(body); o.close(); }
    int code=h.getResponseCode();
    if(code==401){ try{ GoogleAuthUtil.invalidateToken(Store.ctx,tok); }catch(Exception e){} throw new java.io.IOException("auth"); }
    if(code/100!=2) throw new java.io.IOException("http "+code);
    InputStream in=h.getInputStream(); ByteArrayOutputStream o=new ByteArrayOutputStream(); byte[] b=new byte[16384]; int n;
    while((n=in.read(b))>0){ o.write(b,0,n); if(o.size()>MAX+4096) throw new java.io.IOException("too big"); }
    in.close(); return o.toByteArray(); }
}
