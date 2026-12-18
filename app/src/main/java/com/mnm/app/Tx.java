package com.mnm.app;
import android.content.Context;
/** Tiny two-language helper: Ukrainian (also for Russian locale) or English. */
final class Tx {
  static String s(Context c,String uk,String en){
    String l="en"; try{ l=BaseAct.loc(c).getResources().getConfiguration().getLocales().get(0).getLanguage(); }catch(Exception e){}
    return l.equals("uk")||l.equals("ru")?uk:en; }
}
