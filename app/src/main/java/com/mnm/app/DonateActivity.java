package com.mnm.app;
import android.annotation.SuppressLint;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.LinearLayout;
import android.widget.ProgressBar;

/** The donation page, shown inside the app (the person never leaves Nortix Talk). Only https pages load; everything else is blocked. */
public class DonateActivity extends BaseAct {
  WebView w; ProgressBar bar;

  @SuppressLint("SetJavaScriptEnabled")
  @Override protected void onCreate(Bundle b){
    super.onCreate(b);
    final String url=getIntent().getStringExtra("u");
    if(url==null||!url.startsWith("https://")){ finish(); return; }
    WebView.setWebContentsDebuggingEnabled(false);
    LinearLayout root=new LinearLayout(this); root.setOrientation(LinearLayout.VERTICAL); root.setBackgroundColor(UI.BG);
    root.addView(UI.header(this,getString(R.string.donate)));
    bar=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal); bar.setMax(100); bar.setVisibility(View.GONE);
    root.addView(bar,new LinearLayout.LayoutParams(-1,UI.dp(this,3)));
    w=new WebView(this); w.setBackgroundColor(0xFFFFFFFF);
    root.addView(w,new LinearLayout.LayoutParams(-1,0,1f));
    setContentView(root);
    WebSettings s=w.getSettings();
    s.setJavaScriptEnabled(true); s.setDomStorageEnabled(true);                    // payment pages need both
    s.setAllowFileAccess(false); s.setAllowContentAccess(false); s.setGeolocationEnabled(false); s.setSaveFormData(false);
    s.setAllowFileAccessFromFileURLs(false); s.setAllowUniversalAccessFromFileURLs(false);
    s.setSupportMultipleWindows(false); s.setJavaScriptCanOpenWindowsAutomatically(false);
    s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
    if(android.os.Build.VERSION.SDK_INT>=26) s.setSafeBrowsingEnabled(true);
    CookieManager.getInstance().setAcceptThirdPartyCookies(w,true);               // 3-D Secure of some banks
    w.setWebViewClient(new WebViewClient(){
      @Override public boolean shouldOverrideUrlLoading(WebView v,WebResourceRequest r){ return !"https".equals(r.getUrl().getScheme()); }   // block intent:, file:, http: ...
      @Override public boolean shouldOverrideUrlLoading(WebView v,String u){ return u==null||!u.startsWith("https://"); }
      @Override public void onReceivedSslError(WebView v,android.webkit.SslErrorHandler h,android.net.http.SslError e){ h.cancel(); }   // never proceed on a bad certificate
      @Override public boolean onRenderProcessGone(WebView v,android.webkit.RenderProcessGoneDetail d){ finish(); return true; }
      @Override public void onPageStarted(WebView v,String u,Bitmap f){ bar.setVisibility(View.VISIBLE); }
      @Override public void onPageFinished(WebView v,String u){ bar.setVisibility(View.GONE); } });
    w.setWebChromeClient(new android.webkit.WebChromeClient(){ @Override public void onProgressChanged(WebView v,int p){ bar.setProgress(p); } });
    w.loadUrl(url);
  }

  @Override public void onBackPressed(){ if(w!=null&&w.canGoBack()) w.goBack(); else super.onBackPressed(); }

  @Override protected void onDestroy(){
    if(w!=null){ try{ w.stopLoading(); w.clearCache(true); w.clearHistory(); CookieManager.getInstance().removeAllCookies(null); android.webkit.WebStorage.getInstance().deleteAllData(); ((ViewGroup)w.getParent()).removeView(w); w.destroy(); }catch(Exception e){} w=null; }
    super.onDestroy(); }
}
