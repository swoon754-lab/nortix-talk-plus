package com.mnm.app;
import android.app.Notification;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import java.util.function.Consumer;
/** Keeps the microphone/camera/screen capture alive while a call is running (Android stops background recording otherwise). */
public class CallService extends Service {
  static volatile Consumer<Boolean> screenCb;
  @Override public IBinder onBind(Intent i){ return null; }
  @Override public int onStartCommand(Intent i,int f,int s){
    NetService.channels(this);
    String peer=i==null?"":i.getStringExtra("peer");
    Intent open=new Intent(this,CallActivity.class).putExtra("peer",peer).putExtra("in",false).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
    PendingIntent pi=PendingIntent.getActivity(this,43,open,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
    boolean video=i!=null&&i.getBooleanExtra("video",false);
    boolean screen=i!=null&&i.getBooleanExtra("screen",false);
    Notification n=NetService.nb(this,NetService.CH).setContentTitle(getString(R.string.app_name)).setContentText(getString(video?R.string.video_call:R.string.call_log))
      .setSmallIcon(android.R.drawable.sym_call_outgoing).setContentIntent(pi).setOngoing(true).build();
    boolean ok=false;
    try{
      if(Build.VERSION.SDK_INT>=29){
        int type=ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE;
        if(video) type|=ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA;
        if(screen) type|=ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION;
        startForeground(2,n,type);
      } else startForeground(2,n);
      ok=true;
    }catch(Exception e){ stopSelf(); }
    if(screen){
      final Consumer<Boolean> cb=screenCb; screenCb=null;
      if(cb!=null){ final boolean ready=ok; new Handler(Looper.getMainLooper()).post(() -> cb.accept(ready)); }
    }
    return START_NOT_STICKY; }
}
