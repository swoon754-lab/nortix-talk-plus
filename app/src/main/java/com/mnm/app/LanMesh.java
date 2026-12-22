package com.mnm.app;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.net.wifi.WifiManager;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.MulticastSocket;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/** Same Wi-Fi / Ethernet / own hotspot, NO internet needed: UDP beacons + multicast + /24 TCP sweep find other devices,
 *  TCP links are handed to Mesh (packets are already end-to-end encrypted). Only local-network addresses are ever accepted or dialled. */
public class LanMesh {
  static final int TCP=8991, UDP=8992, MAXLINE=8<<20, IDLE_MS=45000;
  static InetAddress ipAddr(int a,int b,int c,int d) throws Exception {
    return InetAddress.getByAddress(new byte[]{(byte)a,(byte)b,(byte)c,(byte)d}); }
  static final String ME=Long.toHexString(new SecureRandom().nextLong());
  static final Set<Network> nets=Collections.newSetFromMap(new ConcurrentHashMap<Network,Boolean>());
  static final Map<String,Integer> heard=new ConcurrentHashMap<>();
  static final AtomicBoolean sweeping=new AtomicBoolean(false);
  static final ExecutorService sweepPool=Executors.newFixedThreadPool(24,r->{ Thread t=new Thread(r,"lan-sweep"); t.setDaemon(true); return t; });
  static WifiManager.MulticastLock mlock;
  static ConnectivityManager cmRef;
  static volatile boolean processBound;
  static boolean started;

  static String cleanIp(String ip){
    if(ip==null) return "";
    ip=ip.trim();
    if(ip.toLowerCase(Locale.US).startsWith("::ffff:")) ip=ip.substring(7);
    else if(ip.toLowerCase(Locale.US).startsWith("0:0:0:0:0:ffff:")) ip=ip.substring(15);
    return ip;
  }

  static synchronized void start(Context c){
    if(started||!Mesh.enabled) return; started=true;
    try{
      WifiManager wm=(WifiManager)c.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
      if(wm!=null){
        mlock=wm.createMulticastLock("nortix-lan-mcast");
        mlock.setReferenceCounted(false);
        mlock.acquire();
      }
    }catch(Exception e){}
    try{
      final ConnectivityManager cm=(ConnectivityManager)c.getSystemService(Context.CONNECTIVITY_SERVICE);
      cmRef=cm;
      int[] kinds={NetworkCapabilities.TRANSPORT_WIFI,NetworkCapabilities.TRANSPORT_ETHERNET};
      for(int t:kinds){
        NetworkRequest r=new NetworkRequest.Builder().addTransportType(t)
          .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).build();       // a Wi-Fi without internet must match too
        cm.registerNetworkCallback(r,new ConnectivityManager.NetworkCallback(){
          @Override public void onAvailable(Network n){ nets.add(n); updateBinding(); kickScan(); }
          @Override public void onLost(Network n){ nets.remove(n); updateBinding(); }
        });
      }
    }catch(Exception e){}
    new Thread(LanMesh::serve,"lan-serve").start();
    new Thread(LanMesh::listen,"lan-listen").start();
    new Thread(LanMesh::listenMulticast,"lan-mcast").start();
    new Thread(LanMesh::beacon,"lan-beacon").start();
  }

  /** When connected to a Wi-Fi router without internet, bind the process to that Wi-Fi Network so native WebRTC UDP/TCP sockets route over LAN. */
  static void updateBinding(){
    try{
      ConnectivityManager cm=cmRef; if(cm==null) return;
      if(!Conn.authed&&!nets.isEmpty()){
        boolean hasValidatedInternet=false;
        Network active=cm.getActiveNetwork();
        if(active!=null){
          NetworkCapabilities nc=cm.getNetworkCapabilities(active);
          if(nc!=null&&nc.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)&&nc.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED))
            hasValidatedInternet=true;
        }
        if(!hasValidatedInternet){
          Network lan=nets.iterator().next();
          cm.bindProcessToNetwork(lan);
          processBound=true;
          return;
        }
      }
      if(processBound){
        cm.bindProcessToNetwork(null);
        processBound=false;
      }
    }catch(Exception e){}
  }

  static void kickScan(){
    if(!Mesh.enabled) return;
    new Thread(() -> {
      try{
        if(!Mesh.enabled) return;
        byte[] msg=("mnm1 "+ME).getBytes(StandardCharsets.UTF_8);
        List<InetAddress> ts=targets();
        for(Network n:nets) send(msg,n,ts);
        send(msg,null,ts);
        sweep();
      }catch(Exception e){}
    },"lan-kick").start();
  }

  static void nap(long ms){ try{ Thread.sleep(ms); }catch(Exception e){} }

  /** Incoming links. */
  static void serve(){
    for(;;){
      try{
        ServerSocket ss=new ServerSocket(TCP);
        for(;;){
          Socket s=ss.accept();
          String ip=cleanIp(s.getInetAddress().getHostAddress());
          if(!Mesh.enabled||!Net.lanHost(ip)){ try{ s.close(); }catch(Exception e){} continue; }
          String key="lan:"+ip;
          if(!Mesh.active.add(key)){
            Mesh.dropKey(key);
            Mesh.active.add(key);
          }
          link(key,s);
        }
      }catch(Exception e){ nap(5000); }
    }
  }

  static void onBeaconPacket(DatagramPacket p){
    String m=new String(p.getData(),0,p.getLength(),StandardCharsets.UTF_8);
    if(!Mesh.enabled||!m.startsWith("mnm1 ")) return;
    String who=m.substring(5).trim(), ip=cleanIp(p.getAddress().getHostAddress());
    if(who.equals(ME)||!Net.lanHost(ip)) return;
    if(Mesh.active.contains("lan:"+ip)){ heard.remove(ip); return; }
    Integer n=heard.get(ip); n=n==null?1:n+1; heard.put(ip,n);
    if(ME.compareTo(who)<0||n>=2) dial(ip);
  }

  /** Beacons from other devices on UDP 8992: "mnm1 <their random id>". */
  static void listen(){
    byte[] buf=new byte[128];
    for(;;){
      try{
        DatagramSocket d=new DatagramSocket(null);
        d.setReuseAddress(true); d.bind(new InetSocketAddress(UDP));
        for(;;){
          DatagramPacket p=new DatagramPacket(buf,buf.length); d.receive(p);
          onBeaconPacket(p);
        }
      }catch(Exception e){ nap(5000); }
    }
  }

  /** Multicast listener on local group port 8992 (works on routers that filter limited broadcast). */
  static void listenMulticast(){
    byte[] buf=new byte[128];
    for(;;){
      MulticastSocket ms=null;
      try{
        ms=new MulticastSocket(UDP);
        ms.setReuseAddress(true);
        InetAddress grp=ipAddr(239,255,77,78);
        try{ ms.joinGroup(grp); }catch(Exception e){}
        try{
          Enumeration<NetworkInterface> en=NetworkInterface.getNetworkInterfaces();
          while(en!=null&&en.hasMoreElements()){
            NetworkInterface ni=en.nextElement();
            if(ni.isUp()&&!ni.isLoopback()&&ni.supportsMulticast()){
              try{ ms.joinGroup(new InetSocketAddress(grp,UDP),ni); }catch(Exception x){}
            }
          }
        }catch(Exception e){}
        for(;;){
          DatagramPacket p=new DatagramPacket(buf,buf.length); ms.receive(p);
          onBeaconPacket(p);
        }
      }catch(Exception e){
        if(ms!=null) try{ ms.close(); }catch(Exception x){}
        nap(5000);
      }
    }
  }

  static void dial(final String ip0){
    final String ip=cleanIp(ip0);
    final String key="lan:"+ip; if(!Mesh.active.add(key)) return;
    new Thread(() -> {
      Socket s=null;
      try{ s=connect(ip,3000); heard.remove(ip); link(key,s); }
      catch(Exception e){ Mesh.active.remove(key); if(s!=null) try{ s.close(); }catch(Exception x){} }
    }).start();
  }

  /** Goes out through the Wi-Fi/Ethernet network itself, so it works even when mobile data is the default network. */
  static Socket connect(String ip,int timeoutMs) throws IOException {
    InetAddress a=InetAddress.getByName(ip);
    for(Network n:nets){
      Socket s=null;
      try{ s=n.getSocketFactory().createSocket(); s.connect(new InetSocketAddress(a,TCP),timeoutMs); return s; }
      catch(IOException e){ if(s!=null) try{ s.close(); }catch(Exception x){} }
    }
    Socket s=new Socket(); s.connect(new InetSocketAddress(a,TCP),timeoutMs); return s;
  }

  static void link(String key,Socket s){
    try{
      s.setTcpNoDelay(true);
      s.setKeepAlive(true); s.setSoTimeout(IDLE_MS);                          // a silent link (peer gone) is dropped after IDLE_MS
      Mesh.attach(key,new Capped(s.getInputStream()),s.getOutputStream(),s);
    }catch(Exception e){ Mesh.active.remove(key); try{ s.close(); }catch(Exception x){} }
  }

  /** Announce myself every 5 s on every local network, keep the links alive, and sweep /24 subnet every 15 s. */
  static void beacon(){
    byte[] msg=("mnm1 "+ME).getBytes(StandardCharsets.UTF_8);
    int tick=0;
    for(;;){
      try{
        updateBinding();
        if(Mesh.enabled){
          Mesh.ping();
          List<InetAddress> ts=targets();
          for(Network n:nets) send(msg,n,ts);
          send(msg,null,ts);                                                  // also covers the phone that hosts the hotspot
          if(tick++%3==0) sweep();
        }
      }catch(Exception e){}
      nap(5000);
    }
  }

  /** Fast /24 TCP port 8991 sweep across local Wi-Fi/Ethernet subnets so peers find each other even if the router blocks UDP broadcast. */
  static void sweep(){
    if(!Mesh.enabled||!sweeping.compareAndSet(false,true)) return;
    new Thread(() -> {
      try{
        List<String> myIps=localIpv4s();
        List<String> prefixes=new ArrayList<>();
        for(String ip:myIps){
          int d=ip.lastIndexOf('.');
          if(d>0){
            String pfx=ip.substring(0,d+1);
            if(!prefixes.contains(pfx)) prefixes.add(pfx);
          }
        }
        for(final String pfx:prefixes){
          for(int i=1;i<=254;i++){
            final String ip=pfx+i;
            if(myIps.contains(ip)||Mesh.active.contains("lan:"+ip)) continue;
            sweepPool.execute(() -> {
              if(!Mesh.enabled||Mesh.active.contains("lan:"+ip)) return;
              Socket s=null;
              try{
                s=connect(ip,160);
                String key="lan:"+ip;
                if(Mesh.active.add(key)){ heard.remove(ip); link(key,s); s=null; }
              }catch(Exception e){}
              finally{ if(s!=null) try{ s.close(); }catch(Exception x){} }
            });
          }
        }
      }catch(Exception e){}
      finally{ sweeping.set(false); }
    },"lan-sweep-ctrl").start();
  }

  static List<String> localIpv4s(){
    List<String> out=new ArrayList<>();
    try{
      Enumeration<NetworkInterface> e=NetworkInterface.getNetworkInterfaces();
      while(e!=null&&e.hasMoreElements()){
        NetworkInterface ni=e.nextElement();
        String nm=ni.getName()==null?"":ni.getName().toLowerCase(Locale.US);
        if(!ni.isUp()||ni.isLoopback()||nm.startsWith("rmnet")||nm.startsWith("ccmni")||nm.startsWith("pdp")||nm.startsWith("tun")||nm.startsWith("dummy")) continue;
        Enumeration<InetAddress> as=ni.getInetAddresses();
        while(as.hasMoreElements()){
          InetAddress a=as.nextElement();
          if(a instanceof Inet4Address&&!a.isLoopbackAddress()){
            String ip=cleanIp(a.getHostAddress());
            if(Net.lanHost(ip)&&!out.contains(ip)) out.add(ip);
          }
        }
      }
    }catch(Exception e){}
    return out;
  }

  static List<InetAddress> targets(){
    List<InetAddress> l=new ArrayList<>();
    try{ l.add(ipAddr(255,255,255,255)); }catch(Exception e){}
    try{ l.add(ipAddr(239,255,77,78)); }catch(Exception e){}
    try{
      Enumeration<NetworkInterface> e=NetworkInterface.getNetworkInterfaces();
      while(e!=null&&e.hasMoreElements()){
        NetworkInterface i=e.nextElement();
        if(!i.isUp()||i.isLoopback()) continue;
        for(java.net.InterfaceAddress ia:i.getInterfaceAddresses()){
          InetAddress b=ia.getBroadcast();
          if(b!=null&&Net.lanHost(cleanIp(b.getHostAddress()))&&!l.contains(b)) l.add(b);
        }
      }
    }catch(Exception e){}
    return l;
  }

  static void send(byte[] m,Network n,List<InetAddress> ts){
    DatagramSocket d=null;
    try{
      d=new DatagramSocket(); d.setBroadcast(true);
      if(n!=null) n.bindSocket(d);
      for(InetAddress t:ts){ try{ d.send(new DatagramPacket(m,m.length,t,UDP)); }catch(Exception e){} }
    }catch(Exception e){}
    finally{ if(d!=null) d.close(); }
  }

  /** A LAN port is reachable by anyone on the network, so one "line" may never grow without bound. */
  static class Capped extends FilterInputStream {
    int run;
    Capped(InputStream in){ super(in); }
    @Override public int read() throws IOException {
      int b=super.read();
      if(b>=0) count(b);
      return b;
    }
    @Override public int read(byte[] a,int o,int l) throws IOException {
      int n=super.read(a,o,l);
      for(int i=0;i<n;i++) count(a[o+i]);
      return n;
    }
    void count(int b) throws IOException {
      if(b=='\n') run=0; else if(++run>MAXLINE) throw new IOException("line too long");
    }
  }
}
