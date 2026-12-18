package com.mnm.app;
import android.content.Intent;
import org.json.JSONObject;
import java.util.*;
public class CallManager {
  static volatile CallActivity cur;
  /** The chat that opened the current call: minimize returns to it so the user can keep texting while talking. */
  static String backChat;
  static final List<JSONObject> pending=new ArrayList<>();
  static String pendingFrom, lastOfferFrom=""; static long lastOffer;
  static final Map<String,String[]> asm=new HashMap<>(); static final Map<String,Long> asmT=new HashMap<>(); static final Set<String> doneCid=new HashSet<>();
  /** Glues the pieces of a big SDP (see Net.postChunked) together. Returns the complete signal when the last piece has arrived, else null. */
  static JSONObject assemble(String from,JSONObject p){
    try{
      String cid=from+"|"+p.getString("cid"); int n=p.getInt("cn"), i=p.getInt("ci"); if(n<1||n>40||i<0||i>=n) return null;
      long now=System.currentTimeMillis();
      for(Iterator<Map.Entry<String,Long>> it=asmT.entrySet().iterator();it.hasNext();){ Map.Entry<String,Long> e=it.next(); if(now-e.getValue()>90000){ asm.remove(e.getKey()); it.remove(); } }
      if(doneCid.contains(cid)) return null;                                  // same signal through a second server / the mesh
      String[] parts=asm.get(cid); if(parts==null||parts.length!=n){ parts=new String[n]; asm.put(cid,parts); asmT.put(cid,now); }
      parts[i]=p.getString("zd");
      StringBuilder z=new StringBuilder(); for(String s:parts){ if(s==null) return null; z.append(s); }
      asm.remove(cid); asmT.remove(cid); if(doneCid.size()>60) doneCid.clear(); doneCid.add(cid);
      byte[] zb=android.util.Base64.decode(z.toString(),android.util.Base64.URL_SAFE|android.util.Base64.NO_WRAP|android.util.Base64.NO_PADDING);
      java.util.zip.Inflater inf=new java.util.zip.Inflater(true); inf.setInput(zb);
      java.io.ByteArrayOutputStream bo=new java.io.ByteArrayOutputStream(); byte[] b=new byte[4096];
      while(!inf.finished()){ int k=inf.inflate(b); if(k<=0&&(inf.needsInput()||inf.needsDictionary())) break; bo.write(b,0,k); if(bo.size()>96*1024) break; } inf.end();
      JSONObject o=new JSONObject(p.toString()); o.remove("cid"); o.remove("ci"); o.remove("cn"); o.remove("zd");
      o.put("sdp",new String(bo.toByteArray(),"UTF-8")); return o;
    }catch(Exception e){ return null; } }

  static synchronized void onSignal(String from,JSONObject j0){
    try{
      final JSONObject j=j0.has("cn")?assemble(from,j0):j0; if(j==null) return;
      if(System.currentTimeMillis()-j.optLong("ts")>60000) return;
      String t=j.getString("t");
      if(t.equals("c_offer")){ long ot=j.optLong("ts"); if(ot==lastOffer&&from.equals(lastOfferFrom)) return; lastOffer=ot; lastOfferFrom=from; }   // same offer via a second server / the mesh
      if(t.equals("c_offer")&&!Store.callAllowed(from)){ Net.post(from,new JSONObject().put("t","c_bye")); return; }   // not allowed by "who can call me" (everybody / paired contacts / nobody)
      if(t.equals("c_offer")&&!Net.callsOk()){ Net.post(from,new JSONObject().put("t","c_bye")); return; }   // calls: local network, or worldwide if switched on
      final CallActivity c=cur;
      if(c!=null&&!c.ended){
        if(t.equals("c_offer")){
          if(!from.equals(c.peer)){ Net.post(from,new JSONObject().put("t","c_bye")); return; }   // busy with somebody else
          if(c.incoming){ c.runOnUiThread(() -> c.signal(j)); return; }        // he changed / re-sent his offer while I am ringing
          if(!c.remoteSet&&!c.connectedOnce&&Store.id().compareTo(from)>0) c.runOnUiThread(() -> c.yieldTo(j));   // both dialled each other at once: the lower ID stays the caller, the other one answers
          return; }
        if(!from.equals(c.peer)) return;
        c.runOnUiThread(() -> c.signal(j)); return; }
      if(t.equals("c_offer")){
        pending.clear(); pending.add(j); pendingFrom=from;
        boolean vid=j.optInt("vid")==1;
        NetService.callNotify(Store.ctx,from,vid);
        try{ Store.ctx.startActivity(new Intent(Store.ctx,CallActivity.class).putExtra("peer",from).putExtra("in",true).putExtra("video",vid).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); }catch(Exception e){}
      } else if(t.equals("c_ice")&&!pending.isEmpty()&&from.equals(pendingFrom)){ pending.add(j);
      } else if(t.equals("c_bye")&&!pending.isEmpty()&&from.equals(pendingFrom)){
        pending.clear(); NetService.callCancel(Store.ctx); Store.addSys(from,"missed"); Net.ping(from); }
    }catch(Exception e){} }
}
