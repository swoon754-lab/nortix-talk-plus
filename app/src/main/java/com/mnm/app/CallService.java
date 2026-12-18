package com.mnm.app;
import android.app.Notification;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;
/** Keeps the microphone alive while a call is running (Android stops background recording otherwise). */
public class CallService extends Service {
  @Override public IBinder onBind(Intent i){ return null; }
  @Override public int onStartCommand(Intent i,int f,int s){
    NetService.channels(this);
    String peer=i==null?"":i.getStringExtra("peer");
    Intent open=new Intent(this,CallActivity.class).putExtra("peer",peer).putExtra("in",false).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
    PendingIntent pi=PendingIntent.getActivity(this,43,open,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
    boolean video=i!=null&&i.getBooleanExtra("video",false);
    Notification n=NetService.nb(this,NetService.CH).setContentTitle(getString(R.string.app_name)).setContentText(getString(video?R.string.video_call:R.string.call_log))
      .setSmallIcon(android.R.drawable.sym_call_outgoing).setContentIntent(pi).setOngoing(true).build();
    try{
      if(Build.VERSION.SDK_INT>=30){
        int type=ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE;
        if(video) type|=ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA;
        startForeground(2,n,type);
      } else startForeground(2,n);
    }catch(Exception e){ stopSelf(); }
    return START_NOT_STICKY; }
}
