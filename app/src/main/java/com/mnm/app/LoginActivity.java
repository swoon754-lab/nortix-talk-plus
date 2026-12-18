package com.mnm.app;
import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import androidx.activity.result.ActivityResult;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.List;

/**
 * Sign in / sign up with an e-mail address (no phone number, no SMS):
 *   1) e-mail   2) password (new address: name + password first)   3) 6-digit code sent to that e-mail   4) Google account for the backup.
 * Login on a NEW phone restores the identity (keys, contacts, chats) from the encrypted backup in the person's own Google Drive;
 * the password is the key of that backup.
 */
public class LoginActivity extends BaseAct {
  static final int S_ONBOARD=-1, S_EMAIL=0, S_PASS=1, S_REG=2, S_MAIL=3, S_GOOGLE=4;
  LinearLayout col; int step=S_ONBOARD; int slide=0; boolean busy, linkDev, filesAck=true;
  float touchX0, touchY0;
  String pw="", name="", email="", flow="", hint="", mode="log";
  boolean restore=false; String pTok="", pUid="", pName="";           // login on a new phone: session is kept until the backup has been restored
  EditText fEmail, fPw, fPw2, fName, fCode;
  Button main; TextView status;
  final ActivityResultLauncher<Intent> gLauncher=registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), this::onGoogle);

  @Override protected void onCreate(Bundle b){
    super.onCreate(b); Store.init(this); linkDev=false;
    if(Auth.loggedIn()){ startActivity(new Intent(this,MainActivity.class)); finish(); return; }
    ScrollView sv=new ScrollView(this); sv.setBackgroundColor(UI.BG); sv.setFillViewport(true);
    col=new LinearLayout(this); col.setOrientation(LinearLayout.VERTICAL); col.setGravity(Gravity.CENTER_VERTICAL);
    int p=UI.dp(this,22); col.setPadding(p,p,p,p); sv.addView(col);
    sv.setOnTouchListener((v,e)->{
      if(step!=S_ONBOARD) return false;
      switch(e.getActionMasked()){
        case MotionEvent.ACTION_DOWN: touchX0=e.getX(); touchY0=e.getY(); break;
        case MotionEvent.ACTION_UP:
          float dx=e.getX()-touchX0, dy=e.getY()-touchY0;
          if(Math.abs(dx)>UI.dp(this,56)&&Math.abs(dx)>Math.abs(dy)*1.3f){
            if(dx<0&&slide<2){ slide++; render(); return true; }
            if(dx>0&&slide>0){ slide--; render(); return true; }
          }
          break;
      }
      return false;
    });
    setContentView(sv); render(); }

  boolean hasPerm(String p){ return checkSelfPermission(p)==PackageManager.PERMISSION_GRANTED; }
  boolean hasNotifPerm(){ return Build.VERSION.SDK_INT<33||hasPerm("android.permission.POST_NOTIFICATIONS"); }
  boolean hasMicPerm(){ return hasPerm(Manifest.permission.RECORD_AUDIO); }
  boolean hasCamPerm(){ return hasPerm(Manifest.permission.CAMERA); }

  void requestSinglePerm(String p,int rc){
    requestPermissions(new String[]{p},rc);
  }
  void requestAllOnboardingPerms(){
    List<String> req=new ArrayList<>();
    if(Build.VERSION.SDK_INT>=33&&!hasPerm("android.permission.POST_NOTIFICATIONS")) req.add("android.permission.POST_NOTIFICATIONS");
    if(!hasPerm(Manifest.permission.RECORD_AUDIO)) req.add(Manifest.permission.RECORD_AUDIO);
    if(!hasPerm(Manifest.permission.CAMERA)) req.add(Manifest.permission.CAMERA);
    if(!req.isEmpty()){
      Store.pb("asked",true);
      requestPermissions(req.toArray(new String[0]),100);
    } else {
      step=S_EMAIL; render();
    }
  }

  @Override public void onRequestPermissionsResult(int rc,String[] p,int[] r){
    super.onRequestPermissionsResult(rc,p,r);
    if(rc==100){ step=S_EMAIL; }
    render();
  }

  EditText field(String hint,int type){
    EditText e=new IncogEdit(this); e.setHint(hint); e.setSingleLine(true); e.setTextSize(18); e.setTextColor(UI.TXT()); e.setHintTextColor(UI.GRAY); e.setInputType(type);
    e.setBackground(UI.rr(this,0xFF111111,28)); e.setPadding(UI.dp(this,20),UI.dp(this,14),UI.dp(this,20),UI.dp(this,14));
    LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2); lp.topMargin=UI.dp(this,10); col.addView(e,lp); return e; }
  static final int PWT=InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD;

  void renderOnboarding(){
    col.removeAllViews();

    FrameLayout topBar=new FrameLayout(this);
    TextView brand=UI.tv(this,"Nortix Talk+",18,UI.ACC,true);
    topBar.addView(brand,new FrameLayout.LayoutParams(-2,-2,Gravity.START|Gravity.CENTER_VERTICAL));
    if(slide<2){
      TextView skip=UI.tv(this,Tx.s(this,"Пропустити","Skip"),14,UI.GRAY,true);
      skip.setPadding(UI.dp(this,10),UI.dp(this,6),UI.dp(this,4),UI.dp(this,6));
      skip.setOnClickListener(v->{ slide=2; render(); });
      topBar.addView(skip,new FrameLayout.LayoutParams(-2,-2,Gravity.END|Gravity.CENTER_VERTICAL));
    }
    col.addView(topBar,new LinearLayout.LayoutParams(-1,-2));

    int heroIcon=slide==0?Icons.SHIELD:(slide==1?Icons.WIFI:Icons.BELL);
    FrameLayout heroWrap=new FrameLayout(this);
    FrameLayout outer=new FrameLayout(this);
    outer.setBackground(UI.rr(this,0x1F2ECC71,52));
    FrameLayout inner=new FrameLayout(this);
    inner.setBackground(UI.rr(this,UI.ACCD,42));
    int ip=UI.dp(this,20); inner.setPadding(ip,ip,ip,ip);
    inner.addView(new Icons(this,heroIcon,UI.ACC),new FrameLayout.LayoutParams(-1,-1,Gravity.CENTER));
    outer.addView(inner,new FrameLayout.LayoutParams(UI.dp(this,82),UI.dp(this,82),Gravity.CENTER));
    LinearLayout.LayoutParams hlp=new LinearLayout.LayoutParams(UI.dp(this,104),UI.dp(this,104));
    hlp.gravity=Gravity.CENTER_HORIZONTAL; hlp.topMargin=UI.dp(this,18); hlp.bottomMargin=UI.dp(this,14);
    heroWrap.addView(outer,new FrameLayout.LayoutParams(-1,-1,Gravity.CENTER));
    col.addView(heroWrap,hlp);

    LinearLayout dots=new LinearLayout(this); dots.setOrientation(LinearLayout.HORIZONTAL); dots.setGravity(Gravity.CENTER);
    for(int i=0;i<3;i++){
      final int idx=i;
      View dot=new View(this);
      boolean active=(i==slide);
      dot.setBackground(UI.rr(this,active?UI.ACC:0xFF2D2D2D,6));
      LinearLayout.LayoutParams dlp=new LinearLayout.LayoutParams(UI.dp(this,active?28:10),UI.dp(this,8));
      dlp.leftMargin=UI.dp(this,4); dlp.rightMargin=UI.dp(this,4);
      dot.setOnClickListener(v->{ slide=idx; render(); });
      dots.addView(dot,dlp);
    }
    LinearLayout.LayoutParams dotsLp=new LinearLayout.LayoutParams(-1,-2);
    dotsLp.bottomMargin=UI.dp(this,14);
    col.addView(dots,dotsLp);

    if(slide==0){
      TextView ttl=UI.tv(this,Tx.s(this,"Візьміть приватність із собою","Take privacy with you"),26,UI.TXT(),true);
      ttl.setGravity(Gravity.CENTER); col.addView(ttl);
      TextView sub=UI.tv(this,Tx.s(this,
        "Будьте собою в кожному повідомленні. Наскрізне шифрування Double Ratchet (P-256 + AES-256-GCM) без номера телефону та SIM-карти.",
        "Be yourself in every message. End-to-end Double Ratchet encryption (P-256 + AES-256-GCM) with no phone number or SIM card required."),
        15,UI.GRAY,false);
      sub.setGravity(Gravity.CENTER); sub.setPadding(0,UI.dp(this,8),0,UI.dp(this,16)); col.addView(sub);

      LinearLayout card=UI.card(this);
      card.addView(featureRow(Icons.LOCK,
        Tx.s(this,"Наскрізне шифрування за замовчуванням","End-to-end encryption by default"),
        Tx.s(this,"Повідомлення, дзвінки та файли шифруються на пристрої — сервер бачить лише шифротекст.","Messages, calls, and files are encrypted on your device — the server only sees ciphertext.")));
      card.addView(featureRow(Icons.KEY,
        Tx.s(this,"Без номера телефону та SMS","No phone number or SMS"),
        Tx.s(this,"Реєстрація за поштою та миттєве підключення ПК за QR-сертифікатом ключа.","Sign in with e-mail and link your PC via QR key certificate.")));
      card.addView(featureRow(Icons.SHIELD,
        Tx.s(this,"Секретні чати з перевіркою 8×8","Secret Chats with 8×8 verification"),
        Tx.s(this,"Ізольовані ключі, захист від скриншотів, таймер самознищення та нуль слідів у бекапі.","Isolated keys, screenshot protection, self-destruct timer, and zero cloud traces.")));
      col.addView(card);

      Button next=UI.btn(this,Tx.s(this,"Далі →","Next →"),true);
      next.setOnClickListener(v->{ slide=1; render(); });
      col.addView(next);
    } else if(slide==1){
      TextView ttl=UI.tv(this,Tx.s(this,"Свобода зв'язку в будь-яких умовах","Communication without limits"),25,UI.TXT(),true);
      ttl.setGravity(Gravity.CENTER); col.addView(ttl);
      TextView sub=UI.tv(this,Tx.s(this,
        "Працює як через інтернет, так і повністю автономно через локальний Wi-Fi роутер, Wi-Fi Direct та Bluetooth Mesh.",
        "Works both online and completely offline over a local Wi-Fi router, Wi-Fi Direct, and Bluetooth Mesh."),
        15,UI.GRAY,false);
      sub.setGravity(Gravity.CENTER); sub.setPadding(0,UI.dp(this,8),0,UI.dp(this,16)); col.addView(sub);

      LinearLayout card=UI.card(this);
      card.addView(featureRow(Icons.CLIP,
        Tx.s(this,"Файли до 5 ГБ + шифрування паролем","Files up to 5 GB + password lock"),
        Tx.s(this,"Потокова передача блоками по 1 МБ, захист паролем AES-256 та вбудований переглядач файлів.","1 MB streaming chunks, AES-256 password lock, and built-in file viewer.")));
      card.addView(featureRow(Icons.WIFI,
        Tx.s(this,"Робота без інтернету (Offline Mesh)","Offline mode (LAN & Bluetooth Mesh)"),
        Tx.s(this,"Повідомлення, дзвінки та файли працюють через звичайний роутер навіть без кабелю провайдера.","Messages, calls, and files work over a powered router even without internet.")));
      card.addView(featureRow(Icons.BRUSH,
        Tx.s(this,"Фото-студія та форматування тексту","Pro Photo Studio & Rich Formatting"),
        Tx.s(this,"8 вкладок редагування фото, спойлери, підкреслення, закреслення та посилання при затисканні літачка.","8-tab photo editor, spoilers, underline, strikethrough, and links on Send-hold.")));
      col.addView(card);

      Button next=UI.btn(this,Tx.s(this,"Далі → Дозволи","Next → Permissions"),true);
      next.setOnClickListener(v->{ slide=2; render(); });
      col.addView(next);
      Button prev=UI.btn(this,"← "+getString(R.string.nx_back),false);
      prev.setOnClickListener(v->{ slide=0; render(); });
      col.addView(prev);
    } else {
      TextView ttl=UI.tv(this,Tx.s(this,"Дозволи для повноцінної роботи","App Permissions"),25,UI.TXT(),true);
      ttl.setGravity(Gravity.CENTER); col.addView(ttl);
      TextView sub=UI.tv(this,Tx.s(this,
        "Надайте доступ до сповіщень, файлів, мікрофона та відео, щоб не пропускати дзвінки й вільно ділитися медіа.",
        "Grant access to notifications, files, microphone, and video so you never miss calls and can freely share media."),
        14.5f,UI.GRAY,false);
      sub.setGravity(Gravity.CENTER); sub.setPadding(0,UI.dp(this,6),0,UI.dp(this,12)); col.addView(sub);

      LinearLayout card=UI.card(this);
      final boolean okNotif=hasNotifPerm();
      card.addView(permRow(Icons.BELL,
        Tx.s(this,"Сповіщення","Notifications"),
        Tx.s(this,"Миттєві повідомлення та вхідні аудіо/відеодзвінки","Instant messages and incoming audio/video calls"),
        okNotif,
        v->{ if(!okNotif&&Build.VERSION.SDK_INT>=33) requestSinglePerm("android.permission.POST_NOTIFICATIONS",101); }));

      card.addView(permRow(Icons.FOLDER,
        Tx.s(this,"Файли та медіа","Files & Media"),
        Tx.s(this,"Надсилання, збереження та вбудований перегляд файлів до 5 ГБ","Sending, saving, and built-in viewing of files up to 5 GB"),
        filesAck,
        v->{ filesAck=true; render(); }));

      final boolean okMic=hasMicPerm();
      card.addView(permRow(Icons.MIC,
        Tx.s(this,"Мікрофон","Microphone"),
        Tx.s(this,"Голосові повідомлення та захищені аудіодзвінки","Voice messages and encrypted audio calls"),
        okMic,
        v->{ if(!okMic) requestSinglePerm(Manifest.permission.RECORD_AUDIO,102); }));

      final boolean okCam=hasCamPerm();
      card.addView(permRow(Icons.VIDEO,
        Tx.s(this,"Відео та камера","Video & Camera"),
        Tx.s(this,"Захищені відеодзвінки, фото та сканування QR-кодів","Encrypted video calls, photos, and QR code scanning"),
        okCam,
        v->{ if(!okCam) requestSinglePerm(Manifest.permission.CAMERA,103); }));
      col.addView(card);

      boolean allGranted=okNotif&&okMic&&okCam;
      Button allowBtn=UI.btn(this,allGranted
        ? Tx.s(this,"Продовжити до входу →","Continue to Sign In →")
        : Tx.s(this,"Надати дозволи та продовжити","Allow permissions & continue"),true);
      allowBtn.setOnClickListener(v->requestAllOnboardingPerms());
      col.addView(allowBtn);

      if(!allGranted){
        Button skipBtn=UI.btn(this,Tx.s(this,"Продовжити пізніше","Continue later"),false);
        skipBtn.setOnClickListener(v->{ step=S_EMAIL; render(); });
        col.addView(skipBtn);
      }
      Button prev=UI.btn(this,"← "+getString(R.string.nx_back),false);
      prev.setOnClickListener(v->{ slide=1; render(); });
      col.addView(prev);
    }
  }

  View featureRow(int iconKind,String title,String desc){
    LinearLayout r=new LinearLayout(this); r.setOrientation(LinearLayout.HORIZONTAL); r.setGravity(Gravity.TOP);
    r.setPadding(0,UI.dp(this,10),0,UI.dp(this,10));
    FrameLayout icBox=new FrameLayout(this); icBox.setBackground(UI.rr(this,UI.ACCD,20));
    int ip=UI.dp(this,10); icBox.setPadding(ip,ip,ip,ip);
    icBox.addView(new Icons(this,iconKind,UI.ACC),new FrameLayout.LayoutParams(-1,-1,Gravity.CENTER));
    LinearLayout.LayoutParams ilp=new LinearLayout.LayoutParams(UI.dp(this,40),UI.dp(this,40));
    ilp.rightMargin=UI.dp(this,14); ilp.topMargin=UI.dp(this,2);
    r.addView(icBox,ilp);
    LinearLayout tc=new LinearLayout(this); tc.setOrientation(LinearLayout.VERTICAL);
    tc.addView(UI.tv(this,title,15.5f,UI.TXT(),true));
    TextView d=UI.tv(this,desc,13.5f,UI.GRAY,false); d.setPadding(0,UI.dp(this,2),0,0);
    tc.addView(d);
    r.addView(tc,new LinearLayout.LayoutParams(0,-2,1f));
    return r;
  }

  View permRow(int iconKind,String title,String desc,boolean granted,View.OnClickListener onTap){
    LinearLayout r=new LinearLayout(this); r.setOrientation(LinearLayout.HORIZONTAL); r.setGravity(Gravity.CENTER_VERTICAL);
    int p=UI.dp(this,10); r.setPadding(p,p,p,p);
    r.setBackground(UI.ripple(this,UI.rr(this,granted?0xFF15251D:0xFF1A1A1A,18),18));
    LinearLayout.LayoutParams rlp=new LinearLayout.LayoutParams(-1,-2); rlp.topMargin=UI.dp(this,6); r.setLayoutParams(rlp);

    FrameLayout icBox=new FrameLayout(this); icBox.setBackground(UI.rr(this,granted?0xFF1E3A2B:UI.ACCD,20));
    int ip=UI.dp(this,9); icBox.setPadding(ip,ip,ip,ip);
    icBox.addView(new Icons(this,iconKind,granted?0xFF4ADE80:UI.ACC),new FrameLayout.LayoutParams(-1,-1,Gravity.CENTER));
    LinearLayout.LayoutParams ilp=new LinearLayout.LayoutParams(UI.dp(this,38),UI.dp(this,38));
    ilp.rightMargin=UI.dp(this,12);
    r.addView(icBox,ilp);

    LinearLayout tc=new LinearLayout(this); tc.setOrientation(LinearLayout.VERTICAL);
    tc.addView(UI.tv(this,title,15f,UI.TXT(),true));
    tc.addView(UI.tv(this,desc,12.5f,UI.GRAY,false));
    r.addView(tc,new LinearLayout.LayoutParams(0,-2,1f));

    TextView badge=UI.tv(this,granted?"✓":Tx.s(this,"Дозволити","Allow"),12.5f,granted?0xFF4ADE80:UI.ACC,true);
    badge.setBackground(UI.rr(this,granted?0xFF1E3A2B:0xFF242424,12));
    badge.setPadding(UI.dp(this,10),UI.dp(this,5),UI.dp(this,10),UI.dp(this,5));
    LinearLayout.LayoutParams blp=new LinearLayout.LayoutParams(-2,-2); blp.leftMargin=UI.dp(this,8);
    r.addView(badge,blp);
    r.setOnClickListener(onTap);
    return r;
  }

  void render(){
    if(step==S_ONBOARD){ renderOnboarding(); return; }
    col.removeAllViews();
    TextView t=UI.tv(this,getString(R.string.app_name),30,UI.ACC,true); t.setGravity(Gravity.CENTER); col.addView(t);
    String sub;
    switch(step){
      case S_PASS: sub=getString(R.string.nx_pass_info); break;
      case S_REG: sub=getString(R.string.nx_reg_info); break;
      case S_MAIL: sub=getString(R.string.nx_mail_info,hint); break;
      case S_GOOGLE: sub=getString(restore?R.string.nx_gdrive_restore:R.string.nx_gdrive_info); break;
      default: sub=getString(R.string.nx_email_info); }
    TextView s=UI.tv(this,sub,15,UI.GRAY,false); s.setGravity(Gravity.CENTER);
    s.setPadding(0,UI.dp(this,10),0,UI.dp(this,14)); col.addView(s);
    int btnText=R.string.nx_next;
    switch(step){
      case S_EMAIL: fEmail=field("name@example.com",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS); fEmail.setText(email); break;
      case S_PASS: fPw=field(getString(R.string.nx_password),PWT); break;
      case S_REG:
        fName=field(getString(R.string.nx_name),InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        fPw=field(getString(R.string.nx_password_new),PWT); fPw2=field(getString(R.string.nx_password2),PWT); btnText=R.string.nx_register; break;
      case S_MAIL: fCode=field(getString(R.string.nx_mail_code),InputType.TYPE_CLASS_NUMBER); btnText=R.string.nx_confirm; break;
      case S_GOOGLE: btnText=R.string.nx_gdrive_choose; break; }
    status=UI.tv(this,"",14,UI.GRAY,false); status.setGravity(Gravity.CENTER); status.setPadding(0,UI.dp(this,10),0,0); col.addView(status);
    main=UI.btn(this,getString(btnText),true); LinearLayout.LayoutParams bl=new LinearLayout.LayoutParams(-1,UI.dp(this,56)); bl.topMargin=UI.dp(this,16); col.addView(main,bl);
    main.setOnClickListener(v->onMain());
    if(step==S_EMAIL){
      Button obBtn=UI.btn(this,"← "+Tx.s(this,"Про додаток та дозволи","Welcome & Permissions"),false);
      LinearLayout.LayoutParams obl=new LinearLayout.LayoutParams(-1,UI.dp(this,50)); obl.topMargin=UI.dp(this,10);
      col.addView(obBtn,obl);
      obBtn.setOnClickListener(v->{ if(!busy){ step=S_ONBOARD; slide=0; render(); } });
    }
    if(step==S_GOOGLE&&!DriveBackup.supported()) main.setVisibility(android.view.View.GONE);
    if(step==S_GOOGLE&&!restore){ Button skip=UI.btn(this,getString(R.string.nx_gdrive_skip),false); LinearLayout.LayoutParams l3=new LinearLayout.LayoutParams(-1,UI.dp(this,52)); l3.topMargin=UI.dp(this,8);
      col.addView(skip,l3); skip.setOnClickListener(v->{ if(!busy) toMain(); }); }
    if(step==S_GOOGLE&&restore){
      Button fresh=UI.btn(this,getString(R.string.nx_gdrive_fresh),false); LinearLayout.LayoutParams l4=new LinearLayout.LayoutParams(-1,UI.dp(this,52)); l4.topMargin=UI.dp(this,8);
      col.addView(fresh,l4); fresh.setOnClickListener(v->{ if(busy) return;
        new android.app.AlertDialog.Builder(this).setMessage(R.string.nx_fresh_q).setPositiveButton(android.R.string.ok,(d,w)->freshStart()).setNegativeButton(android.R.string.cancel,null).show(); }); }
    if(step!=S_EMAIL&&!(step==S_GOOGLE&&!restore)){ Button back=UI.btn(this,getString(R.string.nx_back),false); LinearLayout.LayoutParams l2=new LinearLayout.LayoutParams(-1,UI.dp(this,52)); l2.topMargin=UI.dp(this,8);
      col.addView(back,l2); back.setOnClickListener(v->{ if(busy) return; if(step==S_MAIL) step=mode.equals("reg")?S_REG:S_PASS; else { restore=false; step=S_EMAIL; } render(); }); } }

  @Override public void onBackPressed(){
    if(step==S_ONBOARD&&slide>0){ slide--; render(); return; }
    if(step==S_EMAIL){ step=S_ONBOARD; slide=2; render(); return; }
    super.onBackPressed();
  }

  void setBusy(boolean b){ busy=b; if(main!=null){ main.setEnabled(!b); main.setAlpha(b?0.5f:1f); } if(status!=null) status.setText(b?"…":""); }
  void toast(int res){ runOnUiThread(() -> { setBusy(false); Toast.makeText(this,res,Toast.LENGTH_LONG).show(); }); }
  void toast(String s){ runOnUiThread(() -> { setBusy(false); Toast.makeText(this,s,Toast.LENGTH_LONG).show(); }); }
  void go(final int st){ runOnUiThread(() -> { busy=false; step=st; render(); }); }
  static String txt(EditText e){ return e==null?"":e.getText().toString().trim(); }

  void onMain(){
    if(busy) return;
    switch(step){
      case S_EMAIL: email=txt(fEmail).toLowerCase(java.util.Locale.ROOT);
        if(!email.matches("[^@\\s,;<>\"]+@[^@\\s,;<>\"]+\\.[^@\\s,;<>\"]{2,}")){ toast(R.string.nx_email_bad); return; }
        go(S_PASS); break;
      case S_PASS: pw=txt(fPw); if(pw.length()<8){ toast(R.string.nx_pw_short); return; } login1(); break;
      case S_REG: register1(); break;
      case S_MAIL: confirmMail(); break;
      case S_GOOGLE: setBusy(true); DriveBackup.choose(this,gLauncher); break; } }

  String err(JSONObject r){ return r==null?"net":r.optString("err","net"); }
  void showErr(String e){
    int m=R.string.nx_net;
    switch(e){
      case "pw": m=R.string.nx_pw_wrong; break; case "locked": m=R.string.nx_locked; break; case "rate": m=R.string.nx_rate; break;
      case "mail": m=R.string.nx_mail_failed; break; case "email": m=R.string.nx_email_bad; break;
      case "exists": m=R.string.nx_exists; break; case "code": m=R.string.nx_code_bad; break; case "expired": case "tries": m=R.string.nx_code_expired; break;
      case "nobackup": m=R.string.nx_nobackup; break; }
    toast(m); }

  // ---------------- 2) password (existing account) ----------------
  void login1(){
    setBusy(true); mode="log";
    new Thread(() -> { try{
      JSONObject r=Conn.rpc(new JSONObject().put("op","log1").put("email",email).put("pwk",Auth.pwk(email,pw)).put("device",DevSec.devName()));
      if(r.optBoolean("ok")){ flow=r.getString("flow"); hint=r.optString("hint"); go(S_MAIL); }
      else if("nouser".equals(err(r))) go(S_REG);       // new address: ask for the name and a new password
      else showErr(err(r));
    }catch(Exception e){ toast(R.string.nx_net); } }).start(); }

  // ---------------- 2b) new account ----------------
  void register1(){
    name=txt(fName); pw=txt(fPw); String p2=txt(fPw2);
    if(name.isEmpty()){ toast(R.string.nx_name_bad); return; }
    if(pw.length()<8){ toast(R.string.nx_pw_short); return; }
    if(!pw.equals(p2)){ toast(R.string.lock_mismatch); return; }
    setBusy(true); mode="reg"; Store.ps("name",name);
    new Thread(this::regThread).start(); }

  /** Sends reg1 for the current name / pw / e-mail (runs on a background thread). */
  void regThread(){ try{
      long ts=System.currentTimeMillis();
      String sig=Crypto.b64(Crypto.sign(Store.signPriv(),Crypto.u8("nx-reg|"+Store.id()+"|"+ts)));      // proves that I hold the identity key
      JSONObject r=Conn.rpc(new JSONObject().put("op","reg1").put("email",email).put("pwk",Auth.pwk(email,pw)).put("id",Store.id()).put("sp",Store.sp())
        .put("dh",Crypto.b64(Store.dhPub())).put("dt",Store.dhTs()).put("name",name).put("device",DevSec.devName()).put("ts",ts).put("sig",sig));
      if(r.optBoolean("ok")){ flow=r.getString("flow"); hint=r.optString("hint"); go(S_MAIL); }
      else if("exists".equals(err(r))){ toast(R.string.nx_exists); go(S_PASS); }
      else showErr(err(r));
    }catch(Exception e){ toast(R.string.nx_net); } }

  /** New phone, no Google backup: delete the old account of this e-mail and register it again from scratch (new keys, empty chats). */
  void freshStart(){
    setBusy(true);
    new Thread(() -> { try{
      JSONObject d=Conn.rpcAs(pTok,new JSONObject().put("op","delete_account").put("pwk",Auth.pwk(email,pw)));
      if(!d.optBoolean("ok")){ showErr(err(d)); return; }
      restore=false; pTok=""; pUid=""; mode="reg";
      name=pName.isEmpty()?email.substring(0,email.indexOf('@')):pName; Store.ps("name",name);
      regThread();
    }catch(Exception e){ toast(R.string.nx_net); } }).start(); }

  // ---------------- 3) e-mail code ----------------
  void confirmMail(){
    final String code=txt(fCode); if(code.length()!=6){ toast(R.string.nx_code_bad); return; }
    setBusy(true);
    new Thread(() -> { try{
      boolean reg=mode.equals("reg");
      JSONObject q=new JSONObject().put("op",reg?"reg2":"log2").put("flow",flow).put("code",code).put("device",DevSec.devName());
      if(!reg){
        if(linkDev&&!Store.isLinked()) q.put("link",true);
        else q.put("have",Store.devId());
      }
      JSONObject r=Conn.rpc(q);
      if(!r.optBoolean("ok")){ showErr(err(r)); return; }
      String tok=r.getString("token"), uid=r.getString("id");
      if(!reg&&linkDev&&!uid.equals(Store.devId())){        // Google TV / secondary device linked to the phone
        Store.p.edit().putString("acc_id",uid).putBoolean("is_linked",true).putString("dev_cert","")
          .putString("name",r.optString("name",Store.name())).commit();
        Auth.setToken(tok);
        Conn.ensure();
        toMain(); return; }
      if(!reg&&!uid.equals(Store.devId())){                 // another phone: nothing is saved here until the backup from Google Drive has been restored
        pTok=tok; pUid=uid; pName=r.optString("name",""); restore=true; go(S_GOOGLE); return; }
      Auth.setToken(tok);
      if(!reg) Store.ps("name",r.optString("name",Store.name()));
      if(!DriveBackup.supported()){ Conn.ensure(); toMain(); return; }
      DriveBackup.setKey(pw);                               // from now on the backup key is kept (not the password)
      Conn.ensure();
      restore=false; go(S_GOOGLE);                          // optional: where the automatic backup goes
    }catch(Exception e){ toast(R.string.nx_net); } }).start(); }

  // ---------------- 4) Google account (backup) ----------------
  void onGoogle(ActivityResult res){
    final String acc=DriveBackup.accountFrom(res.getData());
    if(acc==null){ toast(getString(R.string.nx_gdrive_failed)+(DriveBackup.lastErr.isEmpty()?"":"\n["+DriveBackup.lastErr+"]")); return; }
    setBusy(true);
    if(!restore){ DriveBackup.setAccount(acc); DriveBackup.nowAsync(); toMain(); return; }
    new Thread(() -> { try{
      byte[] bk=DriveBackup.download(acc);
      if(bk==null){ toast(R.string.nx_nobackup); return; }
      try{ Transfer.imp(bk,pw); }catch(SecurityException se){ toast(R.string.nx_backup_pw); return; }
      if(!pUid.equals(Store.id())){ Store.reset(); toast(R.string.nx_nobackup); return; }
      Auth.setToken(pTok); Store.ps("name",pName.isEmpty()?Store.name():pName);
      DriveBackup.setAccount(acc); DriveBackup.setKey(pw);
      Conn.ensure();
      try{ Conn.call(new JSONObject().put("op","activate"),20000); }catch(Exception e){}      // the old phone is signed out only now
      DriveBackup.nowAsync();
      toMain();
    }catch(Exception e){ toast(R.string.nx_gdrive_failed); } }).start(); }

  void toMain(){ runOnUiThread(() -> { startActivity(new Intent(this,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TASK)); finish(); }); }
}
