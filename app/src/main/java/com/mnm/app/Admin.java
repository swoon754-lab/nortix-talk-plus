package com.mnm.app;
/** Superadmin: the account whose QR link is mnm2:BJ02...:... (display name "Owner"). */
final class Admin {
  static final String ID="16eddd46ceba762c6be06ce0";
  static final String SP="BJ02VIFEqxSP2gc--ynjYLhhhwkbDAfVCKrs38b2wZ-sbtU2wqhQ9NkpG3dvVru3d4SoW1qTgFddehPCzthdOL8";
  static boolean isAdmin(){ return ID.equals(Store.id())||SP.equals(Store.sp()); }
  static String ctx(String id,boolean on){ return "ver|"+id+"|"+(on?1:0); }
  static String sign(String id,boolean on){
    try{ return Crypto.b64(Crypto.sign(Store.signPriv(),Crypto.u8(ctx(id,on)))); }catch(Exception e){ return ""; } }
  static boolean verify(String id,boolean on,String sig){
    if(sig==null||sig.isEmpty()) return false;
    try{ return Crypto.verify(Crypto.pubFrom(Crypto.unb64(SP)),Crypto.u8(ctx(id,on)),Crypto.unb64(sig)); }catch(Exception e){ return false; } }
}
