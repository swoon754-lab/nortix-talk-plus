package com.mnm.app;

import android.content.ClipData;
import android.content.ClipDescription;
import android.content.ClipboardManager;
import android.content.Context;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.PersistableBundle;

/** Copies short verification strings to the clipboard as "sensitive" (API 33+) and clears them after 60 s. */
public final class SecureClip {
  private SecureClip(){}
  public static void copy(final Context c, String label, final String text){
    if(text==null) return;
    try{
      final ClipboardManager cm=(ClipboardManager)c.getSystemService(Context.CLIPBOARD_SERVICE);
      ClipDescription desc=new ClipDescription(label==null?"":label,new String[]{ClipDescription.MIMETYPE_TEXT_PLAIN});
      if(Build.VERSION.SDK_INT>=33){ try{ PersistableBundle ex=new PersistableBundle(); ex.putBoolean(ClipDescription.EXTRA_IS_SENSITIVE,true); desc.setExtras(ex); }catch(Throwable ignored){} }
      cm.setPrimaryClip(new ClipData(desc,new ClipData.Item(text)));
      new Handler(Looper.getMainLooper()).postDelayed(() -> {
        try{
          ClipData cur=cm.getPrimaryClip();
          if(cur!=null&&cur.getItemCount()>0){
            CharSequence t=cur.getItemAt(0).coerceToText(c);
            if(t!=null&&text.contentEquals(t)){
              if(Build.VERSION.SDK_INT>=28) cm.clearPrimaryClip();
              else cm.setPrimaryClip(ClipData.newPlainText("",""));
            }
          }
        }catch(Throwable ignored){}
      },60_000L);
    }catch(Throwable ignored){}
  }
}
