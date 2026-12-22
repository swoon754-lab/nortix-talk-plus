package com.mnm.app;
import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.net.ConnectivityManager;
import android.net.Network;
import android.os.*;
public class NetService extends Service {
  static final String CH="mnm_bg", CM="mnm_msg", CC="mnm_call";
  static boolean netReg;
  @Override public IBinder onBind(Intent i){ return null; }
  static void channels(Context c){
    if(Build.VERSION.SDK_INT>=26){
      NotificationManager m=(NotificationManager)c.getSystemService(Context.NOTIFICATION_SERVICE);
      m.createNotificationChannel(new NotificationChannel(CH,"mNm",NotificationManager.IMPORTANCE_MIN));
      m.createNotificationChannel(new NotificationChannel(CM,"Messages",NotificationManager.IMPORTANCE_HIGH));
      m.createNotificationChannel(new NotificationChannel(CC,"Calls",NotificationManager.IMPORTANCE_HIGH));
    } }
  static Notification.Builder nb(Context c,String ch){ return Build.VERSION.SDK_INT>=26? new Notification.Builder(c,ch): new Notification.Builder(c); }
  static void notify(Context c,String title,String text,String chat){
    try{
      channels(c);
      Intent in=new Intent(c,ChatActivity.class).putExtra("id",chat).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
      PendingIntent pi=PendingIntent.getActivity(c,chat.hashCode(),in,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
      Notification n=nb(c,CM).setContentTitle(title).setContentText(text).setSmallIcon(android.R.drawable.stat_notify_chat).setContentIntent(pi).setAutoCancel(true).build();
      ((NotificationManager)c.getSystemService(Context.NOTIFICATION_SERVICE)).notify(chat.hashCode(),n);
    }catch(Exception e){} }
  static void callNotify(Context c,String peer){ callNotify(c,peer,false); }
  static void callNotify(Context c,String peer,boolean video){
    try{
      channels(c);
      Intent in=new Intent(c,CallActivity.class).putExtra("peer",peer).putExtra("in",true).putExtra("video",video).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
      PendingIntent pi=PendingIntent.getActivity(c,42,in,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
      Notification n=nb(c,CC).setContentTitle(Store.display(c,peer)).setContentText(c.getString(video?R.string.incoming_video:R.string.incoming)).setSmallIcon(android.R.drawable.sym_call_incoming)
        .setContentIntent(pi).setFullScreenIntent(pi,true).setOngoing(true).setCategory(Notification.CATEGORY_CALL).setAutoCancel(true).build();
      ((NotificationManager)c.getSystemService(Context.NOTIFICATION_SERVICE)).notify(42,n);
    }catch(Exception e){} }
  static void callCancel(Context c){ try{ ((NotificationManager)c.getSystemService(Context.NOTIFICATION_SERVICE)).cancel(42); }catch(Exception e){} }
  @Override public int onStartCommand(Intent i,int f,int s){
    Store.init(this); if(Store.blocked()){ stopSelf(); return START_NOT_STICKY; }
    channels(this);
    Notification n=nb(this,CH).setContentTitle(getString(R.string.app_name)).setSmallIcon(android.R.drawable.stat_notify_chat).setOngoing(true).build();
    if(Build.VERSION.SDK_INT>=29) startForeground(1,n,ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC); else startForeground(1,n);
    Net.checkRotation();
    Net.start();
    if(!netReg){
      try{
        ConnectivityManager cm=(ConnectivityManager)getSystemService(Context.CONNECTIVITY_SERVICE);
        cm.registerDefaultNetworkCallback(new ConnectivityManager.NetworkCallback(){ @Override public void onAvailable(Network n){ Net.kick(); new Thread(Net::flush).start(); CallActivity c=CallManager.cur; if(c!=null) c.netChanged(); } });
        netReg=true;
      }catch(Exception e){}
    }
    Mesh.enabled=Store.b("mesh",false);
    if(Mesh.enabled) LanMesh.start(getApplicationContext());
    if(Mesh.enabled && (!MainActivity.needLoc() || checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)==PackageManager.PERMISSION_GRANTED)) Mesh.start(getApplicationContext());
    return START_STICKY;
  }
}
