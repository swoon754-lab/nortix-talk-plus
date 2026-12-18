package com.mnm.app;
import android.content.Context;
import android.graphics.drawable.Drawable;
import android.os.Build;
import java.io.File;

/** Small helper so animated GIFs can be decoded on API 28+ without loading new-API classes on older phones. */
public class Gif {
  static boolean isGif(String fn){ return fn!=null&&fn.toLowerCase(java.util.Locale.ROOT).endsWith(".gif"); }
  static Drawable animated(Context c,File f){
    if(Build.VERSION.SDK_INT<28||f==null||!f.exists()) return null;
    return Gif28.load(c,f); }
}
