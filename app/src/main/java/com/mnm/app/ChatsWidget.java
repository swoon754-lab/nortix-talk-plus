package com.mnm.app;
import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.widget.RemoteViews;
/**
 * Home-screen widget "All chats". It can be stretched from a tiny tile (logo + unread counter)
 * up to the whole screen (scrollable list of every chat). {@link ChatsWidget4} is the same
 * widget limited to the 4 latest chats.
 */
public class ChatsWidget extends AppWidgetProvider {
  static final Handler H=new Handler(Looper.getMainLooper()); static boolean pending;
  /** Below these sizes (dp) the widget shows the compact tile instead of the chat list. */
  static final int TILE_W=110, TILE_H=90;

  /** Number of chats shown in the list; 0 = all of them. */
  int limit(){ return 0; }

  @SuppressWarnings("unchecked")
  static final Class<? extends AppWidgetProvider>[] KINDS=new Class[]{ ChatsWidget.class, ChatsWidget4.class };

  /** Asks the widgets to reload their lists (debounced, does nothing when no widget is placed). */
  static void refresh(final Context c){
    if(c==null) return;
    synchronized(ChatsWidget.class){ if(pending) return; pending=true; }
    H.postDelayed(() -> {
      synchronized(ChatsWidget.class){ pending=false; }
      try{
        AppWidgetManager m=AppWidgetManager.getInstance(c);
        for(Class<? extends AppWidgetProvider> k:KINDS){
          int[] ids=m.getAppWidgetIds(new ComponentName(c,k));
          if(ids.length>0){
            m.notifyAppWidgetViewDataChanged(ids,R.id.list);
            ChatsWidget w=k==ChatsWidget4.class?new ChatsWidget4():new ChatsWidget();
            for(int id:ids) w.build(c,m,id); }
        }
      }catch(Exception e){} },1500); }

  /** Re-draws all placed widgets (e.g. after the accent colour or language changed). */
  static void updateAll(Context c){
    try{
      AppWidgetManager m=AppWidgetManager.getInstance(c);
      for(Class<? extends AppWidgetProvider> k:KINDS){
        int[] ids=m.getAppWidgetIds(new ComponentName(c,k));
        if(ids.length>0) (k==ChatsWidget4.class?new ChatsWidget4():new ChatsWidget()).onUpdate(c,m,ids); }
    }catch(Exception e){} }

  @Override public void onUpdate(Context ctx,AppWidgetManager mgr,int[] ids){
    Store.init(ctx); if(Store.blocked()) return;
    for(int id:ids) build(ctx,mgr,id);
    mgr.notifyAppWidgetViewDataChanged(ids,R.id.list); }

  /** Called by the launcher every time the user resizes the widget. */
  @Override public void onAppWidgetOptionsChanged(Context ctx,AppWidgetManager mgr,int id,Bundle opts){
    Store.init(ctx); if(Store.blocked()) return; build(ctx,mgr,id);
    mgr.notifyAppWidgetViewDataChanged(id,R.id.list); }

  static PendingIntent openApp(Context ctx){
    return PendingIntent.getActivity(ctx,0,new Intent(ctx,MainActivity.class),PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE); }

  /** Unread messages in all chats that are not archived. */
  static int totalUnread(){
    int n=0; java.util.Set<String> arch=Store.archived();
    for(String id:Store.allChats()) if(!arch.contains(id)) n+=Store.unread(id);
    return n; }

  static Bitmap counter(int n){
    int s=96; Bitmap b=Bitmap.createBitmap(s,s,Bitmap.Config.ARGB_8888); Canvas cv=new Canvas(b); Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
    p.setColor(UI.ACC); cv.drawCircle(s/2f,s/2f,s/2f,p);
    p.setColor(UI.DARKTXT); p.setTextAlign(Paint.Align.CENTER); p.setFakeBoldText(true);
    String t=n>99?"99+":String.valueOf(n); p.setTextSize(t.length()>2?s*0.36f:t.length()>1?s*0.5f:s*0.62f);
    cv.drawText(t,s/2f,s/2f-(p.descent()+p.ascent())/2f,p); return b; }

  void build(Context ctx,AppWidgetManager mgr,int id){
    Context lc=BaseAct.loc(ctx);
    Bundle o=mgr.getAppWidgetOptions(id);
    // current size in dp (portrait/landscape aware: min = the smaller of the two states)
    int w=o==null?250:o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH,250);
    int h=o==null?180:o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT,180);
    RemoteViews rv;
    if(w<TILE_W||h<TILE_H){
      // compact tile: logo + name + unread counter (tap = open the app)
      rv=new RemoteViews(ctx.getPackageName(),R.layout.widget_tile);
      int un=totalUnread();
      rv.setViewVisibility(R.id.title,w<TILE_W?android.view.View.GONE:android.view.View.VISIBLE);
      rv.setTextViewText(R.id.title,lc.getString(R.string.app_name)); rv.setTextColor(R.id.title,UI.ACC);
      if(un>0){ rv.setImageViewBitmap(R.id.count,counter(un)); rv.setViewVisibility(R.id.count,android.view.View.VISIBLE); }
      else rv.setViewVisibility(R.id.count,android.view.View.GONE);
      rv.setOnClickPendingIntent(R.id.tile,openApp(ctx));
    } else {
      rv=new RemoteViews(ctx.getPackageName(),R.layout.widget_chats);
      Intent svc=new Intent(ctx,ChatsWidgetService.class).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID,id).putExtra("limit",limit());
      svc.setData(Uri.parse(svc.toUri(Intent.URI_INTENT_SCHEME)));
      rv.setRemoteAdapter(R.id.list,svc); rv.setEmptyView(R.id.list,R.id.empty);
      rv.setTextViewText(R.id.title,lc.getString(R.string.app_name)); rv.setTextColor(R.id.title,UI.ACC); rv.setTextViewText(R.id.empty,lc.getString(R.string.chats));
      rv.setOnClickPendingIntent(R.id.title,openApp(ctx));
      Intent tpl=new Intent(ctx,ChatActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
      int fl=PendingIntent.FLAG_UPDATE_CURRENT|(Build.VERSION.SDK_INT>=31?PendingIntent.FLAG_MUTABLE:0);
      rv.setPendingIntentTemplate(R.id.list,PendingIntent.getActivity(ctx,1,tpl,fl));
    }
    mgr.updateAppWidget(id,rv); }
}
