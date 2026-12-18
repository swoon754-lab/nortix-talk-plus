package com.mnm.app;
import android.annotation.SuppressLint;
import android.content.*;
import android.net.wifi.p2p.*;
import android.net.wifi.p2p.nsd.*;
import android.os.Looper;
import java.net.*;
import java.util.HashMap;

/** Wi-Fi Direct: advertise/discover "_mnm._tcp", connect only to mNm devices, then feed sockets into Mesh. Best-effort. */
@SuppressLint("MissingPermission")
public class WifiDirect {
  static volatile boolean busy, serving;

  static void start(Context c){
    try{
      final WifiP2pManager m=(WifiP2pManager)c.getSystemService(Context.WIFI_P2P_SERVICE); if(m==null) return;
      final WifiP2pManager.Channel ch=m.initialize(c,Looper.getMainLooper(),null);
      m.addLocalService(ch,WifiP2pDnsSdServiceInfo.newInstance("mnm","_mnm._tcp",new HashMap<String,String>()),null);
      m.setDnsSdResponseListeners(ch,(inst,type,dev)->{ if("mnm".equals(inst)&&!busy) connect(m,ch,dev); },null);
      m.addServiceRequest(ch,WifiP2pDnsSdServiceRequest.newInstance(),null);
      c.registerReceiver(new BroadcastReceiver(){ @Override public void onReceive(Context x,Intent i){
        m.requestConnectionInfo(ch,info->{ if(info!=null&&info.groupFormed) link(info); else busy=false; }); } },
        new IntentFilter(WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION));
      new Thread(() -> { while(true){ try{ if(!busy) m.discoverServices(ch,null); Thread.sleep(40000); }catch(Exception e){} } }).start();
    }catch(Exception e){}
  }

  static void connect(WifiP2pManager m,WifiP2pManager.Channel ch,WifiP2pDevice d){
    busy=true;
    WifiP2pConfig cfg=new WifiP2pConfig(); cfg.deviceAddress=d.deviceAddress;
    m.connect(ch,cfg,new WifiP2pManager.ActionListener(){
      public void onSuccess(){}
      public void onFailure(int r){ busy=false; } });
  }

  static void link(final WifiP2pInfo info){
    if(info.isGroupOwner){
      if(serving) return; serving=true;
      new Thread(() -> { try{
        ServerSocket ss=new ServerSocket(8988);
        while(true){ Socket s=ss.accept(); Mesh.attach("wd:"+s.getInetAddress(),s.getInputStream(),s.getOutputStream(),s); }
      }catch(Exception e){ serving=false; } }).start();
    } else {
      if(Mesh.active.contains("wd:go")) return;
      new Thread(() -> { for(int n=0;n<10;n++){ try{
        Socket s=new Socket(); s.connect(new InetSocketAddress(info.groupOwnerAddress,8988),4000);
        Mesh.attach("wd:go",s.getInputStream(),s.getOutputStream(),s); return;
      }catch(Exception e){ try{ Thread.sleep(1500);}catch(Exception x){} } } }).start();
    }
  }
}
