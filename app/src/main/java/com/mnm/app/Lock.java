package com.mnm.app;
import android.util.Base64;
import java.security.MessageDigest;
import java.security.SecureRandom;
import android.os.SystemClock;
import android.provider.Settings;

/**
 * App passcode (like a phone lock): 4-12 digits, checked before the app shows anything.
 * The PIN is stored only as a salted PBKDF2 hash (inside the encrypted settings file).
 * There is NO recovery: whoever forgets the PIN can only erase the app (new empty account).
 */
public class Lock {
  static final int MIN=4, MAX=12;
  /** Seconds the app may stay in the background before it asks for the PIN again (0 = every time). */
  static final int[] AUTO={0,60,300,3600,18000};
  static volatile boolean locked=true;       // every process start begins locked (if a PIN is set)
  static volatile boolean showing;           // the lock screen is on top right now
  static volatile long leftAt;
  private static int started;

  static boolean enabled(){ return Store.p!=null&&!Store.s("pin_h","").isEmpty(); }
  static boolean needed(){ return enabled()&&locked&&!showing; }
  static int length(){ return Store.i("pin_n",MIN); }
  static int autoSec(){ return Store.i("pin_auto",60); }

  // ---- background / foreground tracking (called by BaseAct) ----
  static synchronized void onStart(){
    if(started++==0&&enabled()&&!locked&&leftAt>0){
      long lim=Math.max(autoSec()*1000L,2000L);          // 2 s grace: screen rotation / theme change must not lock
      if(System.currentTimeMillis()-leftAt>=lim) locked=true; } }
  static synchronized void onStop(){ if(started>0&&--started==0) leftAt=System.currentTimeMillis(); }

  // ---- PIN storage ----
  static byte[] kdf(String pin,byte[] salt) throws Exception { return Kdf.pbkdf2(pin,salt,120000,32); }
  static boolean validFormat(String pin){ return pin!=null&&pin.matches("[0-9]{"+MIN+","+MAX+"}"); }
  static void set(String pin) throws Exception {
    byte[] salt=new byte[16]; new SecureRandom().nextBytes(salt);
    Store.p.edit().putString("pin_s",Base64.encodeToString(salt,Base64.NO_WRAP)).putString("pin_h",Base64.encodeToString(kdf(pin,salt),Base64.NO_WRAP))
      .putInt("pin_n",pin.length()).putInt("pin_f",0).putLong("pin_until",0).putLong("pin_el",0).commit();
    locked=false; }
  static void clear(){
    Store.p.edit().remove("pin_s").remove("pin_h").remove("pin_n").remove("pin_f").remove("pin_until").remove("pin_el").remove("pin_bc").remove("pin_auto").commit(); locked=false; }
  /** Milliseconds the user still has to wait after too many wrong tries (0 = may try). */
  static long waitMs(){
    long until=Store.p.getLong("pin_until",0); if(until<=0) return 0;
    long el=Store.p.getLong("pin_el",0), bc=Store.p.getLong("pin_bc",-1);
    if(el>0&&bc!=-1&&bc==bootCount()) return Math.max(0,el-SystemClock.elapsedRealtime());      // same boot: monotonic clock, changing the date does not help
    return Math.max(0,until-System.currentTimeMillis()); }
  static long bootCount(){ try{ return Settings.Global.getInt(Store.ctx.getContentResolver(),"boot_count",-1); }catch(Throwable t){ return -1; } }
  /** Checks a PIN and keeps the failure counter: 5 wrong tries -> 30 s, then 1 min, 5 min, 15 min between tries. */
  static synchronized boolean check(String pin){
    if(!enabled()) return true;
    if(waitMs()>0) return false;
    try{
      byte[] salt=Base64.decode(Store.s("pin_s",""),Base64.NO_WRAP), want=Base64.decode(Store.s("pin_h",""),Base64.NO_WRAP);
      if(MessageDigest.isEqual(want,kdf(pin,salt))){ Store.p.edit().putInt("pin_f",0).putLong("pin_until",0).putLong("pin_el",0).apply(); return true; }
    }catch(Exception e){}
    int f=Store.i("pin_f",0)+1; long wait=f<5?0:f==5?30000L:f==6?60000L:f==7?300000L:900000L;
    Store.p.edit().putInt("pin_f",f).putLong("pin_until",wait>0?System.currentTimeMillis()+wait:0)
      .putLong("pin_el",wait>0?SystemClock.elapsedRealtime()+wait:0).putLong("pin_bc",bootCount()).commit();
    return false; }
}
