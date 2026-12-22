package com.mnm.app;
import android.annotation.SuppressLint;
import android.bluetooth.*;
import android.content.*;
import org.json.JSONObject;
import java.io.*;
import java.util.*;
import java.util.concurrent.CopyOnWriteArrayList;

/** Flood-routing mesh over LAN Wi-Fi/Ethernet + Bluetooth RFCOMM + Wi-Fi Direct sockets. Packets are already end-to-end encrypted. */
@SuppressLint("MissingPermission")
public class Mesh {
  static final UUID U=UUID.fromString("b3a7e5c1-2d94-4f68-9a0b-71c8e4d2f956");
  static class Conn { String key; PrintWriter w; Closeable cl; boolean lan; }
  static final List<Conn> conns=new CopyOnWriteArrayList<>();
  static final Set<String> active=Collections.synchronizedSet(new HashSet<String>());
  static final Set<String> seen=Collections.newSetFromMap(Collections.synchronizedMap(new LinkedHashMap<String,Boolean>(){
    protected boolean removeEldestEntry(Map.Entry<String,Boolean> e){ return size()>4000; } }));
  static boolean started; static volatile boolean enabled=false;
  static int pingTick=0;

  static synchronized void start(Context c){
    if(!enabled||started) return;
    LanMesh.start(c);
    started=true;
    startBt(c); WifiDirect.start(c); scan();
  }
  /** Turns active mesh links off immediately when the user disables Mesh. No scans run while enabled=false. */
  static void stop(){
    for(Conn k:conns){ conns.remove(k); try{ if(k.cl!=null) k.cl.close(); }catch(Exception e){} }
    active.clear();
    try{ BluetoothAdapter a=BluetoothAdapter.getDefaultAdapter(); if(a!=null) a.cancelDiscovery(); }catch(Exception e){}
  }

  static void dropKey(String key){
    active.remove(key);
    for(Conn k:conns){
      if(key.equals(k.key)){
        conns.remove(k);
        try{ if(k.cl!=null) k.cl.close(); }catch(Exception e){}
      }
    }
  }

  /** A mesh peer is unauthenticated until its packets verify: never let it grow a line without limit (memory DoS). */
  static final int MAX_LINE=2*1024*1024;
  static String readLineMax(Reader r,int max) throws IOException {
    StringBuilder sb=new StringBuilder(); int c;
    while((c=r.read())!=-1){
      if(c==10) return sb.toString();
      if(c!=13){ if(sb.length()>=max) throw new IOException("line too long"); sb.append((char)c); } }
    return sb.length()==0?null:sb.toString(); }

  static void attach(String key,InputStream in,OutputStream out,Closeable cl){
    if(!enabled){ try{ cl.close(); }catch(Exception e){} return; }
    for(Conn old:conns){ if(key.equals(old.key)){ conns.remove(old); try{ old.cl.close(); }catch(Exception e){} } }   // one link per peer: both sides may dial each other at once
    active.add(key);
    final Conn k=new Conn(); k.key=key; k.cl=cl; k.lan=key.startsWith("lan:");
    try{ k.w=new PrintWriter(new OutputStreamWriter(out,"UTF-8"),true); }catch(Exception e){ active.remove(key); return; }
    conns.add(k);
    sendHello(k);
    new Thread(Net::flushMesh).start();
    Net.ping(Net.openChat==null?"":Net.openChat);
    new Thread(() -> {
      try{ Reader r=new BufferedReader(new InputStreamReader(in,"UTF-8")); String l;
        while((l=readLineMax(r,MAX_LINE))!=null) onPacket(l,k); }catch(Exception e){}
      conns.remove(k); active.remove(key); try{ cl.close(); }catch(Exception e){}
      Net.ping(Net.openChat==null?"":Net.openChat);
    }).start();
  }

  /** Empty keep-alive line on LAN links (ignored by the receiver) + periodic signed LAN hello card. */
  static void ping(){
    if(!enabled) return;
    for(Conn k:conns) if(k.lan) synchronized(k){ k.w.println(); }
    if(++pingTick%3==0) sendHello(null);
  }

  /** Sends our signed identity / device certificate over LAN/Mesh so peers on an offline Wi-Fi router discover our keys and online presence. */
  static void sendHello(final Conn target){
    if(!enabled||conns.isEmpty()) return;
    new Thread(() -> {
      try{
        JSONObject h=Net.buildLanHello();
        if(h==null) return;
        String id=UUID.randomUUID().toString(); seen.add(id);
        String line=new JSONObject().put("p",id).put("to","*").put("ttl",ttl(4)).put("hello",h).toString();
        if(target!=null){ synchronized(target){ target.w.println(line); } }
        else flood(line,null);
      }catch(Exception e){}
    }).start();
  }

  static void sendBlobReq(String bid){ sendBlobReq(bid,-1); }
  static void sendBlobReq(String bid,int ci){
    if(!enabled||conns.isEmpty()) return;
    try{
      String id=UUID.randomUUID().toString(); seen.add(id);
      JSONObject j=new JSONObject().put("p",id).put("to","*").put("ttl",ttl(ci>=0?2:4)).put("breq",bid).put("from",Store.devId());
      if(ci>=0) j.put("ci",ci);
      flood(j.toString(),null);
    }catch(Exception e){}
  }

  static void sendBlobChunk(String to,String bid,int i,int n,String b64){ sendBlobChunk(to,bid,-1,i,n,b64); }
  static void sendBlobChunk(String to,String bid,int ci,int i,int n,String b64){
    if(!enabled||conns.isEmpty()) return;
    try{
      String id=UUID.randomUUID().toString(); seen.add(id);
      JSONObject j=new JSONObject().put("p",id).put("to",to==null||to.isEmpty()?"*":to).put("ttl",ttl(4))
        .put("bdat",bid).put("i",i).put("n",n).put("d",b64);
      if(ci>=0) j.put("ci",ci);
      flood(j.toString(),null);
    }catch(Exception e){}
  }

  /** Relay mode (store-and-forward): raise the hop count so a chain of phones forwards messages far beyond a single hop. */
  static int ttl(int base){ return Store.b("mesh_mailbox",false)?64:base; }

  static void send(String to,String cipher){
    if(!enabled) return;
    try{
      String id=UUID.randomUUID().toString(); seen.add(id);
      flood(new JSONObject().put("p",id).put("to",to).put("ttl",ttl(8)).put("b",cipher).toString(),null);
    }catch(Exception e){}
  }
  static void flood(String line,Conn except){
    for(Conn k:conns) if(k!=except) synchronized(k){ k.w.println(line); }
  }
  static void onPacket(String line,Conn from){
    if(line==null||line.trim().isEmpty()) return;
    try{
      JSONObject j=new JSONObject(line);
      String pid=j.optString("p","");
      if(pid.isEmpty()||!seen.add(pid)) return;
      if(j.has("hello")){
        JSONObject h=j.optJSONObject("hello");
        if(h!=null) Net.onLanHello(h);
        int ttl=j.optInt("ttl",0);
        if(ttl>1) flood(j.put("ttl",ttl-1).toString(),from);
        return;
      }
      if(j.has("breq")){
        String bid=j.optString("breq",""), reqFrom=j.optString("from","*");
        if(!bid.isEmpty()) Net.onBlobReq(bid,reqFrom,j.optInt("ci",-1));
        int ttl=j.optInt("ttl",0);
        if(ttl>1) flood(j.put("ttl",ttl-1).toString(),from);
        return;
      }
      if(j.has("bdat")){
        String to=j.optString("to","*");
        boolean forMe=to.equals("*")||to.equals(Store.devId())||to.equals(Store.id());
        if(forMe) Net.onBlobChunk(j);
        int ttl=j.optInt("ttl",0);
        if(ttl>1&&!to.equals(Store.devId())) flood(j.put("ttl",ttl-1).toString(),from);
        return;
      }
      String to=j.optString("to","");
      boolean forMe=to.equals(Store.devId())||to.equals(Store.id());
      if(forMe&&j.has("b")) Net.handle(j.getString("b"));
      int ttl=j.optInt("ttl",0);
      if(ttl>1&&!to.equals(Store.devId())) flood(j.put("ttl",ttl-1).toString(),from);
    }catch(Exception e){}
  }

  static void startBt(Context c){
    final BluetoothAdapter a=BluetoothAdapter.getDefaultAdapter(); if(a==null) return;
    new Thread(() -> { try{
      BluetoothServerSocket ss=a.listenUsingInsecureRfcommWithServiceRecord("mNm",U);
      while(true){ BluetoothSocket s=ss.accept(); attach(s.getRemoteDevice().getAddress(),s.getInputStream(),s.getOutputStream(),s); }
    }catch(Exception e){} }).start();
    c.registerReceiver(new BroadcastReceiver(){ @Override public void onReceive(Context x,Intent i){
      BluetoothDevice d=i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE); if(d!=null) dial(a,d); } },
      new IntentFilter(BluetoothDevice.ACTION_FOUND));
    new Thread(() -> { while(true){ try{
      if(enabled){ for(BluetoothDevice d:a.getBondedDevices()) dial(a,d); for(String mac:Store.meshPeers()) dialMac(a,mac); a.startDiscovery(); }
      Thread.sleep(enabled?30000:5000);
    }catch(Exception e){ try{ Thread.sleep(5000);}catch(Exception x){} } } }).start();
  }
  static void dial(final BluetoothAdapter a,final BluetoothDevice d){
    java.util.Set<String> pr=Store.p.getStringSet("partners",null);
    if(!enabled||(pr!=null&&!pr.isEmpty()&&!pr.contains(d.getAddress()))) return;
    final String ad=d.getAddress(); if(!active.add(ad)) return;
    new Thread(() -> { try{
      a.cancelDiscovery();
      BluetoothSocket s=d.createInsecureRfcommSocketToServiceRecord(U); s.connect();
      active.remove(ad); attach(ad,s.getInputStream(),s.getOutputStream(),s);
    }catch(Exception e){ active.remove(ad); } }).start();
  }
  /** Immediately dial bonded devices + saved hubs and start Bluetooth / LAN discovery (used after scanning a hub QR or enabling Mesh). */
  static void scan(){
    if(!enabled) return;
    final BluetoothAdapter a=BluetoothAdapter.getDefaultAdapter();
    if(a!=null){
      for(BluetoothDevice d:a.getBondedDevices()) dial(a,d);
      for(String mac:Store.meshPeers()) dialMac(a,mac);
      try{ if(!a.isDiscovering()) a.startDiscovery(); }catch(Exception e){}
    }
    try{ LanMesh.kickScan(); }catch(Exception e){}
  }
  /** Dial a mesh mailbox / hub by its Bluetooth MAC (from its QR): works without bonding. */
  static void dialMac(final BluetoothAdapter a,final String mac){
    if(!enabled||mac==null||mac.isEmpty()||active.contains(mac)||conns.size()>=64) return;
    active.add(mac);
    new Thread(() -> { try{
      a.cancelDiscovery();
      BluetoothDevice d=a.getRemoteDevice(mac);
      BluetoothSocket s=d.createInsecureRfcommSocketToServiceRecord(U); s.connect();
      active.remove(mac); attach(mac,s.getInputStream(),s.getOutputStream(),s);
    }catch(Exception e){ active.remove(mac); } }).start();
  }
}
