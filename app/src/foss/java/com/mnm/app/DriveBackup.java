package com.mnm.app;
import android.app.Activity;
import android.content.Intent;

/**
 * Pure FOSS build variant (F-Droid): no Google Play Services dependencies.
 * Encrypted local (.nortix) backup/restore in Settings -> Devices remains fully available.
 */
final class DriveBackup {
  private DriveBackup(){}
  static volatile String lastErr="";
  static boolean supported(){ return false; }
  static String account(){ return ""; }
  static boolean enabled(){ return false; }
  static long lastOk(){ return 0; }
  static void setAccount(String email){}
  static void clear(){}
  static void setKey(String pw){}
  static void setRawKey(byte[] k){}
  static boolean pending(){ return false; }
  static void resume(){}
  static void choose(Activity a,androidx.activity.result.ActivityResultLauncher<Intent> l){}
  static String accountFrom(Intent data){ lastErr="FOSS build"; return null; }
  static void touch(){}
  static void nowAsync(){}
  static byte[] download(String email){ return null; }
}
