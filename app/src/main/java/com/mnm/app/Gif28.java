package com.mnm.app;
import android.content.Context;
import android.graphics.ImageDecoder;
import android.graphics.drawable.AnimatedImageDrawable;
import android.graphics.drawable.Drawable;
import java.io.File;

/** API 28+ animated GIF decoder; only loaded when the phone supports ImageDecoder. */
class Gif28 {
  static Drawable load(Context c,File f){
    try{
      Drawable d=ImageDecoder.decodeDrawable(ImageDecoder.createSource(f));
      if(d instanceof AnimatedImageDrawable){ AnimatedImageDrawable a=(AnimatedImageDrawable)d; a.setRepeatCount(AnimatedImageDrawable.REPEAT_INFINITE); a.start(); }
      return d;
    }catch(Throwable t){ return null; } }
}
