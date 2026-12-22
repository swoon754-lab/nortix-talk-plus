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
import org.json.JSONArray;
import org.json.JSONObject;
import java.security.PrivateKey;
import java.util.ArrayList;
import java.util.List;

/**
 * Sign in / sign up with an e-mail address (no phone number, no SMS):
 *   1) e-mail   2) password (new address: name + password first)   3) 6-digit code sent to that e-mail   4) Google account for the backup.
 * Login on a NEW phone restores the identity (keys, contacts, chats) from the encrypted backup in the person's own Google Drive;
 * the password is the key of that backup.
 */
public class LoginActivity extends BaseAct {
  static final int S_ONBOARD=-1, S_EMAIL=0, S_PASS=1, S_REG=2, S_MAIL=3, S_GOOGLE=4,
    S_RECOVER=5, S_REC_PHRASE=6, S_REC_VERIFY=7, S_REC_CODES=8, S_REC_SAVE=9, S_REC_OFFER=10;
  LinearLayout col; int step=S_ONBOARD; int slide=0; boolean busy, linkDev, filesAck=true;
  float touchX0, touchY0;
  String pw="", name="", email="", flow="", hint="", mode="log";
  boolean restore=false; String pTok="", pUid="", pName=""; boolean loginHasRec; // login on a new phone: session is kept until the backup has been restored
  EditText fEmail, fPw, fPw2, fName, fCode, fPhrase;
  EditText[] fVerify; int[] verifyIdx;
  Button main; TextView status;
  // recovery state is written by worker threads and read by the UI thread
  volatile String phrase=""; volatile Recovery.Keys recKeys; volatile byte[] recBlob; volatile long recVersion; volatile String recUid=""; volatile PrivateKey recPriv;
  volatile String recNonce="", recBlobB64=""; volatile String[] recCodes;
  volatile RecPending pend;                       // unfinished phrase setup, also kept in the encrypted prefs (see RecPending)
  boolean inApp, afterGoogle=true, resuming, reregistering;      // inApp: opened from Settings by a signed-in phone
  String recAct="";                               // Intent extra "rec": "create" | "del"
  final ActivityResultLauncher<Intent> gLauncher=registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), this::onGoogle);

  @Override protected void onCreate(Bundle b){
    super.onCreate(b); Store.init(this); linkDev=false;
    String ra=getIntent()==null?null:getIntent().getStringExtra("rec"); recAct=ra==null?"":ra;
    pend=loadPending(); if(pend!=null&&pend.expired(System.currentTimeMillis())) clearPending();
    inApp=Auth.loggedIn()&&("create".equals(recAct)||"del".equals(recAct));
    if(Auth.loggedIn()&&pend==null&&!inApp){ startActivity(new Intent(this,MainActivity.class)); finish(); return; }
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
    setContentView(sv);
    if(pend!=null) resumePending();
    else if(inApp&&"create".equals(recAct)) startMigration();
    else if(inApp) startDeleteFlow();
    else render(); }

  boolean isRecoveryStep(){ return step==S_MAIL&&!"log".equals(mode); }         // phrase, backup codes and QR may be screenshotted; only code entry is secured
  boolean recCodeMode(){ return "rec".equals(mode)||"del".equals(mode); }
  @Override protected boolean isSecure(){ return isRecoveryStep(); }
  @Override protected void onResume(){ super.onResume(); applyRecoverySecure(); }
  void applyRecoverySecure(){
    if(isRecoveryStep()) getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE);
    else getWindow().clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE); }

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
  EditText fieldMulti(String hint,int type){
    EditText e=new IncogEdit(this); e.setHint(hint); e.setSingleLine(false); e.setMinLines(3); e.setGravity(Gravity.TOP); e.setTextSize(18);
    e.setTextColor(UI.TXT()); e.setHintTextColor(UI.GRAY); e.setInputType(type);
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
    applyRecoverySecure();
    if(step==S_ONBOARD){ renderOnboarding(); return; }
    if(step==S_REC_PHRASE){ renderPhrase(); return; }
    if(step==S_REC_VERIFY){ renderVerify(); return; }
    if(step==S_REC_CODES){ renderCodes(); return; }
    if(step==S_REC_SAVE){ renderSave(); return; }
    if(step==S_REC_OFFER){ renderOffer(); return; }
    col.removeAllViews();
    TextView t=UI.tv(this,getString(R.string.app_name),30,UI.ACC,true); t.setGravity(Gravity.CENTER); col.addView(t);
    String sub;
    switch(step){
      case S_PASS: sub=getString(R.string.nx_pass_info); break;
      case S_REG: sub=Tx.s(this,"Новий акаунт: введіть ім'я. Далі ми покажемо фразу відновлення — вона замінює пароль. E-mail потрібен лише для коду підтвердження.","New account: enter a name. Next we will show a recovery phrase — it replaces a password. E-mail is only for the confirmation code."); break;
      case S_MAIL: sub=recCodeMode()?Tx.s(this,"Введіть 6-значний код з листа або 10-символьний код входу.","Enter the 6-digit code from the e-mail or a 10-character sign-in code."):getString(R.string.nx_mail_info,hint); break;
      case S_GOOGLE: sub=getString(restore?R.string.nx_gdrive_restore:R.string.nx_gdrive_info); break;
      case S_RECOVER: sub="del".equals(mode)
        ?Tx.s(this,"Введіть фразу відновлення, запис якої потрібно видалити з сервера. Потім підтвердіть кодом.","Enter the recovery phrase whose server record you want to delete, then confirm with a code.")
        :Tx.s(this,"Введіть 12 або 24 слова вашої фрази відновлення через пробіл.","Enter the 12 or 24 words of your recovery phrase separated by spaces."); break;
      default: sub=getString(R.string.nx_email_info); }
    TextView s=UI.tv(this,sub,15,UI.GRAY,false); s.setGravity(Gravity.CENTER);
    s.setPadding(0,UI.dp(this,10),0,UI.dp(this,14)); col.addView(s);
    int btnText=R.string.nx_next;
    switch(step){
      case S_EMAIL: fEmail=field("name@example.com",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS); fEmail.setText(email); break;
      case S_PASS: fPw=field(getString(R.string.nx_password),PWT); break;
      case S_REG:
        fName=field(getString(R.string.nx_name),InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_CAP_WORDS); btnText=R.string.nx_register; break;
      case S_MAIL:
        fCode=field(recCodeMode()?Tx.s(this,"Код з листа або код входу","E-mail or backup code"):getString(R.string.nx_mail_code),
          recCodeMode()?InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS:InputType.TYPE_CLASS_NUMBER);
        btnText=R.string.nx_confirm; break;
      case S_RECOVER: fPhrase=fieldMulti(Tx.s(this,"abandon abandon ... about","abandon abandon ... about"),InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_MULTI_LINE|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS); fPhrase.setText(phrase); break;
      case S_GOOGLE: btnText=R.string.nx_gdrive_choose; break; }
    status=UI.tv(this,"",14,UI.GRAY,false); status.setGravity(Gravity.CENTER); status.setPadding(0,UI.dp(this,10),0,0); col.addView(status);
    main=UI.btn(this,getString(btnText),true); LinearLayout.LayoutParams bl=new LinearLayout.LayoutParams(-1,UI.dp(this,56)); bl.topMargin=UI.dp(this,16); col.addView(main,bl);
    main.setOnClickListener(v->onMain());
    if(step==S_PASS){
      Button recBtn=UI.btn(this,Tx.s(this,"Відновити за фразою","Restore with recovery phrase"),false);
      LinearLayout.LayoutParams rlp=new LinearLayout.LayoutParams(-1,UI.dp(this,52)); rlp.topMargin=UI.dp(this,10);
      col.addView(recBtn,rlp);
      recBtn.setOnClickListener(v->{ if(!busy){ mode="rec"; go(S_RECOVER); } }); }
    if(step==S_EMAIL){
      Button recBtn=UI.btn(this,Tx.s(this,"Відновити за фразою","Restore with recovery phrase"),false);
      LinearLayout.LayoutParams rlp=new LinearLayout.LayoutParams(-1,UI.dp(this,52)); rlp.topMargin=UI.dp(this,10);
      col.addView(recBtn,rlp);
      recBtn.setOnClickListener(v->{ if(!busy){ mode="rec"; go(S_RECOVER); } });
      Button regBtn=UI.btn(this,Tx.s(this,"Створити новий акаунт","Create a new account"),false);
      LinearLayout.LayoutParams nlp=new LinearLayout.LayoutParams(-1,UI.dp(this,52)); nlp.topMargin=UI.dp(this,8);
      col.addView(regBtn,nlp);
      regBtn.setOnClickListener(v->{ if(busy) return;
        String e=txt(fEmail).toLowerCase(java.util.Locale.ROOT);
        if(!e.matches("[^@\\s,;<>\"]+@[^@\\s,;<>\"]+\\.[^@\\s,;<>\"]{2,}")){ toast(R.string.nx_email_bad); return; }
        email=e; mode="reg"; go(S_REG); });
      Button obBtn=UI.btn(this,"← "+Tx.s(this,"Про додаток та дозволи","Welcome & Permissions"),false);
      LinearLayout.LayoutParams obl=new LinearLayout.LayoutParams(-1,UI.dp(this,50)); obl.topMargin=UI.dp(this,8);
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
      col.addView(back,l2); back.setOnClickListener(v->{ if(busy) return;
        if(step==S_MAIL) step=resuming?S_REC_SAVE:(mode.equals("reg")?S_REG:(recCodeMode()?S_RECOVER:S_PASS));
        else if(inApp){ finish(); return; }
        else { restore=false; step=S_EMAIL; mode="log"; }
        render(); }); } }

  @Override public void onBackPressed(){
    if(step==S_ONBOARD&&slide>0){ slide--; render(); return; }
    if(step==S_EMAIL){ step=S_ONBOARD; slide=2; render(); return; }
    if(step==S_RECOVER){ if(!busy){ if(inApp) finish(); else { mode="log"; step=S_EMAIL; render(); } } return; }
    if(step==S_REC_PHRASE){ if(!busy) backFromPhrase(); return; }
    if(step==S_REC_OFFER) return;
    if(step==S_REC_VERIFY){ if(!busy){ step=S_REC_PHRASE; render(); } return; }
    if(step==S_REC_CODES||step==S_REC_SAVE) return;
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
        probeEmail(); break;
      case S_PASS: pw=txt(fPw); if(pw.length()<8){ toast(R.string.nx_pw_short); return; } login1(); break;
      case S_REG: register1(); break;
      case S_MAIL: confirmMail(); break;
      case S_RECOVER: if("del".equals(mode)) confirmDelete(); else startRecoveryLogin(); break;
      case S_GOOGLE: setBusy(true); DriveBackup.choose(this,gLauncher); break; } }

  String err(JSONObject r){ return r==null?"net":r.optString("err","net"); }
  void showErr(String e){
    int m=R.string.nx_net;
    switch(e){
      case "pw": m=R.string.nx_pw_wrong; break; case "locked": m=R.string.nx_locked; break; case "rate": m=R.string.nx_rate; break;
      case "mail": m=R.string.nx_mail_failed; break; case "email": m=R.string.nx_email_bad; break;
      case "exists": m=R.string.nx_exists; break; case "code": m=R.string.nx_code_bad; break; case "expired": case "tries": m=R.string.nx_code_expired; break;
      case "nobackup": m=R.string.nx_nobackup; break;
      case "phrase": toast(Tx.s(this,"Цей акаунт входить через фразу відновлення.","This account signs in with its recovery phrase.")); return;
      case "sig": toast(Tx.s(this,"Помилка підпису. Перевірте годинник телефону.","Signature error. Check the phone clock.")); return;
      case "version": toast(Tx.s(this,"Сервер має новішу версію запису. Спробуйте ще раз.","The server has a newer record version. Try again.")); return;
      case "lookup": toast(Tx.s(this,"Ця фраза вже використовується. Створіть нову.","This phrase is already in use. Create a new one.")); return;
      case "session": toast(Tx.s(this,"Сесія недійсна. Увійдіть ще раз.","The session is no longer valid. Sign in again.")); return;
      case "idtaken": toast(Tx.s(this,"Цей пристрій уже має акаунт на сервері. Увійдіть за фразою відновлення або вийдіть, щоб створити новий.","This device already has an account on the server. Sign in with its recovery phrase, or sign out to create a new one.")); return;
      case "id": toast(Tx.s(this,"Невірний ключ пристрою. Спробуйте ще раз.","Invalid device key. Try again.")); return;
      case "bad": toast(Tx.s(this,"Помилка запиту. Спробуйте ще раз.","Request error. Try again.")); return; }
    toast(m); }

  /** Before asking for a password, ask the server whether this e-mail has an account at all: new -> name/phrase, phrase -> recovery screen, pass -> password. */
  void probeEmail(){
    setBusy(true);
    new Thread(() -> { try{
      JSONObject r=Conn.rpc(new JSONObject().put("op","log_info").put("email",email));
      if(r==null||!r.optBoolean("ok")){ showErr(err(r)); return; }
      String st=r.optString("state","pass");
      if("phrase".equals(st)){
        runOnUiThread(() -> { busy=false; mode="rec"; Toast.makeText(this,Tx.s(this,"Цей акаунт входить через фразу відновлення.","This account signs in with its recovery phrase."),Toast.LENGTH_LONG).show(); step=S_RECOVER; render(); });
      } else if("new".equals(st)){
        mode="log"; go(S_REG);
      } else go(S_PASS);
    }catch(Exception e){ toast(R.string.nx_net); } }).start(); }

  // ---------------- 2) password (existing account) ----------------
  void login1(){
    setBusy(true); mode="log";
    new Thread(() -> { try{
      JSONObject r=Conn.rpc(new JSONObject().put("op","log1").put("email",email).put("pwk",Auth.pwk(email,pw)).put("device",DevSec.devName()));
      if(r.optBoolean("ok")){ flow=r.getString("flow"); hint=r.optString("hint"); go(S_MAIL); }
      else if("nouser".equals(err(r))) go(S_REG);       // new address: ask for the name and a new phrase
      else if("phrase".equals(err(r))){ runOnUiThread(() -> { busy=false; mode="rec"; Toast.makeText(this,Tx.s(this,"Цей акаунт входить через фразу відновлення.","This account signs in with its recovery phrase."),Toast.LENGTH_LONG).show(); step=S_RECOVER; render(); }); }
      else showErr(err(r));
    }catch(Exception e){ toast(R.string.nx_net); } }).start(); }

  // ---------------- 2b) new account: phrase first, no password ----------------
  void register1(){
    name=txt(fName); if(name.isEmpty()){ toast(R.string.nx_name_bad); return; }
    Store.ps("name",name); mode="reg"; resuming=false; reregistering=false;
    phrase=Recovery.generate(12); verifyIdx=null; recKeys=null; recBlob=null; recCodes=null; recVersion=0; recUid=""; recPriv=null; recNonce=""; recBlobB64="";
    go(S_REC_PHRASE); }

  /** Sends reg1 after the 3-word phrase check (runs on a background thread). */
  void regThread(){ try{
      if(recKeys==null) recKeys=Recovery.derive(Recovery.normalize(phrase));
      long ts=System.currentTimeMillis();
      String sig=Crypto.b64(Crypto.sign(Store.signPriv(),Crypto.u8("nx-reg|"+Store.id()+"|"+ts)));      // proves that I hold the identity key
      JSONObject r=Conn.rpc(new JSONObject().put("op","reg1").put("email",email).put("id",Store.id()).put("sp",Store.sp())
        .put("dh",Crypto.b64(Store.dhPub())).put("dt",Store.dhTs()).put("name",name).put("device",DevSec.devName()).put("ts",ts).put("sig",sig));
      if(r.optBoolean("ok")){ flow=r.getString("flow"); hint=r.optString("hint"); go(S_MAIL); }
      else if("idtaken".equals(err(r))){
        if(reregistering && pend!=null){              // the account actually still exists on the server: sign in instead of re-registering
          runOnUiThread(() -> { busy=false; clearPending(); wipeRecoveryState(); mode="log";
            Toast.makeText(this,Tx.s(this,"Акаунт для цього пристрою вже існує на сервері. Увійдіть за фразою відновлення.","This device already has an account on the server. Sign in with its recovery phrase."),Toast.LENGTH_LONG).show();
            step=S_EMAIL; render(); });
        } else toast(Tx.s(this,"Цей пристрій уже має акаунт. Вийдіть, щоб створити новий.","This device already has an account. Sign out to create a new one.")); }
      else if("exists".equals(err(r))){
        if(reregistering && pend!=null){     // the entered e-mail already belongs to another account: keep the phrase, ask for a free e-mail
          final RecPending p=pend;
          runOnUiThread(() -> { busy=false; Toast.makeText(this,Tx.s(this,"Цей e-mail уже зареєстрований. Введіть інший e-mail або увійдіть за фразою цього акаунта.","This e-mail is already registered. Enter another e-mail or sign in with this account's phrase."),Toast.LENGTH_LONG).show(); askRecoveryEmail(p,true); });
        } else if(resuming){                 // the first attempt DID reach the server: the account already has its phrase record
          resuming=false; clearPending(); wipeRecoveryState(); mode="log";
          toast(Tx.s(this,"Акаунт уже має фразу відновлення. Увійдіть за фразою.","This account already has a recovery phrase. Sign in with the phrase."));
          go(S_EMAIL); }
        else { toast(R.string.nx_exists); mode="log"; go(S_PASS); } }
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
      phrase=Recovery.generate(12); recKeys=null; verifyIdx=null; recVersion=0; recBlob=null; recCodes=null; recUid=""; recPriv=null; recNonce=""; recBlobB64="";
      go(S_REC_PHRASE);
    }catch(Exception e){ toast(R.string.nx_net); } }).start(); }

  // ---------------- 3) e-mail code ----------------
  void confirmMail(){
    final String raw=txt(fCode), code=Recovery.cleanCode(raw);
    if(recCodeMode()){
      if(!code.matches("[0-9]{6}")&&!code.matches("[0-9a-fA-F]{10}")){
        toast(Tx.s(this,"Введіть 6-значний код з листа або 10-символьний код входу.","Enter the 6-digit e-mail code or a 10-character sign-in code.")); return; }
    } else if(code.length()!=6){ toast(R.string.nx_code_bad); return; }
    setBusy(true);
    new Thread(() -> { try{
      if("del".equals(mode)){ finishRecoveryDelete(code); return; }
      if("rec".equals(mode)){ finishRecoveryLogin(code); return; }
      boolean reg="reg".equals(mode);
      JSONObject q=new JSONObject().put("op",reg?"reg2":"log2").put("flow",flow).put("code",code).put("device",DevSec.devName());
      if(!reg){
        if(linkDev&&!Store.isLinked()) q.put("link",true);
        else q.put("have",Store.devId());
      }
      JSONObject r=Conn.rpc(q);
      if(r==null||!r.optBoolean("ok")){ showErr(err(r)); return; }
      String tok=r.getString("token"), uid=r.getString("id");
      if(reg){
        if(!uid.equals(Store.devId())){ toast(R.string.nx_net); return; }
        saveRegistrationRecovery(tok,uid,r.optString("name",name)); return;
      }
      if(linkDev&&!uid.equals(Store.devId())){        // Google TV / secondary device linked to the phone
        Store.p.edit().putString("acc_id",uid).putBoolean("is_linked",true).putString("dev_cert","")
          .putString("name",r.optString("name",Store.name())).commit();
        Auth.setToken(tok);
        Store.p.edit().putBoolean("twofa",r.optBoolean("twofa",true)).putLong("tfa_off",r.optLong("twofa_off",0)).apply();
        Conn.ensure();
        toMain(); return; }
      if(!uid.equals(Store.devId())){                 // another phone: nothing is saved here until the backup from Google Drive has been restored
        loginHasRec=r.optBoolean("has_rec",false);
        pTok=tok; pUid=uid; pName=r.optString("name",""); restore=true; go(S_GOOGLE); return; }
      Auth.setToken(tok);
      Store.ps("name",r.optString("name",Store.name()));
      Store.ps("email",email);
      loginHasRec=r.optBoolean("has_rec",false);
      Store.p.edit().putBoolean("rec_done",loginHasRec).putBoolean("rv_on",loginHasRec)
        .putBoolean("twofa",r.optBoolean("twofa",true)).putLong("tfa_off",r.optLong("twofa_off",0)).apply();
      if(DriveBackup.supported()) DriveBackup.setKey(pw);   // from now on the backup key is kept (not the password)
      Conn.ensure();
      afterLogin(true);                                     // offers a recovery phrase to an account that has none, then Google / main screen
    }catch(Exception e){ toast(R.string.nx_net); } }).start(); }

  String recErr(String e){
    switch(e){
      case "sig": return Tx.s(this,"Помилка підпису. Перевірте годинник телефону.","Signature error. Check the phone clock.");
      case "bad": return Tx.s(this,"Сервер відхилив дані.","The server rejected the data.");
      case "rate": return Tx.s(this,"Занадто багато спроб. Спробуйте пізніше.","Too many attempts. Try later.");
      case "big": return Tx.s(this,"Експорт акаунта завеликий для сервера.","The account export is too large for the server.");
      case "lookup": return Tx.s(this,"Ця фраза вже використовується. Створіть нову.","This phrase is already in use. Create a new one.");
      case "session": return Tx.s(this,"Сесія недійсна.","The session is no longer valid.");
      default: return getString(R.string.nx_net); } }

  // ---- unfinished setup: kept in the encrypted prefs so that a killed app can continue (see RecPending)
  static boolean hasPending(){
    try{
      if(Store.p==null) return false;
      String raw=Store.s(RecPending.PREF,""); if(raw.isEmpty()) return false;
      RecPending p=RecPending.decode(raw);
      if(p==null){ Store.p.edit().remove(RecPending.PREF).commit(); return false; }
      return true;
    }catch(Exception e){ return false; } }
  RecPending loadPending(){
    try{
      String raw=Store.s(RecPending.PREF,""); if(raw.isEmpty()) return null;
      RecPending p=RecPending.decode(raw);
      if(p==null) Store.p.edit().remove(RecPending.PREF).commit();       // unreadable record: drop it (MainActivity would otherwise bounce here forever)
      return p;
    }catch(Exception e){ return null; } }
  void savePending(RecPending p){ pend=p; try{ Store.p.edit().putString(RecPending.PREF,p.encode()).commit(); }catch(Exception e){} }
  void clearPending(){ RecPending p=pend; pend=null; if(p!=null) p.wipe(); try{ Store.p.edit().remove(RecPending.PREF).commit(); }catch(Exception e){} }

  /** Clears the phrase and every key derived from it from memory (the phrase String itself cannot be overwritten). */
  void wipeRecoveryState(){
    Recovery.Keys k=recKeys; if(k!=null) k.wipe();
    recKeys=null; phrase=""; recPriv=null; recBlob=null; recBlobB64=""; recNonce=""; recCodes=null; verifyIdx=null; }
  @Override protected void onDestroy(){ wipeRecoveryState(); super.onDestroy(); }

  /** reg2 / resumed reg2 succeeded: from here on the account exists on the server WITHOUT a password. The setup is recorded first, then rec_put runs. */
  void saveRegistrationRecovery(String tok,String uid,String nm){
    reregistering=false;
    try{
      if(recKeys==null) throw new IllegalStateException("keys");
      savePending(RecPending.create(email,nm==null||nm.isEmpty()?name:nm,uid,tok,recKeys,false,System.currentTimeMillis()));
    }catch(Exception e){ toast(R.string.nx_net); return; }
    putRecovery(); }

  /**
   * rec_put with the stored session (worker thread). The attempt is written down BEFORE the request is sent, so after a kill or a lost answer the
   * next try knows that the server may already have the record and asks for new backup codes (regen_codes). Version only ever grows.
   */
  void putRecovery(){
    RecPending p=pend; if(p==null){ toast(R.string.nx_net); return; }
    Recovery.Keys k=null;
    try{
      k=p.keys();
      byte[] blob=Recovery.exportBlob(k);
      long ver=p.nextVersion(); boolean regen=p.regen()||Store.p.getBoolean("rv_had",false);
      p=p.attempted(ver); savePending(p);
      JSONObject pr=Conn.rpcAs(p.tok,new JSONObject(Recovery.putRequest(Store.signPriv(),p.uid,k,blob,ver,System.currentTimeMillis(),regen)));
      if(pr==null||!pr.optBoolean("ok")){ putFailed(p,pr==null?"net":err(pr)); return; }
      recoverySaved(p,ver,pr);
    }catch(IllegalStateException e){ putFailed(p,"big");
    }catch(Exception e){ putFailed(p,"net");
    }finally{ if(k!=null) k.wipe(); } }

  void putFailed(RecPending p,String e){
    if("nouser".equals(e)||("session".equals(e)&&RecPending.resumeAction(p,true)==RecPending.REREGISTER)){ reregister(p); return; }
    final String msg=recErr(e);
    runOnUiThread(() -> { busy=false; Toast.makeText(this,msg,Toast.LENGTH_LONG).show(); step=S_REC_SAVE; render(); }); }

  /** The stored session is gone: register again with the SAME identity key. The server accepts that only while the account has no password and no record. */
  void reregister(RecPending p){
    email=p.email==null?"":p.email.trim().toLowerCase(java.util.Locale.ROOT); name=p.name; reregistering=true;
    if(!email.matches("[^@\\s,;<>\"]+@[^@\\s,;<>\"]+\\.[^@\\s,;<>\"]{2,}")){ askRecoveryEmail(p,false); return; }
    mode="reg"; resuming=true; recKeys=p.keys();
    regThread(); }

  /** An old account has no saved e-mail on this phone (or it is malformed): ask for it before re-registering the missing account. */
  void askRecoveryEmail(final RecPending p,final boolean retry){
    final EditText ed=new EditText(this);
    ed.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
    ed.setHint("name@example.com");
    if(!retry&&p.email!=null&&!p.email.isEmpty()) ed.setText(p.email);
    final android.app.AlertDialog d=new android.app.AlertDialog.Builder(this)
      .setTitle(Tx.s(this,"Введіть e-mail","Enter e-mail"))
      .setMessage(retry?Tx.s(this,"Для цього e-mail акаунт уже існує. Вкажіть інший e-mail (не зареєстрований) для перенесення акаунта.","An account already exists for this e-mail. Enter another (unregistered) e-mail to restore the account."):Tx.s(this,"Акаунт на сервері відсутній. Щоб відновити його з цією фразою, вкажіть e-mail для коду підтвердження.","The account is missing on the server. To restore it with this phrase, enter an e-mail for the confirmation code."))
      .setView(ed)
      .setPositiveButton("OK",null)
      .setNegativeButton(R.string.cancel,null).create();
    d.setOnShowListener(x -> d.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
      String e=ed.getText().toString().trim().toLowerCase(java.util.Locale.ROOT);
      if(!e.matches("[^@\\s,;<>\"]+@[^@\\s,;<>\"]+\\.[^@\\s,;<>\"]{2,}")){ Toast.makeText(this,R.string.nx_email_bad,Toast.LENGTH_LONG).show(); return; }
      email=e; name=p.name; mode="reg"; resuming=true; reregistering=true; recKeys=p.keys();
      savePending(RecPending.create(email,name,p.uid,p.tok,recKeys,p.migrate,System.currentTimeMillis()));
      d.dismiss(); regThread(); }));
    d.show(); }

  void recoverySaved(RecPending p,long ver,JSONObject pr){
    final String lk=p.lookup;
    Store.p.edit().putLong("rv_"+lk,Math.max(Store.p.getLong("rv_"+lk,0),ver)).putBoolean("rv_on",true).putBoolean("rec_done",true).putBoolean("rv_had",true)
      .putBoolean("twofa",true).putLong("tfa_off",0).commit();
    JSONArray a=pr.optJSONArray("backup_codes"); final String[] codes=new String[a==null?0:a.length()];
    for(int i=0;i<codes.length;i++) codes[i]=a.optString(i,"");
    final boolean newAcc=!p.migrate;
    final byte[] driveKey=DriveBackup.supported()?p.drive.clone():null;   // phrase accounts (new and migrated) use the phrase-derived Drive key
    final String nm=p.name, tok=p.tok;
    runOnUiThread(() -> {
      busy=false;
      if(newAcc){ Auth.setToken(tok); if(nm!=null&&!nm.isEmpty()) Store.ps("name",nm); }
      if(driveKey!=null){ try{ DriveBackup.setRawKey(driveKey); }catch(Exception e){} }
      if(driveKey!=null) java.util.Arrays.fill(driveKey,(byte)0);
      Conn.ensure();
      if(codes.length>0){ savePending(p.done()); recCodes=codes; step=S_REC_CODES; render(); }   // pending stays until the codes are confirmed
      else { clearPending(); finishAfterRecovery(); }
    }); }

  void retryRecoverySave(){
    if(busy) return;
    if(pend==null){ toast(R.string.nx_net); return; }
    setBusy(true);
    new Thread(this::putRecovery).start(); }

  void cancelPending(){
    if(busy) return;
    final RecPending p=pend;
    final String msg=p==null?"":p.putDone
        ?Tx.s(this,"Скасувати? Фраза вже збережена на сервері, але коди одноразового входу більше не покажуться. Нові можна створити в налаштуваннях лише разом із новою фразою.",
                   "Cancel? The phrase is already saved on the server, but the one-time sign-in codes will not be shown again. New codes can only be created in Settings together with a new phrase.")
        :!p.migrate
        ?Tx.s(this,"Скасувати? Акаунт уже створено, але без фрази відновлення. Щоб завершити, зареєструйтесь знову з тим самим e-mail на цьому телефоні.",
                   "Cancel? The account exists but has no recovery phrase yet. To finish, register again with the same e-mail on this phone.")
        :Tx.s(this,"Скасувати створення фрази відновлення? Це можна зробити пізніше в налаштуваннях.","Cancel setting up the recovery phrase? You can do it later in Settings.");
    new android.app.AlertDialog.Builder(this).setMessage(msg)
      .setPositiveButton(android.R.string.ok,(d,w)->{
        clearPending(); wipeRecoveryState(); resuming=false;
        if(Auth.loggedIn()){ if(inApp) finish(); else toMain(); }
        else { mode="log"; step=S_EMAIL; render(); } })
      .setNegativeButton(android.R.string.cancel,null).show(); }

  /** Called when the app comes back with an unfinished setup. */
  void resumePending(){
    RecPending p=pend; if(p==null){ render(); return; }
    mode=p.migrate?"mig":"reg"; email=p.email; name=p.name; resuming=true; inApp=Auth.loggedIn()&&p.migrate;
    step=S_REC_SAVE; render(); }

  void finishAfterRecovery(){
    wipeRecoveryState();
    try{ if(DriveBackup.enabled()) DriveBackup.nowAsync(); }catch(Exception e){}
    if(inApp){ finish(); return; }
    if(afterGoogle&&DriveBackup.supported()){ restore=false; step=S_GOOGLE; render(); }
    else { Conn.ensure(); toMain(); } }

  // ---------------- 3b) recovery phrase screens ----------------
  int[] pickVerifyIndices(int n){
    int[] all=new int[n]; for(int i=0;i<n;i++) all[i]=i;
    java.security.SecureRandom rnd=new java.security.SecureRandom();
    for(int i=n-1;i>0;i--){ int j=rnd.nextInt(i+1), t=all[i]; all[i]=all[j]; all[j]=t; }
    return java.util.Arrays.copyOf(all,Math.min(3,n)); }

  void renderPhrase(){
    col.removeAllViews();
    TextView t=UI.tv(this,Tx.s(this,"Фраза відновлення","Recovery phrase"),27,UI.ACC,true); t.setGravity(Gravity.CENTER); col.addView(t);
    TextView s=UI.tv(this,Tx.s(this,
      "Запишіть ці 12 слів у безпечному місці. Вони — єдиний спосіб увійти, якщо e-mail код недоступний. Нікому їх не показуйте. Можна зберегти скріншот або показати QR-код.",
      "Write down these 12 words in a safe place. They are the only way to sign in if your e-mail code is unavailable. Never share them. You can save a screenshot or show the QR code."),15,UI.GRAY,false);
    s.setGravity(Gravity.CENTER); s.setPadding(0,UI.dp(this,10),0,UI.dp(this,14)); col.addView(s);
    LinearLayout card=UI.card(this); String[] w=phrase.split(" ");
    for(int i=0;i<w.length;i+=2){
      LinearLayout row=new LinearLayout(this); row.setOrientation(LinearLayout.HORIZONTAL);
      for(int j=0;j<2&&i+j<w.length;j++){
        TextView cell=UI.tvPlain(this,(i+j+1)+".  "+w[i+j],17,UI.TXT(),false);
        cell.setTypeface(android.graphics.Typeface.MONOSPACE); cell.setPadding(UI.dp(this,6),UI.dp(this,8),UI.dp(this,6),UI.dp(this,8));
        row.addView(cell,new LinearLayout.LayoutParams(0,-2,1f)); }
      card.addView(row); }
    col.addView(card);
    main=UI.btn(this,Tx.s(this,"Я записав(ла) фразу","I saved the phrase"),true);
    main.setOnClickListener(v->{ if(busy) return; verifyIdx=pickVerifyIndices(w.length); go(S_REC_VERIFY); });
    LinearLayout.LayoutParams bl=new LinearLayout.LayoutParams(-1,UI.dp(this,56)); bl.topMargin=UI.dp(this,16); col.addView(main,bl);
    Button qr=UI.btn(this,Tx.s(this,"Показати QR-код","Show QR code"),false);
    qr.setOnClickListener(v->{ if(!busy) showPhraseQr(); });
    LinearLayout.LayoutParams ql=new LinearLayout.LayoutParams(-1,UI.dp(this,52)); ql.topMargin=UI.dp(this,8); col.addView(qr,ql);
    Button back=UI.btn(this,Tx.s(this,"Назад","Back"),false);
    back.setOnClickListener(v->{ if(busy) return; backFromPhrase(); });
    col.addView(back); }

  void showPhraseQr(){
    try{
      final String p=phrase; if(p==null||p.isEmpty()) return;
      LinearLayout box=new LinearLayout(this); box.setOrientation(LinearLayout.VERTICAL); int pad=UI.dp(this,16); box.setPadding(pad,pad,pad,pad);
      android.widget.ImageView iv=new android.widget.ImageView(this);
      iv.setImageBitmap(Qr.bmp(p,700)); iv.setBackgroundColor(android.graphics.Color.WHITE); iv.setPadding(pad/2,pad/2,pad/2,pad/2);
      box.addView(iv,new LinearLayout.LayoutParams(-1,UI.dp(this,300)));
      box.addView(UI.tv(this,Tx.s(this,"Нікому не показуйте цей QR-код. Його можна зберегти як скріншот.","Never show this QR code to anyone. You can save it as a screenshot."),14,0xFFFF6B6B,true));
      new android.app.AlertDialog.Builder(this).setTitle(Tx.s(this,"QR-код фрази","Phrase QR code")).setView(box).setPositiveButton("OK",null).show();
    }catch(Exception e){ toast(Tx.s(this,"Не вдалося показати QR-код.","Could not show the QR code.")); } }

  void backFromPhrase(){
    phrase=""; recKeys=null; verifyIdx=null;
    if("mig".equals(mode)){ if(inApp){ finish(); return; } step=S_REC_OFFER; } else step=S_REG;
    render(); }

  void renderVerify(){
    col.removeAllViews();
    TextView t=UI.tv(this,Tx.s(this,"Перевірка фрази","Check your phrase"),27,UI.ACC,true); t.setGravity(Gravity.CENTER); col.addView(t);
    TextView s=UI.tv(this,Tx.s(this,"Введіть ці 3 слова з вашої фрази:","Enter these 3 words from your phrase:"),15,UI.GRAY,false);
    s.setGravity(Gravity.CENTER); s.setPadding(0,UI.dp(this,10),0,UI.dp(this,14)); col.addView(s);
    String[] w=phrase.split(" "); fVerify=new EditText[verifyIdx.length];
    for(int i=0;i<verifyIdx.length;i++){
      TextView label=UI.tvPlain(this,Tx.s(this,"Слово №","Word #")+(verifyIdx[i]+1),14,UI.ACC,true);
      label.setPadding(UI.dp(this,4),UI.dp(this,8),0,0); col.addView(label);
      fVerify[i]=field("",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS); }
    status=UI.tv(this,"",14,UI.GRAY,false); status.setGravity(Gravity.CENTER); status.setPadding(0,UI.dp(this,10),0,0); col.addView(status);
    main=UI.btn(this,Tx.s(this,"Підтвердити","Confirm"),true);
    main.setOnClickListener(v->checkVerify());
    LinearLayout.LayoutParams bl=new LinearLayout.LayoutParams(-1,UI.dp(this,56)); bl.topMargin=UI.dp(this,16); col.addView(main,bl);
    Button back=UI.btn(this,Tx.s(this,"Назад до фрази","Back to phrase"),false);
    back.setOnClickListener(v->{ if(busy) return; step=S_REC_PHRASE; render(); });
    col.addView(back); }

  void checkVerify(){
    if(busy) return;
    String[] w=phrase.split(" "); boolean ok=true;
    for(int i=0;i<verifyIdx.length;i++) if(!w[verifyIdx[i]].equals(Recovery.normalize(txt(fVerify[i])))) ok=false;
    if(!ok){ toast(Tx.s(this,"Слова не збігаються. Спробуйте ще раз.","Words do not match. Try again.")); return; }
    if("reg".equals(mode)){ setBusy(true); new Thread(this::regThread).start(); }
    else if("mig".equals(mode)){ setBusy(true); new Thread(this::migThread).start(); } }

  void renderCodes(){
    col.removeAllViews();
    TextView t=UI.tv(this,Tx.s(this,"Коди одноразового входу","One-time sign-in codes"),26,UI.ACC,true); t.setGravity(Gravity.CENTER); col.addView(t);
    TextView s=UI.tv(this,Tx.s(this,
      "Збережіть ці 8 кодів. Кожен код працює один раз, якщо e-mail недоступний. Вони показуються лише зараз і не зберігаються в додатку.",
      "Save these 8 codes. Each works once if e-mail is unavailable. They are shown only now and are not stored in the app."),15,UI.GRAY,false);
    s.setGravity(Gravity.CENTER); s.setPadding(0,UI.dp(this,10),0,UI.dp(this,14)); col.addView(s);
    LinearLayout card=UI.card(this);
    if(recCodes!=null) for(String c:recCodes){
      TextView row=UI.tvPlain(this,c,20,UI.ACC,true); row.setTypeface(android.graphics.Typeface.MONOSPACE);
      row.setPadding(UI.dp(this,8),UI.dp(this,8),UI.dp(this,8),UI.dp(this,8)); card.addView(row); }
    col.addView(card);
    main=UI.btn(this,Tx.s(this,"Я зберіг(ла) коди","I saved the codes"),true);
    main.setOnClickListener(v->{ if(busy) return; recCodes=null; clearPending(); finishAfterRecovery(); });
    LinearLayout.LayoutParams bl=new LinearLayout.LayoutParams(-1,UI.dp(this,56)); bl.topMargin=UI.dp(this,16); col.addView(main,bl);
    if(phrase!=null&&!phrase.isEmpty()){
      Button qr=UI.btn(this,Tx.s(this,"Показати QR-код","Show QR code"),false);
      qr.setOnClickListener(v->{ if(!busy) showPhraseQr(); });
      LinearLayout.LayoutParams ql=new LinearLayout.LayoutParams(-1,UI.dp(this,52)); ql.topMargin=UI.dp(this,8); col.addView(qr,ql);
    } }

  void renderSave(){
    col.removeAllViews();
    boolean codesLost=pend!=null&&pend.putDone;
    TextView t=UI.tv(this,Tx.s(this,"Завершіть налаштування відновлення","Finish the recovery setup"),26,UI.ACC,true); t.setGravity(Gravity.CENTER); col.addView(t);
    TextView s=UI.tv(this,codesLost
      ?Tx.s(this,"Фраза збережена на сервері, але ви не підтвердили коди одноразового входу. Створимо нові: старі перестануть діяти.","The phrase is saved on the server, but you did not confirm the one-time sign-in codes. We will create new ones; the old ones stop working.")
      :Tx.s(this,"Акаунт уже створено, але фраза відновлення ще не збережена на сервері. Перевірте з'єднання й натисніть «Повторити». Саму фразу повторно вводити не потрібно.","The account exists, but the recovery phrase is not saved on the server yet. Check the connection and press Retry. You do not need to enter the phrase again."),15,UI.GRAY,false);
    s.setGravity(Gravity.CENTER); s.setPadding(0,UI.dp(this,10),0,UI.dp(this,14)); col.addView(s);
    status=UI.tv(this,"",14,UI.GRAY,false); status.setGravity(Gravity.CENTER); col.addView(status);
    main=UI.btn(this,Tx.s(this,"Повторити","Retry"),true);
    main.setOnClickListener(v->retryRecoverySave());
    LinearLayout.LayoutParams bl=new LinearLayout.LayoutParams(-1,UI.dp(this,56)); bl.topMargin=UI.dp(this,16); col.addView(main,bl);
    Button cancel=UI.btn(this,Tx.s(this,"Скасувати","Cancel"),false);
    cancel.setOnClickListener(v->cancelPending());
    LinearLayout.LayoutParams cl=new LinearLayout.LayoutParams(-1,UI.dp(this,52)); cl.topMargin=UI.dp(this,8); col.addView(cancel,cl); }

  // ---------------- old accounts: create a phrase after a normal sign-in ----------------
  void renderOffer(){
    col.removeAllViews();
    TextView t=UI.tv(this,Tx.s(this,"Фраза відновлення","Recovery phrase"),27,UI.ACC,true); t.setGravity(Gravity.CENTER); col.addView(t);
    TextView s=UI.tv(this,Tx.s(this,
      "Створіть фразу з 12 слів, щоб відновити акаунт на новому телефоні без пароля. Сервер зберігає лише зашифровану копію; фраза нікуди не передається. Ваш пароль і вхід за ним лишаються як є.",
      "Create a 12-word phrase to restore your account on a new phone without the password. The server keeps only an encrypted copy; the phrase is never sent. Your password and password sign-in stay as they are."),15,UI.GRAY,false);
    s.setGravity(Gravity.CENTER); s.setPadding(0,UI.dp(this,10),0,UI.dp(this,14)); col.addView(s);
    main=UI.btn(this,Tx.s(this,"Створити фразу","Create phrase"),true);
    main.setOnClickListener(v->{ if(!busy) startMigration(); });
    LinearLayout.LayoutParams bl=new LinearLayout.LayoutParams(-1,UI.dp(this,56)); bl.topMargin=UI.dp(this,16); col.addView(main,bl);
    Button later=UI.btn(this,Tx.s(this,"Пізніше","Later"),false);
    later.setOnClickListener(v->{ if(busy) return;
      Store.p.edit().putLong("rv_skip",System.currentTimeMillis()+7L*24*3600*1000).commit();     // ask again in a week
      continueAfterLogin(afterGoogle); });
    LinearLayout.LayoutParams ll=new LinearLayout.LayoutParams(-1,UI.dp(this,52)); ll.topMargin=UI.dp(this,8); col.addView(later,ll); }

  boolean shouldOfferRecovery(){
    try{ return !Store.isLinked()&&!pw.isEmpty()&&!Store.p.getBoolean("rv_on",false)&&!Store.b("rec_done",false)&&System.currentTimeMillis()>=Store.p.getLong("rv_skip",0); }
    catch(Exception e){ return false; } }

  /** After a normal (password + code) sign-in. Worker thread. */
  void afterLogin(boolean toGoogle){
    afterGoogle=toGoogle;
    if(shouldOfferRecovery()){ runOnUiThread(() -> { busy=false; inApp=false; mode="mig"; step=S_REC_OFFER; render(); }); }
    else continueAfterLogin(toGoogle); }

  void continueAfterLogin(boolean toGoogle){
    if(toGoogle&&DriveBackup.supported()){ restore=false; go(S_GOOGLE); }
    else { Conn.ensure(); toMain(); } }

  void startMigration(){
    if(Store.isLinked()||!Auth.loggedIn()){
      toast(Tx.s(this,"Фразу відновлення створює основний телефон акаунта.","The recovery phrase is created on the account's main phone."));
      if(inApp) finish(); else continueAfterLogin(afterGoogle);
      return; }
    if(email==null||email.isEmpty()) email=Store.s("email","");
    mode="mig"; phrase=Recovery.generate(12); verifyIdx=null; recKeys=null; recCodes=null; resuming=false;
    step=S_REC_PHRASE; render(); }

  /** 3 words confirmed: derive, record the setup, rec_put with the current session. Worker thread. */
  void migThread(){
    try{
      recKeys=Recovery.derive(Recovery.normalize(phrase));
      savePending(RecPending.create(email,Store.name(),Store.id(),Auth.token(),recKeys,true,System.currentTimeMillis()));
    }catch(Exception e){ toast(R.string.nx_net); return; }
    putRecovery(); }

  // ---------------- Settings: delete the recovery record ----------------
  void startDeleteFlow(){ mode="del"; resuming=false; step=S_RECOVER; render(); }

  void confirmDelete(){
    if(busy) return;
    new android.app.AlertDialog.Builder(this)
      .setMessage(Tx.s(this,"Видалити запис відновлення з сервера? Вхід за фразою перестане працювати, акаунт лишиться. Потрібен код з листа або код одноразового входу.",
                            "Delete the recovery record from the server? Signing in with the phrase will stop working; the account stays. An e-mail code or a one-time sign-in code is needed."))
      .setPositiveButton(android.R.string.ok,(d,w)->startRecoveryLogin())
      .setNegativeButton(android.R.string.cancel,null).show(); }

  /** rec_begin for a sign-in (mode "rec") or for deleting the record (mode "del"). The server mails the 6-digit code now. */
  void startRecoveryLogin(){
    String p=txt(fPhrase); phrase=p; String n=Recovery.normalize(p);
    if(Recovery.check(n)!=Recovery.OK){ toast(Tx.s(this,"Неправильна фраза: перевірте кількість слів, слова та порядок.","Invalid phrase: check the word count, words and order.")); return; }
    final boolean del="del".equals(mode);
    setBusy(true); if(!del) mode="rec";
    final String fallbackHint=Tx.s(this,"вашу пошту","your e-mail");
    final Recovery.Keys[] kh=new Recovery.Keys[1]; final boolean[] keep=new boolean[1];
    new Thread(() -> { try{
      Recovery.Keys k=Recovery.derive(n); kh[0]=k;
      JSONObject r=Conn.rpc(new JSONObject(Recovery.beginRequest(k,del?"del":"login")));
      if(r==null||!r.optBoolean("ok")){ showErr(err(r)); return; }
      long version=r.optLong("version",0); String b64=r.optString("blob","");
      if(version<=0||b64.isEmpty()){ toast(Tx.s(this,"Такої фрази немає на сервері.","No account has this recovery phrase.")); return; }
      long known=Store.p.getLong("rv_"+k.lookupHex,0);
      if(!del&&version<known){ toast(Tx.s(this,"Сервер повернув старішу версію резервної копії.","Server returned an older backup version.")); return; }
      byte[] blob; Recovery.ExportAccount acc;
      try{ blob=Recovery.unBlobB64(b64); acc=Recovery.accountFromBlob(blob,k); }
      catch(Exception e){ toast(Tx.s(this,"Не вдалося перевірити резервну копію.","Could not verify the backup.")); return; }
      if(del&&!acc.id.equals(Store.id())){ toast(Tx.s(this,"Ця фраза належить іншому акаунту.","This phrase belongs to another account.")); return; }
      recKeys=k; keep[0]=true; recBlob=blob; recBlobB64=b64; recVersion=version; recUid=acc.id; recPriv=acc.key;
      recNonce=r.optString("nonce",""); flow=r.getString("flow");
      String h=r.optString("hint",""); hint=(h.isEmpty()||"***".equals(h))?fallbackHint:h;
      if(!del&&version>known) Store.p.edit().putLong("rv_"+k.lookupHex,version).commit();
      if(!r.optBoolean("twofa",true)){ if(del) finishRecoveryDelete(""); else finishRecoveryLogin(""); return; }
      go(S_MAIL);
    }catch(Exception e){ toast(R.string.nx_net);
    }finally{ if(!keep[0]&&kh[0]!=null) kh[0].wipe(); } }).start(); }

  /** Best effort: a session that was created on the server but never used on this phone must not stay open. */
  void logoutQuiet(String tok){ try{ if(tok!=null&&!tok.isEmpty()) Conn.rpcAs(tok,new JSONObject().put("op","logout")); }catch(Exception e){} }

  /** rec_finish: the server consumes the code (a backup code only once), so everything that can fail locally was checked before (accountFromBlob). */
  void finishRecoveryLogin(String code){
    final Recovery.Keys k=recKeys; final PrivateKey priv=recPriv; final byte[] blob=recBlob; final String uid0=recUid, fl=flow, nonce=recNonce;
    if(k==null||priv==null||blob==null||uid0==null||uid0.isEmpty()||nonce==null||nonce.isEmpty()){
      toast(Tx.s(this,"Сеанс відновлення втрачено. Введіть фразу ще раз.","The recovery session was lost. Enter the phrase again.")); go(S_RECOVER); return; }
    String tok=""; boolean live=false;
    try{
      JSONObject r=Conn.rpc(new JSONObject(Recovery.finishRequest(priv,uid0,fl,nonce,code,DevSec.devName())));
      if(r==null||!r.optBoolean("ok")){ showErr(err(r)); return; }
      tok=r.getString("token"); String uid=r.getString("id");
      if(!uid0.equals(uid)){ logoutQuiet(tok); toast(Tx.s(this,"Відповідь сервера не збігається з фразою.","Server response does not match the phrase.")); return; }
      try{ Recovery.importBlob(blob,k); }
      catch(Exception e){ logoutQuiet(tok); toast(Tx.s(this,"Не вдалося відкрити резервну копію.","Could not open the backup.")); return; }
      if(!uid.equals(Store.id())){ Store.reset(); logoutQuiet(tok); toast(Tx.s(this,"Резервна копія не збігається з акаунтом.","The backup does not match the account.")); return; }
      Auth.setToken(tok); live=true;
      Store.ps("name",r.optString("name",Store.name()));
      Store.p.edit().putLong("rv_"+k.lookupHex,Math.max(Store.p.getLong("rv_"+k.lookupHex,0),recVersion)).putBoolean("rv_on",true).putBoolean("rec_done",true).putBoolean("rv_had",true)
        .putBoolean("twofa",r.optBoolean("twofa",true)).putLong("tfa_off",r.optLong("twofa_off",0)).commit();
      clearPending();                                   // nothing of an older, unfinished setup survives a phrase sign-in
      try{ if(DriveBackup.supported()){ byte[] dk=k.driveKey(); DriveBackup.setRawKey(dk); java.util.Arrays.fill(dk,(byte)0); } }catch(Exception e){}
      Conn.ensure();
      try{ Conn.call(new JSONObject().put("op","activate"),20000); }catch(Exception e){}
      toMain();
    }catch(Exception e){ if(!live) logoutQuiet(tok); toast(R.string.nx_net); } }

  /** rec_del: removes only the recovery record of THIS account (the phrase was checked against the local identity in startRecoveryLogin). */
  void finishRecoveryDelete(String code){
    final Recovery.Keys k=recKeys; final String fl=flow, nonce=recNonce;
    if(k==null||nonce==null||nonce.isEmpty()){
      toast(Tx.s(this,"Сеанс втрачено. Введіть фразу ще раз.","The session was lost. Enter the phrase again.")); go(S_RECOVER); return; }
    try{
      JSONObject r=Conn.rpc(new JSONObject(Recovery.delRequest(Store.signPriv(),Store.id(),fl,nonce,code)));
      if(r==null||!r.optBoolean("ok")){ showErr(err(r)); return; }
      Store.p.edit().putBoolean("rv_on",false).putBoolean("rec_done",false).putBoolean("rv_had",true).putLong("tfa_off",0).remove("rv_"+k.lookupHex).commit();   // a new record starts again at version 1
      wipeRecoveryState();
      runOnUiThread(() -> { busy=false; Toast.makeText(this,Tx.s(this,"Запис відновлення видалено.","Recovery record deleted."),Toast.LENGTH_LONG).show(); finish(); });
    }catch(Exception e){ toast(R.string.nx_net); } }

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
      Store.p.edit().putBoolean("rec_done",loginHasRec).putBoolean("rv_on",loginHasRec).apply();
      DriveBackup.setAccount(acc); DriveBackup.setKey(pw);
      Conn.ensure();
      try{ Conn.call(new JSONObject().put("op","activate"),20000); }catch(Exception e){}      // the old phone is signed out only now
      DriveBackup.nowAsync();
      afterLogin(false);                                 // offers a recovery phrase to an account that has none, then the main screen
    }catch(Exception e){ toast(R.string.nx_gdrive_failed); } }).start(); }

  void toMain(){ wipeRecoveryState(); runOnUiThread(() -> { startActivity(new Intent(this,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TASK)); finish(); }); }
}
