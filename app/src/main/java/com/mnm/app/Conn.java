package com.mnm.app;
import android.util.Base64;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.*;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;
import javax.net.ssl.*;

/**
 * ONE persistent TLS/TCP connection to the Nortix server (like WhatsApp / Signal / Viber).
 * Frames: 4-byte big-endian length + UTF-8 JSON. The server certificate is pinned (SHA-256 of its public key, BuildConfig.NORTIX_PIN),
 * so a self-signed certificate on a home server is enough and no CA / domain name is trusted.
 * Server pushes {"op":"msg","seq":n,"wire":"..."} (an end-to-end encrypted blob; answered with "ack" after it was handled).
 */
final class Conn {
  private Conn(){}
  static final int MAXF=26*1024*1024;
  static volatile OutputStream out; static volatile Socket sock; static volatile boolean authed; static volatile int connFails;
  static volatile String mySessId="";
  static final List<JSONObject> loginAlerts=java.util.Collections.synchronizedList(new ArrayList<JSONObject>());
  static List<JSONObject> getAlerts(){ synchronized(loginAlerts){ return new ArrayList<>(loginAlerts); } }
  static JSONObject topAlert(){ synchronized(loginAlerts){ return loginAlerts.isEmpty()?null:loginAlerts.get(0); } }
  static void setAlerts(JSONArray a){
    synchronized(loginAlerts){
      loginAlerts.clear();
      if(a!=null) for(int i=0;i<a.length();i++){ JSONObject o=a.optJSONObject(i); if(o!=null) loginAlerts.add(o); }
    } }
  static boolean isOtherAlertSession(JSONObject a){
    if(a==null) return false; String sid=a.optString("sess_id","");
    return !sid.isEmpty()&&!mySessId.isEmpty()&&!sid.equals(mySessId); }
  static void ackAlert(final String id){
    synchronized(loginAlerts){
      if("all".equals(id)) loginAlerts.clear();
      else for(int i=loginAlerts.size()-1;i>=0;i--) if(id.equals(loginAlerts.get(i).optString("id"))) loginAlerts.remove(i);
    }
    Net.ping(Net.openChat==null?"":Net.openChat);
    new Thread(() -> { try{ call(new JSONObject().put("op","alert_ack").put("id",id),8000); }catch(Exception e){} }).start(); }
  static boolean terminateAlertSession(JSONObject a){
    if(a==null) return false;
    String sid=a.optString("sess_id",""), aid=a.optString("id","");
    if(sid.isEmpty()||sid.equals(mySessId)) return false;
    try{
      JSONObject r=call(new JSONObject().put("op","sess_del").put("id",sid),10000);
      if(r!=null&&r.optBoolean("ok")){
        if(!aid.isEmpty()) ackAlert(aid);
        return true;
      }
    }catch(Exception e){}
    return false; }
  static final AtomicLong rids=new AtomicLong(10);
  static final ConcurrentHashMap<Long,BlockingQueue<JSONObject>> waits=new ConcurrentHashMap<>();
  /** Incoming messages are handled one by one, in order (Double Ratchet needs the order), but never on the socket-reading thread. */
  static final ExecutorService rx=Executors.newSingleThreadExecutor();
  static Thread loop;

  // ---------------- TLS with a pinned public key ----------------
  static SSLSocketFactory factory() throws Exception {
    final List<byte[]> pins=new ArrayList<>();
    for(String ps:BuildConfig.NORTIX_PIN.split(",")){ ps=ps.trim(); if(!ps.isEmpty()) pins.add(Base64.decode(ps,Base64.DEFAULT)); }   // several pins allowed: current + backup key
    TrustManager tm=new X509TrustManager(){
      public void checkClientTrusted(X509Certificate[] c,String a) throws CertificateException { throw new CertificateException("client"); }
      public void checkServerTrusted(X509Certificate[] c,String a) throws CertificateException {
        try{ if(c==null||c.length==0) throw new CertificateException("empty");
          c[0].checkValidity();
          byte[] d=MessageDigest.getInstance("SHA-256").digest(c[0].getPublicKey().getEncoded());
          boolean okPin=false; for(byte[] pin:pins) if(MessageDigest.isEqual(pin,d)) okPin=true;
          if(!okPin) throw new CertificateException("pin");
        }catch(CertificateException e){ throw e; }catch(Exception e){ throw new CertificateException(e); } }
      public X509Certificate[] getAcceptedIssuers(){ return new X509Certificate[0]; } };
    SSLContext ctx=SSLContext.getInstance("TLS"); ctx.init(null,new TrustManager[]{tm},new SecureRandom()); return ctx.getSocketFactory(); }

  static String ip4(int a,int b,int c,int d){
    try{ return InetAddress.getByAddress(new byte[]{(byte)a,(byte)b,(byte)c,(byte)d}).getHostAddress(); }catch(Exception e){ return ""; } }
  static final String[] HOSTS={BuildConfig.NORTIX_HOST};
  static Socket open() throws Exception {
    Exception last=null;
    for(String h:HOSTS){
      if(h==null||h.isEmpty()) continue;
      Socket raw=new Socket();
      try{
        raw.setTcpNoDelay(true); raw.setKeepAlive(true);
        raw.connect(new InetSocketAddress(h,BuildConfig.NORTIX_PORT),6000);
        raw.setSoTimeout(15000);
        SSLSocket s=(SSLSocket)factory().createSocket(raw,h,BuildConfig.NORTIX_PORT,true);
        java.util.List<String> ok=new java.util.ArrayList<>();
        for(String p:s.getSupportedProtocols()) if(p.equals("TLSv1.3")||p.equals("TLSv1.2")) ok.add(p);
        if(!ok.isEmpty()) s.setEnabledProtocols(ok.toArray(new String[0]));
        s.startHandshake(); return s;
      }catch(Exception e){ last=e; try{ raw.close(); }catch(Exception x){} }
    }
    throw last!=null?last:new IOException("connect"); }

  static void writeFrame(OutputStream o,JSONObject j) throws IOException {
    byte[] b=j.toString().getBytes("UTF-8");
    byte[] h={(byte)(b.length>>>24),(byte)(b.length>>>16),(byte)(b.length>>>8),(byte)b.length};
    synchronized(o){ o.write(h); o.write(b); o.flush(); } }
  static JSONObject readFrame(DataInputStream in) throws Exception {
    int n=in.readInt(); if(n<=0||n>MAXF) throw new IOException("frame");
    byte[] b=new byte[n]; in.readFully(b); return new JSONObject(new String(b,"UTF-8")); }

  // ---------------- one-shot request on its own socket (login / registration, before there is a session) ----------------
  static JSONObject rpc(JSONObject req) throws Exception {
    Socket s=open();
    try{
      s.setSoTimeout(40000);
      OutputStream o=new BufferedOutputStream(s.getOutputStream()); DataInputStream in=new DataInputStream(new BufferedInputStream(s.getInputStream()));
      req.put("rid",1); writeFrame(o,req);
      while(true){ JSONObject r=readFrame(in); if(r.optLong("rid",-1)==1) return r; }
    } finally { try{ s.close(); }catch(Exception e){} } }

  /** One-shot request on its own socket AFTER authenticating with the given session token (used before the token is stored, e.g. to reset an account). */
  static JSONObject rpcAs(String token,JSONObject req) throws Exception {
    Socket s=open();
    try{
      s.setSoTimeout(40000);
      OutputStream o=new BufferedOutputStream(s.getOutputStream()); DataInputStream in=new DataInputStream(new BufferedInputStream(s.getInputStream()));
      writeFrame(o,new JSONObject().put("op","auth").put("rid",1).put("token",token));
      JSONObject a; do{ a=readFrame(in); }while(a.optLong("rid",-1)!=1);
      if(!a.optBoolean("ok")) return a;
      req.put("rid",2); writeFrame(o,req);
      while(true){ JSONObject r=readFrame(in); if(r.optLong("rid",-1)==2) return r; }
    } finally { try{ s.close(); }catch(Exception e){} } }

  // ---------------- the persistent connection ----------------
  static synchronized void ensure(){
    if(!Auth.loggedIn()) return;
    if(loop!=null&&loop.isAlive()) return;
    loop=new Thread(Conn::run,"nx-conn"); loop.setDaemon(true); loop.start(); }

  /** Network changed or settings changed: drop the socket, the loop reconnects at once. */
  static void kick(){ Socket s=sock; if(s!=null) try{ s.close(); }catch(Exception e){} ensure(); }

  static void run(){
    int fails=0;
    while(Auth.loggedIn()){
      Socket s=null;
      try{
        s=open(); s.setSoTimeout(100000); sock=s;
        DataInputStream in=new DataInputStream(new BufferedInputStream(s.getInputStream(),32768));
        OutputStream o=new BufferedOutputStream(s.getOutputStream(),32768);
        JSONObject authReq=new JSONObject().put("op","auth").put("rid",1).put("token",Auth.token());
        if(Store.isLinked()&&!Store.s("dev_cert","").isEmpty()){
          long ts=System.currentTimeMillis();
          byte[] sig=Crypto.sign(Store.signPriv(),Crypto.u8("nx-devauth|"+Store.devId()+"|"+ts));
          authReq.put("did",Store.devId()).put("ts",ts).put("sig",Crypto.b64(sig));
        }
        writeFrame(o,authReq);
        JSONObject r=readFrame(in);
        if(!r.optBoolean("ok")){
          if("session".equals(r.optString("err"))){ mySessId=""; setAlerts(null); Auth.sessionLost(); return; }
          throw new IOException("auth"); }
        mySessId=r.optString("sess_id","");
        try{ Store.p.edit().putBoolean("twofa",r.optBoolean("twofa",true)).putLong("tfa_off",r.optLong("twofa_off",0)).apply(); }catch(Throwable t){}
        setAlerts(r.optJSONArray("alerts"));
        out=o; authed=true; connFails=0; Net.connected=true; fails=0; LanMesh.updateBinding(); Net.ping(Net.openChat==null?"":Net.openChat);
        startPinger(s);
        if(Store.isLinked()&&Store.s("dev_cert","").isEmpty()) startLinkPoll(s);
        else if(!Store.isLinked()) sendCardAsync();
        new Thread(Net::flush).start();
        while(true) dispatch(readFrame(in));
      }catch(Exception e){}
      authed=false; out=null; Net.connected=false; sock=null; connFails++; LanMesh.updateBinding();
      for(BlockingQueue<JSONObject> q:waits.values()) q.offer(new JSONObject());      // wake up callers: the link is gone
      if(s!=null) try{ s.close(); }catch(Exception e){}
      Net.ping(Net.openChat==null?"":Net.openChat);
      fails=Math.min(fails+1,6);
      try{ Thread.sleep(Math.min(6000L,150L<<fails)); }catch(Exception x){}
    }
    synchronized(Conn.class){ loop=null; } }

  static void startPinger(final Socket s){
    Thread t=new Thread(() -> { try{ while(sock==s&&authed){ Thread.sleep(30000);
        OutputStream o=out; if(o==null||sock!=s) return; writeFrame(o,new JSONObject().put("op","ping").put("rid",rids.getAndIncrement())); } }catch(Exception e){ try{ s.close(); }catch(Exception x){} } });
    t.setDaemon(true); t.start(); }

  static void startLinkPoll(final Socket s){
    Thread t=new Thread(() -> {
      try{
        for(int i=0;i<20&&sock==s&&authed&&Store.s("dev_cert","").isEmpty();i++){
          JSONObject r=call(new JSONObject().put("op","dev_req").put("did",Store.devId()).put("sp",Store.sp())
            .put("dh",Crypto.b64(Store.dhPub())).put("dt",Store.dhTs()).put("name",DevSec.devName()),15000);
          if(r!=null&&(r.optBoolean("ok")||"idtaken".equals(r.optString("err")))) break;
          Thread.sleep(2000);
        }
        while(sock==s&&authed&&Store.s("dev_cert","").isEmpty()){
          Thread.sleep(3000);
          JSONObject st=call(new JSONObject().put("op","dev_status").put("did",Store.devId()),15000);
          if(st!=null&&st.optBoolean("ok")&&"added".equals(st.optString("state"))){
            String asp=st.optString("asp",""), cert=st.optString("cert",""); long cts=st.optLong("ts",0);
            if(Devices.certOk(Store.accountId(),asp,Store.devId(),Store.sp(),Crypto.b64(Store.dhPub()),Store.dhTs(),cts,cert)){
              Store.ps("acc_sp",asp); Store.ps("dev_cert",cert); Store.p.edit().putLong("dev_cts",cts).commit();
              if(!st.optString("name","").isEmpty()) Store.setName(st.optString("name"));
              kick(); return;
            }
          }
        }
      }catch(Exception e){}
    });
    t.setDaemon(true); t.start(); }

  static void dispatch(JSONObject m){
    String op=m.optString("op","");
    if(op.equals("msg")){
      final String wire=m.optString("wire"); final long seq=m.optLong("seq");
      rx.execute(() -> { try{ Net.handle(wire); }catch(Throwable t){} ack(seq); });
    } else if(op.equals("kicked")){ Auth.kicked();
    } else if(op.equals("dev_req")||op.equals("dev_added")){ Devices.onPush(m);
    } else if(op.equals("login_alert")){
      JSONObject a=m.optJSONObject("alert");
      if(a!=null){
        synchronized(loginAlerts){
          String aid=a.optString("id","");
          for(int i=loginAlerts.size()-1;i>=0;i--) if(aid.equals(loginAlerts.get(i).optString("id"))) loginAlerts.remove(i);
          loginAlerts.add(0,a);
        }
        Net.ping(Net.openChat==null?"":Net.openChat);
      }
    } else if(op.equals("twofa_off")){
      final long dl=m.optLong("deadline",0); final String st=m.optString("status","");
      try{ if(Store.p!=null) Store.p.edit().putLong("tfa_off",dl).apply(); }catch(Throwable t){}
      if(Store.ctx!=null) new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> {
        String msg="scheduled".equals(st)?Tx.s(Store.ctx,"2FA вимкнеться через 7 днів (можна скасувати в налаштуваннях).","2FA will turn off in 7 days (cancel in Settings).")
          :"cancelled".equals(st)?Tx.s(Store.ctx,"Вимкнення 2FA скасовано.","2FA disable cancelled.")
          :"off".equals(st)?Tx.s(Store.ctx,"2FA вимкнено.","2FA is now off."):"";
        if(!msg.isEmpty()) android.widget.Toast.makeText(Store.ctx,msg,android.widget.Toast.LENGTH_LONG).show(); });
    } else {
      long rid=m.optLong("rid",-1); BlockingQueue<JSONObject> q=waits.get(rid); if(q!=null) q.offer(m); } }

  static void ack(long seq){
    try{ OutputStream o=out; if(o!=null) writeFrame(o,new JSONObject().put("op","ack").put("seqs",new JSONArray().put(seq))); }catch(Exception e){} }

  static boolean awaitReady(int ms){
    if(authed) return true;
    ensure();
    if(!Net.online()||!Mesh.conns.isEmpty()||connFails>0) return authed;
    long end=System.currentTimeMillis()+Math.min(ms,1500);
    while(!authed&&System.currentTimeMillis()<end){ try{ Thread.sleep(80); }catch(Exception e){ return false; } }
    return authed; }

  /** Request / response over the persistent connection. Returns null on timeout / no connection. */
  static JSONObject call(JSONObject req,int timeoutMs){
    if(!awaitReady(Math.min(timeoutMs,10000))) return null;
    OutputStream o=out; if(o==null) return null;
    long id=rids.getAndIncrement(); BlockingQueue<JSONObject> q=new ArrayBlockingQueue<>(2); waits.put(id,q);
    try{ req.put("rid",id); writeFrame(o,req);
      JSONObject r=q.poll(timeoutMs,TimeUnit.MILLISECONDS);
      if(r==null){ kick(); return null; }
      return !r.has("ok")?null:r;
    }catch(Exception e){ kick(); return null; }
    finally{ waits.remove(id); } }

  // ---------------- API used by Net ----------------
  /** True = the server has accepted it (stored or delivered). False = try again later (outbox). */
  static boolean send(String peer,String wire){
    try{
      JSONObject r;
      if(peer.equals(Net.DIR_TOPIC)||peer.equals(Net.PEOPLE_TOPIC)) r=call(new JSONObject().put("op","board_put").put("topic",peer).put("wire",wire),8000);
      else r=call(new JSONObject().put("op","send").put("to",peer).put("wire",wire),8000);
      if(r==null) return false;
      if(r.optBoolean("ok")) return true;
      String e=r.optString("err"); return e.equals("bad");        // a refused (malformed / too big) message is dropped, never retried forever
    }catch(Exception e){ return false; } }

  static List<String> board(String topic){
    List<String> l=new ArrayList<>();
    try{ JSONObject r=call(new JSONObject().put("op","board_get").put("topic",topic),30000);
      if(r!=null&&r.optBoolean("ok")){ JSONArray a=r.optJSONArray("items"); if(a!=null) for(int i=0;i<a.length();i++) l.add(a.getString(i)); }
    }catch(Exception e){}
    return l; }

  static String blobInit(long size) throws IOException {
    try{
      JSONObject r=call(new JSONObject().put("op","blob_init").put("size",size),30000);
      if(r==null||!r.optBoolean("ok")) throw new IOException(r!=null&&"quota".equals(r.optString("err"))?"quota":"upload");
      return r.getString("bid");
    }catch(IOException e){ throw e; }catch(Exception e){ throw new IOException("upload"); } }
  static void blobChunkPut(String bid,long off,byte[] data) throws IOException {
    try{
      JSONObject r=call(new JSONObject().put("op","blob_chunk_put").put("id",bid).put("off",off)
        .put("data",android.util.Base64.encodeToString(data,android.util.Base64.NO_WRAP)),60000);
      if(r==null||!r.optBoolean("ok")) throw new IOException("upload");
    }catch(IOException e){ throw e; }catch(Exception e){ throw new IOException("upload"); } }
  static long blobStat(String bid) throws IOException {
    try{
      JSONObject r=call(new JSONObject().put("op","blob_stat").put("id",bid),15000);
      if(r==null) throw new IOException("net");
      if(!r.optBoolean("ok")) throw "gone".equals(r.optString("err"))?new java.io.FileNotFoundException():new IOException("net");
      return r.optLong("size",-1);
    }catch(IOException e){ throw e; }catch(Exception e){ throw new IOException("net"); } }
  static byte[] blobChunkGet(String bid,long off,int len) throws IOException {
    try{
      JSONObject r=call(new JSONObject().put("op","blob_chunk_get").put("id",bid).put("off",off).put("len",len),60000);
      if(r==null) throw new IOException("net");
      if(!r.optBoolean("ok")) throw "gone".equals(r.optString("err"))?new java.io.FileNotFoundException():new IOException("net");
      return android.util.Base64.decode(r.optString("data"),android.util.Base64.DEFAULT);
    }catch(IOException e){ throw e; }catch(Exception e){ throw new IOException("net"); } }
  static String putBlob(byte[] data) throws IOException {
    try{ JSONObject r=call(new JSONObject().put("op","blob_put").put("data",Base64.encodeToString(data,Base64.NO_WRAP)),180000);
      if(r==null||!r.optBoolean("ok")) throw new IOException("upload");
      return "nx:"+r.getString("bid");
    }catch(IOException e){ throw e; }catch(Exception e){ throw new IOException("upload"); } }

  static byte[] getBlob(String url) throws IOException {
    try{ JSONObject r=call(new JSONObject().put("op","blob_get").put("id",url.substring(3)),180000);
      if(r==null) throw new IOException("net");
      if(!r.optBoolean("ok")) throw new FileNotFoundException("gone");
      return Base64.decode(r.getString("data"),Base64.DEFAULT);
    }catch(IOException e){ throw e; }catch(Exception e){ throw new IOException("net"); } }

  /** Publishes my current public keys / name, so people who find me by e-mail get the right keys (also after a key rotation). */
  static void sendCardAsync(){
    if(Store.isLinked()) return;                               // only the account's primary phone publishes the card
    new Thread(() -> { try{
      call(new JSONObject().put("op","card_put").put("dh",Crypto.b64(Store.dhPub())).put("dt",Store.dhTs()).put("name",Store.name())
        .put("public",!Store.findMode().equals("nobody")),20000);
    }catch(Exception e){} }).start(); }

  /** E-mail addresses -> accounts. Only SHA-256 hashes leave the phone. */
  static JSONArray lookup(List<String> emails) {
    try{ JSONArray hs=new JSONArray(); for(String p:emails) hs.put(Auth.emailHash(p));
      JSONObject r=call(new JSONObject().put("op","lookup").put("phones",hs),30000);
      if(r!=null&&r.optBoolean("ok")) return r.optJSONArray("found");
    }catch(Exception e){}
    return null; }
}
