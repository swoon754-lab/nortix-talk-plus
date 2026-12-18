package com.mnm.app;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;
import com.journeyapps.barcodescanner.BarcodeCallback;
import com.journeyapps.barcodescanner.BarcodeResult;
import com.journeyapps.barcodescanner.DecoratedBarcodeView;

/** Lightweight QR scanner using DecoratedBarcodeView directly without ZXing CaptureManager temp-file logic. */
public class QrScanActivity extends BaseAct {
  DecoratedBarcodeView bv;
  boolean done;

  @Override protected void onCreate(Bundle s){
    super.onCreate(s);
    bv=new DecoratedBarcodeView(this);
    bv.setStatusText("");
    setContentView(bv);
    bv.decodeSingle(new BarcodeCallback(){
      @Override public void barcodeResult(BarcodeResult r){
        if(done||r==null||r.getText()==null) return;
        done=true;
        setResult(RESULT_OK,new Intent().putExtra("qr",r.getText()));
        finish();
      }
    });
    if(checkSelfPermission(Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED)
      requestPermissions(new String[]{Manifest.permission.CAMERA},1);
  }

  @Override protected void onResume(){ super.onResume(); if(checkSelfPermission(Manifest.permission.CAMERA)==PackageManager.PERMISSION_GRANTED) bv.resume(); }
  @Override protected void onPause(){ if(bv!=null) bv.pause(); super.onPause(); }
  @Override public void onRequestPermissionsResult(int rc,String[] p,int[] g){
    super.onRequestPermissionsResult(rc,p,g);
    if(g.length>0&&g[0]==PackageManager.PERMISSION_GRANTED) bv.resume(); else finish();
  }
}
