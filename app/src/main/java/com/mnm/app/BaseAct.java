package com.mnm.app;
import android.app.Activity;
import android.content.Context;
import android.content.res.Configuration;
import android.content.Intent;
import android.os.Bundle;
import android.view.WindowManager;
import androidx.appcompat.app.AppCompatActivity;
import java.util.Locale;
public class BaseAct extends AppCompatActivity {
  /** Context using the language chosen in the app (also used by the home-screen widget). */
  static Context loc(Context base){
    String l=base.getSharedPreferences("mnm",0).getString("lang","");
    if(l.isEmpty()){ l=autoLang(base); if(l.isEmpty()) return base; }          // nothing chosen: pick the language automatically
    Locale loc=new Locale(l); Locale.setDefault(loc);
    Configuration cfg=new Configuration(base.getResources().getConfiguration());
    cfg.setLocale(loc); cfg.setLayoutDirection(loc);
    return base.createConfigurationContext(cfg); }
  static final String[] LANGS={"uk","en","es","fr","zh","ar","ru","de","it","pl","pt","tr","nl","cs","ro","bg","el","hu","sv","he","hi","ja","ko","vi","id","kk"};
  /** Automatic interface language (like Telegram): the phone language if the app has it; otherwise the language of the country (SIM / network / region); otherwise English.
   *  Returns "" when the phone language is already supported (nothing to override). */
  static String autoLang(Context base){
    try{
      Locale sys=base.getResources().getConfiguration().getLocales().get(0);
      String sl=sys.getLanguage(); for(String s:LANGS) if(s.equals(sl)) return "";
      String cc=""; try{ android.telephony.TelephonyManager tm=(android.telephony.TelephonyManager)base.getSystemService(Context.TELEPHONY_SERVICE);
        if(tm!=null){ cc=tm.getSimCountryIso(); if(cc==null||cc.isEmpty()) cc=tm.getNetworkCountryIso(); } }catch(Exception e){}
      if(cc==null||cc.isEmpty()) cc=sys.getCountry();
      return langOfCountry(cc==null?"":cc.toUpperCase(Locale.ROOT));
    }catch(Exception e){ return ""; } }
  static String langOfCountry(String cc){
    switch(cc){
      case "UA": return "uk";
      case "RU": case "BY": case "KZ": case "KG": case "MD": case "AM": case "AZ": case "UZ": case "TJ": case "TM": return "ru";
      case "DE": case "AT": case "CH": case "LI": return "de";
      case "FR": case "BE": case "LU": case "MC": return "fr";
      case "ES": case "MX": case "AR": case "CO": case "CL": case "PE": case "VE": case "EC": case "GT": case "CU": case "BO": case "DO": case "HN": case "PY": case "SV": case "NI": case "CR": case "PA": case "UY": case "PR": case "GQ": return "es";
      case "IT": case "SM": case "VA": return "it";
      case "PL": return "pl";
      case "SE": return "sv";
      case "CN": case "TW": case "HK": case "MO": return "zh";
      case "SA": case "AE": case "EG": case "IQ": case "JO": case "KW": case "LB": case "LY": case "MA": case "DZ": case "TN": case "OM": case "QA": case "BH": case "YE": case "SY": case "SD": return "ar";
      default: return "en"; } }
  int rev;
  static int started;
  /** True while any screen of the app is visible (used to answer \"are you online\" requests honestly). */
  static boolean fg(){ return started>0; }
  protected boolean canRecreate(){ return true; }
  /** Every screen except the lock screen itself is hidden behind the passcode while the app is locked. */
  protected boolean needsLock(){ return true; }
  @Override protected void onCreate(Bundle b){
    Store.init(this); rev=UI.rev; getTheme().applyStyle(UI.styleRes(),true);
    super.onCreate(b);
    if(Store.blocked()) new android.app.AlertDialog.Builder(this)
      .setTitle(R.string.vault_title).setMessage(R.string.vault_message).setCancelable(false)
      .setPositiveButton(R.string.close_app,(d,i)->finishAffinity()).show(); }
  @Override protected void onStart(){ super.onStart(); started++; Lock.onStart(); }
  @Override protected void onPause(){ super.onPause(); if(DevSec.top.get()==this) DevSec.top=new java.lang.ref.WeakReference<Activity>(null); }
  @Override protected void onStop(){ super.onStop(); started=Math.max(0,started-1); Lock.onStop(); }
  protected boolean isSecure(){ return false; }
  @Override protected void onResume(){
    super.onResume();
    // Disable FLAG_SECURE by default (screenshots allowed)
    boolean sec; try{ sec=isSecure()&&Store.blockShots(); }catch(Throwable t){ sec=isSecure(); }
    if(sec) getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);                 // no screenshots / recents preview while a passcode is set, in Secret Chat or Data leak protection
    else if(needsLock()) getWindow().clearFlags(WindowManager.LayoutParams.FLAG_SECURE);
    if(needsLock()&&Lock.needed()){ startActivity(new Intent(this,LockActivity.class).addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION)); return; }
    if(needsLock()){ DevSec.top=new java.lang.ref.WeakReference<Activity>(this); DevSec.ui(this); }          // "new login" prompt: approve / reject
    if(rev!=UI.rev&&canRecreate()) recreate(); }
  @Override protected void attachBaseContext(Context base){ super.attachBaseContext(loc(base)); }
  @Override public void applyOverrideConfiguration(Configuration o){
    if(o!=null){ int ui=o.uiMode; o.setTo(getBaseContext().getResources().getConfiguration()); o.uiMode=ui; }
    super.applyOverrideConfiguration(o); }
}
