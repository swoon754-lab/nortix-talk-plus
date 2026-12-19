package com.mnm.app;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.text.InputType;
import android.view.Gravity;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

/** "Support the project": preset sums (100 / 200 / 300 / 500) or your own, then the donation page opens in the browser. */
final class Donate {
  private Donate(){}
  static boolean available(){ return !BuildConfig.DONATE_URL.trim().isEmpty(); }

  static void open(Context c,int amount){
    String u=BuildConfig.DONATE_URL.trim();
    if(u.contains("{amount}")) u=u.replace("{amount}",amount>0?String.valueOf(amount):"");
    try{ c.startActivity(new Intent(c,DonateActivity.class).putExtra("u",u).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); }      // opens inside the app
    catch(Exception e){ Toast.makeText(c,R.string.nx_net,Toast.LENGTH_LONG).show(); } }

  static void show(final Context c){
    final LinearLayout col=new LinearLayout(c); col.setOrientation(LinearLayout.VERTICAL); int p=UI.dp(c,20); col.setPadding(p,p,p,UI.dp(c,8));
    col.addView(UI.tv(c,c.getString(R.string.donate_info),15,UI.GRAY,false));
    final AlertDialog[] dlg=new AlertDialog[1];
    int[] sums={100,200,300,500};
    for(int i=0;i<sums.length;i+=2){
      LinearLayout row=new LinearLayout(c); row.setOrientation(LinearLayout.HORIZONTAL);
      for(int j=i;j<i+2;j++){ final int sum=sums[j];
        Button b=UI.btn(c,sum+" "+BuildConfig.DONATE_CUR,false);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,UI.dp(c,52),1f); lp.setMargins(UI.dp(c,4),UI.dp(c,8),UI.dp(c,4),0);
        b.setOnClickListener(v->{ if(dlg[0]!=null) dlg[0].dismiss(); open(c,sum); }); row.addView(b,lp); }
      col.addView(row); }
    final EditText e=new IncogEdit(c); e.setHint(c.getString(R.string.donate_other)+" ("+BuildConfig.DONATE_CUR+")"); e.setSingleLine(true); e.setTextSize(18); e.setTextColor(UI.WHITE); e.setHintTextColor(UI.GRAY);
    e.setInputType(InputType.TYPE_CLASS_NUMBER); e.setGravity(Gravity.CENTER); e.setBackground(UI.rr(c,0xFF111111,28)); e.setPadding(UI.dp(c,20),UI.dp(c,14),UI.dp(c,20),UI.dp(c,14));
    LinearLayout.LayoutParams ep=new LinearLayout.LayoutParams(-1,-2); ep.setMargins(UI.dp(c,4),UI.dp(c,12),UI.dp(c,4),0); col.addView(e,ep);
    Button go=UI.btn(c,c.getString(R.string.donate_go),true);
    LinearLayout.LayoutParams gp=new LinearLayout.LayoutParams(-1,UI.dp(c,56)); gp.setMargins(UI.dp(c,4),UI.dp(c,12),UI.dp(c,4),0); col.addView(go,gp);
    go.setOnClickListener(v->{ int a=0; try{ a=Integer.parseInt(e.getText().toString().trim()); }catch(Exception x){}
      if(a<1&&BuildConfig.DONATE_URL.contains("{amount}")){ Toast.makeText(c,R.string.donate_other,Toast.LENGTH_SHORT).show(); return; }
      if(dlg[0]!=null) dlg[0].dismiss(); open(c,a); });
    // Crypto donations (copy address to clipboard)
    TextView cap=UI.tv(c,c.getString(R.string.donate_crypto),14,UI.ACC,true);
    LinearLayout.LayoutParams cpl=new LinearLayout.LayoutParams(-1,-2); cpl.setMargins(UI.dp(c,4),UI.dp(c,18),UI.dp(c,4),0); col.addView(cap,cpl);
    addCrypto(c,"Bitcoin (BTC)","bc1pahyjzzezgwwzwjcav2j77ygttsgljeq2rush4je7xc6h9vkpht4qs9dkrm",col);
    addCrypto(c,"Monero (XMR)","4311RvMU8x8iewo2aNB1rJLnu6QWnom1AiukD4BCN7Na7a5qxEPkShWRXwnpShgo9xPVtxtz3wqPbCZ2uxgZVDHkSf2FQuC",col);
    dlg[0]=new AlertDialog.Builder(c).setTitle(R.string.donate).setView(col).show(); }
  static void addCrypto(Context c,String name,String addr,LinearLayout col){
    LinearLayout row=new LinearLayout(c); row.setOrientation(LinearLayout.HORIZONTAL); row.setGravity(Gravity.CENTER_VERTICAL);
    TextView nm=UI.tv(c,name,13,UI.WHITE,true);
    TextView ad=UI.tv(c,addr,12,UI.GRAY,false); ad.setSingleLine(true); ad.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE); ad.setTextIsSelectable(true);
    Button cp=UI.btn(c,"⧉",false);
    cp.setOnClickListener(v->{ try{
      android.content.ClipboardManager cm=(android.content.ClipboardManager)c.getSystemService(Context.CLIPBOARD_SERVICE);
      cm.setPrimaryClip(android.content.ClipData.newPlainText("addr",addr));
      Toast.makeText(c,R.string.copied,Toast.LENGTH_SHORT).show(); }catch(Exception e){} });
    row.addView(nm,new LinearLayout.LayoutParams(0,-2,0.20f));
    row.addView(ad,new LinearLayout.LayoutParams(0,-2,0.68f));
    row.addView(cp,new LinearLayout.LayoutParams(0,UI.dp(c,44),0.12f));
    LinearLayout.LayoutParams rl=new LinearLayout.LayoutParams(-1,-2); rl.setMargins(UI.dp(c,4),UI.dp(c,6),UI.dp(c,4),0); col.addView(row,rl);
  }
}
