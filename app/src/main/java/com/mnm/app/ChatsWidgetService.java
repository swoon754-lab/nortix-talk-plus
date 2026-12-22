package com.mnm.app;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.widget.RemoteViews;
import android.widget.RemoteViewsService;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
public class ChatsWidgetService extends RemoteViewsService {
  @Override public RemoteViewsFactory onGetViewFactory(Intent i){ return new Factory(getApplicationContext(),i.getIntExtra("limit",0)); }

  static class Item { String id,title,prev; int unread; long ts; }

  static Bitmap avatar(String id,String title,int unread){
    int s=96; Bitmap b=Bitmap.createBitmap(s,s,Bitmap.Config.ARGB_8888); Canvas cv=new Canvas(b); Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
    File f=Store.avatarFile(id);
    if(!id.equals(Store.SAVED)&&f.exists()){
      Bitmap src=BitmapFactory.decodeFile(f.getPath());
      if(src!=null){
        cv.drawCircle(s/2f,s/2f,s/2f,p); p.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.SRC_IN));
        cv.drawBitmap(Bitmap.createScaledBitmap(src,s,s,true),0,0,p); p.setXfermode(null); return badge(b,unread); } }
    if(id.equals(Store.SAVED)||Store.group(id)!=null){                       // default picture for Saved messages / groups / channels
      Bitmap d=BitmapFactory.decodeResource(Store.ctx.getResources(),R.drawable.chat_default);
      if(d!=null){ cv.drawBitmap(Bitmap.createScaledBitmap(d,s,s,true),0,0,null); return badge(b,unread); } }
    p.setColor(id.equals(Store.SAVED)?0xFF2AABEE:UI.ACCD); cv.drawCircle(s/2f,s/2f,s/2f,p);
    p.setColor(0xFFFFFFFF); p.setTextSize(s*0.45f); p.setTextAlign(Paint.Align.CENTER); p.setFakeBoldText(true);
    String ch=id.equals(Store.SAVED)?"🔖":(title==null||title.isEmpty()?"?":title.substring(0,title.offsetByCodePoints(0,1)).toUpperCase());
    cv.drawText(ch,s/2f,s/2f-(p.descent()+p.ascent())/2f,p);
    return badge(b,unread); }
  /** Unread counter drawn on the avatar corner (works with any accent colour). */
  static Bitmap badge(Bitmap b,int unread){
    if(unread<=0) return b;
    Canvas cv=new Canvas(b); Paint p=new Paint(Paint.ANTI_ALIAS_FLAG); int s=b.getWidth(); float r=s*0.24f, cx=s-r, cy=r;
    p.setColor(0xFF000000); cv.drawCircle(cx,cy,r+3,p);
    p.setColor(UI.ACC); cv.drawCircle(cx,cy,r,p);
    p.setColor(UI.DARKTXT); p.setTextAlign(Paint.Align.CENTER); p.setFakeBoldText(true);
    String t=unread>99?"99+":String.valueOf(unread); p.setTextSize(t.length()>2?r*0.95f:t.length()>1?r*1.15f:r*1.35f);
    cv.drawText(t,cx,cy-(p.descent()+p.ascent())/2f,p); return b; }

  static class Factory implements RemoteViewsFactory {
    final Context ctx; final int limit; final List<Item> items=new ArrayList<>();
    Factory(Context c,int lim){ ctx=c; limit=lim; }
    public void onCreate(){ Store.init(ctx); }
    public void onDataSetChanged(){
      try{
        Store.init(ctx); if(Store.blocked()){ synchronized(items){ items.clear(); } return; }
        Context lc=BaseAct.loc(ctx); boolean show=Store.b("widget_text",false);
        List<Item> l=new ArrayList<>();
        java.util.Set<String> arch=Store.archived();
        for(String id:Store.allChats()){
          if(arch.contains(id)) continue;
          JSONArray a=Store.msgs(id); if(a.length()==0) continue;
          JSONObject m=a.optJSONObject(a.length()-1); if(m==null) continue;
          Item it=new Item(); it.id=id; it.title=Store.display(lc,id); it.ts=m.optLong("ts"); it.prev=show?Store.label(m):"🔒"; it.unread=Store.unread(id); l.add(it); }
        Collections.sort(l,(x,y)->Long.compare(y.ts,x.ts));
        synchronized(items){ items.clear(); items.addAll(l.subList(0,Math.min(l.size(),limit>0?limit:500))); }
      }catch(Exception e){} }
    public void onDestroy(){ synchronized(items){ items.clear(); } }
    public int getCount(){ synchronized(items){ return items.size(); } }
    public RemoteViews getViewAt(int i){
      RemoteViews rv=new RemoteViews(ctx.getPackageName(),R.layout.widget_item);
      Item it; synchronized(items){ if(i<0||i>=items.size()) return rv; it=items.get(i); }
      rv.setTextViewText(R.id.name,it.title); rv.setTextViewText(R.id.prev,it.prev);
      rv.setImageViewBitmap(R.id.av,avatar(it.id,it.title,it.unread));
      rv.setOnClickFillInIntent(R.id.row,new Intent().putExtra("id",it.id));
      return rv; }
    public RemoteViews getLoadingView(){ return null; }
    public int getViewTypeCount(){ return 1; }
    public long getItemId(int i){ return i; }
    public boolean hasStableIds(){ return false; }
  }
}
